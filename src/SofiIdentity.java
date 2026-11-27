package dev.jarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.LinearLayout;

public final class SofiIdentity {
    private static final String[] LABELS = {"Обычная", "Дружелюбная", "Весёлая", "Спокойная", "Серьёзная", "Лаконичная", "Для учёбы"};
    private static final String[] STYLES = {
        "Natural and attentive", "Warm and conversational", "Lightly playful when appropriate",
        "Calm and reassuring", "Serious and precise", "Concise and direct", "Teach with small clear steps"
    };
    private static final String[][] OPTIONS = {
        {"Длина ответа", "Коротко", "По ситуации", "Подробно"},
        {"Шутки", "Редко", "По ситуации", "Чаще"},
        {"Эмоциональность", "Сдержанная", "Умеренная", "Выразительная"},
        {"Формальность", "На ты", "По ситуации", "На вы"},
        {"Эмодзи", "Выключены", "По ситуации", "Разрешены"}
    };
    private static volatile String preferences = "";
    private static volatile String engine = "";
    private static String lastAnswer = "";

    private SofiIdentity() {}

    public static void load(Context context) {
        SharedPreferences values = SofiAssistantSettings.prefs(context);
        String[][] instructions = {
            {"Keep replies brief.", "Adjust length to the question.", "Explain complex answers in detail."},
            {"Avoid jokes by default.", "Use occasional contextual humor.", "Use light humor when welcome."},
            {"Keep emotional language restrained.", "Use moderate expressiveness.", "Be expressive when fitting."},
            {"Use informal address.", "Mirror the user's formality.", "Use polite formal address."},
            {"Do not add decorative emoji.", "Use emoji sparingly.", "Emoji are welcome in text when fitting."}
        };
        StringBuilder style = new StringBuilder(STYLES[index(values, "personality", 0, LABELS.length)]).append(". ");
        for (int i = 0; i < OPTIONS.length; i++) style.append(instructions[i][index(values, "personality_" + i, 1, 3)]).append(' ');
        preferences = style.toString();
    }

    public static String prompt(String baseline) {
        return baseline + "\nYour identity in every language is Sofi (Софи; София is a form of address). " +
            "You are the user's personal voice assistant. A provider or model is an internal engine, never your name. " +
            "If asked about the engine, report only a verified model; otherwise say it is unavailable. " +
            "Do not claim to be an independent foundation model. Be honest about mistakes and capabilities. " +
            "Never claim a device action succeeded before it was verified. Avoid repetitive closing questions. " + preferences;
    }

    public static void actualEngine(String model) {
        if (model != null && model.matches("[a-zA-Z0-9./:_-]{1,110}")) engine = model;
    }

    public static void clearEngine() { engine = ""; }

    public static void rememberAnswer(String text) { lastAnswer = text; }
    public static String lastAnswer() { return lastAnswer; }
    private static volatile String forcedLocale;
    private static volatile long forcedUntil;

    /** The agent knows the reply language; the next spoken local reply uses it (valid for a few seconds). */
    static void forceLocale(String locale) {
        forcedLocale = locale;
        forcedUntil = android.os.SystemClock.elapsedRealtime() + 5000;
    }

    public static String answerLocale(String text, String fallback) {
        String forced = forcedLocale;
        if (forced != null) {
            forcedLocale = null;
            if (android.os.SystemClock.elapsedRealtime() < forcedUntil) return forced;
        }
        if (text.matches("(?s).*[а-яА-ЯёЁўқғҳ].*")) return "ru-RU";
        if (text.startsWith("Men Sofiman") || text.startsWith("Oxirgi javob") || text.startsWith("Hozircha faol"))
            return "uz-UZ";
        if (text.startsWith("I'm Sofi") || text.startsWith("The last cloud reply") || text.startsWith("No active model"))
            return "en-US";
        return fallback;
    }

    static String answer(String original, String language) {
        String text = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(original));
        String uz = SofiLanguageEngine.uzbek(text);
        if (text.matches("какая модель (?:работает )?внутри тебя|какая у тебя модель|какой у тебя движок|what model (?:are you using|do you use|powers you)|which model do you use") ||
            uz.matches("qaysi model(?:da ishlaysan| ishlayapti)?|ichingda qaysi model ishlaydi")) {
            String actual = engine;
            return language.startsWith("uz") ? (actual.isEmpty() ? "Hozircha faol model tasdiqlanmagan." : "Oxirgi javobni " + actual + " modeli berdi.") :
                language.startsWith("en") ? (actual.isEmpty() ? "No active model has been verified yet." : "The last cloud reply used " + actual + ".") :
                actual.isEmpty() ? "Активная облачная модель ещё не подтверждена." : "Последний облачный ответ дала модель " + actual + ".";
        }
        String model = "(?:gemini|grok|qwen|chatgpt|гемини|грок|квен|чатгпт)";
        if (text.matches("как тебя зовут|кто ты|как твое имя|расскажи о себе|ты " + model + "(?: или " + model
            + ")?|who are you|what(?:'s| is) your name|tell me about yourself|are you " + model + "(?: or " + model + ")?") ||
            uz.matches("sen kimsan|siz kimsiz|isming nima|ismingiz nima|sen (?:gemini|grok|qwen|chatgpt)misan|(?:sen )?o'zing haqingda (?:gapirib ber|aytib ber)")) {
            if (uz.matches("sen .*|siz kimsiz|isming.*|o'zing .*")) return "Men Sofiman, sening shaxsiy ovozli yordamchingman.";
            if (text.matches("who .*|what.*|are you .*|tell me .*")) return "I'm Sofi, your personal voice assistant.";
            return text.startsWith("ты ") ? "Меня зовут Софи. Я твой голосовой помощник." : "Меня зовут Софи!";
        }
        return null;
    }

    static void addSettings(Activity activity, LinearLayout root) {
        Button button = new Button(activity);
        button.setText("Характер и ответы Софи");
        button.setOnClickListener(view -> {
            SharedPreferences prefs = SofiAssistantSettings.prefs(activity);
            String[] controls = new String[OPTIONS.length + 1];
            controls[0] = "Характер · " + LABELS[index(prefs, "personality", 0, LABELS.length)];
            for (int i = 0; i < OPTIONS.length; i++) controls[i + 1] = OPTIONS[i][0] + " · " + OPTIONS[i][1 + index(prefs, "personality_" + i, 1, 3)];
            new AlertDialog.Builder(activity).setTitle("Характер и ответы").setItems(controls, (dialog, selection) -> {
                if (selection == 0) choose(activity, prefs, "personality", "Характер", LABELS, 0);
                else {
                    String[] item = OPTIONS[selection - 1];
                    choose(activity, prefs, "personality_" + (selection - 1), item[0],
                        java.util.Arrays.copyOfRange(item, 1, 4), 1);
                }
            }).setNegativeButton("Закрыть", null).show();
        });
        root.addView(button);
    }

    private static void choose(Activity activity, SharedPreferences prefs, String key, String title, String[] options, int fallback) {
        new AlertDialog.Builder(activity).setTitle(title)
            .setSingleChoiceItems(options, index(prefs, key, fallback, options.length), (dialog, value) -> {
                prefs.edit().putInt(key, value).apply();
                load(activity);
                dialog.dismiss();
            }).setNegativeButton("Закрыть", null).show();
    }

    private static int index(SharedPreferences prefs, String key, int fallback, int length) {
        return Math.max(0, Math.min(length - 1, prefs.getInt(key, fallback)));
    }
}
