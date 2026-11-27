package dev.jarvis;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/**
 * Sofi's agent: understands a request, plans tool calls, executes them through {@link SofiTools}, checks
 * their structured results and answers truthfully. Simple commands are planned on the device without any
 * cloud request; the cloud model (any {@link SofiLlm}) is used for everything else while online, with a hard
 * budget per command. If the connection drops mid-way, the rest is finished locally without repeating actions.
 */
public final class SofiAgent {
    /** Implemented by MainActivity: {provider name, API key} of the configured free cloud account, or null. */
    public interface Credentials { String[] agentCredentials(); }

    static final int MAX_MODEL_CALLS = 3;
    private static final long PENDING_MS = 60000;
    private static final Set<String> INFORMATION = new HashSet<>(Arrays.asList(
        "get_datetime", "get_battery", "calculate", "web_search", "recall", "note_list", "help"));
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Pending pending;
    /** Tests can inject a model; production builds one from the stored key. */
    static volatile SofiLlm testModel;

    private SofiAgent() {}

    static final class Pending {
        final String tool;
        final JSONObject args;
        final String language;
        final long until;
        final List<SofiLocalPlanner.Step> steps; // a corrected command waiting for "yes" ("did you mean ...?")
        Pending(String tool, JSONObject args, String language) {
            this.tool = tool; this.args = args; this.language = language; this.until = SystemClock.elapsedRealtime() + PENDING_MS;
            this.steps = null;
        }
        Pending(List<SofiLocalPlanner.Step> steps, String language) {
            this.tool = "corrected"; this.args = new JSONObject(); this.language = language;
            this.until = SystemClock.elapsedRealtime() + PENDING_MS; this.steps = steps;
        }
    }

    /** Actions executed while handling one command; used to avoid repeating them on retries or fallback. */
    static final class Ledger {
        final List<String> tools = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        final List<SofiToolResult> results = new ArrayList<>();

        SofiToolResult previous(String tool, JSONObject args) {
            int at = keys.indexOf(tool + " " + args);
            return at < 0 ? null : results.get(at);
        }

        void add(String tool, JSONObject args, SofiToolResult result) {
            tools.add(tool);
            keys.add(tool + " " + args);
            results.add(result);
        }

        boolean used(String tool) {
            for (int i = 0; i < tools.size(); i++) if (tools.get(i).equals(tool) && results.get(i).acted()) return true;
            return false;
        }

        boolean acted() {
            for (int i = 0; i < results.size(); i++) if (results.get(i).acted() && !INFORMATION.contains(tools.get(i))) return true;
            return false;
        }

        String summary() {
            StringBuilder text = new StringBuilder();
            for (SofiToolResult result : results) {
                if (result.message.isEmpty() || text.indexOf(result.message) >= 0) continue;
                text.append(text.length() == 0 ? "" : " ").append(result.message);
            }
            return text.toString();
        }

        SofiEvents.Emotion emotion() {
            boolean failed = false, ok = false;
            for (SofiToolResult result : results) {
                if (result.status == SofiToolResult.Status.FAILED) failed = true;
                if (result.status == SofiToolResult.Status.SUCCESS) ok = true;
            }
            return failed ? SofiEvents.Emotion.SORRY : ok ? SofiEvents.Emotion.HAPPY : SofiEvents.Emotion.NEUTRAL;
        }
    }

    static final class Outcome {
        final String text;
        final String language;
        final boolean legacy; // hand the request to the existing chat path
        final Ledger ledger;
        final String route;
        Outcome(String text, String language, boolean legacy, Ledger ledger, String route) {
            this.text = text; this.language = language; this.legacy = legacy; this.ledger = ledger; this.route = route;
        }
    }

    // ---- entry points from SofiAssistant (main thread) ----

    static boolean hasPending() {
        Pending current = pending;
        if (current != null && SystemClock.elapsedRealtime() > current.until) pending = null;
        return pending != null;
    }

