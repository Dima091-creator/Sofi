package dev.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

public final class SofiWakeService extends Service implements RecognitionListener, SofiVoice.Callback {
    public interface Foreground {
        void wakeFromService();
        void refreshWake();
    }

    private static final String STOP = "dev.jarvis.sofi.WAKE_STOP";
    private static final String CHANNEL = "sofi_wake";
    private static final int NOTICE = 190;
    private static SofiWakeService instance;
    private static WeakReference<Foreground> frontend = new WeakReference<>(null);
    private static boolean heldByActivity;
    private Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private TextToSpeech voice;
    private boolean ttsReady;
    private boolean loading;
    private boolean active;
    private boolean busy;
    private boolean suspendedForFrontend;
    private String locale = DeviceCommand.RU;
    private String replyLocale = DeviceCommand.RU;
    private int failures;
    private long ignoreUntil;
    private int epoch;
    private final Runnable speechTimeout = this::endCommand;

    static void settings(Activity activity, String locale) {
        if (instance != null) {
            new AlertDialog.Builder(activity).setTitle("Фоновый режим колонки")
                .setMessage("Софи ждёт своё имя и принимает команды плеера. На разблокированном устройстве также доступны команды навигации.")
                .setNegativeButton("Закрыть", null).setPositiveButton("Остановить",
                    (dialog, item) -> activity.stopService(new Intent(activity, SofiWakeService.class))).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Фоновый режим колонки")
            .setMessage("Софи будет ждать своё имя, даже когда приложение свёрнуто. Для фоновых команд используется язык диктовки. Остановить режим можно здесь или в уведомлении.")
            .setNegativeButton("Отмена", null).setPositiveButton("Запустить", (dialog, item) -> {
                if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    SofiAssistantSettings.toast(activity, "Сначала разреши микрофон в настройках Софи.");
                    return;
                }
                try { activity.startForegroundService(new Intent(activity, SofiWakeService.class).putExtra("locale", locale)); }
                catch (RuntimeException unavailable) { SofiAssistantSettings.toast(activity, "Android не разрешил запуск микрофона."); }
            }).show();
    }

    public static void foreground(Foreground activity, boolean visible) {
        if (visible) frontend = new WeakReference<>(activity);
        else if (frontend.get() == activity) {
            frontend.clear();
            heldByActivity = false;
            if (instance != null) instance.hold(false);
        }
    }

    public static boolean activityPhase(boolean busy) {
        heldByActivity = busy;
        if (instance != null) instance.hold(busy);
        return instance != null;
    }

