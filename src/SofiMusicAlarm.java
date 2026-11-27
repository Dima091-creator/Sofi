package dev.jarvis;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Calendar;

public final class SofiMusicAlarm extends BroadcastReceiver {
    static final int SLEEP = 611;
    static final int NIGHT = 612;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable pendingSleep;

    @Override public void onReceive(Context context, Intent event) {
        int alarm = event.getIntExtra("alarm", 0);
        if (alarm == SLEEP) finishSleep(context, event.getLongExtra("due", -1));
        if (alarm == NIGHT && SofiAssistantSettings.prefs(context).contains("nightVolumeMinute")) {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio != null && !audio.isVolumeFixed()) {
                int level = (int)Math.round(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.20);
                if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) > level)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0);
            }
            nextNight(context);
        }
    }

    static void sleep(Context app, int seconds) {
        cancel(app, SLEEP);
        long due = SystemClock.elapsedRealtime() + seconds * 1000L;
        SofiAssistantSettings.prefs(app).edit().putLong("sleepDue", due).apply();
        schedule(app, SLEEP, AlarmManager.ELAPSED_REALTIME_WAKEUP, due);
        pendingSleep = () -> finishSleep(app, due);
        MAIN.postDelayed(pendingSleep, seconds * 1000L);
    }

    private static void finishSleep(Context app, long due) {
        if (due <= 0 || SofiAssistantSettings.prefs(app).getLong("sleepDue", -1) != due) return;
        cancel(app, SLEEP);
        YandexMusicController.pauseForTimer(app);
    }

    static void nextNight(Context app) {
        int minutes = SofiAssistantSettings.prefs(app).getInt("nightVolumeMinute", -1);
        if (minutes < 0) { cancel(app, NIGHT); return; }
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, minutes / 60);
        next.set(Calendar.MINUTE, minutes % 60);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= System.currentTimeMillis()) next.add(Calendar.DAY_OF_MONTH, 1);
        schedule(app, NIGHT, AlarmManager.RTC_WAKEUP, next.getTimeInMillis());
    }

    static void cancel(Context context, int alarm) {
        if (alarm == SLEEP) {
            SofiAssistantSettings.prefs(context).edit().remove("sleepDue").apply();
            if (pendingSleep != null) MAIN.removeCallbacks(pendingSleep);
            pendingSleep = null;
        }
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (manager != null) manager.cancel(intent(context, alarm, 0));
    }

    private static void schedule(Context context, int alarm, int type, long time) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (manager == null) throw new IllegalStateException("Alarm service unavailable");
        PendingIntent pending = intent(context, alarm, time);
        if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) {
            try { manager.setExactAndAllowWhileIdle(type, time, pending); return; }
            catch (SecurityException permissionChanged) { /* use the inexact alarm */ }
        }
        manager.setAndAllowWhileIdle(type, time, pending);
    }

    private static PendingIntent intent(Context context, int alarm, long due) {
        return PendingIntent.getBroadcast(context, alarm, new Intent(context, SofiMusicAlarm.class)
            .putExtra("alarm", alarm).putExtra("due", due),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
