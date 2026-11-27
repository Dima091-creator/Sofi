package dev.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Microphone sensitivity: manual levels and a two-step automatic setup (room noise, then the owner's voice).
 * Only loudness levels are measured; no audio is stored.
 */
final class SofiMicSetup {
    private SofiMicSetup() {}

    static final String PREF = "micSensitivity";
    static final double HIGH = 0.4, MEDIUM = 0.6, LOW = 1.0;
    private static final int RATE = 16000, FRAME = 320;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Applies the saved sensitivity to the phrase detector; called before every recording. */
    static void apply(Context app) {
        PhraseEndpoint.sensitivity = sensitivity(app);
    }

    static double sensitivity(Context app) {
        return Math.max(0.3, Math.min(1.6, SofiAssistantSettings.prefs(app).getFloat(PREF, (float) MEDIUM)));
    }

    static void open(Activity activity) {
        double current = sensitivity(activity);
        String[] items = {"Автонастройка под мой голос и комнату", "Высокая (тихий голос, далеко от планшета)",
            "Средняя (по умолчанию)", "Низкая (шумная комната)"};
        SofiInk.dialog(activity)
            .setTitle("Чувствительность микрофона · сейчас " + label(current))
            .setItems(items, (dialog, which) -> {
                if (which == 0) calibrate(activity);
                else {
                    save(activity, which == 1 ? HIGH : which == 2 ? MEDIUM : LOW);
                    SofiAssistantSettings.toast(activity, "Чувствительность: " + label(sensitivity(activity)));
                }
            })
            .setNegativeButton("Закрыть", null).show();
    }

    static String label(double value) {
        String name = value <= 0.45 ? "высокая" : value <= 0.75 ? "средняя" : "низкая";
        return name + String.format(Locale.ROOT, " (%.2f)", value);
    }

    private static void save(Context app, double value) {
        SofiAssistantSettings.prefs(app).edit().putFloat(PREF, (float) value).apply();
        apply(app);
    }

    private static void calibrate(Activity activity) {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            SofiAssistantSettings.toast(activity, "Нужно разрешение на микрофон.");
            return;
        }
        AlertDialog dialog = SofiInk.dialog(activity).setTitle("Автонастройка микрофона")
            .setMessage("Шаг 1 из 2. Помолчите 3 секунды — измеряю шум комнаты…")
            .setNegativeButton("Отмена", null).create();
        boolean[] closed = {false};
        dialog.setOnDismissListener(view -> closed[0] = true);
        dialog.show();
        Context app = activity.getApplicationContext();
        new Thread(() -> {
            String result;
            try {
                List<Double> noise = levels(3000, () -> closed[0]);
                if (closed[0]) return;
                MAIN.post(() -> dialog.setMessage("Шаг 2 из 2. Скажите обычным голосом, с того места, откуда обычно говорите:\n\n"
                    + "«Sofi, besh daqiqaga taymer qo'y»\n\nЗапись идёт 5 секунд."));
                List<Double> voice = levels(5000, () -> closed[0]);
                if (closed[0]) return;
                result = decide(app, noise, voice);
            } catch (Exception failure) {
                result = "Не удалось открыть микрофон: " + failure.getClass().getSimpleName()
                    + ". Закройте другие приложения, которые слушают микрофон, и повторите.";
            }
            String shown = result;
            MAIN.post(() -> { if (!closed[0]) dialog.setMessage(shown); });
        }, "sofi-mic-setup").start();
    }

    /** Chooses the threshold between the room noise and the quieter part of the owner's speech. */
    static String decide(Context app, List<Double> noise, List<Double> voice) {
        double floor = percentile(noise, 0.9);
        List<Double> loud = new ArrayList<>();
        for (double level : voice) if (level > floor * 2) loud.add(level);
        if (loud.size() < 15) {
            return "Голос почти не отличается от шума (шум " + Math.round(floor) + "). Подойдите ближе или говорите громче и повторите. "
                + "Чувствительность не изменена: " + label(sensitivity(app)) + ".";
        }
        double speech = percentile(loud, 0.3); // quieter syllables must still pass
        double margin = 20 * Math.log10(speech / Math.max(1, percentile(noise, 0.5)));
        // Bench (FLEURS/Golos, degraded on the tablet): quiet room → 0.4 best; noisy room → 0.6; very noisy → less sensitive.
        double value = margin >= 20 ? HIGH : margin >= 8 ? MEDIUM : 0.8;
        save(app, value);
        String quality = margin >= 20 ? "отлично" : margin >= 12 ? "хорошо" : "шумновато — команды будут распознаваться хуже";
        return String.format(Locale.ROOT, "Готово.\n\nШум комнаты: %d · ваш голос: %d · запас %.0f дБ (%s).\n\n"
            + "Чувствительность: %s. Её можно поменять вручную в этом же меню.", Math.round(floor), Math.round(speech), margin, quality,
            label(value));
    }

    /** Frame (20 ms) RMS levels with the same microphone source and noise suppression as dictation. */
    static List<Double> levels(int milliseconds, BooleanSupplier cancelled) {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 16));
        NoiseSuppressor suppressor = null;
        List<Double> levels = new ArrayList<>();
        try {
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("mic");
            if (NoiseSuppressor.isAvailable()) {
                suppressor = NoiseSuppressor.create(mic.getAudioSessionId());
                if (suppressor != null) suppressor.setEnabled(true);
            }
            mic.startRecording();
            short[] frame = new short[FRAME];
            for (int elapsed = 0; elapsed < milliseconds && !cancelled.getAsBoolean(); elapsed += 20) {
                int offset = 0;
                while (offset < FRAME) {
                    int count = mic.read(frame, offset, FRAME - offset);
                    if (count <= 0) throw new IllegalStateException("read " + count);
                    offset += count;
                }
                double sum = 0, squares = 0;
                for (short sample : frame) { sum += sample; squares += (double) sample * sample; }
                double mean = sum / FRAME;
                levels.add(Math.sqrt(Math.max(0, squares / FRAME - mean * mean)));
            }
        } finally {
            try { mic.stop(); } catch (RuntimeException ignored) { }
            if (suppressor != null) suppressor.release();
            mic.release();
        }
        return levels;
    }

    static double percentile(List<Double> values, double p) {
        if (values.isEmpty()) return 0;
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        return sorted.get((int) Math.min(sorted.size() - 1, Math.floor(p * (sorted.size() - 1))));
    }
}
