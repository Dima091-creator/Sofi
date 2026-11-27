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
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * "Проверка голоса": the owner says fixed phrases, Sofi shows what it heard, whether the command was understood
 * exactly as intended, and a summary per language. Recordings stay on the tablet (voice-lab/check-*) for tuning.
 */
final class SofiVoiceCheck {
    private SofiVoiceCheck() {}

    static final String[][] PHRASES = {
        {"uz", "Besh daqiqaga taymer qo'y"}, {"uz", "Taymerni o'chir"}, {"uz", "Ovozni biroz pasaytir"},
        {"uz", "Ovozni ko'tar"}, {"uz", "Chiroqni yoq"}, {"uz", "Chiroqni o'chir"}, {"uz", "Qo'shiq qo'y"},
        {"uz", "Keyingi qo'shiq"}, {"uz", "Soat necha bo'ldi"}, {"uz", "Ertalab yettida budilnik qo'y"},
        {"uz", "Ikki daqiqaga taymer qo'y"}, {"uz", "Taymerda qancha vaqt qoldi"},
        {"ru", "Поставь таймер на пять минут"}, {"ru", "Отмени таймер"}, {"ru", "Сделай немного тише"},
        {"ru", "Включи фонарик"}, {"ru", "Включи какую-нибудь музыку"}, {"ru", "Который час"},
        {"en", "Set a timer for two minutes"}, {"en", "Turn down the volume"}, {"en", "What time is it"},
    };
    private static final int RATE = 16000;
    private static final int FRAME = 320;
    private static final int MAX_MS = 9000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final class Session {
        final Activity activity;
        final TextView status;
        final Button record;
        final Button skip;
        int index;
        volatile boolean closed, busy;
        final List<JSONObject> results = new ArrayList<>();
        Session(Activity activity, TextView status, Button record, Button skip) {
            this.activity = activity; this.status = status; this.record = record; this.skip = skip;
        }
    }

