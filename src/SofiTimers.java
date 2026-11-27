package dev.jarvis;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Sofi's own countdown timers. Unlike timers handed to the Clock app they can be verified, listed,
 * cancelled by voice or from the notification, and stopped while ringing.
 */
public final class SofiTimers extends BroadcastReceiver {
    static final String FIRE = "dev.jarvis.sofi.TIMER_FIRE";
    static final String CANCEL = "dev.jarvis.sofi.TIMER_CANCEL";
    static final String STOP = "dev.jarvis.sofi.TIMER_STOP";
    private static final String COUNTDOWN_CHANNEL = "sofi_timer_countdown";
    private static final String RING_CHANNEL = "sofi_timer_ring_v1";
    private static final int RING_NOTIFICATION = 7400;
    private static final int COUNTDOWN_BASE = 7401;
    private static final long RING_MS = 120000;

    static final class Timer {
        final int id;
        final long end;
        final int seconds;
        final String label;
        Timer(int id, long end, int seconds, String label) { this.id = id; this.end = end; this.seconds = seconds; this.label = label; }
        long remainingMs() { return Math.max(0, end - System.currentTimeMillis()); }
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        int id = intent.getIntExtra("id", -1);
        if (FIRE.equals(action)) fire(context, id, intent.getStringExtra("label"));
        else if (CANCEL.equals(action)) cancel(context, id);
        else if (STOP.equals(action)) stopRinging(context);
    }

    // ---- public operations ----

