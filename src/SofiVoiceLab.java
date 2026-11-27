package dev.jarvis;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import org.json.JSONObject;

/**
 * Speech recognition test bench. Runs each recording in files/voice-lab through the selected engines with the
 * user's own keys and writes results.jsonl next to them. Reachable only through adb (permission DUMP), never
 * from other apps. Usage:
 * adb shell am broadcast -n dev.jarvis.sofi18/dev.jarvis.SofiVoiceLab -a dev.jarvis.sofi.VOICE_LAB --es engines all
 */
public final class SofiVoiceLab extends BroadcastReceiver {
    private static volatile boolean running;
    private static volatile String tag;
    private static volatile double gainDb, snrDb = Double.NaN;

    /** Simulates a quieter / noisier room: scales speech, adds seeded low-pass noise and noise-only lead-in and tail. */
    static byte[] degrade(byte[] pcm) {
        int n = pcm.length / 2, lead = 16000, tail = 40000;
        double scale = Math.pow(10, gainDb / 20), sum = 0;
        short[] in = new short[n];
        for (int i = 0; i < n; i++) { in[i] = (short) ((pcm[2 * i] & 255) | pcm[2 * i + 1] << 8); sum += (double) in[i] * in[i]; }
        double speechRms = Math.sqrt(sum / Math.max(1, n)) * scale;
        double noiseRms = Double.isNaN(snrDb) ? 3 : speechRms / Math.pow(10, snrDb / 20);
        java.util.Random random = new java.util.Random(7);
        double[] noise = new double[n + lead + tail];
        double state = 0, energy = 0;
        for (int i = 0; i < noise.length; i++) { state = 0.85 * state + 0.15 * random.nextGaussian(); noise[i] = state; energy += state * state; }
        double norm = noiseRms / Math.sqrt(energy / noise.length);
        byte[] out = new byte[noise.length * 2];
        for (int i = 0; i < noise.length; i++) {
            double value = noise[i] * norm + (i >= lead && i < lead + n ? in[i - lead] * scale : 0);
            int sample = (int) Math.max(-32768, Math.min(32767, Math.round(value)));
            out[2 * i] = (byte) sample; out[2 * i + 1] = (byte) (sample >> 8);
        }
        return out;
    }

    /** Runs the degraded recording through the live endpoint detector exactly like the microphone loop does. */
    static byte[] endpoint(byte[] pcm, StringBuilder note) {
        PhraseEndpoint endpoint = new PhraseEndpoint(16000);
        int used = 0;
        for (int offset = 0; offset + 640 <= pcm.length; offset += 640) {
            used = offset + 640;
            if (endpoint.addBytes(java.util.Arrays.copyOfRange(pcm, offset, offset + 640))) break;
        }
        byte[] phrase = endpoint.trimBytes(java.util.Arrays.copyOf(pcm, used));
        note.append("speech=").append(endpoint.hasSpeech()).append(" keptMs=").append(phrase.length / 32)
            .append(" speechMs=").append(endpoint.speechDurationMs());
        return phrase;
    }

