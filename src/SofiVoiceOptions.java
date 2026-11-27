package dev.jarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.LinearLayout;

public final class SofiVoiceOptions {
    private static final String KEY = "dictationLanguage";
    private static final String AUTO = "auto";
    private static final String[] LOCALES = {AUTO, DeviceCommand.UZ, DeviceCommand.RU, DeviceCommand.EN};
    private static final String[] LABELS = {"Авто", "O‘zbekcha", "Русский", "English"};

    private SofiVoiceOptions() {}

    static String localChoice(SharedPreferences prefs, String preferred) {
        String chosen = storedChoice(prefs);
        if (chosen != null) return chosen;
        return prefs.getBoolean("offlineAutoLanguage", true) && !DeviceCommand.UZ.equals(preferred) ? AUTO : preferred;
    }

    public static String cloudLocale(SharedPreferences prefs, String preferred) {
        String chosen = storedChoice(prefs);
        if (chosen == null) {
            chosen = prefs.getBoolean("whisperAutoLanguage", true) && !DeviceCommand.UZ.equals(preferred) ? AUTO : preferred;
        }
        return AUTO.equals(chosen) ? null : shortLanguage(chosen);
    }

    public static String cloudPreference(SharedPreferences prefs, String preferred) {
        String forced = cloudLocale(prefs, preferred);
        return forced == null ? shortLanguage(preferred) : forced;
    }

    public static boolean allowSystemDictation(SharedPreferences prefs, String preferred) {
        if (!prefs.getBoolean("systemVoice", false)) return false;
        return !DeviceCommand.UZ.equals(systemLocale(prefs, preferred));
    }

    public static String systemLocale(SharedPreferences prefs, String preferred) {
        String choice = localChoice(prefs, preferred);
        return AUTO.equals(choice) ? preferred : choice;
    }

    public static void addLanguageButton(Activity activity, LinearLayout root, SharedPreferences prefs, String preferred) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label(localChoice(prefs, preferred)));
        button.setOnClickListener(view -> {
            int current = index(localChoice(prefs, preferred));
            AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Язык диктовки")
                .setSingleChoiceItems(LABELS, current, (choice, selection) -> {
                    prefs.edit().putString(KEY, LOCALES[selection]).apply();
                    button.setText(label(LOCALES[selection]));
                    choice.dismiss();
                })
                .setNegativeButton("Закрыть", null)
                .create();
            dialog.show();
        });
        root.addView(button);
    }

    private static String storedChoice(SharedPreferences prefs) {
        String chosen = prefs.getString(KEY, null);
        return index(chosen) >= 0 ? chosen : null;
    }

    private static String label(String choice) {
        int selected = index(choice);
        return "Язык диктовки · " + LABELS[Math.max(0, selected)];
    }

    private static int index(String code) {
        for (int i = 0; i < LOCALES.length; ++i) if (LOCALES[i].equals(code)) return i;
        return -1;
    }

    private static String shortLanguage(String locale) {
        if (DeviceCommand.UZ.equals(locale)) return "uz";
        return DeviceCommand.EN.equals(locale) ? "en" : "ru";
    }
}