    /** Handles "yes"/"no" after a confirmation question. Returns false when the phrase is a new request. */
    static boolean answerPending(Activity activity, SofiAssistant.Callback callback, String original) {
        Pending current = pending;
        if (current == null || SystemClock.elapsedRealtime() > current.until) { pending = null; return false; }
        pending = null;
        if (SofiReplies.no(original)) {
            deliver(activity, callback, original, SofiReplies.cancelled(current.language), current.language, () -> true);
            return true;
        }
        if (!SofiReplies.yes(original)) return false;
        Context app = activity.getApplicationContext();
        if (current.steps != null) {
            WORK.execute(() -> {
                Ledger ledger = new Ledger();
                runSteps(app, activity, current.steps, current.language, SofiVoice.online(app), ledger, () -> true);
                SofiEvents.emotion(ledger.emotion());
                android.util.Log.i("SofiAgent", "local confirmed " + current.steps.size() + " lang=" + current.language + trace(ledger));
                deliver(activity, callback, original, ledger.summary(), current.language, () -> true);
            });
            return true;
        }
        WORK.execute(() -> {
            SofiEvents.state(SofiEvents.State.ACTING, current.tool);
            SofiToolContext context = new SofiToolContext(activity, app, current.language, SofiVoice.online(app), null);
            SofiToolResult result = SofiTools.execute(context, current.tool, current.args, true);
            SofiEvents.emotion(result.status == SofiToolResult.Status.SUCCESS ? SofiEvents.Emotion.HAPPY : SofiEvents.Emotion.SORRY);
            deliver(activity, callback, original, result.message, current.language, () -> true);
        });
        return true;
    }

    static void handle(Activity activity, SofiAssistant.Callback callback, String original, String text, String language,
                       boolean musicContext, BooleanSupplier current) {
        String[] credentials = null;
        if (callback instanceof Credentials) {
            try { credentials = ((Credentials) callback).agentCredentials(); }
            catch (RuntimeException unavailable) { SofiDiagnostics.entry("Агент · ключ недоступен"); }
        }
        Context app = activity.getApplicationContext();
        String[] keys = credentials;
        WORK.execute(() -> {
            long started = SystemClock.elapsedRealtime();
            Outcome outcome;
            try {
                SofiLlm model = testModel != null ? testModel : keys == null || keys.length < 2 ? null : SofiLlm.create(app, keys[0], keys[1]);
                outcome = process(app, activity, text, language, musicContext, model, SofiVoice.online(app), current);
            } catch (RuntimeException failure) {
                android.util.Log.w("SofiAgent", "Agent failed", failure);
                outcome = new Outcome("", language, true, new Ledger(), "error");
            }
            SofiDiagnostics.entry("Агент · " + outcome.route + " · " + outcome.ledger.results + " · " + (SystemClock.elapsedRealtime() - started) + " мс");
            String trace = trace(outcome.ledger);
            // Route, tool names and statuses only: no user text or arguments in the system log.
            android.util.Log.i("SofiAgent", outcome.route.replaceAll("[^\\p{L}\\p{N} .:/_-]", "") + " lang=" + outcome.language
                + " ms=" + (SystemClock.elapsedRealtime() - started) + trace);
            if (!current.getAsBoolean()) return;
            if (outcome.legacy) {
                String question = text;
                MAIN.post(() -> { if (!activity.isDestroyed() && current.getAsBoolean()) callback.existingQuestion(question, language); });
                return;
            }
            SofiEvents.emotion(outcome.ledger.emotion());
            deliver(activity, callback, original, outcome.text, outcome.language, current);
        });
    }

    private static String trace(Ledger ledger) {
        StringBuilder trace = new StringBuilder();
        for (int i = 0; i < ledger.tools.size(); i++)
            trace.append(' ').append(ledger.tools.get(i)).append('=').append(ledger.results.get(i).status)
                .append('/').append(ledger.results.get(i).code);
        return trace.toString();
    }

    private static void deliver(Activity activity, SofiAssistant.Callback callback, String original, String text, String language,
                                BooleanSupplier current) {
        MAIN.post(() -> {
            if (activity.isDestroyed() || !current.getAsBoolean()) return;
            SofiIdentity.forceLocale(SofiReplies.fullLocale(language));
            callback.localCommandResult(original, text);
        });
    }

