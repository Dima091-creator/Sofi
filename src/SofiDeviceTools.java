package dev.jarvis;

import android.app.Activity;
import android.app.AlarmManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.format.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import static dev.jarvis.SofiTool.Schema.*;

/** Built-in Android tools. Each one reports SUCCESS only after reading back the result it caused. */
final class SofiDeviceTools {
    static final String[] SCREENS = {"settings", "wifi", "bluetooth", "sound", "display", "mobile_network", "airplane",
        "location", "accessibility", "battery", "apps", "notifications", "alarms", "calendar", "camera",
        "downloads", "contacts", "dialer", "video_camera", "storage", "hotspot", "privacy", "default_apps"};
    static final String[] MUSIC_ACTIONS;

    static {
        SofiLanguageEngine.Action[] actions = SofiLanguageEngine.Action.values();
        MUSIC_ACTIONS = new String[actions.length];
        for (int i = 0; i < actions.length; i++) MUSIC_ACTIONS[i] = actions[i].name().toLowerCase(Locale.ROOT);
    }

    private SofiDeviceTools() {}

    static void registerAll() {
        SofiTools.register(new SofiTool("device", "navigate", "Use Android system navigation or request a screenshot.",
            object("action", choice("System action", "back", "home", "recents", "notification_shade", "quick_settings", "screenshot"), true),
            false, null, (c, a) -> SofiNavigation.perform(c.app, c.language,
                SofiNavigation.Action.valueOf(a.getString("action").toUpperCase(Locale.ROOT)))));
        SofiTools.register(new SofiTool("device", "get_datetime", "Current local time and/or date of the device.",
            object("part", choice("What to report", "time", "date", "both"), false), false, null, SofiDeviceTools::dateTime));
        SofiTools.register(new SofiTool("device", "get_battery", "Battery charge level and charging state.",
            object(), false, null, SofiDeviceTools::battery));
        SofiTools.register(new SofiTool("device", "set_volume",
            "Change media volume. action=set needs percent; up/down change by steps (1 = a little, 3 = a lot).",
            object("action", choice("Volume change", "set", "up", "down", "mute", "unmute"), true,
                "percent", integer("Target level for action=set", 0, 100), false,
                "steps", integer("Number of steps for up/down", 1, 10), false), false, null, SofiDeviceTools::volume));
        SofiTools.register(new SofiTool("device", "flashlight", "Turn the camera flashlight on or off.",
            object("on", bool("true to turn on, false to turn off"), true), false, null, SofiDeviceTools::flashlight));
        SofiTools.register(new SofiTool("device", "open_app", "Open an installed app by its name (any language or spelling).",
            object("name", string("App name as the user said it"), true), false, null, SofiDeviceTools::openApp));
        SofiTools.register(new SofiTool("device", "open_screen", "Open a system screen such as Wi-Fi or Bluetooth settings, alarms, calendar or camera. " +
            "Android does not let apps toggle Wi-Fi or Bluetooth directly; open the settings screen instead.",
            object("page", choice("Screen to open", SCREENS), true), false, null, SofiDeviceTools::openScreen));
        SofiTools.register(new SofiTool("time", "set_timer", "Start a countdown timer (Sofi's own; it can be listed and cancelled).",
            object("seconds", integer("Duration in seconds", 1, 86400), false,
                "label", string("Optional short label"), false), false, null, SofiDeviceTools::timer));
        SofiTools.register(new SofiTool("time", "cancel_timer", "Cancel running timers or stop a ringing timer.",
            object(), false, null, SofiDeviceTools::cancelTimer));
        SofiTools.register(new SofiTool("time", "timer_status", "How much time is left on running timers.",
            object(), false, null, SofiDeviceTools::timerStatus));
        SofiTools.register(new SofiTool("time", "cancel_alarm", "Turn off an alarm in the Clock app: at a given time, or the next one.",
            object("hour", integer("Hour, 0-23", 0, 23), false, "minute", integer("Minute", 0, 59), false), false,
            null, SofiDeviceTools::cancelAlarm));
        SofiTools.register(new SofiTool("time", "set_alarm", "Set an alarm in the Clock app for the next occurrence of a time (24-hour clock).",
            object("hour", integer("Hour, 0-23", 0, 23), false, "minute", integer("Minute", 0, 59), false,
                "label", string("Optional label"), false), false, null, SofiDeviceTools::alarm));
        SofiTools.register(new SofiTool("time", "set_reminder",
            "Remind the user about something: either in N minutes or at a clock time (an alarm with the reminder text).",
            object("text", string("What to remind about, in the user's language"), true,
                "in_minutes", integer("Minutes from now", 1, 1440), false,
                "hour", integer("Hour, 0-23", 0, 23), false, "minute", integer("Minute", 0, 59), false),
            false, null, SofiDeviceTools::reminder));
        SofiTools.register(new SofiTool("music", "music",
            "Control Yandex Music. Use play/pause/resume/next/previous/current for playback; track, artist, album, playlist, " +
                "genre or mood with a query to play something specific; random or wave for any music; like/dislike for the current track.",
            object("action", choice("Music action", MUSIC_ACTIONS), true,
                "query", string("Title, artist, genre or mood when needed"), false,
                "number", integer("Number for seek or sleep actions", 0, 86400), false), false, null, SofiDeviceTools::music));
        SofiTools.register(new SofiTool("info", "calculate", "Evaluate an arithmetic expression with + - * / ^, parentheses and sqrt().",
            object("expression", string("Expression using digits, e.g. (12+3)*4"), true), false, null, SofiDeviceTools::calculate));
        SofiTools.register(new SofiTool("info", "web_search",
            "Search the internet for current information: news, weather, prices, schedules, facts that may have changed.",
            object("query", string("Search query"), true), true, null, SofiDeviceTools::search));
        SofiTools.register(new SofiTool("info", "help", "List what Sofi can do right now.", object(), false, null, SofiDeviceTools::help));
    }

