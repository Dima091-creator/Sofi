package dev.jarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import java.util.Locale;

final class SofiSkin {
    /**
     * The manga page in two printings. Paper: ink on warm white. Night: the same page reversed, ink ground and dimmed
     * paper lines, so the bedroom stays dark. Colour belongs to Sofi's art and to the red stop/error signal only.
     */
    static final SofiSkin PAPER = new SofiSkin("paper", "Бумага", 0xfaf7f0, 0xfaf7f0, 0x111111, 0x111111, 0x5d5a55, 0x111111, true);
    static final SofiSkin NIGHT = new SofiSkin("night", "Ночь", 0x0d0c0b, 0x0d0c0b, 0xd9d3c5, 0xd9d3c5, 0x9a958a, 0x8a857b, false);
    static final SofiSkin[] ALL = {PAPER, NIGHT};
    static final String MODE = "pageMode"; // auto | paper | night
    final String id, title;
    final int bg, panel, accent, cool, ink, muted, stroke;
    final boolean light;

    private SofiSkin(String id, String title, int bg, int panel, int ink, int accent, int muted, int stroke, boolean light) {
        this.id = id;
        this.title = title;
        this.bg = opaque(bg);
        this.panel = opaque(panel);
        this.ink = opaque(ink);
        this.accent = opaque(accent);
        this.cool = opaque(ink);
        this.muted = opaque(muted);
        this.stroke = opaque(stroke);
        this.light = light;
    }

    static String mode(Context context) { return SofiAssistantSettings.prefs(context).getString(MODE, "auto"); }

    /** Auto prints the night page when Android is in dark mode or between 22:00 and 07:00. */
    static SofiSkin current(Context context) {
        String mode = mode(context);
        if (mode.equals("paper")) return PAPER;
        if (mode.equals("night")) return NIGHT;
        int hour = java.time.LocalTime.now().getHour();
        boolean dark = (context.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        return dark || hour >= 22 || hour < 7 ? NIGHT : PAPER;
    }

    static int effects(Context context) {
        SharedPreferences settings = SofiAssistantSettings.prefs(context);
        if (!settings.getBoolean("mascotMotion", true)) return -1;
        return settings.getInt("mascotEffects", SofiAssistantSettings.eco(context) ? 0 : 1);
    }

    static void addSettings(Activity activity, LinearLayout root, Runnable gallery) {
        SharedPreferences settings = SofiAssistantSettings.prefs(activity);
        Button page = new Button(activity);
        page.setText("Страница · " + label(mode(activity)));
        page.setOnClickListener(view -> gallery.run());
        root.addView(page);
        addSwitch(activity, root, settings, "mascotMotion", "Анимации состояний", true);
        addSwitch(activity, root, settings, "mascotBlink", "Моргание и взгляд Sofi", true);
        addSwitch(activity, root, settings, "mascotMouth", "Движение рта при озвучивании", true);
    }

    static String label(String mode) {
        return mode.equals("paper") ? "день" : mode.equals("night") ? "ночь" : "авто";
    }

    private static void addSwitch(Activity activity, LinearLayout root, SharedPreferences settings,
                                  String key, String title, boolean fallback) {
        Switch option = new Switch(activity);
        option.setText(title);
        option.setChecked(settings.getBoolean(key, fallback));
        option.setOnCheckedChangeListener((button, value) -> settings.edit().putBoolean(key, value).apply());
        root.addView(option);
    }

    static String css(int color) { return String.format(Locale.ROOT, "#%06x", color & 0xffffff); }
    private static int opaque(int rgb) { return 0xff000000 | rgb; }
}
