package dev.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.StorageService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SofiVoice {
    public interface Callback {
        void localProcessing();
        void localResult(List<String> words, String language);
        void localError(String message);
    }
    public interface AudioCredentials { String geminiAudioKey(); }

    private static final String[] LANGUAGES = {DeviceCommand.RU, DeviceCommand.UZ, DeviceCommand.EN};
    private static final String[] MODEL_ASSETS = {
        "vosk-model-small-ru-0.22", "vosk-model-small-uz-0.22", "vosk-model-small-en-us-0.15"
    };
    private static final int RATE = 16000;
    private static final int FRAME = 320;
    private static final int FRAME_MS = 20;
    private static final int MAX_RECORDING = 30000;
    private static final int UZBEK = 1;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Map<Callback, SofiVoice> SESSIONS = new WeakHashMap<>();

    private final Context app;
    private final Callback callback;
    private final int preferred;
    private final boolean automatic;
    private final boolean economical;
    private final Recording captured;
    private String cloudKey;
    private String logName;
    private final long started = android.os.SystemClock.elapsedRealtime();
    private final List<String> alternatives = new ArrayList<>();
    private volatile boolean cancelled;

    private SofiVoice(Context app, Callback callback, String language, boolean automatic, Recording captured) {
        this.app = app;
        this.callback = callback;
        this.preferred = languageIndex(language);
        this.automatic = automatic;
        this.economical = SofiAssistantSettings.eco(app);
        this.captured = captured;
    }

    /**
     * The original Whisper-only recorder is no longer used: Whisper misreads Uzbek (measured WER 79–104% on FLEURS),
     * so all dictation goes through SofiVoice, which uses Whisper only where it is accurate (see {@link #hybrid}).
     */
    public static boolean shouldUseCloud(Context context, SharedPreferences profile, boolean requested) {
        return false;
    }

    public static void startConfigured(Activity activity, Callback callback, SharedPreferences prefs, String preferred) {
        start(activity, callback, prefs, preferred, null);
    }

    public static boolean retryRecording(Activity activity, Callback callback, SharedPreferences prefs,
                                         String preferred, byte[] wav) {
        Recording recording = fromWav(wav);
        if (recording == null) return false;
        start(activity, callback, prefs, preferred, recording);
        return true;
    }

    static void startBackground(Context context, Callback callback, String language) {
        stop(callback);
        String selected = SofiVoiceOptions.localChoice(context.getSharedPreferences("settings", Context.MODE_PRIVATE), language);
        boolean automatically = "auto".equals(selected);
        SofiVoice session = new SofiVoice(context.getApplicationContext(), callback,
            automatically ? language : selected, automatically, null);
        SESSIONS.put(callback, session);
        WORKER.execute(session::run);
    }

    private static void start(Activity activity, Callback callback, SharedPreferences prefs, String preferred, Recording recording) {
        stop(callback);
        String selected = SofiVoiceOptions.localChoice(prefs, preferred);
        boolean automatic = "auto".equals(selected);
        SofiVoice session = new SofiVoice(activity.getApplicationContext(), callback,
            automatic ? preferred : selected, automatic, recording);
        if (recording == null && SofiCloudAudio.enabled(activity) && callback instanceof AudioCredentials) {
            try { session.cloudKey = ((AudioCredentials)callback).geminiAudioKey(); }
            catch (RuntimeException unavailable) { SofiDiagnostics.entry("Ключ Gemini Audio недоступен"); }
        }
        SESSIONS.put(callback, session);
        WORKER.execute(session::run);
    }

    public static void stop(Callback callback) {
        SofiVoice previous = SESSIONS.remove(callback);
        if (previous != null) previous.cancelled = true;
    }

    private void run() {
        if (cancelled) return;
        try {
            Recording recording = captured == null ? record() : captured;
            if (captured == null && recording != null) logName = SofiVoiceLab.saveLive(app, recording.pcm);
            if (cancelled) return;
            if (recording == null) {
                error("Речь не услышал. Попробуй ещё раз.", "I didn't hear speech. Try again.", "Ovozni eshitmadim. Yana urinib ko‘ring.");
                return;
            }
            MAIN.post(() -> {
                if (active()) callback.localProcessing();
            });
            String key = cloudKey;
            cloudKey = null;
            if (key != null && online(app)) {
                String[] transcript = SofiCloudAudio.transcribe(app, key, recording.pcm, LANGUAGES[preferred]);
                if (cancelled) return;
                if (transcript != null) {
                    deliver(transcript[0], "uz".equals(transcript[1]) ? UZBEK : "en".equals(transcript[1]) ? 2 : 0);
                    return;
                }
            }
            if (cloudSpeech(app) && online(app) && !(!automatic && preferred == UZBEK)) {
                String groq = SofiVoiceLab.key(app, "settings_groq");
                if (groq != null && hybrid(recording, groq)) return;
                if (cancelled) return;
            }
            if (!automatic && preferred == UZBEK) {
                String text = enhancedUzbek(recording);
                if (cancelled) return;
                if (!text.isEmpty()) {
                    DeviceCommand command = DeviceCommand.parse(text);
                    if (command != null && conflictingUzbekCommand(recording, command)) {
                        uncertain();
                        return;
                    }
                    deliver(text, UZBEK);
                    return;
                }
            }
            List<Hypothesis> ranked = new ArrayList<>();
            IOException firstFailure = null;
            for (int i = 0; i < LANGUAGES.length; ++i) {
                if (cancelled) return;
                int language = (i + preferred) % LANGUAGES.length;
                if (!automatic && language != preferred) continue;
                try {
                    Hypothesis guess = decode(recording, language);
                    if (guess != null) {
                        ranked.add(guess);
                        alternatives.add("Vosk " + LANGUAGES[language] + " · " + guess.text + " · " + Math.round(guess.confidence * 100) + "%");
                        // In economy mode skip the other languages only for a clearly understood local command.
                        if (economical && language == preferred && (guess.command != null || guess.music != null)
                            && guess.confidence >= 0.90 && guess.minimum >= 0.72 && guess.coverage >= 0.60) break;
                    }
                } catch (IOException ex) {
                    if (firstFailure == null) firstFailure = ex;
                }
            }
            Collections.sort(ranked, Comparator.comparingDouble(Hypothesis::rank).reversed());
            Hypothesis best = ranked.isEmpty() ? null : ranked.get(0);
            Hypothesis uzbek = findUzbek(ranked);
            if (automatic && shouldCheckUzbek(best, uzbek)) {
                String improved = enhancedUzbek(recording);
                if (cancelled) return;
                if (clearUzbek(improved, best, uzbek)) {
                    DeviceCommand command = DeviceCommand.parse(improved);
                    if (command != null && best != null && best.command != null && !sameCommand(command, best.command)) {
                        uncertain();
                        return;
                    }
                    deliver(improved, UZBEK);
                    return;
                }
            }
            if (best == null && firstFailure != null) throw firstFailure;
            if (best == null || best.confidence < 0.52) {
                error("Речь разобрать не удалось. Повтори фразу чуть медленнее.",
                    "I couldn't make out the words. Try speaking a little slower.",
                    "So‘zlarni tushunmadim. Iltimos, biroz sekinroq takrorlang.");
                return;
            }
            if (best.music != null) {
                if (best.confidence < 0.67 || (ranked.size() > 1 && ranked.get(1).music != null &&
                    best.music.action != ranked.get(1).music.action && best.rank() - ranked.get(1).rank() < 0.065)) {
                    uncertain();
                    return;
                }
            }
            if (best.command != null && (best.confidence < 0.73 || best.minimum < 0.44 || best.coverage < 0.38)) {
                uncertain();
                return;
            }
            if (ranked.size() > 1 && best.command != null) {
                Hypothesis other = ranked.get(1);
                if (other.command != null && !sameCommand(best.command, other.command) && best.rank() - other.rank() < 0.065) {
                    uncertain();
                    return;
                }
            }
            deliver(best.text, best.language);
        } catch (IOException | RuntimeException | LinkageError ex) {
            android.util.Log.w("SofiVoice", "Local recognition failed", ex);
            error("Не удалось запустить локальную диктовку. Проверь доступ к микрофону и свободное место.",
                "Offline dictation failed. Check microphone access and free storage.",
                "Oflayn diktovka ishlamadi. Mikrofon ruxsati va bo‘sh joyni tekshiring.");
        }
    }

    private static final ExecutorService CLOUD = Executors.newSingleThreadExecutor();
    /** Whisper segments below this mean log-probability are treated as unreliable (tuned on Golos RU / FLEURS UZ). */
    static double whisperFloor = -0.75;

    /** The user consented to cloud dictation with the existing "Голосовой ввод Whisper" switch. */
    static boolean cloudSpeech(Context app) {
        return app.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("whisper", false);
    }

    /**
     * Online dictation: Groq Whisper is accurate for Russian and English but poor for Uzbek, the local Zipformer is
     * the opposite. In automatic mode both run in parallel and the better one is chosen; a fixed Russian or English
     * mode uses Whisper with the language given. Returns false to fall back to the offline pipeline.
     */
    private boolean hybrid(Recording recording, String key) {
        String language = automatic ? null : preferred == 2 ? "en" : "ru";
        java.util.concurrent.Future<SofiGroqSpeech.Result> cloud =
            CLOUD.submit(() -> SofiGroqSpeech.transcribe(key, recording.pcm, language, SofiGroqSpeech.LARGE));
        String uzbek = automatic ? enhancedUzbek(recording) : "";
        SofiGroqSpeech.Result result = null;
        try {
            result = cloud.get(9, java.util.concurrent.TimeUnit.SECONDS);
            alternatives.add("Groq Whisper " + result.detected + " · " + result.text + " · " +
                String.format(java.util.Locale.ROOT, "%.2f", result.logprob));
        } catch (Exception unavailable) {
            cloud.cancel(true);
            alternatives.add("Groq Whisper · " + unavailable.getClass().getSimpleName());
        }
        if (cancelled) return true;
        int choice = choose(result, uzbek, language != null);
        if (choice == UZBEK) { deliver(uzbek, UZBEK); return true; }
        if (choice >= 0) { deliver(result.text, choice); return true; }
        return false;
    }

    /** -1: use the offline pipeline; 0 Russian, 1 Uzbek (local text), 2 English (Whisper text). */
    static int choose(SofiGroqSpeech.Result cloud, String uzbek, boolean fixedLanguage) {
        boolean heard = cloud != null && !cloud.text.isEmpty() && cloud.noSpeech < 0.6 &&
            cloud.text.codePoints().anyMatch(Character::isLetter);
        boolean russianOrEnglish = heard && (cloud.language.equals("ru") || cloud.language.equals("en"));
        int target = russianOrEnglish && cloud.language.equals("en") ? 2 : 0;
        if (fixedLanguage) return russianOrEnglish ? target : -1;
        int markers = uzbek == null || uzbek.isEmpty() ? 0 : SofiUzbekRecognizer.markers(uzbek);
        if (russianOrEnglish && cloud.logprob >= whisperFloor && markers < 2) return target;
        if (uzbek != null && !uzbek.isEmpty() && (!russianOrEnglish || markers >= 1)) return UZBEK;
        return russianOrEnglish ? target : -1;
    }

    private Hypothesis findUzbek(List<Hypothesis> ranked) {
        for (Hypothesis guess : ranked) if (guess.language == UZBEK) return guess;
        return null;
    }

    private boolean shouldCheckUzbek(Hypothesis best, Hypothesis uzbek) {
        if (preferred == UZBEK || best == null || best.language == UZBEK) return true;
        if ((best.command != null || best.music != null) && best.confidence >= 0.80 && best.coverage >= 0.45) return false;
        return best.confidence < 0.84 || best.coverage < 0.60 ||
            (uzbek != null && SofiUzbekRecognizer.markers(uzbek.text) > 0);
    }

    private boolean clearUzbek(String text, Hypothesis best, Hypothesis uzbek) {
        if (text.isEmpty()) return false;
        int markers = SofiUzbekRecognizer.markers(text);
        if (best != null && best.language == UZBEK && best.confidence >= 0.52) return true;
        if (markers >= 2 && DeviceCommand.UZ.equals(SofiDictionary.language(app, text, ""))) return true;
        if (markers == 0) return false;
        SofiLanguageEngine.Command intent = SofiLanguageEngine.extract(text, false);
        if (intent == null && DeviceCommand.parse(text) == null) return false;
        return preferred == UZBEK || (uzbek != null && uzbek.confidence >= 0.60 &&
            SofiUzbekRecognizer.markers(uzbek.text) > 0);
    }

    public static boolean online(Context context) {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        if (connectivity == null) return false;
        NetworkCapabilities network = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        return network != null && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private String enhancedUzbek(Recording recording) {
        long began = SystemClock.elapsedRealtime();
        String text = SofiUzbekRecognizer.recognize(app, recording.pcm, () -> cancelled);
        SofiDiagnostics.entry("Uzbek Zipformer · " + recording.pcm.length / 32 + " ms audio · " +
            (SystemClock.elapsedRealtime() - began) + " ms STT");
        return text.length() >= 2 && text.chars().anyMatch(Character::isLetter) ? text : "";
    }

    private boolean conflictingUzbekCommand(Recording recording, DeviceCommand command) {
        try {
            Hypothesis alternate = decode(recording, UZBEK);
            return alternate != null && alternate.confidence >= 0.73 && alternate.command != null
                && !sameCommand(alternate.command, command);
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private void deliver(String text, int language) {
        String message = language == UZBEK ? SofiUzbekRecognizer.normalize(text) : text;
        if (!alternatives.contains(message)) alternatives.add(message);
        SofiVoiceLab.note(app, logName, message, LANGUAGES[language], "", alternatives);
        SofiDiagnostics.recognition(alternatives, LANGUAGES[language], started);
        finish(() -> callback.localResult(Collections.singletonList(message), LANGUAGES[language]));
    }

    private Recording record() throws IOException {
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new IOException("Microphone permission is missing");
        }
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min < 1) throw new IOException("16 kHz mono recording is unavailable");
        try (ByteArrayOutputStream audio = new ByteArrayOutputStream(RATE * 4)) {
            AudioRecord mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 8));
            AcousticEchoCanceler echo = null;
            NoiseSuppressor noise = null;
            try {
                if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone did not initialize");
                if (AcousticEchoCanceler.isAvailable()) try {
                    echo = AcousticEchoCanceler.create(mic.getAudioSessionId());
                    if (echo != null) echo.setEnabled(true);
                } catch (RuntimeException unavailable) {
                    SofiDiagnostics.entry("AEC · недоступно для сеанса");
                }
                if (NoiseSuppressor.isAvailable()) try {
                    noise = NoiseSuppressor.create(mic.getAudioSessionId());
                    if (noise != null) noise.setEnabled(true);
                } catch (RuntimeException unavailable) {
                    SofiDiagnostics.entry("Шумоподавление · недоступно для сеанса");
                }
                mic.startRecording();
                if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("Microphone did not start");
                byte[] frame = new byte[FRAME * 2];
                SofiMicSetup.apply(app);
                PhraseEndpoint endpoint = new PhraseEndpoint(RATE);
                int elapsed = 0;
                for (int n; !cancelled && elapsed < MAX_RECORDING; ) {
                    n = readFrame(mic, frame);
                    if (n != frame.length) break;
                    elapsed += FRAME_MS;
                    audio.write(frame);
                    if (endpoint.addBytes(frame)) break;
                }
                if (cancelled) return null;
                if (!endpoint.hasSpeech()) {
                    SofiDiagnostics.entry("Микрофон · " + elapsed + " мс · речь не обнаружена");
                    return null;
                }
                byte[] frames = audio.toByteArray();
                SofiDiagnostics.entry("Микрофон · 16 кГц · " + elapsed + " мс · речь " + endpoint.speechDurationMs() +
                    " мс · AEC " + (echo != null && echo.getEnabled()) + " · NS " + (noise != null && noise.getEnabled()));
                return new Recording(endpoint.trimBytes(frames), endpoint.speechDurationMs());
            } finally {
                try {
                    if (mic.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) mic.stop();
                } finally {
                    if (echo != null) echo.release();
                    if (noise != null) noise.release();
                    mic.release();
                }
            }
        }
    }

    private int readFrame(AudioRecord mic, byte[] frame) throws IOException {
        int offset = 0;
        while (!cancelled && offset < frame.length) {
            int count = mic.read(frame, offset, frame.length - offset, AudioRecord.READ_BLOCKING);
            if (count <= 0) throw new IOException("AudioRecord read failed: " + count);
            offset += count;
        }
        return offset;
    }

    private Hypothesis decode(Recording recording, int language) throws IOException {
        Model model = model(language);
        try (Recognizer engine = new Recognizer(model, RATE)) {
            engine.setWords(true);
            List<JSONObject> segments = new ArrayList<>();
            byte[] chunk = new byte[3200];
            for (int from = 0; from < recording.pcm.length && !cancelled; from += chunk.length) {
                int count = Math.min(chunk.length, recording.pcm.length - from);
                System.arraycopy(recording.pcm, from, chunk, 0, count);
                if (engine.acceptWaveForm(chunk, count)) addSegment(segments, engine.getResult());
            }
            if (cancelled) return null;
            addSegment(segments, engine.getFinalResult());
            return hypothesis(segments, recording, language);
        } finally {
            if (economical) model.close();
        }
    }

    private static final Model[] MODELS = new Model[3];

    /** Vosk models stay in memory outside the economy mode (each load costs 1–2 s per phrase). */
    private Model model(int language) throws IOException {
        synchronized (MODELS) {
            if (!economical && MODELS[language] != null) return MODELS[language];
            String asset = MODEL_ASSETS[language];
            Model model = new Model(StorageService.sync(app, asset, "sofi-offline-models/" + asset));
            if (!economical) MODELS[language] = model;
            else for (int i = 0; i < MODELS.length; i++) if (MODELS[i] != null) { MODELS[i].close(); MODELS[i] = null; }
            return model;
        }
    }

    private static void addSegment(List<JSONObject> pieces, String json) throws IOException {
        try {
            pieces.add(new JSONObject(json));
        } catch (org.json.JSONException ex) {
            throw new IOException("Invalid Vosk response", ex);
        }
    }

    private Hypothesis hypothesis(List<JSONObject> segments, Recording recording, int language) {
        StringBuilder complete = new StringBuilder();
        double total = 0, minimum = 1, duration = 0;
        int count = 0;
        for (JSONObject segment : segments) {
            String text = segment.optString("text").trim();
            if (text.isEmpty()) continue;
            if (complete.length() > 0) complete.append(' ');
            complete.append(text);
            JSONArray words = segment.optJSONArray("result");
            if (words == null) continue;
            for (int i = 0; i < words.length(); ++i) {
                JSONObject word = words.optJSONObject(i);
                if (word == null) continue;
                double confidence = word.optDouble("conf", 0.5);
                minimum = Math.min(minimum, confidence);
                total += confidence;
                duration += Math.max(0, word.optDouble("end", 0) - word.optDouble("start", 0));
                ++count;
            }
        }
        if (count == 0 || complete.length() == 0) return null;
        String text = complete.toString();
        DeviceCommand command = DeviceCommand.parse(text);
        double coverage = Math.min(1, duration * 1000 / Math.max(160, recording.speechMs));
        SofiLanguageEngine.Command music = SofiDictionary.match(app, text, false);
        return new Hypothesis(language, text, total / count, minimum, coverage,
            command, music, language == preferred);
    }

    private static boolean sameCommand(DeviceCommand a, DeviceCommand b) {
        return a.kind == b.kind && a.value == b.value && (a.kind != DeviceCommand.Kind.APP || a.name.equals(b.name));
    }

    private void uncertain() {
        error("Команда распознана неуверенно. Повтори её или введи текст.",
            "I'm unsure which command you said. Repeat it or type it.",
            "Buyruqni aniq tushunmadim. Takrorlang yoki yozib kiriting.");
    }

    private void error(String ru, String en, String uz) {
        SofiVoiceLab.note(app, logName, "", LANGUAGES[preferred], ru, alternatives);
        SofiDiagnostics.recognition(alternatives, LANGUAGES[preferred], started);
        finish(() -> callback.localError(preferred == 1 ? uz : preferred == 2 ? en : ru));
    }

    private boolean active() {
        return !cancelled && SESSIONS.get(callback) == this;
    }

    private void finish(Runnable delivery) {
        MAIN.post(() -> {
            if (!active()) return;
            SESSIONS.remove(callback);
            delivery.run();
        });
    }

    private static int languageIndex(String language) {
        for (int i = 0; i < LANGUAGES.length; ++i) if (LANGUAGES[i].equals(language)) return i;
        return 0;
    }

    static String modelAsset(String language) { return MODEL_ASSETS[languageIndex(language)]; }

    // ---- measurement entry points (SofiVoiceLab): the same code paths as live dictation ----

    static String benchVosk(Context app, byte[] pcm, String locale) throws IOException {
        SofiVoice probe = new SofiVoice(app, null, locale, false, null);
        Hypothesis guess = probe.decode(new Recording(pcm, pcm.length / 32), languageIndex(locale));
        return guess == null ? "" : guess.text;
    }

    /** Runs the full local decision (language choice, Uzbek re-check, uncertainty rules) on a recording. */
    static String[] benchPipeline(Context app, byte[] pcm, String locale, boolean automatic) throws InterruptedException {
        String[] result = {"", "", ""};
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Callback capture = new Callback() {
            @Override public void localProcessing() { }
            @Override public void localResult(List<String> words, String language) { result[0] = words.get(0); result[1] = language; done.countDown(); }
            @Override public void localError(String message) { result[2] = message; done.countDown(); }
        };
        SofiVoice session = new SofiVoice(app, capture, locale, automatic, new Recording(pcm, pcm.length / 32));
        MAIN.post(() -> SESSIONS.put(capture, session));
        Thread.sleep(50);
        session.run();
        done.await(60, java.util.concurrent.TimeUnit.SECONDS);
        return result;
    }

    private static final class Recording {
        final byte[] pcm;
        final int speechMs;
        Recording(byte[] pcm, int speechMs) {
            this.pcm = pcm;
            this.speechMs = speechMs;
        }
    }

    private static final class Hypothesis {
        final int language;
        final String text;
        final double confidence;
        final double minimum;
        final double coverage;
        final DeviceCommand command;
        final SofiLanguageEngine.Command music;
        final boolean preferred;

        Hypothesis(int language, String text, double confidence, double minimum, double coverage,
                   DeviceCommand command, SofiLanguageEngine.Command music, boolean preferred) {
            this.language = language;
            this.text = text;
            this.confidence = confidence;
            this.minimum = minimum;
            this.coverage = coverage;
            this.command = command;
            this.music = music;
            this.preferred = preferred;
        }

        double rank() {
            double commandBonus = music != null || (command != null && command.value >= 0 &&
                command.kind != DeviceCommand.Kind.APP) ? 0.08 : 0;
            double languageBonus = language == UZBEK ? Math.min(0.075, SofiUzbekRecognizer.markers(text) * 0.025) : 0;
            return confidence * 0.74 + coverage * 0.19 + minimum * 0.07 + commandBonus + languageBonus + (preferred ? 0.04 : 0);
        }
    }

    private static Recording fromWav(byte[] wav) {
        if (wav == null || wav.length < 44 || wav.length > 2700000) return null;
        ByteBuffer input = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        if (input.getInt(0) != 0x46464952 || input.getInt(8) != 0x45564157 || input.getInt(12) != 0x20746d66 ||
            input.getInt(36) != 0x61746164 || input.getShort(20) != 1 || input.getShort(22) != 1 ||
            input.getShort(34) != 16) return null;
        int rate = input.getInt(24);
        int data = input.getInt(40);
        if ((rate != RATE && rate != 44100) || data <= 0 || data % 2 != 0 || data > wav.length - 44) return null;
        int samples = data / 2;
        int count = (int) ((long) samples * RATE / rate);
        byte[] pcm = new byte[count * 2];
        ByteBuffer output = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; ++i) {
            int start = (int) ((long) i * rate / RATE);
            int end = (int) ((long) (i + 1) * rate / RATE);
            int sum = 0;
            for (int source = start; source < end; ++source) sum += input.getShort(44 + source * 2);
            output.putShort((short) (sum / (end - start)));
        }
        return new Recording(pcm, (int) ((long) samples * 1000 / rate));
    }
}