    // ---- information ----

    private static SofiToolResult dateTime(SofiToolContext c, JSONObject a) {
        String part = a.optString("part", "both");
        Locale locale = c.locale();
        Date now = new Date();
        String time = new SimpleDateFormat(DateFormat.is24HourFormat(c.app) ? "HH:mm" : "h:mm a", locale).format(now);
        String date = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(now);
        String message;
        if (part.equals("time")) message = c.t("Сейчас " + time + ".", "It’s " + time + ".", "Hozir soat " + time + ".");
        else if (part.equals("date")) message = c.t("Сегодня " + date + ".", "Today is " + date + ".", "Bugun " + date + ".");
        else message = c.t("Сейчас " + time + ", " + date + ".", "It’s " + time + ", " + date + ".", "Hozir soat " + time + ", " + date + ".");
        return SofiToolResult.success("ok", message).with("time", time).with("date", date)
            .with("iso", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).format(now))
            .with("timezone", TimeZone.getDefault().getID());
    }

    private static SofiToolResult battery(SofiToolContext c, JSONObject a) {
        BatteryManager battery = c.app.getSystemService(BatteryManager.class);
        int charge = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (charge < 0 || charge > 100) return SofiToolResult.failed("unavailable",
            c.t("Уровень заряда недоступен.", "The battery level is unavailable.", "Zaryad darajasi mavjud emas."));
        boolean charging = battery.isCharging();
        return SofiToolResult.success("ok", c.t("Заряд " + charge + "%" + (charging ? ", идёт зарядка." : "."),
            "Battery is at " + charge + "%" + (charging ? " and charging." : "."),
            "Zaryad " + charge + " foiz" + (charging ? ", quvvatlanmoqda." : ".")))
            .with("percent", charge).with("charging", charging);
    }

    private static SofiToolResult help(SofiToolContext c, JSONObject a) {
        return SofiToolResult.success("ok", c.t(
            "Могу вернуться домой или назад, открыть уведомления и загрузки, сделать скриншот, управлять музыкой и громкостью, ставить таймеры, будильники и напоминания, открывать приложения и настройки, " +
                "включать фонарик, считать, запоминать факты о тебе и вести заметки. С интернетом ещё отвечаю на вопросы и ищу свежую информацию.",
            "I can go home or back, open notifications and downloads, take a screenshot, control music and volume, set timers, alarms and reminders, open apps and settings, use the flashlight, calculate, " +
                "remember facts about you and keep notes. Online I also answer questions and look up current information.",
            "Bosh ekranga yoki orqaga qaytaman, bildirishnomalar va yuklamalarni ochaman, skrinshot olaman, musiqa va ovozni boshqaraman, taymer, budilnik va eslatma qo‘yaman, ilova va sozlamalarni ochaman, chiroqni yoqaman, " +
                "hisoblayman, siz haqingizdagi ma’lumotni eslab qolaman va qaydlar yuritaman. Internet bo‘lsa, savollarga javob beraman va yangi ma’lumot qidiraman."));
    }

    private static SofiToolResult calculate(SofiToolContext c, JSONObject a) {
        String expression = a.optString("expression");
        double value;
        try { value = SofiMath.evaluate(expression); }
        catch (IllegalArgumentException bad) {
            return SofiToolResult.failed("bad_expression", c.t("Не смогла разобрать выражение.",
                "I couldn't parse that expression.", "Ifodani tushunolmadim."));
        }
        if (Double.isNaN(value) || Double.isInfinite(value)) return SofiToolResult.failed("undefined",
            c.t("Результат не определён.", "The result is undefined.", "Natija aniqlanmagan."));
        String text = SofiMath.format(value, c.locale());
        return SofiToolResult.success("ok", c.t("Получается " + text + ".", "That’s " + text + ".", "Natija: " + text + "."))
            .with("result", value).with("expression", expression);
    }

    private static SofiToolResult search(SofiToolContext c, JSONObject a) throws Exception {
        if (c.llm == null) return SofiToolResult.failed("search_unavailable",
            c.t("Поиск сейчас недоступен.", "Search is unavailable right now.", "Qidiruv hozir mavjud emas."));
        SofiLlm.SearchResult found = c.llm.search(a.getString("query"), c.language);
        if (found == null || found.text.isEmpty()) return SofiToolResult.failed("no_results",
            c.t("Поиск ничего не дал.", "The search found nothing.", "Qidiruv hech narsa topmadi."));
        return SofiToolResult.success("ok", found.text).with("sources", new JSONArray(found.sources));
    }

    // ---- volume and flashlight ----

    private static SofiToolResult volume(SofiToolContext c, JSONObject a) {
        AudioManager audio = c.app.getSystemService(AudioManager.class);
        if (audio == null || audio.isVolumeFixed()) return SofiToolResult.failed("volume_fixed",
            c.t("Громкость на этом устройстве менять нельзя.", "Volume can't be changed on this device.", "Bu qurilmada ovozni o‘zgartirib bo‘lmaydi."));
        int stream = AudioManager.STREAM_MUSIC;
        int max = Math.max(1, audio.getStreamMaxVolume(stream));
        int before = audio.getStreamVolume(stream);
        String action = a.optString("action");
        int steps = Math.max(1, a.optInt("steps", 2));
        int target = -1;
        switch (action) {
            case "set":
                if (!a.has("percent")) return SofiToolResult.failed("missing_percent", c.t("Назови громкость от 0 до 100.",
                    "Say a volume from 0 to 100.", "Ovozni 0 dan 100 gacha ayting."));
                target = Math.round(max * a.optInt("percent") / 100f);
                audio.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI);
                break;
            case "up": case "down":
                int direction = action.equals("up") ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
                if (audio.isStreamMute(stream) && action.equals("up")) audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0);
                for (int i = 0; i < steps; i++) audio.adjustStreamVolume(stream, direction, i == steps - 1 ? AudioManager.FLAG_SHOW_UI : 0);
                break;
            case "mute": audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); break;
            case "unmute": audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI); break;
            default: return SofiToolResult.failed("bad_action", c.t("Неизвестное действие с громкостью.", "Unknown volume action.", "Noma’lum ovoz amali."));
        }
        SofiToolContext.pause(200);
        int after = audio.getStreamVolume(stream);
        boolean muted = audio.isStreamMute(stream);
        int percent = Math.round(after * 100f / max);
        boolean ok;
        String code = "volume_changed";
        switch (action) {
            case "set": ok = after == target; break;
            case "up": ok = after > before || (after == max && (code = "already_max") != null); break;
            case "down": ok = after < before || (after == 0 && (code = "already_min") != null); break;
            case "mute": ok = muted || after == 0; break;
            default: ok = !muted; break;
        }
        SofiToolResult result;
        if (!ok) result = SofiToolResult.failed("not_changed", c.t("Android не изменил громкость.",
            "Android didn't change the volume.", "Android ovozni o‘zgartirmadi."));
        else if (action.equals("mute")) result = SofiToolResult.success("muted", c.t("Звук выключен.", "Sound muted.", "Ovoz o‘chirildi."));
        else if (code.equals("already_max")) result = SofiToolResult.success(code, c.t("Громкость уже максимальная.",
            "Volume is already at maximum.", "Ovoz allaqachon eng baland."));
        else if (code.equals("already_min")) result = SofiToolResult.success(code, c.t("Громкость уже минимальная.",
            "Volume is already at minimum.", "Ovoz allaqachon eng past."));
        else result = SofiToolResult.success(code, c.t("Громкость " + percent + "%.", "Volume is " + percent + "%.", "Ovoz " + percent + " foiz."));
        return result.with("before_percent", Math.round(before * 100f / max)).with("after_percent", percent).with("muted", muted);
    }

    private static SofiToolResult flashlight(SofiToolContext c, JSONObject a) throws Exception {
        boolean on = a.getBoolean("on");
        CameraManager manager = c.app.getSystemService(CameraManager.class);
        if (manager == null) return SofiToolResult.failed("unavailable", c.t("Камера недоступна.", "The camera is unavailable.", "Kamera mavjud emas."));
        String torch = null;
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics camera = manager.getCameraCharacteristics(id);
            if (!Boolean.TRUE.equals(camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) continue;
            if (torch == null) torch = id;
            if (Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(camera.get(CameraCharacteristics.LENS_FACING))) { torch = id; break; }
        }
        if (torch == null) return SofiToolResult.failed("no_flashlight", c.t("На устройстве нет фонарика.", "This device has no flashlight.", "Qurilmada chiroq yo‘q."));
        String target = torch;
        CountDownLatch confirmed = new CountDownLatch(1);
        CameraManager.TorchCallback callback = new CameraManager.TorchCallback() {
            @Override public void onTorchModeChanged(String cameraId, boolean enabled) {
                if (cameraId.equals(target) && enabled == on) confirmed.countDown();
            }
        };
        manager.registerTorchCallback(callback, SofiToolContext.MAIN);
        try {
            manager.setTorchMode(torch, on);
            boolean seen = confirmed.await(1500, TimeUnit.MILLISECONDS);
            if (!seen) return SofiToolResult.unverified("no_confirmation", c.t("Команду фонарику отправила, но подтверждения нет.",
                "I sent the flashlight command but got no confirmation.", "Chiroqqa buyruq yuborildi, lekin tasdiq yo‘q."));
        } finally {
            manager.unregisterTorchCallback(callback);
        }
        return on ? SofiToolResult.success("on", c.t("Фонарик включён.", "Flashlight on.", "Chiroq yoqildi."))
            : SofiToolResult.success("off", c.t("Фонарик выключен.", "Flashlight off.", "Chiroq o‘chirildi."));
    }

    // ---- apps and screens ----

    private static final String[][] APP_ALIASES = {
        {"youtube", "ютуб", "ютюб", "yutub", "youtub"}, {"telegram", "телеграм", "телега", "telegramm"},
        {"whatsapp", "ватсап", "вотсап", "vatsap", "whats app"}, {"instagram", "инстаграм", "инста", "instagramm"},
        {"chrome", "хром", "гугл хром", "google chrome", "xrom"}, {"yandex music", "яндекс музыка", "yandeks musiqa"},
        {"camera", "камера", "kamera"}, {"settings", "настройки", "sozlamalar"}, {"calculator", "калькулятор", "kalkulyator"},
        {"gallery", "галерея", "галерею", "galereya"}, {"maps", "карты", "xarita", "google maps"}, {"clock", "часы", "soat"},
    };

    static String appKey(String name) {
        String key = SofiLanguageEngine.normalize(DeviceCommand.uzbekLatin(SofiLanguageEngine.normalize(name)))
            .replaceFirst("^(?:приложение|app|ilova(?:si)?) ", "").replaceFirst("(?:ni|ilovasini|ilovasi)$", "");
        for (String[] group : APP_ALIASES) for (String alias : group) {
            if (SofiLanguageEngine.normalize(DeviceCommand.uzbekLatin(alias)).equals(key)) return group[0].replace(" ", "");
        }
        return key.replace(" ", "").replace("'", "");
    }

    private static SofiToolResult openApp(SofiToolContext c, JSONObject a) throws Exception {
        String wanted = appKey(a.getString("name"));
        if (wanted.isEmpty()) return SofiToolResult.failed("no_name", c.t("Какое приложение открыть?", "Which app should I open?", "Qaysi ilovani ochay?"));
        PackageManager manager = c.app.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> best = new ArrayList<>();
        int bestScore = 0;
        for (ResolveInfo candidate : manager.queryIntentActivities(launcher, 0)) {
            if (candidate.activityInfo.packageName.equals(c.app.getPackageName())) continue;
            String label = appKey(candidate.loadLabel(manager).toString());
            String pkg = candidate.activityInfo.packageName.toLowerCase(Locale.ROOT);
            int score = label.equals(wanted) ? 100 : label.startsWith(wanted) && wanted.length() >= 4 ? 80 :
                label.contains(wanted) && wanted.length() >= 5 ? 70 :
                wanted.length() >= 4 && java.util.Arrays.asList(pkg.split("\\.")).contains(wanted) ? 75 :
                wanted.length() >= 5 && SofiLanguageEngine.distance(label, wanted) * 4 <= wanted.length() ? 60 : 0;
            if (score == 0) continue;
            if (score > bestScore) { best.clear(); bestScore = score; }
            if (score == bestScore) best.add(candidate);
        }
        if (best.isEmpty()) return SofiToolResult.failed("not_found", c.t("Не нашла такое приложение.", "I couldn't find that app.", "Bunday ilova topilmadi."))
            .with("query", a.getString("name"));
        if (best.size() > 1) {
            JSONArray names = new JSONArray();
            for (ResolveInfo info : best) names.put(info.loadLabel(manager).toString());
            return SofiToolResult.failed("ambiguous", c.t("Подходит несколько приложений: " + join(names) + ".",
                "Several apps match: " + join(names) + ".", "Bir nechta ilova mos keldi: " + join(names) + ".")).with("candidates", names);
        }
        ResolveInfo match = best.get(0);
        String label = match.loadLabel(manager).toString();
        Intent intent = new Intent(launcher).setComponent(new ComponentName(match.activityInfo.packageName, match.activityInfo.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return launch(c, intent, c.t("Открыла " + label + ".", "Opened " + label + ".", label + " ochildi."),
            c.t("Запустила " + label + ", но не могу проверить, что оно открылось.", "I launched " + label + " but can't confirm it opened.",
                label + " ishga tushirildi, lekin ochilganini tekshira olmayman.")).with("app", label);
    }

    private static SofiToolResult openScreen(SofiToolContext c, JSONObject a) throws Exception {
        String page = a.getString("page");
        Intent intent;
        switch (page) {
            case "wifi": intent = new Intent(Settings.ACTION_WIFI_SETTINGS); break;
            case "bluetooth": intent = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); break;
            case "sound": intent = new Intent(Settings.ACTION_SOUND_SETTINGS); break;
            case "display": intent = new Intent(Settings.ACTION_DISPLAY_SETTINGS); break;
            case "mobile_network": intent = new Intent(Settings.ACTION_WIRELESS_SETTINGS); break;
            case "airplane": intent = new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS); break;
            case "location": intent = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS); break;
            case "accessibility": intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS); break;
            case "battery": intent = new Intent(Intent.ACTION_POWER_USAGE_SUMMARY); break;
            case "apps": intent = new Intent(Settings.ACTION_APPLICATION_SETTINGS); break;
            case "notifications": intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, c.app.getPackageName()); break;
            case "alarms": intent = new Intent(AlarmClock.ACTION_SHOW_ALARMS); break;
            case "calendar": intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR); break;
            case "camera": intent = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA); break;
            case "settings": intent = new Intent(Settings.ACTION_SETTINGS); break;
            default: intent = extraScreen(page); break;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return launch(c, intent, c.t("Открыла.", "Opened.", "Ochildi."),
            c.t("Отправила команду открыть, но не могу проверить результат.", "I sent the request but can't confirm the screen opened.",
                "Ochish buyrug‘i yuborildi, lekin natijani tekshira olmayman.")).with("page", page);
    }

    static Intent extraScreen(String page) {
        switch (page) {
            case "downloads": return new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS);
            case "contacts": return new Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI);
            case "dialer": return new Intent(Intent.ACTION_DIAL);
            case "video_camera": return new Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA);
            case "storage": return new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
            case "hotspot": return new Intent("android.settings.TETHER_SETTINGS");
            case "privacy": return new Intent(Settings.ACTION_PRIVACY_SETTINGS);
            case "default_apps": return new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
            default: throw new IllegalArgumentException(page);
        }
    }

    /** Starts an activity and treats Sofi losing window focus as the confirmation that it opened. */
    private static SofiToolResult launch(SofiToolContext c, Intent intent, String opened, String unconfirmed) throws Exception {
        Activity activity = c.activity;
        boolean focused = activity != null && c.onMain(() -> !activity.isDestroyed() && activity.hasWindowFocus(), 1000);
        try {
            c.onMain(() -> {
                if (activity != null && !activity.isDestroyed()) activity.startActivity(intent);
                else c.app.startActivity(intent);
                return null;
            }, 2000);
        } catch (ActivityNotFoundException missing) {
            return SofiToolResult.failed("not_available", c.t("На устройстве нет подходящего приложения.",
                "No app on this device can do that.", "Qurilmada buning uchun ilova yo‘q."));
        }
        if (focused) for (int i = 0; i < 25; i++) {
            SofiToolContext.pause(100);
            if (!c.onMain(activity::hasWindowFocus, 1000)) return SofiToolResult.success("opened", opened);
        }
        return SofiToolResult.unverified("open_requested", unconfirmed);
    }

    // ---- clock ----

    private static SofiToolResult timer(SofiToolContext c, JSONObject a) throws Exception {
        if (!a.has("seconds")) return SofiToolResult.failed("missing_duration", c.t("На сколько поставить таймер?",
            "How long should the timer be?", "Taymerni qancha vaqtga qo‘yay?"));
        int seconds = a.getInt("seconds");
        String length = SofiMath.duration(seconds, c.language);
        SofiTimers.Timer timer = SofiTimers.start(c.app, seconds, a.optString("label"));
        if (timer == null) return SofiToolResult.failed("not_scheduled", c.t("Android не принял таймер.",
            "Android didn't accept the timer.", "Android taymerni qabul qilmadi."));
        String cancel = c.t(" Отключить: «отмени таймер».", " To stop it, say “cancel the timer”.", " O‘chirish uchun: «taymerni o‘chir».");
        if (!SofiTimers.exact(c.app)) return new SofiToolResult(SofiToolResult.Status.PARTIAL_SUCCESS, "inexact",
            c.t("Таймер на " + length + " запущен, но Android может дать сигнал с опозданием.",
                "The " + length + " timer is running, but Android may ring a little late.",
                length + "lik taymer ishga tushdi, lekin Android biroz kechikib chalishi mumkin."), null).with("id", timer.id);
        return SofiToolResult.success("timer_set", c.t("Таймер на " + length + " запущен.", "Timer set for " + length + ".",
            "Taymer " + length + "ga qo‘yildi.") + cancel).with("id", timer.id).with("seconds", seconds);
    }

    private static SofiToolResult cancelTimer(SofiToolContext c, JSONObject a) {
        if (SofiTimers.stopRinging(c.app)) return SofiToolResult.success("ring_stopped",
            c.t("Сигнал таймера выключен.", "Timer alarm stopped.", "Taymer signali o‘chirildi."));
        int running = SofiTimers.list(c.app).size();
        if (running == 0) return SofiToolResult.success("none", c.t("Запущенных таймеров нет.", "There are no running timers.",
            "Ishlayotgan taymer yo‘q."));
        int removed = SofiTimers.cancel(c.app, -1);
        if (removed < running) return new SofiToolResult(SofiToolResult.Status.PARTIAL_SUCCESS, "some_left",
            c.t("Отменила не все таймеры.", "Some timers could not be cancelled.", "Hamma taymerlar bekor qilinmadi."), null);
        return SofiToolResult.success("cancelled", running == 1
            ? c.t("Таймер отменён.", "Timer cancelled.", "Taymer bekor qilindi.")
            : c.t("Отменила таймеры: " + removed + ".", "Cancelled " + removed + " timers.", removed + " ta taymer bekor qilindi."))
            .with("count", removed);
    }

    private static SofiToolResult timerStatus(SofiToolContext c, JSONObject a) {
        List<SofiTimers.Timer> timers = SofiTimers.list(c.app);
        if (timers.isEmpty()) return SofiToolResult.success("none", c.t("Запущенных таймеров нет.", "There are no running timers.",
            "Ishlayotgan taymer yo‘q."));
        StringBuilder left = new StringBuilder();
        for (SofiTimers.Timer timer : timers) {
            if (left.length() > 0) left.append(", ");
            left.append(SofiMath.duration((int) Math.max(1, Math.round(timer.remainingMs() / 1000.0)), c.language));
        }
        return SofiToolResult.success("ok", c.t("Осталось " + left + ".", left + " left.", left + " qoldi.")).with("count", timers.size());
    }

    private static SofiToolResult cancelAlarm(SofiToolContext c, JSONObject a) throws Exception {
        AlarmManager manager = c.app.getSystemService(AlarmManager.class);
        AlarmManager.AlarmClockInfo before = manager == null ? null : manager.getNextAlarmClock();
        Intent intent = new Intent(AlarmClock.ACTION_DISMISS_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String clock = "";
        if (a.has("hour")) {
            int hour = a.getInt("hour"), minute = a.optInt("minute", 0);
            clock = String.format(Locale.ROOT, "%d:%02d", hour, minute);
            intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                .putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute).putExtra(AlarmClock.EXTRA_IS_PM, hour >= 12);
        } else {
            intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT);
        }
        if (!startClock(c, intent)) return noClock(c);
        for (int i = 0; manager != null && before != null && i < 25; i++) {
            SofiToolContext.pause(120);
            AlarmManager.AlarmClockInfo next = manager.getNextAlarmClock();
            if (next == null || next.getTriggerTime() != before.getTriggerTime())
                return SofiToolResult.success("alarm_off", c.t("Будильник " + clock + " выключен.", "Alarm " + clock + " turned off.",
                    clock + " budilnik o‘chirildi.").replace("  ", " "));
        }
        return SofiToolResult.unverified("sent_to_clock", c.t("Попросила «Часы» выключить будильник " + clock + ", но подтверждения нет. Проверь в приложении «Часы».",
            "I asked the Clock app to turn off the alarm " + clock + " but couldn't confirm it.",
            "«Soat» ilovasidan " + clock + " budilnikni o‘chirishni so‘radim, lekin tasdiq yo‘q.").replace("  ", " "));
    }

    private static SofiToolResult alarm(SofiToolContext c, JSONObject a) throws Exception {
        if (!a.has("hour")) return SofiToolResult.failed("missing_time", c.t("На какое время поставить будильник?",
            "What time should the alarm be for?", "Budilnikni soat nechaga qo‘yay?"));
        return scheduleAlarm(c, a.getInt("hour"), a.optInt("minute", 0), a.optString("label"), false);
    }

    private static SofiToolResult reminder(SofiToolContext c, JSONObject a) throws Exception {
        String text = a.getString("text").trim();
        int hour, minute;
        if (a.has("in_minutes")) {
            Calendar due = Calendar.getInstance();
            due.add(Calendar.MINUTE, a.getInt("in_minutes"));
            if (due.get(Calendar.SECOND) > 30) due.add(Calendar.MINUTE, 1);
            hour = due.get(Calendar.HOUR_OF_DAY);
            minute = due.get(Calendar.MINUTE);
        } else if (a.has("hour")) {
            hour = a.getInt("hour");
            minute = a.optInt("minute", 0);
        } else {
            return SofiToolResult.failed("missing_time", c.t("Когда напомнить?", "When should I remind you?", "Qachon eslatay?"));
        }
        SofiToolResult result = scheduleAlarm(c, hour, minute, text, true);
        if (result.acted()) SofiMemory.get(c.app).addReminder(text, hour, minute);
        return result.with("text", text);
    }

    private static SofiToolResult scheduleAlarm(SofiToolContext c, int hour, int minute, String label, boolean reminder) throws Exception {
        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (label != null && !label.isEmpty()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label.length() > 60 ? label.substring(0, 60) : label);
        if (!startClock(c, intent)) return noClock(c);
        String clock = String.format(Locale.ROOT, "%d:%02d", hour, minute);
        AlarmManager manager = c.app.getSystemService(AlarmManager.class);
        for (int i = 0; manager != null && i < 30; i++) {
            AlarmManager.AlarmClockInfo next = manager.getNextAlarmClock();
            if (next != null) {
                Calendar due = Calendar.getInstance();
                due.setTimeInMillis(next.getTriggerTime());
                long ahead = next.getTriggerTime() - System.currentTimeMillis();
                if (due.get(Calendar.HOUR_OF_DAY) == hour && due.get(Calendar.MINUTE) == minute && ahead > -60000 && ahead < 86460000L) {
                    return SofiToolResult.success("alarm_set", reminder
                        ? c.t("Напомню в " + clock + ": " + label + ".", "I'll remind you at " + clock + ": " + label + ".", clock + " da eslataman: " + label + ".")
                        : c.t("Будильник на " + clock + " установлен.", "Alarm set for " + clock + ".", "Budilnik " + clock + " ga qo‘yildi."))
                        .with("time", clock);
                }
            }
            SofiToolContext.pause(100);
        }
        return SofiToolResult.unverified("sent_to_clock", reminder
            ? c.t("Напоминание на " + clock + " передала в «Часы», но не вижу его среди ближайших будильников.",
                "I sent the " + clock + " reminder to the Clock app but can't see it among upcoming alarms.",
                clock + " dagi eslatma «Soat» ilovasiga yuborildi, lekin yaqin budilniklar orasida ko‘rinmayapti.")
            : c.t("Будильник на " + clock + " передала в «Часы», но не вижу его среди ближайших.",
                "I sent the " + clock + " alarm to the Clock app but can't see it among upcoming alarms.",
                clock + " dagi budilnik «Soat» ilovasiga yuborildi, lekin yaqin budilniklar orasida ko‘rinmayapti.")).with("time", clock);
    }

    private static boolean startClock(SofiToolContext c, Intent intent) throws Exception {
        try {
            c.onMain(() -> {
                if (c.activity != null && !c.activity.isDestroyed()) c.activity.startActivity(intent);
                else c.app.startActivity(intent);
                return null;
            }, 2000);
            return true;
        } catch (ActivityNotFoundException missing) {
            return false;
        }
    }

    private static SofiToolResult noClock(SofiToolContext c) {
        return SofiToolResult.failed("no_clock_app", c.t("Не нашла приложение «Часы».", "No Clock app is available.", "«Soat» ilovasi topilmadi."));
    }

    // ---- music ----

    private static SofiToolResult music(SofiToolContext c, JSONObject a) throws Exception {
        SofiLanguageEngine.Action action = SofiLanguageEngine.Action.valueOf(a.getString("action").toUpperCase(Locale.ROOT));
        String query = a.optString("query", "").trim();
        if (action == SofiLanguageEngine.Action.CURRENT) return current(c);
        MediaController before = YandexMusicController.player(c.app);
        String identityBefore = identity(before);
        // "Play some music" without a player session would only open the app; start real music instead.
        if (action == SofiLanguageEngine.Action.PLAY && query.isEmpty() && (before == null || identityBefore.trim().isEmpty()))
            action = SofiLanguageEngine.Action.RANDOM;
        SofiLanguageEngine.Command command = new SofiLanguageEngine.Command(action, query, a.optInt("number", 0), 1, "");
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> reply = new AtomicReference<>("");
        AtomicBoolean answered = new AtomicBoolean();
        c.onMain(() -> {
            YandexMusicController.execute(c.app, c.activity, command, text -> {
                if (answered.compareAndSet(false, true)) { reply.set(text == null ? "" : text); done.countDown(); }
            });
            return null;
        }, 3000);
        if (!done.await(30, TimeUnit.SECONDS)) return SofiToolResult.unverified("no_answer", c.t("Яндекс Музыка не ответила вовремя.",
            "Yandex Music didn't respond in time.", "Yandex Musiqa o‘z vaqtida javob bermadi."));
        String detail = reply.get();
        SofiToolContext.pause(300);
        MediaController after = YandexMusicController.player(c.app);
        boolean failed = detail.matches("(?s).*(?:не подтвердил|недоступ|не найден|не нашл|не удалось|не смогл|включи «|запусти трек).*");
        SofiToolResult failure = SofiToolResult.failed("music_failed", c.t(detail, "Yandex Music didn't confirm the command.",
            "Yandex Musiqa buyruqni tasdiqlamadi.")).with("detail", detail);
        switch (action) {
            case PAUSE: case STOP:
                if (state(after) == PlaybackState.STATE_PAUSED || state(after) == PlaybackState.STATE_STOPPED)
                    return SofiToolResult.success("paused", c.t("Музыка на паузе.", "Music paused.", "Musiqa to‘xtatildi.")).with("detail", detail);
                return failed ? failure : unverifiedMusic(c, detail);
            case NEXT: case PREVIOUS:
                if (after != null && !identity(after).isEmpty() && !identity(after).equals(identityBefore))
                    return playing(c, after, "switched").with("detail", detail);
                return failed ? failure : unverifiedMusic(c, detail);
            case PLAY: case RESUME: case TRACK: case RANDOM: case WAVE: case ARTIST: case ALBUM: case PLAYLIST:
            case GENRE: case MOOD: case PODCAST: case RESTART: case COLLECTION: case HISTORY: case OTHER:
                if (failed) return failure;
                if (state(after) == PlaybackState.STATE_PLAYING && !identity(after).isEmpty()) return playing(c, after, "playing").with("detail", detail);
                return unverifiedMusic(c, detail);
            default:
                return failed ? failure : unverifiedMusic(c, detail);
        }
    }

    private static SofiToolResult unverifiedMusic(SofiToolContext c, String detail) {
        return SofiToolResult.unverified("music_unconfirmed", c.t(detail.isEmpty() ? "Команду передала, подтверждения нет." : detail,
            "I sent the command to Yandex Music but couldn't confirm the result.",
            "Buyruq Yandex Musiqaga yuborildi, lekin natija tasdiqlanmadi.")).with("detail", detail);
    }

    private static SofiToolResult current(SofiToolContext c) {
        MediaController player = YandexMusicController.player(c.app);
        if (player == null || identity(player).isEmpty()) return SofiToolResult.failed("no_session",
            c.t("Сейчас ничего не играет.", "Nothing is playing right now.", "Hozir hech narsa ijro etilmayapti."));
        return playing(c, player, state(player) == PlaybackState.STATE_PLAYING ? "playing" : "paused");
    }

    private static SofiToolResult playing(SofiToolContext c, MediaController player, String code) {
        MediaMetadata meta = player.getMetadata();
        String title = meta == null ? "" : nonNull(meta.getString(MediaMetadata.METADATA_KEY_TITLE));
        String artist = meta == null ? "" : nonNull(meta.getString(MediaMetadata.METADATA_KEY_ARTIST));
        String song = "«" + title + "»" + (artist.isEmpty() ? "" : " — " + artist);
        String message = code.equals("paused")
            ? c.t("На паузе " + song + ".", "Paused: " + song + ".", "Pauzada: " + song + ".")
            : c.t("Играет " + song + ".", "Now playing " + song + ".", "Ijro etilmoqda: " + song + ".");
        return SofiToolResult.success(code, message).with("title", title).with("artist", artist);
    }

    private static int state(MediaController player) {
        PlaybackState state = player == null ? null : player.getPlaybackState();
        return state == null ? PlaybackState.STATE_NONE : state.getState();
    }

    private static String identity(MediaController player) {
        MediaMetadata meta = player == null ? null : player.getMetadata();
        if (meta == null) return "";
        return nonNull(meta.getString(MediaMetadata.METADATA_KEY_TITLE)) + "\n" + nonNull(meta.getString(MediaMetadata.METADATA_KEY_ARTIST));
    }

    private static String nonNull(String value) { return value == null ? "" : value.trim(); }

    private static String join(JSONArray values) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < values.length(); i++) text.append(i == 0 ? "" : ", ").append(values.optString(i));
        return text.toString();
    }
}
