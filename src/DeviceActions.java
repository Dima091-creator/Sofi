package dev.jarvis;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.format.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class DeviceActions {
    private DeviceActions() {}

    public static String handle(Activity activity, String text) {
        DeviceCommand command = DeviceCommand.parse(text);
        if (command == null) return null;
        try {
            return execute(activity, command);
        } catch (ActivityNotFoundException | SecurityException | CameraAccessException | IllegalStateException ex) {
            return local(command, "Эта команда сейчас недоступна на устройстве.",
                "This command is unavailable on this device right now.",
                "Bu buyruq hozir qurilmada mavjud emas.");
        }
    }

    private static String execute(Activity activity, DeviceCommand command) throws CameraAccessException {
        if (command.kind.navigation != null)
            return SofiNavigation.perform(activity, command.language, command.kind.navigation).message;
        switch (command.kind) {
            case HELP:
                return local(command,
                    "Без интернета: время, дата, заряд, громкость, фонарик, таймер, будильник, камера, календарь, установленные приложения и настройки. Примеры: «Сделай потише», «Таймер на пять минут», «Открой настройки Wi-Fi».",
                    "Offline: time, date, battery, volume, flashlight, timer, alarm, camera, calendar, installed apps and settings. Try “Make it quieter”, “Set a five-minute timer” or “Open Wi-Fi settings”.",
                    "Internetsiz: vaqt, sana, zaryad, ovoz, chiroq, taymer, budilnik, kamera, taqvim, o‘rnatilgan ilovalar va sozlamalar. Masalan: «Ovozni pasaytir», «Besh daqiqaga taymer qo‘y», «Wi-Fi sozlamalarini och».");
            case TIME: {
                String clock = new SimpleDateFormat(DateFormat.is24HourFormat(activity) ? "HH:mm" : "h:mm a",
                    Locale.forLanguageTag(command.language)).format(new Date());
                return local(command, "Сейчас " + clock + ".", "It’s " + clock + ".", "Hozir soat " + clock + ".");
            }
            case DATE: {
                Locale locale = Locale.forLanguageTag(command.language);
                String date = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(new Date());
                return local(command, "Сегодня " + date + ".", "Today is " + date + ".", "Bugun " + date + ".");
            }
            case BATTERY: {
                BatteryManager battery = activity.getSystemService(BatteryManager.class);
                int charge = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                return charge >= 0 && charge <= 100
                    ? local(command, "Заряд батареи " + charge + "%.", "Battery is at " + charge + "%.", "Batareya zaryadi " + charge + " foiz.")
                    : local(command, "Уровень заряда недоступен.", "The battery level is unavailable.", "Zaryad darajasi mavjud emas.");
            }
            case SETTINGS: return open(activity, command, new Intent(Settings.ACTION_SETTINGS));
            case WIFI: return open(activity, command, new Intent(Settings.ACTION_WIFI_SETTINGS));
            case BLUETOOTH: return open(activity, command, new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            case SOUND: return open(activity, command, new Intent(Settings.ACTION_SOUND_SETTINGS));
            case DISPLAY: return open(activity, command, new Intent(Settings.ACTION_DISPLAY_SETTINGS));
            case MOBILE_NETWORK: return open(activity, command, new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            case AIRPLANE: return open(activity, command, new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS));
            case LOCATION: return open(activity, command, new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            case ACCESSIBILITY: return open(activity, command, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            case CLOCK: return open(activity, command, new Intent(AlarmClock.ACTION_SHOW_ALARMS));
            case CALENDAR:
                return open(activity, command, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR));
            case CAMERA: return open(activity, command, new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
            case FLASH_ON:
            case FLASH_OFF:
                return torch(activity, command, command.kind == DeviceCommand.Kind.FLASH_ON);
            case LOUDER:
            case QUIETER:
            case MUTE:
            case UNMUTE:
            case VOLUME:
                return volume(activity, command);
            case TIMER:
                if (command.value < 1) return local(command, "Скажи, на сколько секунд, минут или часов поставить таймер.",
                    "Say how many seconds, minutes or hours to set the timer for.",
                    "Taymerni necha soniya, daqiqa yoki soatga qo‘yishni ayting.");
                activity.startActivity(new Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, command.value)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
                return local(command, "Команда на запуск таймера отправлена.", "Timer request sent.", "Taymerni boshlash buyrug‘i yuborildi.");
            case ALARM:
                if (command.value < 0) return local(command, "Скажи время будильника, например «на семь тридцать».",
                    "Say the alarm time, for example “for seven thirty”.",
                    "Budilnik vaqtini ayting. Masalan: «soat yetti o‘ttizga».");
                activity.startActivity(new Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, command.value / 60)
                    .putExtra(AlarmClock.EXTRA_MINUTES, command.value % 60)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
                return local(command, "Команда на установку будильника отправлена.", "Alarm request sent.", "Budilnikni o‘rnatish buyrug‘i yuborildi.");
            case APP: return launchApp(activity, command);
            default: return open(activity, command, SofiDeviceTools.extraScreen(command.kind.name().toLowerCase(Locale.ROOT)));
        }
    }

    private static String torch(Activity activity, DeviceCommand command, boolean on) throws CameraAccessException {
        CameraManager manager = activity.getSystemService(CameraManager.class);
        if (manager == null) throw new IllegalStateException("Camera service unavailable");
        String torch = null;
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics camera = manager.getCameraCharacteristics(id);
            if (!Boolean.TRUE.equals(camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) continue;
            if (torch == null) torch = id;
            if (Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(camera.get(CameraCharacteristics.LENS_FACING))) {
                torch = id;
                break;
            }
        }
        if (torch == null) return local(command, "На устройстве нет фонарика.", "This device has no flashlight.", "Qurilmada chiroq yo‘q.");
        manager.setTorchMode(torch, on);
        return on ? local(command, "Фонарик включён.", "Flashlight on.", "Chiroq yoqildi.")
            : local(command, "Фонарик выключен.", "Flashlight off.", "Chiroq o‘chirildi.");
    }

    private static String volume(Activity activity, DeviceCommand command) {
        AudioManager audio = activity.getSystemService(AudioManager.class);
        if (audio == null || audio.isVolumeFixed()) throw new IllegalStateException("Volume unavailable");
        int stream = AudioManager.STREAM_MUSIC;
        int flags = AudioManager.FLAG_SHOW_UI;
        if (command.kind == DeviceCommand.Kind.VOLUME) {
            if (command.value < 0) return local(command, "Назови громкость от 0 до 100 процентов.",
                "Say a volume from zero to one hundred percent.", "Ovoz balandligini 0 dan 100 foizgacha ayting.");
            int max = audio.getStreamMaxVolume(stream);
            int level = Math.round(max * command.value / 100f);
            audio.setStreamVolume(stream, level, flags);
        } else {
            int direction;
            switch (command.kind) {
                case LOUDER: direction = AudioManager.ADJUST_RAISE; break;
                case QUIETER: direction = AudioManager.ADJUST_LOWER; break;
                case MUTE: direction = AudioManager.ADJUST_MUTE; break;
                case UNMUTE: direction = AudioManager.ADJUST_UNMUTE; break;
                default: throw new IllegalStateException("Unhandled volume change");
            }
            audio.adjustStreamVolume(stream, direction, flags);
        }
        return local(command, "Громкость изменена.", "Volume changed.", "Ovoz balandligi o‘zgartirildi.");
    }

    private static String launchApp(Activity activity, DeviceCommand command) {
        PackageManager manager = activity.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        String value = appName(command.name);
        String localized = DeviceCommand.UZ.equals(command.language) ? value.replaceFirst("ni$", "") : value;
        ComponentName match = null;
        for (ResolveInfo candidate : manager.queryIntentActivities(launcher, 0)) {
            String name = appName(candidate.loadLabel(manager).toString());
            if (!name.equals(value) && !name.equals(localized)) continue;
            ComponentName current = new ComponentName(candidate.activityInfo.packageName, candidate.activityInfo.name);
            if (match != null && !match.equals(current)) {
                return local(command, "Нашёл несколько приложений с таким именем.",
                    "Several apps match that name.", "Bu nomga bir nechta ilova mos keldi.");
            }
            match = current;
        }
        return match == null ? null : open(activity, command, launcher.setComponent(match));
    }

    private static String appName(String name) {
        return DeviceCommand.uzbekLatin(DeviceCommand.clean(name)).replaceAll("[ ']", "");
    }

    private static String open(Activity activity, DeviceCommand command, Intent intent) {
        activity.startActivity(intent);
        return local(command, "Открываю.", "Opening.", "Ochyapman.");
    }

    private static String local(DeviceCommand command, String ru, String en, String uz) {
        switch (command.language) {
            case DeviceCommand.EN: return en;
            case DeviceCommand.UZ: return uz;
            default: return ru;
        }
    }
}