    // ---- planning and execution (worker thread, testable without UI) ----

    static Outcome process(Context app, Activity activity, String text, String language, boolean musicContext,
                           SofiLlm model, boolean online, BooleanSupplier current) {
        String lang = SofiReplies.shortLanguage(language);
        SofiEvents.online(online);
        Ledger ledger = new Ledger();
        SofiLocalPlanner.Plan local = SofiLocalPlanner.plan(app, text, musicContext);
        if (local.complete()) {
            runSteps(app, activity, local.steps, lang, online, ledger, current);
            return new Outcome(ledger.summary(), lang, false, ledger, "local " + local.steps.size());
        }
        if (lang.equals("uz")) {
            // Misrecognized Uzbek command: retry with the nearest command words; ask when the correction is uncertain.
            SofiUzbekCommands.Correction fix = SofiUzbekCommands.correct(text);
            SofiLocalPlanner.Plan fixed = fix == null ? null : SofiLocalPlanner.plan(app, fix.text, musicContext);
            if (fixed != null && fixed.complete() && fixed.steps.size() >= local.steps.size()) {
                SofiDiagnostics.entry("Агент · исправление " + fix.changes + (fix.strong ? "" : " · спрошу"));
                if (fix.strong) {
                    runSteps(app, activity, fixed.steps, lang, online, ledger, current);
                    return new Outcome(ledger.summary(), lang, false, ledger, "local fixed " + fixed.steps.size());
                }
                pending = new Pending(fixed.steps, lang);
                return new Outcome(SofiReplies.didYouMean(lang, fix.text), lang, false, ledger, "local ask " + fixed.steps.size());
            }
        }
        if (local.steps.isEmpty()) {
            DeviceCommand device = DeviceCommand.parse(text);
            if (device != null && device.kind == DeviceCommand.Kind.TIMER && device.value < 1)
                return new Outcome(SofiReplies.pick(lang, "На сколько поставить таймер? Скажите, например: таймер на пять минут.",
                    "How long should the timer be? For example: a timer for five minutes.",
                    "Taymerni qancha vaqtga qo'yay? Masalan: besh daqiqaga taymer qo'y."), lang, false, ledger, "local ask duration");
        }
        String talk = SofiReplies.smallTalk(text, lang);
        if (talk != null) return new Outcome(talk, lang, false, ledger, "small talk");
        boolean cloudLost = false, timedOut = false;
        if (online && model != null) {
            try {
                String answer = cloud(app, activity, text, lang, model, ledger, current);
                return new Outcome(answer, replyLanguage(app, answer, lang), false, ledger, "cloud " + model.name() + " · " + model.requests + " запр.");
            } catch (IOException network) {
                cloudLost = true;
                timedOut = network instanceof java.net.SocketTimeoutException;
                online = app != null && SofiVoice.online(app);
                SofiEvents.online(online);
                SofiDiagnostics.entry("Агент · облако недоступно: " + network.getClass().getSimpleName() + " · локальная обработка");
            } catch (SofiLlm.ProviderException failure) {
                SofiDiagnostics.entry("Агент · " + model.name() + " · " + failure.getMessage());
                if (!ledger.acted()) return new Outcome("", lang, true, ledger, "legacy after " + failure.status);
                SofiEvents.state(SofiEvents.State.ERROR, failure.getMessage());
                return new Outcome(ledger.summary() + " " + SofiReplies.cloudFailedAfterActions(lang), lang, false, ledger, "cloud failed");
            }
        }
        if (!local.steps.isEmpty()) {
            List<SofiLocalPlanner.Step> remaining = new ArrayList<>();
            for (SofiLocalPlanner.Step step : local.steps) if (!ledger.used(step.tool)) remaining.add(step);
            runSteps(app, activity, remaining, lang, online, ledger, current);
            String answer = ledger.summary();
            if (!local.unknown.isEmpty()) answer += " " + (online && model != null ? "" : SofiReplies.partlyOffline(lang, local.unknown));
            if (cloudLost) answer = SofiReplies.cloudStopped(lang) + " " + answer;
            return new Outcome(answer.trim(), lang, false, ledger, "local partial");
        }
        if (ledger.acted()) return new Outcome(SofiReplies.cloudStopped(lang) + " " + ledger.summary(), lang, false, ledger, "cloud lost");
        if (timedOut) return new Outcome(SofiReplies.cloudTimeout(lang), lang, false, ledger, "cloud timeout");
        if (!online) return new Outcome(SofiReplies.needsInternet(lang), lang, false, ledger, "offline");
        return new Outcome("", lang, true, ledger, "legacy");
    }

