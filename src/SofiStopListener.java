package dev.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.StorageService;

public final class SofiStopListener {
    private static final String[] RUSSIAN = {"софи остановись", "софи хватит", "софи стоп", "софи замолчи"};
    private static final String[] UZBEK = {"sofi to'xta", "sofi gapirishni to'xtat", "sofi bas"};
    private static final String[] ENGLISH = {"sophie stop speaking", "sophie stop"};
    private static final String[][] COMMANDS = {RUSSIAN, UZBEK, ENGLISH};
    private static final int RATE = 16000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static Session current;
    private static String replyLanguage = DeviceCommand.RU;

    private SofiStopListener() {}

    public static void responseLanguage(String language) {
        replyLanguage = language.startsWith("uz") ? DeviceCommand.UZ :
            language.startsWith("en") ? DeviceCommand.EN : DeviceCommand.RU;
    }

    public static void sync(Activity activity, SofiAssistant.Callback callback, boolean active) {
        if (current != null && current.callback == callback) {
            if (!active) {
                current.cancelled = true;
                current = null;
            }
            return;
        }
        if (!active || activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            !AcousticEchoCanceler.isAvailable()) return;
        if (current != null) current.cancelled = true;
        Session session = new Session(activity.getApplicationContext(), callback, replyLanguage);
        current = session;
        WORK.execute(session::listen);
    }

    static boolean isCommand(String words) {
        String normalized = SofiLanguageEngine.normalize(words);
        for (String[] language : COMMANDS) {
            for (String command : language) if (command.equals(normalized)) return true;
        }
        return normalized.matches("sofi stop(?: speaking)?");
    }

    private static final class Session {
        final Context app;
        final SofiAssistant.Callback callback;
        final String language;
        final String outgoing = SofiLanguageEngine.normalize(SofiIdentity.lastAnswer());
        volatile boolean cancelled;

        Session(Context app, SofiAssistant.Callback callback, String language) {
            this.app = app;
            this.callback = callback;
            this.language = language;
        }

        void listen() {
            // A reply can itself contain an example of the stop command.
            if (cancelled || outgoing.matches("(?s).*(?:софи (?:остановись|хватит|стоп|замолчи)|sofi (?:to'xta|gapirishni to'xtat|bas)|(?:sofi|sophie) stop).*")) return;
            AudioRecord record = null;
            AcousticEchoCanceler echo = null;
            try {
                String asset = SofiVoice.modelAsset(language);
                String modelPath = StorageService.sync(app, asset, DeviceCommand.RU.equals(language) ? "wake" : "sofi-offline-models/" + asset);
                if (cancelled) return;
                JSONArray grammar = new JSONArray();
                String[] commands = DeviceCommand.UZ.equals(language) ? UZBEK : DeviceCommand.EN.equals(language) ? ENGLISH : RUSSIAN;
                for (String command : commands) grammar.put(command);
                grammar.put("[unk]");
                try (Model model = new Model(modelPath); Recognizer recognizer = new Recognizer(model, RATE, grammar.toString())) {
                    if (cancelled) return;
                    recognizer.setWords(true);
                    int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (minimum < 1) return;
                    record = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, 3200));
                    if (record.getState() != AudioRecord.STATE_INITIALIZED) return;
                    echo = AcousticEchoCanceler.create(record.getAudioSessionId());
                    if (echo == null || echo.setEnabled(true) != 0 || !echo.getEnabled() || cancelled) return;
                    record.startRecording();
                    if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) return;
                    short[] audio = new short[320];
                    SofiDiagnostics.entry("Прерывание TTS · Vosk " + language + " · AEC");
                    while (!cancelled) {
                        int count = record.read(audio, 0, audio.length, AudioRecord.READ_NON_BLOCKING);
                        if (count < 0) return;
                        if (count == 0) { SystemClock.sleep(15); continue; }
                        if (!recognizer.acceptWaveForm(audio, count)) continue;
                        JSONObject result = new JSONObject(recognizer.getResult());
                        if (!isCommand(result.optString("text")) || !confident(result.optJSONArray("result"))) continue;
                        MAIN.post(() -> {
                            if (current == this && !cancelled) callback.stopAssistant();
                        });
                        return;
                    }
                }
            } catch (Exception | LinkageError failure) {
                SofiDiagnostics.entry("TTS stop · " + failure.getClass().getSimpleName());
            } finally {
                if (record != null) {
                    if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) record.stop();
                }
                if (echo != null) echo.release();
                if (record != null) record.release();
            }
        }

        private boolean confident(JSONArray words) {
            if (words == null || words.length() < 2) return false;
            for (int i = 0; i < words.length(); i++) {
                JSONObject word = words.optJSONObject(i);
                if (word == null || word.optDouble("conf", 0) < 0.73) return false;
            }
            return true;
        }
    }
}