    @Override public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        if (intent.getStringExtra("say") == null && !intent.getBooleanExtra("mic", false)) {
            if (running) return;
            running = true;
        }
        if (intent.getBooleanExtra("mic", false)) {
            // Room noise level only (no audio kept): voice-lab/mic.jsonl
            new Thread(() -> {
                try {
                    java.util.List<Double> levels = SofiMicSetup.levels(3000, () -> false);
                    JSONObject line = new JSONObject().put("p10", SofiMicSetup.percentile(levels, 0.1))
                        .put("p50", SofiMicSetup.percentile(levels, 0.5)).put("p90", SofiMicSetup.percentile(levels, 0.9))
                        .put("max", SofiMicSetup.percentile(levels, 1.0)).put("frames", levels.size());
                    File dir = new File(app.getExternalFilesDir(null), "voice-lab");
                    dir.mkdirs();
                    try (FileOutputStream out = new FileOutputStream(new File(dir, "mic.jsonl"), true)) {
                        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Throwable failure) { android.util.Log.w("SofiVoiceLab", "Mic level failed", failure); }
            }, "sofi-voice-lab-mic").start();
            return;
        }
        String say = intent.getStringExtra("say");
        if (say != null) {
            // Text command through the real agent without UI (timers, alarms, memory); results in voice-lab/agent.jsonl.
            String language = intent.getStringExtra("lang") == null ? "uz-UZ" : intent.getStringExtra("lang");
            new Thread(() -> {
                try {
                    SofiAgent.Outcome outcome = SofiAgent.process(app, null, say, language, false, null, SofiVoice.online(app), () -> true);
                    StringBuilder tools = new StringBuilder();
                    for (int i = 0; i < outcome.ledger.tools.size(); i++)
                        tools.append(outcome.ledger.tools.get(i)).append('=').append(outcome.ledger.results.get(i).status).append(' ');
                    JSONObject line = new JSONObject().put("say", say).put("route", outcome.route).put("text", outcome.text)
                        .put("tools", tools.toString().trim()).put("pending", SofiAgent.hasPending());
                    File dir = new File(app.getExternalFilesDir(null), "voice-lab");
                    dir.mkdirs();
                    try (FileOutputStream out = new FileOutputStream(new File(dir, "agent.jsonl"), true)) {
                        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Throwable failure) { android.util.Log.w("SofiVoiceLab", "Agent run failed", failure); }
            }, "sofi-voice-lab-agent").start();
            return;
        }
        String engines = intent.getStringExtra("engines");
        String only = intent.getStringExtra("only");
        String hotwords = intent.getStringExtra("hotwords");
        tag = intent.getStringExtra("tag");
        new Thread(() -> {
            try {
                SofiUzbekRecognizer.labHotwords = hotwords == null ? null : hotwords.equals("off") ? "" : hotwords;
                String score = intent.getStringExtra("score");
                if (score != null || intent.getBooleanExtra("reload", false)) {
                    if (score != null) SofiUzbekRecognizer.hotwordsScore = Float.parseFloat(score);
                    SofiUzbekRecognizer.debug = intent.getBooleanExtra("debug", false);
                    SofiUzbekRecognizer.reload();
                }
                gainDb = intent.hasExtra("gain") ? Double.parseDouble(intent.getStringExtra("gain")) : 0;
                snrDb = intent.hasExtra("snr") ? Double.parseDouble(intent.getStringExtra("snr")) : Double.NaN;
                double oldSens = PhraseEndpoint.sensitivity;
                int oldTarget = QuietSpeech.target;
                double oldMax = QuietSpeech.maxGain;
                if (intent.hasExtra("sens")) PhraseEndpoint.sensitivity = Double.parseDouble(intent.getStringExtra("sens"));
                if (intent.hasExtra("boostTarget")) QuietSpeech.target = Integer.parseInt(intent.getStringExtra("boostTarget"));
                if (intent.hasExtra("boostMax")) QuietSpeech.maxGain = Double.parseDouble(intent.getStringExtra("boostMax"));
                try { run(app, engines == null ? "all" : engines, only); }
                finally { PhraseEndpoint.sensitivity = oldSens; QuietSpeech.target = oldTarget; QuietSpeech.maxGain = oldMax; }
            }
            catch (Throwable failure) { android.util.Log.w("SofiVoiceLab", "Bench failed", failure); }
            finally { running = false; SofiUzbekRecognizer.labHotwords = null; tag = null; }
        }, "sofi-voice-lab").start();
    }

    private static void run(Context app, String engines, String only) throws Exception {
        File dir = new File(app.getExternalFilesDir(null), "voice-lab");
        File[] files = dir.listFiles((folder, name) -> name.endsWith(".pcm") || name.endsWith(".wav"));
        if (files == null) return;
        Arrays.sort(files);
        String groq = key(app, "settings_groq");
        String gemini = key(app, "settings");
        File out = new File(dir, "results.jsonl");
        try (FileOutputStream output = new FileOutputStream(out, true)) {
            for (File file : files) {
                if (only != null && !file.getName().startsWith(only)) continue;
                byte[] pcm = pcm(Files.readAllBytes(file.toPath()), file.getName().endsWith(".wav"));
                if (pcm == null) continue;
                for (String engine : (engines.equals("all")
                    ? "vosk-ru,vosk-uz,zipformer-uz,pipeline-auto,pipeline-uz,pipeline-ru,groq-auto,groq-uz,groq-ru,groq-turbo-auto,gemini"
                    : engines).split(",")) {
                    long started = System.currentTimeMillis();
                    JSONObject line = new JSONObject().put("file", file.getName()).put("engine", tag == null ? engine : engine + "#" + tag);
                    try {
                        String[] result = engine(app, engine, pcm, groq, gemini);
                        if (result == null) continue;
                        line.put("text", result[0]).put("language", result[1]);
                        if (result.length > 2 && !result[2].isEmpty()) line.put("error", result[2]);
                        if (result.length > 3) line.put("score", result[3]);
                    } catch (Exception failure) {
                        line.put("error", failure.getClass().getSimpleName() + ": " + failure.getMessage());
                    }
                    line.put("ms", System.currentTimeMillis() - started);
                    output.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    output.flush();
                    if (engine.startsWith("groq")) Thread.sleep(3200); // free tier: 20 requests per minute
                }
            }
            output.write("{\"done\":true}\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String[] engine(Context app, String engine, byte[] pcm, String groq, String gemini) throws Exception {
        switch (engine) {
            case "vosk-ru": return new String[]{SofiVoice.benchVosk(app, pcm, DeviceCommand.RU), "ru"};
            case "vosk-uz": return new String[]{SofiVoice.benchVosk(app, pcm, DeviceCommand.UZ), "uz"};
            case "vosk-en": return new String[]{SofiVoice.benchVosk(app, pcm, DeviceCommand.EN), "en"};
            case "ep-zipformer-uz": case "ep-vosk-ru": case "ep-vosk-uz": {
                StringBuilder note = new StringBuilder();
                byte[] phrase = endpoint(degrade(pcm), note);
                if (phrase.length == 0) return new String[]{"", "", "no speech", note.toString()};
                String text = engine.equals("ep-zipformer-uz")
                    ? SofiUzbekRecognizer.normalize(SofiUzbekRecognizer.recognize(app, phrase, () -> false))
                    : SofiVoice.benchVosk(app, phrase, engine.endsWith("ru") ? DeviceCommand.RU : DeviceCommand.UZ);
                return new String[]{text, engine.endsWith("ru") ? "ru" : "uz", "", note.toString()};
            }
            case "zipformer-uz": {
                String text = SofiUzbekRecognizer.normalize(SofiUzbekRecognizer.recognize(app, pcm, () -> false));
                return new String[]{text, "uz", "", SofiUzbekRecognizer.describe()};
            }
            case "pipeline-auto": return SofiVoice.benchPipeline(app, pcm, DeviceCommand.RU, true);
            case "pipeline-uz": return SofiVoice.benchPipeline(app, pcm, DeviceCommand.UZ, false);
            case "pipeline-ru": return SofiVoice.benchPipeline(app, pcm, DeviceCommand.RU, false);
            case "groq-auto": case "groq-uz": case "groq-ru": case "groq-en": case "groq-turbo-auto": case "groq-turbo-uz": {
                if (groq == null) return new String[]{"", "", "no Groq key"};
                String language = engine.endsWith("auto") ? null : engine.substring(engine.length() - 2);
                SofiGroqSpeech.Result result = SofiGroqSpeech.transcribe(groq, pcm, language,
                    engine.contains("turbo") ? SofiGroqSpeech.TURBO : SofiGroqSpeech.LARGE);
                return new String[]{result.text, result.language, "", result.logprob + " " + result.noSpeech + " " + result.detected};
            }
            case "gemini": {
                if (gemini == null) return null;
                String[] result = SofiCloudAudio.transcribeUnlimited(gemini, pcm, "uz-UZ");
                return result == null ? new String[]{"", "", "no result"} : result;
            }
            default: return null;
        }
    }

    /** Saves a live phrase when the user enabled "Сохранять мои фразы" (local only, at most 300 recordings). */
    static String saveLive(Context app, byte[] pcm) {
        if (!SofiAssistantSettings.prefs(app).getBoolean(SofiAssistantSettings.VOICE_LOG, false)) return null;
        try {
            File dir = new File(app.getExternalFilesDir(null), "voice-lab");
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            File[] old = dir.listFiles((folder, name) -> name.startsWith("live-"));
            if (old != null && old.length >= 600) return null;
            String name = "live-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.ROOT).format(new java.util.Date());
            try (FileOutputStream output = new FileOutputStream(new File(dir, name + ".pcm"))) { output.write(pcm); }
            return name;
        } catch (Exception unavailable) {
            return null;
        }
    }

    static void note(Context app, String name, String text, String language, String error, java.util.List<String> alternatives) {
        if (name == null) return;
        try {
            JSONObject note = new JSONObject().put("text", text).put("language", language).put("error", error)
                .put("alternatives", new org.json.JSONArray(alternatives));
            File file = new File(new File(app.getExternalFilesDir(null), "voice-lab"), name + ".json");
            Files.write(file.toPath(), note.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { /* logging must never break dictation */ }
    }

    /** API key of the given settings store, only if the user marked it as a free account (same rule as the app). */
    static String key(Context app, String store) {
        try {
            SharedPreferences prefs = app.getSharedPreferences(store, Context.MODE_PRIVATE);
            if (!prefs.getBoolean("free", false) || !prefs.contains("cipher")) return null;
            Class<?> type = Class.forName("dev.jarvis.SettingsRepository");
            Object repository = type.getConstructor(Context.class, String.class).newInstance(app, store);
            Object key = type.getMethod("key").invoke(repository);
            return key == null || key.toString().trim().isEmpty() ? null : key.toString().trim();
        } catch (Exception unavailable) {
            return null;
        }
    }

    private static byte[] pcm(byte[] data, boolean wav) {
        if (!wav) return data;
        if (data.length < 44) return null;
        return Arrays.copyOfRange(data, 44, data.length);
    }
}