    private void hold(boolean held) {
        if (held) {
            suspendedForFrontend = true;
            if (busy) {
                SofiVoice.stop(this);
                if (voice != null) voice.stop();
                endCommand();
            }
            stopWake();
        } else {
            suspendedForFrontend = false;
            startWake();
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        String selected = intent.getStringExtra("locale");
        if (selected != null) locale = selected;
        if (active) return START_NOT_STICKY;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Софи в фоне", NotificationManager.IMPORTANCE_LOW));
        try {
            startForeground(NOTICE, notification("Жду имя «Софи»"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } catch (RuntimeException denied) {
            stopSelf();
            return START_NOT_STICKY;
        }
        active = true;
        suspendedForFrontend = heldByActivity;
        instance = this;
        SofiDiagnostics.restore(this);
        Foreground activity = frontend.get();
        if (activity != null) activity.refreshWake();
        startWake();
        return START_NOT_STICKY;
    }

    private Notification notification(String state) {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, SofiWakeService.class).setAction(STOP), flags);
        Intent opening = new Intent().setClassName(getPackageName(), "dev.jarvis.MainActivity");
        PendingIntent open = PendingIntent.getActivity(this, 0, opening, flags);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(0x7f010000).setContentTitle("Софи в фоне")
            .setContentText(state).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Остановить", stop).build()).build();
    }

    private void status(String text) {
        if (active) getSystemService(NotificationManager.class).notify(NOTICE, notification(text));
    }

    private void startWake() {
        if (!active || busy || suspendedForFrontend || speech != null || loading) return;
        if (model == null) {
            loading = true;
            StorageService.unpack(this, "vosk-model-small-ru-0.22", "wake", loaded -> {
                loading = false;
                if (!active) loaded.close();
                else { model = loaded; startWake(); }
            }, failure -> unavailable());
            return;
        }
        try {
            recognizer = WakePhrases.recognizer(model, 16000);
            speech = new SpeechService(recognizer, 16000);
            if (!speech.startListening(this)) throw new IllegalStateException("Cannot start wake listener");
        } catch (Exception | LinkageError failure) { unavailable(); }
    }

    private void unavailable() {
        loading = false;
        stopWake();
        if (++failures >= 3) {
            SofiDiagnostics.entry("Микрофон фонового режима недоступен");
            stopSelf();
        } else SofiAssistant.MAIN.postDelayed(this::startWake, 1200L * failures);
    }

    private void stopWake() {
        if (speech != null) {
            speech.cancel();
            speech.shutdown();
            speech = null;
        }
        if (recognizer != null) { recognizer.close(); recognizer = null; }
    }

    @Override public void onPartialResult(String result) {}

    @Override public void onResult(String result) {
        if (WakePhrases.accept(this, result, "text")) trigger();
    }
    @Override public void onFinalResult(String result) {}
    @Override public void onError(Exception failure) { if (active && !busy && !suspendedForFrontend) unavailable(); }
    @Override public void onTimeout() {}

    private void trigger() {
        if (!active || busy || suspendedForFrontend || SystemClock.elapsedRealtime() < ignoreUntil) return;
        failures = 0;
        stopWake();
        if (model != null) { model.close(); model = null; }
        Foreground screen = frontend.get();
        if (screen != null) {
            screen.wakeFromService();
            SofiAssistant.MAIN.postDelayed(this::startWake, 1200);
            return;
        }
        busy = true;
        epoch++;
        status("Слушаю команду");
        SofiVoice.startBackground(this, this, locale);
    }

    @Override public void localProcessing() { status("Распознаю команду"); }

    @Override public void localResult(List<String> words, String language) {
        int current = epoch;
        if (!busy || words.isEmpty()) { endCommand(); return; }
        replyLocale = SofiReplies.fullLocale(language);
        SofiAssistant.WORK.execute(() -> {
            SofiLanguageEngine.Command command;
            try {
                String text = SofiPersonalLexicon.get(this).resolve(words.get(0));
                DeviceCommand device = DeviceCommand.parse(text);
                if (device != null && device.kind.navigation != null) {
                    SofiAssistant.MAIN.post(() -> {
                        if (active && busy && epoch == current)
                            speak(SofiNavigation.perform(this, language, device.kind.navigation).message);
                    });
                    return;
                }
                command = SofiAssistant.analyze(this, text, YandexMusicController.hasContext(this));
            } catch (RuntimeException unavailable) { command = null; }
            SofiLanguageEngine.Command selected = command;
            SofiAssistant.MAIN.post(() -> {
                if (!active || !busy || epoch != current) return;
                if (selected == null || selected.confidence < 0.9 || selected.action == SofiLanguageEngine.Action.SUGGEST) {
                    speak(SofiReplies.pick(language, "Повтори команду навигации или плеера. Для других команд открой Софи.",
                        "Repeat the navigation or player command. Open Sofi for other requests.",
                        "Navigatsiya yoki pleyer buyrug‘ini takrorlang. Boshqa buyruqlar uchun Sofini oching."));
                    return;
                }
                SofiAssistant.MAIN.postDelayed(speechTimeout, 17000);
                YandexMusicController.execute(this, null, selected, reply -> {
                    SofiDiagnostics.entry("Фоновая команда · " + reply);
                    if (busy && epoch == current) speak(reply);
                });
            });
        });
    }

    @Override public void localError(String message) { if (busy) speak(message); }

    private void speak(String text) {
        SofiAssistant.MAIN.removeCallbacks(speechTimeout);
        status(text);
        SofiAssistant.MAIN.postDelayed(speechTimeout, 8500);
        if (voice == null) {
            voice = new TextToSpeech(getApplicationContext(), queued -> {
                if (!active || !busy || queued != TextToSpeech.SUCCESS) return;
                ttsReady = true;
                voice.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) { SofiAssistant.MAIN.post(SofiWakeService.this::endCommand); }
                    @Override public void onError(String id) { onDone(id); }
                });
                speakReady(text);
            });
        } else if (ttsReady) speakReady(text);
    }

    private void speakReady(String text) {
        voice.setLanguage(Locale.forLanguageTag(text.matches(".*[А-Яа-я].*") ? DeviceCommand.RU : replyLocale));
        if (voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, "wake-" + epoch) == TextToSpeech.ERROR) endCommand();
    }

    private void endCommand() {
        SofiAssistant.MAIN.removeCallbacks(speechTimeout);
        if (!busy) return;
        busy = false;
        if (voice != null && voice.isSpeaking()) voice.stop();
        ignoreUntil = SystemClock.elapsedRealtime() + 650;
        SofiAssistant.MAIN.postDelayed(() -> { status("Жду имя «Софи»"); startWake(); }, 700);
    }

    @Override public void onDestroy() {
        active = false;
        SofiAssistant.MAIN.removeCallbacks(speechTimeout);
        SofiVoice.stop(this);
        stopWake();
        if (model != null) model.close();
        if (voice != null) voice.shutdown();
        if (instance == this) instance = null;
        Foreground activity = frontend.get();
        if (activity != null) activity.refreshWake();
        super.onDestroy();
    }
}