    private static void runSteps(Context app, Activity activity, List<SofiLocalPlanner.Step> steps, String lang, boolean online,
                                 Ledger ledger, BooleanSupplier current) {
        SofiToolContext context = new SofiToolContext(activity, app, lang, online, null);
        for (SofiLocalPlanner.Step step : steps) {
            if (!current.getAsBoolean()) return;
            SofiEvents.state(SofiEvents.State.ACTING, step.tool);
            SofiToolResult result = SofiTools.execute(context, step.tool, step.args, false);
            if (result.status == SofiToolResult.Status.REQUIRES_CONFIRMATION) pending = new Pending(step.tool, step.args, lang);
            ledger.add(step.tool, step.args, result);
            if (result.status == SofiToolResult.Status.REQUIRES_CONFIRMATION) return;
        }
    }

    private static String cloud(Context app, Activity activity, String text, String lang, SofiLlm model, Ledger ledger,
                                BooleanSupplier current) throws IOException, SofiLlm.ProviderException {
        SofiEvents.state(SofiEvents.State.THINKING, model.name());
        SofiToolContext context = new SofiToolContext(activity, app, lang, true, model);
        String system = systemPrompt(app, lang);
        List<SofiLlm.Message> messages = history(app);
        messages.add(SofiLlm.Message.user(text));
        List<SofiTool> tools = SofiTools.available(true);
        for (int round = 0; round < MAX_MODEL_CALLS; round++) {
            if (!current.getAsBoolean()) return ledger.summary();
            SofiLlm.Reply reply = model.complete(system, messages, tools);
            if (reply.calls.isEmpty()) return reply.text.isEmpty() ? ledger.summary() : reply.text;
            messages.add(SofiLlm.Message.model(reply));
            List<JSONObject> outputs = new ArrayList<>();
            boolean onlyVerifiedActions = true;
            boolean waiting = false;
            for (SofiLlm.Call original : reply.calls) {
                String quote = original.args.optString(QUOTE, "");
                JSONObject args;
                try { args = new JSONObject(original.args.toString()); } catch (org.json.JSONException impossible) { args = new JSONObject(); }
                args.remove(QUOTE);
                SofiLlm.Call call = new SofiLlm.Call(original.id, original.name, args);
                SofiToolResult result = ledger.previous(call.name, call.args);
                JSONObject output;
                if (result != null) {
                    output = result.toJson();
                    try { output.put("note", "Already executed earlier in this request. Do not repeat it."); } catch (org.json.JSONException ignored) { }
                } else if (waiting) {
                    result = SofiToolResult.failed("skipped", "");
                    output = result.toJson();
                    try { output.put("note", "Not executed: waiting for the user's confirmation of an earlier step."); } catch (org.json.JSONException ignored) { }
                } else if (!requested(call.name, text, quote)) {
                    // Safety net against hallucinated actions (seen live: a pure question triggered set_volume).
                    result = SofiToolResult.failed("not_requested", "");
                    ledger.add(call.name, call.args, result);
                    output = result.toJson();
                    try { output.put("note", "The latest user message did not ask for this action. Do not call it; just answer."); }
                    catch (org.json.JSONException ignored) { }
                    SofiDiagnostics.entry("Агент · отклонён непрошенный вызов " + call.name);
                } else {
                    if (!current.getAsBoolean()) return ledger.summary();
                    SofiEvents.state(SofiEvents.State.ACTING, call.name);
                    result = SofiTools.execute(context, call.name, call.args, false);
                    ledger.add(call.name, call.args, result);
                    if (result.status == SofiToolResult.Status.REQUIRES_CONFIRMATION) {
                        pending = new Pending(call.name, call.args, lang);
                        waiting = true;
                    }
                    output = result.toJson();
                }
                if (result.status != SofiToolResult.Status.SUCCESS || INFORMATION.contains(call.name)) onlyVerifiedActions = false;
                outputs.add(output);
            }
            messages.add(SofiLlm.Message.tool(reply.calls, outputs));
            // The model already answered in text and every action it asked for is verified: no extra cloud call.
            // Without text the request may still contain a question (e.g. "louder and what's the capital..."), so ask again.
            if ((onlyVerifiedActions && !reply.text.isEmpty()) || waiting || round == MAX_MODEL_CALLS - 1) {
                String summary = ledger.summary();
                return reply.text.isEmpty() || waiting ? summary : (reply.text + " " + summary).trim();
            }
            SofiEvents.state(SofiEvents.State.THINKING, model.name());
        }
        return ledger.summary();
    }