    static void open(Activity activity) {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            SofiAssistantSettings.toast(activity, "Нужно разрешение на микрофон.");
            return;
        }
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * activity.getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);
        TextView status = new TextView(activity);
        status.setTextSize(17);
        status.setLineSpacing(0, 1.15f);
        layout.addView(status);
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.END);
        Button skip = new Button(activity);
        skip.setText("Пропустить");
        skip.setAllCaps(false);
        Button record = new Button(activity);
        record.setText("Записать");
        record.setAllCaps(false);
        SofiSkin page = SofiSkin.current(activity);
        SofiInk.button(skip, page, false);
        SofiInk.button(record, page, true);
        status.setTextColor(page.ink);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.setMargins(0, pad / 2, pad / 2, pad / 2);
        row.addView(skip, gap);
        row.addView(record, new LinearLayout.LayoutParams(-2, -2));
        layout.addView(row);
        Session session = new Session(activity, status, record, skip);
        AlertDialog dialog = SofiInk.dialog(activity).setTitle("Проверка голоса").setView(layout)
            .setNegativeButton("Закрыть", null).create();
        dialog.setOnDismissListener(view -> session.closed = true);
        record.setOnClickListener(view -> {
            if (session.index >= PHRASES.length) { restart(session); return; }
            if (!session.busy) listen(session);
        });
        skip.setOnClickListener(view -> {
            if (session.busy) return;
            if (session.index >= PHRASES.length) { delete(activity); return; }
            session.index++;
            show(session, null);
        });
        show(session, null);
        dialog.show();
    }

    private static void restart(Session session) {
        session.index = 0;
        session.results.clear();
        show(session, null);
    }

    private static void show(Session session, String previous) {
        StringBuilder text = new StringBuilder();
        if (previous != null) text.append(previous).append("\n\n");
        if (session.index >= PHRASES.length) {
            text.append(summary(session));
            session.record.setText("Начать заново");
            session.skip.setText("Удалить записи");
        } else {
            String[] phrase = PHRASES[session.index];
            text.append("Фраза ").append(session.index + 1).append(" из ").append(PHRASES.length).append(" · ")
                .append(name(phrase[0])).append("\n\n«").append(phrase[1]).append("»\n\n")
                .append("Нажмите «Записать» и скажите фразу обычным голосом, как говорите Sofi.");
            session.record.setText("Записать");
            session.skip.setText("Пропустить");
        }
        session.status.setText(text);
    }

    private static void listen(Session session) {
        session.busy = true;
        String[] phrase = PHRASES[session.index];
        session.status.setText("Говорите…\n\n«" + phrase[1] + "»");
        session.record.setEnabled(false);
        Context app = session.activity.getApplicationContext();
        new Thread(() -> {
            String report;
            try {
                byte[] pcm = record(session);
                if (session.closed) return;
                if (pcm == null) report = "Не услышала речь. Попробуйте ещё раз, чуть громче или ближе.";
                else {
                    MAIN.post(() -> session.status.setText("Распознаю…"));
                    report = evaluate(app, session, phrase, pcm);
                    session.index++;
                }
            } catch (Exception failure) {
                report = "Ошибка записи: " + failure.getClass().getSimpleName();
            }
            String shown = report;
            MAIN.post(() -> {
                session.busy = false;
                session.record.setEnabled(true);
                if (!session.closed) show(session, shown);
            });
        }, "sofi-voice-check").start();
    }

    private static String evaluate(Context app, Session session, String[] phrase, byte[] pcm) throws Exception {
        long started = System.currentTimeMillis();
        String locale = phrase[0].equals("uz") ? DeviceCommand.UZ : phrase[0].equals("en") ? DeviceCommand.EN : DeviceCommand.RU;
        String[] heard = SofiVoice.benchPipeline(app, pcm, locale, true);
        long ms = System.currentTimeMillis() - started;
        String text = heard[0] == null ? "" : heard[0];
        boolean uz = phrase[0].equals("uz");
        String[] reference = words(phrase[1], uz), hypothesis = words(text, uz);
        int errors = wordDistance(reference, hypothesis);
        String expected = plan(app, phrase[1]);
        String got = plan(app, text);
        if (got == null && uz) {
            SofiUzbekCommands.Correction fix = SofiUzbekCommands.correct(text);
            if (fix != null) got = plan(app, fix.text);
        }
        boolean understood = expected != null && expected.equals(got);
        JSONObject result = new JSONObject().put("language", phrase[0]).put("reference", phrase[1]).put("text", text)
            .put("detected", heard[1]).put("words", reference.length).put("errors", errors)
            .put("understood", understood).put("ms", ms);
        session.results.add(result);
        save(app, session.index, phrase, pcm, result);
        return "Услышала: «" + (text.isEmpty() ? "—" : text) + "»\n"
            + "Слова: " + Math.max(0, reference.length - errors) + " из " + reference.length + " · Команда: "
            + (expected == null ? "не проверяется" : understood ? "понята ✓" : "не понята ✗") + " · " + (ms / 100) / 10.0 + " с";
    }

    private static String plan(Context app, String text) {
        SofiLocalPlanner.Plan plan = SofiLocalPlanner.plan(app, text, false);
        if (!plan.complete()) return null;
        StringBuilder out = new StringBuilder();
        for (SofiLocalPlanner.Step step : plan.steps) out.append(step.tool).append(step.args).append(';');
        return out.toString();
    }

    private static String summary(Session session) {
        StringBuilder text = new StringBuilder("Итог:\n");
        for (String language : new String[]{"uz", "ru", "en"}) {
            int phrases = 0, words = 0, errors = 0, understood = 0;
            for (JSONObject result : session.results) {
                if (!result.optString("language").equals(language)) continue;
                phrases++;
                words += result.optInt("words");
                errors += Math.min(result.optInt("errors"), result.optInt("words"));
                if (result.optBoolean("understood")) understood++;
            }
            if (phrases == 0) continue;
            text.append(name(language)).append(": команд понято ").append(understood).append(" из ").append(phrases)
                .append(", слов верно ").append(Math.round(100.0 * (words - errors) / Math.max(1, words))).append("%\n");
        }
        if (session.results.isEmpty()) text.append("Нет записанных фраз.\n");
        text.append("\nЗаписи сохранены только на этом планшете (voice-lab). Их можно удалить кнопкой ниже.");
        try {
            File dir = new File(session.activity.getExternalFilesDir(null), "voice-lab");
            Files.write(new File(dir, "check-summary.json").toPath(),
                new JSONArray(session.results).toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { /* summary file is optional */ }
        return text.toString();
    }

    private static void save(Context app, int index, String[] phrase, byte[] pcm, JSONObject result) {
        try {
            File dir = new File(app.getExternalFilesDir(null), "voice-lab");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            String name = String.format(Locale.ROOT, "check-%s-%02d", phrase[0], index);
            Files.write(new File(dir, name + ".pcm").toPath(), pcm);
            Files.write(new File(dir, name + ".txt").toPath(), phrase[1].getBytes(StandardCharsets.UTF_8));
            Files.write(new File(dir, name + ".json").toPath(), result.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { /* saving must not break the check */ }
    }

    private static void delete(Activity activity) {
        File[] files = new File(activity.getExternalFilesDir(null), "voice-lab").listFiles((dir, name) -> name.startsWith("check-"));
        int removed = 0;
        if (files != null) for (File file : files) if (file.delete()) removed++;
        SofiAssistantSettings.toast(activity, "Удалено файлов: " + removed);
    }

    private static byte[] record(Session session) throws Exception {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 16));
        NoiseSuppressor noise = null;
        try {
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("mic");
            if (NoiseSuppressor.isAvailable()) {
                noise = NoiseSuppressor.create(mic.getAudioSessionId());
                if (noise != null) noise.setEnabled(true);
            }
            mic.startRecording();
            ByteArrayOutputStream audio = new ByteArrayOutputStream(RATE * 8);
            SofiMicSetup.apply(session.activity);
            PhraseEndpoint endpoint = new PhraseEndpoint(RATE);
            byte[] frame = new byte[FRAME * 2];
            for (int elapsed = 0; !session.closed && elapsed < MAX_MS; elapsed += 20) {
                int offset = 0;
                while (offset < frame.length) {
                    int count = mic.read(frame, offset, frame.length - offset);
                    if (count <= 0) throw new IllegalStateException("read " + count);
                    offset += count;
                }
                audio.write(frame);
                if (endpoint.addBytes(frame)) break;
            }
            if (session.closed || !endpoint.hasSpeech()) return null;
            byte[] all = audio.toByteArray();
            return endpoint.trimBytes(all);
        } finally {
            try { mic.stop(); } catch (RuntimeException ignored) { }
            if (noise != null) noise.release();
            mic.release();
        }
    }

    static String[] words(String text, boolean uzbek) {
        String clean = uzbek ? SofiUzbekCommands.normalize(text).replace("'", "")
            : text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^\\p{L}\\p{N} ]+", " ").replaceAll(" +", " ").trim();
        return clean.isEmpty() ? new String[0] : clean.split(" ");
    }

    static int wordDistance(String[] a, String[] b) {
        int[] previous = new int[b.length + 1];
        for (int j = 0; j <= b.length; j++) previous[j] = j;
        for (int i = 1; i <= a.length; i++) {
            int[] current = new int[b.length + 1];
            current[0] = i;
            for (int j = 1; j <= b.length; j++)
                current[j] = Math.min(Math.min(previous[j] + 1, current[j - 1] + 1), previous[j - 1] + (a[i - 1].equals(b[j - 1]) ? 0 : 1));
            previous = current;
        }
        return previous[b.length];
    }

    private static String name(String language) {
        return language.equals("uz") ? "Узбекский" : language.equals("en") ? "Английский" : "Русский";
    }
}
