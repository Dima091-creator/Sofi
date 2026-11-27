package dev.jarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class SofiAssistantSettings {
    private static final int EXPORT = 19561;
    private static final int IMPORT = 19562;
    private static final int EXPORT_DIAGNOSTICS = 19563;

    private SofiAssistantSettings() {}

    static final String VOICE_LOG = "voiceLog";

    static SharedPreferences prefs(Context app) { return app.getSharedPreferences("sofi_language", Context.MODE_PRIVATE); }
    static boolean eco(Context app) { return prefs(app).getBoolean("eco", android.os.Build.VERSION.SDK_INT <= 30); }
    public static boolean releaseWakeModel(Context app) { return eco(app); }

    public static void controls(Activity activity, LinearLayout root, SharedPreferences voice, String preferred) {
        SharedPreferences settings = prefs(activity);
        SofiIdentity.addSettings(activity, root);
        Switch geminiAudio = new Switch(activity);
        geminiAudio.setText("Диктовка Gemini Audio");
        geminiAudio.setChecked(SofiCloudAudio.enabled(activity));
        geminiAudio.setOnCheckedChangeListener((view, on) -> {
            if (!on) {
                settings.edit().putBoolean(SofiCloudAudio.OPTION, false).apply();
                return;
            }
            SofiInk.dialog(activity).setTitle("Диктовка Gemini Audio")
                .setMessage("После записи Софи отправит короткую аудиофразу напрямую в Google Gemini. Нужен сохранённый ключ проекта на бесплатном тарифе. До 20 попыток в день. При недоступности облака используется локальная модель.")
                .setPositiveButton("Включить", (dialog, action) -> settings.edit().putBoolean(SofiCloudAudio.OPTION, true).apply())
                .setNegativeButton("Отмена", (dialog, action) -> geminiAudio.setChecked(false))
                .setOnCancelListener(dialog -> geminiAudio.setChecked(false)).show();
        });
        root.addView(geminiAudio);
        Switch cloudFallback = new Switch(activity);
        cloudFallback.setText("Резерв Gemini и Groq");
        cloudFallback.setChecked(settings.getBoolean("cloudFallback", false));
        cloudFallback.setOnCheckedChangeListener((view, on) ->
            settings.edit().putBoolean("cloudFallback", on).apply());
        root.addView(cloudFallback);
        Switch eco = new Switch(activity);
        eco.setText("Экономная диктовка");
        eco.setChecked(eco(activity));
        eco.setOnCheckedChangeListener((view, on) -> settings.edit().putBoolean("eco", on).apply());
        root.addView(eco);
        Switch voiceLog = new Switch(activity);
        voiceLog.setText("Сохранять мои фразы для настройки распознавания");
        voiceLog.setChecked(settings.getBoolean(VOICE_LOG, false));
        voiceLog.setOnCheckedChangeListener((view, on) -> {
            settings.edit().putBoolean(VOICE_LOG, on).apply();
            if (on) toast(activity, "Записи и распознанный текст хранятся только на этом планшете (папка voice-lab). До 300 фраз.");
        });
        root.addView(voiceLog);
        button(activity, root, "Чувствительность микрофона", () -> SofiMicSetup.open(activity));
        button(activity, root, "Проверка голоса (21 фраза, RU/UZ/EN)", () -> SofiVoiceCheck.open(activity));
        button(activity, root, "Чувствительность имени Софи",() -> SofiInk.dialog(activity)
            .setTitle("Чувствительность имени Софи")
            .setSingleChoiceItems(new String[]{"Низкая", "Средняя", "Высокая"}, settings.getInt("wakeSensitivity", 1),
                (dialog, value) -> { settings.edit().putInt("wakeSensitivity", value).apply(); dialog.dismiss(); })
            .setNegativeButton("Закрыть", null).show());
        button(activity, root, "Управление телефоном", () -> SofiInk.dialog(activity)
            .setTitle("Голосовая навигация")
            .setMessage("Включи «Софи · управление телефоном» в специальных возможностях Android. Потом скажи «Назад», «Домой», «Открой уведомления» или «Сделай скриншот». Для команд из другого приложения включи фоновый режим колонки.")
            .setPositiveButton("Открыть настройки Android", (dialog, item) -> activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            .setNegativeButton("Закрыть", null).show());
        button(activity, root, "Фоновый режим колонки", () ->
            SofiWakeService.settings(activity, SofiVoiceOptions.systemLocale(voice, preferred)));
        button(activity, root, "Персональный словарь", () -> list(activity));
        button(activity, root, "Выбор трека в Яндекс Музыке", () -> SofiInk.dialog(activity)
            .setTitle("Выбор трека в Яндекс Музыке")
            .setMessage("Включи «Софи · поиск музыки» в специальных возможностях Android. Этот доступ позволяет Софи выбирать результаты только в Яндекс Музыке. «Доступ к плееру» нужен для проверки, что трек играет.")
            .setPositiveButton("Открыть настройки Android", (dialog, item) -> activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            .setNegativeButton("Закрыть", null).show());
        button(activity, root, "Диагностика", () -> diagnostics(activity));
        button(activity, root, "Ночная громкость", () -> nightVolume(activity, settings));
        SofiMusicAlarm.nextNight(activity);
    }

    private static void nightVolume(Activity activity, SharedPreferences settings) {
        int selected = settings.getInt("nightVolumeMinute", -1);
        String message = selected < 0 ? "Выключена." : String.format(java.util.Locale.ROOT,
            "После %02d:%02d громкость мультимедиа автоматически снижается до 20%%.", selected / 60, selected % 60);
        SofiInk.dialog(activity).setTitle("Ночная громкость").setMessage(message)
            .setPositiveButton("Выбрать время", (dialog, button) -> {
                int at = selected < 0 ? 22 * 60 : selected;
                new android.app.TimePickerDialog(activity, (picker, hour, minute) -> {
                    settings.edit().putInt("nightVolumeMinute", hour * 60 + minute).apply();
                    SofiMusicAlarm.nextNight(activity);
                    toast(activity, "Время ночной громкости сохранено.");
                }, at / 60, at % 60, true).show();
            })
            .setNeutralButton("Выключить", (dialog, key) -> {
                settings.edit().remove("nightVolumeMinute").apply();
                SofiMusicAlarm.cancel(activity, SofiMusicAlarm.NIGHT);
            }).setNegativeButton("Закрыть", null).show();
    }

    private static void button(Activity activity, LinearLayout root, String label, Runnable action) {
        Button button = new Button(activity);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(view -> action.run());
        root.addView(button);
    }

    private static void diagnostics(Activity activity) {
        boolean recording = SofiDiagnostics.enabled();
        SofiInk.dialog(activity).setTitle("Диагностика на устройстве")
            .setMessage((recording ? SofiDiagnostics.snapshot() : "Выключена. При включении последние фразы и результаты видны в этом окне до закрытия процесса. Аудио и файлы журналов не записываются."))
            .setPositiveButton(recording ? "Выключить и очистить" : "Включить", (dialog, key) -> {
                SofiDiagnostics.enabled(activity, !recording);
            }).setNeutralButton("Экспорт", (dialog, key) -> {
                Intent pick = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "sofi-diagnostics.txt");
                try { activity.startActivityForResult(pick, EXPORT_DIAGNOSTICS); }
                catch (RuntimeException unavailable) { toast(activity, "Системный выбор файла недоступен."); }
            }).setNegativeButton("Закрыть", null).show();
    }

    private static void list(Activity activity) {
        SofiAssistant.WORK.execute(() -> {
            try {
                Map<String, String> entries = SofiPersonalLexicon.get(activity).entries();
                SofiAssistant.MAIN.post(() -> showList(activity, entries));
            } catch (RuntimeException failure) { SofiAssistant.MAIN.post(() -> toast(activity, "Словарь недоступен.")); }
        });
    }

    private static void showList(Activity activity, Map<String, String> entries) {
        if (activity.isDestroyed()) return;
        List<String> keys = new ArrayList<>(entries.keySet());
        String[] rows = new String[keys.size() + 3];
        rows[0] = "Добавить исправление";
        rows[1] = "Экспортировать JSON";
        rows[2] = "Импортировать JSON";
        for (int i = 0; i < keys.size(); i++) rows[i + 3] = keys.get(i) + " → " + entries.get(keys.get(i));
        SofiInk.dialog(activity).setTitle("Персональный словарь").setItems(rows, (dialog, selected) -> {
            if (selected == 0) { edit(activity, null, ""); return; }
            if (selected >= 3) {
                String key = keys.get(selected - 3);
                edit(activity, key, entries.get(key));
                return;
            }
            Intent pick = new Intent(selected == 1 ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
            if (selected == 1) pick.putExtra(Intent.EXTRA_TITLE, "sofi-dictionary.json");
            try { activity.startActivityForResult(pick, selected == 1 ? EXPORT : IMPORT); }
            catch (RuntimeException unavailable) { toast(activity, "Приложение для работы с файлами недоступно."); }
        }).setNegativeButton("Закрыть", null).show();
    }

    private static void edit(Activity activity, String key, String value) {
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText heard = new EditText(activity);
        heard.setHint("Что слышит Софи");
        heard.setText(key);
        EditText corrected = new EditText(activity);
        corrected.setHint("Что ты имел в виду");
        corrected.setText(value);
        fields.addView(heard);
        fields.addView(corrected);
        AlertDialog.Builder edit = SofiInk.dialog(activity).setTitle("Исправление фразы").setView(fields)
            .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", (dialog, button) ->
                update(activity, () -> SofiPersonalLexicon.get(activity).save(key, heard.getText().toString(), corrected.getText().toString())));
        if (key != null) edit.setNeutralButton("Удалить", (dialog, button) ->
            SofiInk.dialog(activity).setMessage("Удалить «" + key + "»?")
                .setNegativeButton("Отмена", null).setPositiveButton("Удалить",
                    (confirm, which) -> update(activity, () -> SofiPersonalLexicon.get(activity).delete(key))).show());
        edit.show();
    }

    private static void update(Activity activity, Runnable change) {
        SofiAssistant.WORK.execute(() -> {
            try { change.run(); list(activity); }
            catch (RuntimeException invalid) { SofiAssistant.MAIN.post(() -> toast(activity, "Изменения не сохранены. Проверь обе фразы.")); }
        });
    }

    public static boolean result(Activity activity, int request, int result, Intent data) {
        if (request != EXPORT && request != IMPORT && request != EXPORT_DIAGNOSTICS) return false;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        Uri uri = data.getData();
        SofiAssistant.WORK.execute(() -> {
            try {
                if (request == EXPORT_DIAGNOSTICS) {
                    String contents = "Sofi · Android " + android.os.Build.VERSION.RELEASE + "\nСкин " +
                        SofiSkin.current(activity).title + "\n" + SofiDiagnostics.snapshot();
                    try (OutputStream file = activity.getContentResolver().openOutputStream(uri, "wt")) {
                        if (file == null) throw new java.io.IOException("Cannot write diagnostics");
                        file.write(contents.getBytes(StandardCharsets.UTF_8));
                    }
                    SofiAssistant.MAIN.post(() -> toast(activity, "Диагностика сохранена."));
                } else if (request == EXPORT) {
                    JSONArray rows = new JSONArray();
                    for (Map.Entry<String, String> entry : SofiPersonalLexicon.get(activity).entries().entrySet())
                        rows.put(new JSONObject().put("phrase", entry.getKey()).put("correction", entry.getValue()));
                    try (OutputStream file = activity.getContentResolver().openOutputStream(uri, "wt")) {
                        if (file == null) throw new java.io.IOException("Cannot write export");
                        file.write(new JSONObject().put("version", 1).put("entries", rows)
                            .put("preferences", exportPreferences(prefs(activity))).toString(2).getBytes(StandardCharsets.UTF_8));
                    }
                    SofiAssistant.MAIN.post(() -> toast(activity, "Словарь экспортирован."));
                } else {
                    JSONObject dataFile;
                    try (InputStream stream = activity.getContentResolver().openInputStream(uri);
                         ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                        if (stream == null) throw new java.io.IOException("Cannot read import");
                        byte[] part = new byte[8192];
                        for (int count; (count = stream.read(part)) != -1;) {
                            if (bytes.size() + count > 512 * 1024) throw new java.io.IOException("Import too large");
                            bytes.write(part, 0, count);
                        }
                        dataFile = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                    }
                    if (dataFile.getInt("version") != 1) throw new java.io.IOException("Unknown import format");
                    JSONArray rows = dataFile.getJSONArray("entries");
                    if (rows.length() > 500) throw new java.io.IOException("Too many entries");
                    Map<String, String> incoming = new LinkedHashMap<>();
                    JSONObject preferences = dataFile.optJSONObject("preferences");
                    for (int i = 0; i < rows.length(); i++) {
                        JSONObject item = rows.getJSONObject(i);
                        incoming.put(item.getString("phrase"), item.getString("correction"));
                    }
                    SofiAssistant.MAIN.post(() -> {
                        if (activity.isDestroyed()) return;
                        SofiInk.dialog(activity).setTitle("Импорт словаря")
                            .setMessage("Записей в файле — " + incoming.size() + ". Добавятся исправления и сохранённые настройки оформления и характера.")
                            .setNegativeButton("Отмена", null).setPositiveButton("Импортировать", (dialog, button) ->
                                update(activity, () -> {
                                    SofiPersonalLexicon.get(activity).merge(incoming, null);
                                    importPreferences(prefs(activity), preferences);
                                    SofiIdentity.load(activity);
                                })).show();
                    });
                }
            } catch (Exception failure) { SofiAssistant.MAIN.post(() -> toast(activity, "Не удалось обработать файл словаря.")); }
        });
        return true;
    }

    private static JSONObject exportPreferences(SharedPreferences values) throws org.json.JSONException {
        JSONObject result = new JSONObject();
        result.put("pageMode", values.getString(SofiSkin.MODE, "auto"));
        result.put("personality", values.getInt("personality", 0));
        for (int i = 0; i < 5; i++) result.put("personality_" + i, values.getInt("personality_" + i, 1));
        return result;
    }

    private static void importPreferences(SharedPreferences values, JSONObject imported) {
        if (imported == null) return;
        SharedPreferences.Editor apply = values.edit();
        String mode = imported.optString("pageMode");
        if (mode.equals("auto") || mode.equals("paper") || mode.equals("night")) apply.putString(SofiSkin.MODE, mode);
        int personality = imported.optInt("personality", -1);
        if (personality >= 0 && personality <= 6) apply.putInt("personality", personality);
        for (int i = 0; i < 5; i++) {
            String key = "personality_" + i;
            int value = imported.optInt(key, -1);
            if (value >= 0 && value <= 2) apply.putInt(key, value);
        }
        apply.apply();
    }

    static void toast(Activity activity, String text) {
        if (!activity.isDestroyed()) Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }
}