    private static final java.util.Map<String, java.util.regex.Pattern> HINTS = new java.util.HashMap<>();

    private static void hint(String regex, String... tools) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(regex);
        for (String tool : tools) HINTS.put(tool, pattern);
    }

    static {
        hint("громк|звук|тиш|громч|слыш|оглох|volume|loud|quiet|sound|hear|mute|ovoz|tovush|baland|past|eshit|jim", "set_volume");
        hint("фонар|свет|вспыш|темн|torch|flash|light|dark|chiroq|fonar|yorug|qorong", "flashlight");
        hint("музык|песн|трек|плейлист|альбом|исполнит|пауз|следующ|предыдущ|включ|постав|игра|лайк|дизлайк|волн|" +
            "music|song|track|playlist|album|artist|play|pause|resume|skip|next|previous|like|wave|" +
            "musiqa|muzika|qo'shiq|kuy|trek|qo'y|ijro|keyingi|oldingi|pauza|yoq|chal", "music");
        hint("откр|запуст|покаж|зайд|перейд|настройк|камер|календар|будильник|включ|вруб|блют|вайф|wi fi|" +
            "open|launch|start|show|settings|camera|calendar|alarm|enable|turn on|bluetooth|wifi|" +
            "och|ishga|ko'rsat|sozlama|kamera|taqvim|budilnik|yoq|kirit", "open_app", "open_screen");
        hint("таймер|будильн|напомн|разбуд|засеки|через|минут|секунд|час|timer|alarm|remind|wake|minute|second|hour|" +
            "taymer|tayma|taimer|budilnik|eslat|uyg'ot|daqiqa|minut|soniya|soat|keyin", "set_timer", "set_alarm", "set_reminder");
        hint("таймер|будильн|сигнал|отмен|отключ|выключ|стоп|timer|alarm|cancel|stop|turn off|taymer|tayma|budilnik|bekor|o'chir|to'xtat",
            "cancel_timer", "cancel_alarm");
        hint("удал|забуд|очист|стер|сотр|delete|forget|clear|remove|erase|o'chir|unut|tozala", "forget", "note_delete");
        hint("запиш|записа|заметк|note|write|jot|yoz|qayd", "note_add");
    }

    static final String QUOTE = "request_quote";

    /** Device-changing tools must quote the words of the latest message that ask for them. */
    static boolean needsQuote(String tool) { return HINTS.containsKey(tool); }

    static boolean requested(String tool, String text) { return requested(tool, text, ""); }

    /**
     * A device-changing call runs if the current message mentions its domain, or if the model quoted words that
     * really are in the current message (speech recognition may garble the keywords, so the quote is checked
     * fuzzily). Actions recalled from earlier turns quote other text and are refused.
     */
    static boolean requested(String tool, String text, String quote) {
        java.util.regex.Pattern hint = HINTS.get(tool);
        if (hint == null) return true;
        String plain = SofiLanguageEngine.normalize(text);
        if (hint.matcher(plain).find() || hint.matcher(DeviceCommand.uzbekLatin(plain)).find()) return true;
        return quoted(quote, text);
    }

    static boolean quoted(String quote, String text) {
        List<String> wanted = tokens(quote), said = tokens(text);
        if (wanted.isEmpty() || said.isEmpty()) return false;
        int found = 0;
        for (String word : wanted) for (String heard : said) {
            if (word.equals(heard) || (word.length() >= 4 && SofiLanguageEngine.distance(word, heard) <= 1)) { found++; break; }
        }
        return found * 10 >= wanted.size() * 7;
    }

    private static List<String> tokens(String text) {
        List<String> words = new ArrayList<>();
        if (text == null) return words;
        for (String word : DeviceCommand.uzbekLatin(SofiLanguageEngine.normalize(text)).replace("'", "").split(" "))
            if (word.length() >= 2) words.add(word);
        return words;
    }

    static String systemPrompt(Context app, String lang) {
        String base = "You are Sofi, a voice assistant that runs on the user's Android tablet and acts through tools.\n" +
            "Language: reply in the language of the user's latest message (detected: " + SofiReplies.pick(lang, "Russian", "English", "Uzbek") +
            "). Write Uzbek in Latin script. The input comes from speech recognition and may contain phonetic errors, " +
            "mixed Uzbek/Russian/English words and Cyrillic or Latin spelling; infer the intended meaning.\n" +
            "Replies are spoken aloud: 1-3 short sentences, no markdown, no lists, no URLs.\n" +
            "Tools: call tools to act on the device or get facts; for several requests in one message call all needed tools in the user's order. " +
            "Act only on the user's LATEST message: earlier messages are context and their actions were already done; " +
            "a plain question must never change the device. " +
            "Each result has status SUCCESS, FAILED, PARTIAL_SUCCESS, REQUIRES_CONFIRMATION or UNVERIFIED. Say an action was done only for SUCCESS. " +
            "For UNVERIFIED say it was requested but could not be confirmed. For FAILED say briefly what failed and why. " +
            "For REQUIRES_CONFIRMATION ask the user to answer yes or no and do nothing else. Never repeat a tool call that already returned a result. " +
            "Never invent device state, times, track names or facts; use web_search for news, weather, prices, schedules and anything that may have changed. " +
            "Use remember only when the user asks you to remember something or states a lasting personal preference; never store secrets.";
        StringBuilder prompt = new StringBuilder(SofiIdentity.prompt(base));
        SimpleDateFormat clock = new SimpleDateFormat("yyyy-MM-dd EEEE HH:mm", Locale.ENGLISH);
        prompt.append("\nNow: ").append(clock.format(new Date())).append(' ').append(TimeZone.getDefault().getID()).append('.');
        String facts = app == null ? "" : SofiMemory.get(app).promptFacts();
        if (!facts.isEmpty()) prompt.append("\nWhat you remember about the user (use it to personalise answers; don't recite it unprompted):\n").append(facts);
        return prompt.toString();
    }

    private static List<SofiLlm.Message> history(Context app) {
        List<SofiLlm.Message> messages = new ArrayList<>();
        if (app == null) return messages;
        for (String[] turn : SofiConversationStore.load(app)) {
            if (turn[0].isEmpty() || turn[1].isEmpty()) continue;
            messages.add(SofiLlm.Message.user(turn[0].length() > 600 ? turn[0].substring(0, 600) : turn[0]));
            messages.add(SofiLlm.Message.model(turn[1].length() > 900 ? turn[1].substring(0, 900) : turn[1]));
        }
        return messages;
    }

    /** Language for speaking the model's reply: Cyrillic means Russian, otherwise keep the request language. */
    static String replyLanguage(Context app, String reply, String requested) {
        if (reply.matches("(?s).*[а-яА-ЯёЁ].*")) return "ru";
        if (!requested.equals("ru")) return requested;
        if (reply.matches("(?s).*(?:o‘|g‘|o'|g'|\\b(?:va|uchun|bilan|emas|qiling|bo‘ladi|hozir)\\b).*")) return "uz";
        return reply.matches("(?s).*[a-zA-Z].*") ? "en" : requested;
    }
}