    /** Schedules a timer; returns it only if Android confirms the pending alarm exists. */
    static synchronized Timer start(Context context, int seconds, String label) throws JSONException {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = prefs(app);
        int id = prefs.getInt("nextId", 1);
        long end = System.currentTimeMillis() + seconds * 1000L;
        Timer timer = new Timer(id, end, seconds, label == null ? "" : label.trim());
        AlarmManager manager = app.getSystemService(AlarmManager.class);
        if (manager == null) return null;
        PendingIntent fire = fireIntent(app, timer, PendingIntent.FLAG_UPDATE_CURRENT);
        boolean exact = android.os.Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms();
        if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, fire);
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, fire);
        List<Timer> timers = list(app);
        timers.add(timer);
        save(app, timers);
        prefs.edit().putInt("nextId", id >= 999 ? 1 : id + 1).apply();
        countdown(app, timer);
        boolean scheduled = fireIntent(app, timer, PendingIntent.FLAG_NO_CREATE) != null;
        return scheduled ? timer : null;
    }

    static boolean exact(Context context) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        return android.os.Build.VERSION.SDK_INT < 31 || (manager != null && manager.canScheduleExactAlarms());
    }

    static synchronized List<Timer> list(Context context) {
        List<Timer> timers = new ArrayList<>();
        try {
            JSONArray stored = new JSONArray(prefs(context).getString("timers", "[]"));
            long now = System.currentTimeMillis();
            for (int i = 0; i < stored.length(); i++) {
                JSONObject item = stored.getJSONObject(i);
                Timer timer = new Timer(item.getInt("id"), item.getLong("end"), item.getInt("seconds"), item.optString("label"));
                if (timer.end > now - 5000) timers.add(timer);
            }
        } catch (JSONException damaged) { /* start empty */ }
        return timers;
    }

    /** Cancels one timer (id) or all (id < 0). Returns how many were verified as removed. */
    static synchronized int cancel(Context context, int id) {
        Context app = context.getApplicationContext();
        List<Timer> timers = list(app);
        List<Timer> kept = new ArrayList<>();
        int removed = 0;
        AlarmManager manager = app.getSystemService(AlarmManager.class);
        NotificationManager notifications = app.getSystemService(NotificationManager.class);
        for (Timer timer : timers) {
            if (id >= 0 && timer.id != id) { kept.add(timer); continue; }
            PendingIntent fire = fireIntent(app, timer, PendingIntent.FLAG_NO_CREATE);
            if (fire != null) {
                if (manager != null) manager.cancel(fire);
                fire.cancel();
            }
            if (notifications != null) notifications.cancel(COUNTDOWN_BASE + timer.id);
            if (fireIntent(app, timer, PendingIntent.FLAG_NO_CREATE) == null) removed++;
            else kept.add(timer);
        }
        save(app, kept);
        return removed;
    }

    static boolean ringing(Context context) {
        return prefs(context).getLong("ringingUntil", 0) > System.currentTimeMillis();
    }

    static boolean stopRinging(Context context) {
        Context app = context.getApplicationContext();
        boolean was = ringing(app);
        prefs(app).edit().remove("ringingUntil").apply();
        NotificationManager notifications = app.getSystemService(NotificationManager.class);
        if (notifications != null) notifications.cancel(RING_NOTIFICATION);
        return was;
    }

    // ---- internals ----

    private static void fire(Context context, int id, String label) {
        Context app = context.getApplicationContext();
        List<Timer> timers = list(app);
        List<Timer> kept = new ArrayList<>();
        for (Timer timer : timers) if (timer.id != id) kept.add(timer);
        save(app, kept);
        NotificationManager notifications = app.getSystemService(NotificationManager.class);
        if (notifications == null) return;
        notifications.cancel(COUNTDOWN_BASE + id);
        channels(app, notifications);
        String title = label == null || label.isEmpty() ? "Таймер · Taymer · Timer" : label;
        Notification ring = new Notification.Builder(app, RING_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("Время вышло · Vaqt tugadi · Time's up")
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(true)
            .setTimeoutAfter(RING_MS)
            .setContentIntent(broadcast(app, STOP, 0))
            .setDeleteIntent(broadcast(app, STOP, 0))
            .addAction(new Notification.Action.Builder(null, "Стоп · To‘xtat · Stop", broadcast(app, STOP, 0)).build())
            .build();
        ring.flags |= Notification.FLAG_INSISTENT;
        prefs(app).edit().putLong("ringingUntil", System.currentTimeMillis() + RING_MS).apply();
        notifications.notify(RING_NOTIFICATION, ring);
    }

    private static void countdown(Context app, Timer timer) {
        NotificationManager notifications = app.getSystemService(NotificationManager.class);
        if (notifications == null) return;
        channels(app, notifications);
        Notification note = new Notification.Builder(app, COUNTDOWN_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(timer.label.isEmpty() ? "Таймер Sofi" : timer.label)
            .setContentText(SofiMath.duration(timer.seconds, "ru"))
            .setWhen(timer.end).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setTimeoutAfter(timer.seconds * 1000L + 2000)
            .addAction(new Notification.Action.Builder(null, "Отменить · Bekor qilish · Cancel",
                broadcast(app, CANCEL, timer.id)).build())
            .build();
        notifications.notify(COUNTDOWN_BASE + timer.id, note);
    }

    private static void channels(Context app, NotificationManager notifications) {
        if (notifications.getNotificationChannel(COUNTDOWN_CHANNEL) == null) {
            NotificationChannel quiet = new NotificationChannel(COUNTDOWN_CHANNEL, "Таймеры Sofi", NotificationManager.IMPORTANCE_LOW);
            quiet.setSound(null, null);
            notifications.createNotificationChannel(quiet);
        }
        if (notifications.getNotificationChannel(RING_CHANNEL) == null) {
            NotificationChannel ring = new NotificationChannel(RING_CHANNEL, "Сигнал таймера Sofi", NotificationManager.IMPORTANCE_HIGH);
            Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (sound == null) sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            ring.setSound(sound, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ring.enableVibration(true);
            ring.setBypassDnd(true);
            notifications.createNotificationChannel(ring);
        }
    }

    private static PendingIntent fireIntent(Context app, Timer timer, int flag) {
        Intent intent = new Intent(app, SofiTimers.class).setAction(FIRE).putExtra("id", timer.id).putExtra("label", timer.label);
        return PendingIntent.getBroadcast(app, 7000 + timer.id, intent, flag | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent broadcast(Context app, String action, int id) {
        Intent intent = new Intent(app, SofiTimers.class).setAction(action).putExtra("id", id);
        return PendingIntent.getBroadcast(app, (action.equals(CANCEL) ? 8000 : 9000) + id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void save(Context app, List<Timer> timers) {
        JSONArray stored = new JSONArray();
        try {
            for (Timer timer : timers) stored.put(new JSONObject().put("id", timer.id).put("end", timer.end)
                .put("seconds", timer.seconds).put("label", timer.label));
        } catch (JSONException impossible) { return; }
        prefs(app).edit().putString("timers", stored.toString()).commit();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("sofi_timers", Context.MODE_PRIVATE);
    }
}
