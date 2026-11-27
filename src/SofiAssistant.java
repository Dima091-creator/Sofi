package dev.jarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.EditText;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SofiAssistant {
    public interface Callback {
        void existingQuestion(String text, String language);
        void localCommandResult(String text, String result);
        void stopAssistant();
        void repeatAnswer();
    }

    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<Callback, Dialogue> DIALOGUES = new WeakHashMap<>();
    private static long musicContextUntil;

    private static final class Dialogue {
        int revision;
        String clarification;
        long interruptedUntil;
    }

    private SofiAssistant() {}

    public static void cancelPending(Callback callback) {
        Dialogue state = DIALOGUES.get(callback);
        if (state != null) { state.revision++; state.clarification = null; }
        YandexMusicController.cancelPending();
    }

    public static void interrupted(Callback callback) {
        DIALOGUES.computeIfAbsent(callback, key -> new Dialogue()).interruptedUntil =
            SystemClock.elapsedRealtime() + 120000;
    }

    public static String offlineMessage(String language) {
        if (DeviceCommand.UZ.equals(language)) return "Internet yo‘q. Qurilma buyruqlari ishlayveradi.";
        if (DeviceCommand.EN.equals(language)) return "No internet connection. Device commands still work.";
        return "Нет интернета. Команды устройства по-прежнему доступны.";
    }

    public static void handle(Activity activity, Callback callback, String original, String speechLanguage) {
        if (original == null || original.trim().isEmpty() || original.length() > 4000) {
            callback.existingQuestion(original, speechLanguage);
            return;
        }
        Dialogue state = DIALOGUES.computeIfAbsent(callback, key -> new Dialogue());
        int request = ++state.revision;
        String control = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(original));
        if (SofiTimers.ringing(activity) && control.matches("(?:остановись|хватит|стоп|выключи|отключи|stop|enough|turn (?:it )?off|" +
                "to'xta|to'xtat|bas|o'chir|yetadi)(?: (?:таймер|сигнал|timer|alarm|taymer\\p{L}*))?")) {
            SofiTimers.stopRinging(activity);
            String lang = SofiDictionary.language(activity, original, speechLanguage);
            SofiIdentity.forceLocale(lang);
            callback.localCommandResult(original, SofiReplies.pick(lang, "Сигнал таймера выключен.", "Timer alarm stopped.", "Taymer signali o‘chirildi."));
            return;
        }
        if (control.matches("остановись|хватит|стоп|замолчи|перестань говорить|stop speaking|be quiet|gapirma|to'xta|gapirishni to'xtat")) {
            callback.stopAssistant();
            return;
        }
        if (control.matches("повтори|повтори (?:последний )?ответ|repeat that|repeat (?:the |your )?(?:last )?answer|takrorla|javobni takrorla")) {
            callback.repeatAnswer();
            return;
        }
        if (SofiAgent.hasPending() && SofiAgent.answerPending(activity, callback, original)) return;
        Context app = activity.getApplicationContext();
        if (control.matches("продолжи|continue|davom ettir")) {
            boolean musicPaused = YandexMusicController.canResume(app);
            boolean speechInterrupted = SystemClock.elapsedRealtime() < state.interruptedUntil;
            if (speechInterrupted) {
                state.interruptedUntil = 0;
                if (musicPaused) {
                    callback.localCommandResult(original, speechLanguage.startsWith("uz") ?
                        "Musiqani davom ettiraymi yoki javobni takrorlaymi?" : speechLanguage.startsWith("en") ?
                        "Should I resume the music or repeat my answer?" : "Продолжить музыку или повторить ответ?");
                } else callback.repeatAnswer();
                return;
            }
            if (musicPaused) {
                execute(activity, callback, state, request, original, SofiLanguageEngine.Command.of(SofiLanguageEngine.Action.RESUME));
                return;
            }
        }
        boolean context = SystemClock.elapsedRealtime() < musicContextUntil || YandexMusicController.hasContext(app);
        boolean confirmation = state.clarification != null && SofiLanguageEngine.normalize(original)
            .matches("да|yes|ha|да запомни|yes remember|ha eslab qol");
        String previous = state.clarification;
        state.clarification = null;
        if (confirmation) {
            correction(activity, previous, "", saved -> callback.localCommandResult(original, "Исправление сохранено."));
            return;
        }
        WORK.execute(() -> {
            String text = original;
            try {
                if (original.length() < 161) text = SofiPersonalLexicon.get(app).resolve(original);
                long start = SystemClock.elapsedRealtimeNanos();
                String language = SofiDictionary.language(app, text, speechLanguage);
                String identity = SofiIdentity.answer(text, language);
                if (identity != null) {
                    MAIN.post(() -> {
                        if (!activity.isDestroyed() && state.revision == request) callback.localCommandResult(original, identity);
                    });
                    return;
                }
                boolean compound = SofiLocalPlanner.compound(app, text, context);
                SofiLanguageEngine.Command command = compound ? null : analyze(app, text, context);
                report(original, text, language, command, start, app);
                String resolved = text;
                MAIN.post(() -> {
                    if (activity.isDestroyed() || state.revision != request) return;
                    if (command == null) {
                        SofiAgent.handle(activity, callback, original, resolved, language, context,
                            () -> !activity.isDestroyed() && state.revision == request);
                        return;
                    }
                    if (command.confidence < 0.9) {
                        state.clarification = original;
                        String question = "Я услышала «" + original + "». Ты имел в виду «" + command.correction + "»?";
                        callback.localCommandResult(original, question);
                        if (activity.hasWindowFocus()) new AlertDialog.Builder(activity).setMessage(question)
                            .setPositiveButton("Выполнить", (dialog, which) -> execute(activity, callback, state, request, original, command))
                            .setNeutralButton("Исправить и запомнить", (dialog, which) ->
                                correction(activity, original, command.correction, saved -> {
                                    if (state.revision == request) handle(activity, callback, saved, language);
                                }))
                            .setNegativeButton("Отмена", null).show();
                        return;
                    }
                    execute(activity, callback, state, request, original, command);
                });
            } catch (RuntimeException failure) {
                android.util.Log.w("SofiAssistant", "Local analysis unavailable", failure);
                String fallback = text;
                MAIN.post(() -> {
                    if (!activity.isDestroyed() && state.revision == request) callback.existingQuestion(fallback, speechLanguage);
                });
            }
        });
    }

    private static void execute(Activity activity, Callback callback, Dialogue state, int request, String original,
                                SofiLanguageEngine.Command command) {
        if (command.action == SofiLanguageEngine.Action.SUGGEST) {
            callback.localCommandResult(original, "dislike".equals(command.parameter)
                ? "Скажи «следующий трек» или «поставь дизлайк»."
                : "like".equals(command.parameter) ? "Хочешь сохранить этот трек? Скажи «поставь лайк»."
                : "Хочешь послушать музыку? Могу включить её и поставить таймер сна.");
            return;
        }
        musicContextUntil = SystemClock.elapsedRealtime() + 180000;
        YandexMusicController.execute(activity, command, result -> {
            SofiDiagnostics.entry("Яндекс Музыка · " + result);
            if (!activity.isDestroyed() && state.revision == request) callback.localCommandResult(original, result);
        });
    }

    static SofiLanguageEngine.Command analyze(Context context, String text, boolean musicContext) {
        String normalized = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(text));
        if (normalized.isEmpty() || normalized.length() > 200) return null;
        if (SofiLanguageEngine.negative(normalized)) return null;
        DeviceCommand device = DeviceCommand.parse(text);
        if (device != null && device.kind.navigation != null) return null;
        if (!musicContext && normalized.matches("продолжи|continue|davom ettir")) return null;
        SofiLanguageEngine.Command rule = SofiLanguageEngine.extract(text, musicContext);
        if (rule != null && (rule.action == SofiLanguageEngine.Action.SUGGEST || rule.action == SofiLanguageEngine.Action.NEXT ||
            rule.action == SofiLanguageEngine.Action.CURRENT)) return rule;
        SofiLanguageEngine.Command exact = SofiDictionary.match(context, text, false);
        if (exact != null) {
            if (!musicContext && normalized.matches("следующую|предыдущую|нет другую|no another song|yo'q boshqa qo'shiq"))
                return null;
            return exact;
        }
        if (rule != null) return rule;
        if (device != null) return null;
        return SofiDictionary.match(context, text, true);
    }

    public static boolean legacyMusic(Activity activity, Callback callback, String original, String action, String title) {
        SofiLanguageEngine.Action mapped;
        if ("PLAY".equals(action)) mapped = title.isEmpty() ? SofiLanguageEngine.Action.PLAY : SofiLanguageEngine.Action.TRACK;
        else {
            try { mapped = SofiLanguageEngine.Action.valueOf(action); }
            catch (IllegalArgumentException unrelated) { return false; }
        }
        Dialogue state = DIALOGUES.computeIfAbsent(callback, key -> new Dialogue());
        execute(activity, callback, state, state.revision, original,
            new SofiLanguageEngine.Command(mapped, title, 0, 1, ""));
        return true;
    }

    private static void report(String original, String resolved, String language, SofiLanguageEngine.Command command,
                               long start, Context app) {
        if (!SofiDiagnostics.enabled()) return;
        double millis = (SystemClock.elapsedRealtimeNanos() - start) / 1e6;
        String details = original.equals(resolved) ? "" : " → " + resolved;
        if (command != null) {
            details += " · " + command.action + " " + command.parameter + " " + command.number +
                " · уверенность " + command.confidence + " · " + command.correction;
        } else {
            String word = SofiLanguageEngine.normalize(resolved).split(" ")[0];
            List<String> neighbors = SofiDictionary.neighbors(app, word, language);
            details += " · словарь " + neighbors;
        }
        SofiDiagnostics.entry("Язык " + language + " · «" + original + "»" + details + " · " +
            String.format(java.util.Locale.ROOT, "%.2f мс", millis));
    }

    private static void correction(Activity activity, String heard, String proposed, java.util.function.Consumer<String> confirm) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setText(proposed);
        input.setHint("Например, включи музыку");
        new AlertDialog.Builder(activity).setTitle("Твоя команда")
            .setMessage("Запомнить правильную фразу для «" + heard + "».")
            .setView(input).setNegativeButton("Отмена", null)
            .setPositiveButton("Запомнить", (dialog, button) -> {
                String corrected = input.getText().toString().trim();
                WORK.execute(() -> {
                    try {
                        SofiPersonalLexicon.get(activity).save(null, heard, corrected);
                        MAIN.post(() -> { if (!activity.isDestroyed()) confirm.accept(corrected); });
                    } catch (RuntimeException bad) {
                        MAIN.post(() -> SofiAssistantSettings.toast(activity, "Исправление не сохранено. Проверь обе фразы."));
                    }
                });
            }).show();
    }
}
