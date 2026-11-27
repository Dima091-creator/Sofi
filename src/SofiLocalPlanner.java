package dev.jarvis;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Offline understanding: turns a phrase in Uzbek, Russian or English into calls of the shared tool
 * registry without any network request. Compound phrases are split on connectors ("и потом", "and then",
 * "va", "keyin") and on the Uzbek converb "-ib" ("ovozni pasaytirib musiqa qo'y").
 */
final class SofiLocalPlanner {
    static final class Step {
        final String tool;
        final JSONObject args;
        final String text;
        Step(String tool, JSONObject args, String text) { this.tool = tool; this.args = args; this.text = text; }
        @Override public String toString() { return tool + args; }
    }

    static final class Plan {
        final List<Step> steps = new ArrayList<>();
        final List<String> unknown = new ArrayList<>();
        boolean complete() { return unknown.isEmpty() && !steps.isEmpty(); }
        @Override public String toString() { return steps + (unknown.isEmpty() ? "" : " unknown " + unknown); }
    }

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern CONNECTOR = Pattern.compile(
        "\\s*[,;]\\s*(?:(?:а|и|and|va)\\s+)?(?:(?:потом|затем|после этого|then|after that|keyin|so'ng|undan keyin)\\s+)?" +
            "|\\s+(?:и потом|а потом|и затем|а затем|после этого|потом|затем|and then|then|after that|undan keyin|keyin esa|keyin|so['‘’ʻ]ng|va|and|и)\\s+", FLAGS);
    private static final Pattern CONVERB = Pattern.compile("^(.*?[\\p{L}']{2,})(?:ib|иб),? (.+)$", FLAGS);
    private static final Pattern CONVERB_END = Pattern.compile("^(.*[\\p{L}']{2,})(?:ib|иб)$", FLAGS);
    private static final Pattern A_BIT = Pattern.compile("(?:^| )(?:немного|немножко|чуть|чуть-чуть|слегка|a bit|a little|slightly|biroz|sal|ozgina|picha)(?: |$)", FLAGS);
    private static final Pattern A_LOT = Pattern.compile("(?:^| )(?:намного|сильно|гораздо|значительно|a lot|much|way|ancha|juda|ko'proq)(?: |$)", FLAGS);

    private static final Pattern RECALL = Pattern.compile("^(?:что ты (?:обо мне )?(?:помнишь|знаешь|запомнила)(?: обо мне)?|" +
        "what do you (?:remember|know) about me|what have you remembered(?: about me)?|" +
        "men haqimda nima(?:lar)?ni? (?:bilasan|eslaysan|eslab qolding)|nimalarni eslab qolding)$", FLAGS);
    private static final Pattern FORGET_ALL = Pattern.compile("^(?:забудь (?:всё|все)(?: обо мне| что знаешь(?: обо мне)?)?|очисти (?:свою )?память|" +
        "forget everything(?: about me)?|clear (?:your )?memory|hamma(?:sini|narsani)? unut(?:ing)?|xotirangni tozala)$", FLAGS);
    private static final Pattern FORGET = Pattern.compile("^(?:забудь(?:,? что)? (.+)|forget(?: that)? (.+)|(.+?) ?(?:ni|ini)? unut(?:ing)?)$", FLAGS);
    private static final Pattern REMEMBER = Pattern.compile("^(?:запомни(?:те)?[,:]?(?: что)? (.+)|remember(?: that)?[,:]? (.+)|" +
        "eslab qol(?:ing)?[,:]? (.+)|(.+?) ?(?:ni|ini)? eslab qol(?:ing)?)$", FLAGS);
    private static final Pattern NOTE_ADD = Pattern.compile("^(?:(?:запиши(?:те)?|сделай заметку|создай заметку|добавь заметку|заметка)[,:]? (.+)|" +
        "(?:take a note|make a note|add a note|note down|write down)[,:]?(?: that)? (.+)|" +
        "qayd(?:ga)? yoz(?:ing)?[,:]? (.+)|(.+?) ?(?:ni)? (?:qaydga )?yozib qo'y(?:ing)?)$", FLAGS);
    private static final Pattern NOTE_LIST = Pattern.compile("^(?:(?:покажи|прочитай|прочти|какие у меня|какие)(?: мои)? (?:заметки|напоминания)|мои (?:заметки|напоминания)|" +
        "(?:read|show)(?: me)? my (?:notes|reminders)|what are my (?:notes|reminders)|my (?:notes|reminders)|" +
        "(?:qaydlarim|eslatmalarim)(?:ni)?(?: (?:o'qi|ko'rsat)(?:ing)?)?|(?:qaydlarni|eslatmalarni) (?:o'qi|ko'rsat)(?:ing)?)$", FLAGS);
    private static final Pattern NOTE_CLEAR = Pattern.compile("^(?:(?:удали|очисти) все заметки|delete all (?:my )?notes|barcha qaydlarni o'chir(?:ing)?)$", FLAGS);
    private static final Pattern REMIND_RU = Pattern.compile("^напомни(?:те)?(?: мне)? (?:через (.+)|в (.+))$", FLAGS);
    private static final Pattern REMIND_EN = Pattern.compile("^remind me (?:in (.+)|at (.+))$", FLAGS);
    private static final Pattern REMIND_EN_TASK_FIRST = Pattern.compile("^remind me to (.+?) (?:in|at) (.+)$", FLAGS);
    private static final Pattern REMIND_UZ_IN = Pattern.compile("^(.+?) ?dan (?:keyin|so'ng) (.+?) ?(?:ni|ini)? eslat(?:ib qo'y)?(?:ing)?$", FLAGS);
    private static final Pattern REMIND_UZ_AT = Pattern.compile("^(?:soat )?(.+?) ?da (.+?) ?(?:ni|ini)? eslat(?:ib qo'y)?(?:ing)?$", FLAGS);

    private SofiLocalPlanner() {}

    /**
     * A split where every part is a known command wins over a single parse of the whole phrase (so
     * "открой телеграм и включи музыку" is two steps); a title such as "Мама и папа" stays whole because
     * its split leaves an unknown part.
     */
    static Plan plan(Context app, String text, boolean musicContext) {
        Plan best = null;
        for (List<String> parts : splittings(text)) {
            Plan candidate = new Plan();
            boolean music = musicContext;
            for (String part : parts) {
                Step step = step(app, part, music);
                if (step == null) candidate.unknown.add(part);
                else { candidate.steps.add(step); music |= step.tool.equals("music"); }
            }
            if (candidate.complete()) return candidate;
            if (best == null || candidate.steps.size() > best.steps.size()) best = candidate;
        }
        Step whole = step(app, text, musicContext);
        if (whole != null) {
            Plan plan = new Plan();
            plan.steps.add(whole);
            return plan;
        }
        if (best != null && !best.steps.isEmpty()) return best;
        Plan plan = new Plan();
        plan.unknown.add(text.trim());
        return plan;
    }

    /** True when the phrase is several commands that all have a local meaning. */
    static boolean compound(Context app, String text, boolean musicContext) {
        Plan plan = plan(app, text, musicContext);
        return plan.complete() && plan.steps.size() > 1;
    }

    static List<List<String>> splittings(String text) {
        List<List<String>> result = new ArrayList<>();
        List<String> parts = new ArrayList<>();
        for (String part : CONNECTOR.split(text.trim())) if (!part.trim().isEmpty()) parts.add(part.trim());
        if (parts.size() > 1 && parts.size() <= 6) result.add(parts);
        List<String> converb = new ArrayList<>();
        boolean split = false;
        for (String part : parts.isEmpty() ? Collections.singletonList(text.trim()) : parts) {
            Matcher match = CONVERB.matcher(part);
            Matcher last = CONVERB_END.matcher(part);
            if (match.matches()) { converb.add(match.group(1)); converb.add(match.group(2)); split = true; }
            else if (last.matches() && parts.size() > 1) { converb.add(last.group(1)); split = true; }
            else converb.add(part);
        }
        if (split && converb.size() <= 6) result.add(0, converb);
        return result;
    }

    /** One command → one tool call, or null when the segment has no local meaning. */
    static Step step(Context app, String segment, boolean musicContext) {
        String raw = segment == null ? "" : segment.trim();
        if (raw.isEmpty() || raw.length() > 220) return null;
        try {
            Step clock = clock(raw);
            if (clock != null) return clock;
            Step memory = memory(raw);
            if (memory != null) return memory;
            String expression = SofiMath.spoken(raw);
            if (expression != null) return new Step("calculate", new JSONObject().put("expression", expression), raw);
            DeviceCommand device = DeviceCommand.parse(raw);
            if (device != null) {
                // "ovozni ... qo'y" also matches the set-volume rule with a long non-number; that is not a volume command.
                if (device.kind == DeviceCommand.Kind.VOLUME && device.value < 0 && raw.split(" ").length > 4) return null;
                return device(device, raw);
            }
            if (anyMusic(raw)) return new Step("music", new JSONObject().put("action", "play"), raw);
            SofiLanguageEngine.Command music;
            try { music = app == null ? null : SofiAssistant.analyze(app, raw, musicContext); }
            catch (RuntimeException dictionaryUnavailable) { music = null; }
            if (music == null) music = SofiLanguageEngine.extract(raw, musicContext);
            if (music != null && music.action == SofiLanguageEngine.Action.OTHER && music.parameter.matches("quieter|louder"))
                return new Step("set_volume", new JSONObject().put("action", music.parameter.equals("quieter") ? "down" : "up").put("steps", 1), raw);
            if (music != null && music.confidence >= 0.9 && music.action != SofiLanguageEngine.Action.SUGGEST) {
                JSONObject args = new JSONObject().put("action", music.action.name().toLowerCase(Locale.ROOT));
                if (!music.parameter.isEmpty()) args.put("query", music.parameter);
                if (music.number != 0) args.put("number", music.number);
                return new Step("music", args, raw);
            }
        } catch (JSONException impossible) {
            return null;
        }
        return null;
    }

    private static final Pattern ANY_MUSIC = Pattern.compile("^(?:(?:включи|поставь|вруби|запусти|сыграй|давай)(?:те)?(?: мне)? " +
        "(?:какую нибудь |что нибудь из |любую |немного |какой нибудь |просто )?(?:музыку|музон|песню|песенку|песни|трек|что нибудь послушать)|" +
        "(?:хочу|давай) (?:послушать )?(?:музыку|что нибудь)|" +
        "(?:play|put on|start)(?: me)? (?:some |any |a |the )?(?:music|song|songs|tune|tunes|something)(?: for me)?|i want (?:to listen to )?(?:some )?music|" +
        "(?:biror |bitta |birorta )?(?:musiqa|qo'shiq|muzika|kuy)(?:ni|lar)? (?:qo'y|yoq|chal|ijro et|eshittir)(?:ing|ib ber(?:ing)?|chi)?|" +
        "(?:musiqa|qo'shiq) (?:eshitmoqchiman|tinglamoqchiman))$", FLAGS);

    /** "Play some music" in any of the three languages: resume or start something, not a search for the words. */
    static boolean anyMusic(String raw) {
        String plain = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(raw));
        return ANY_MUSIC.matcher(plain).matches() || ANY_MUSIC.matcher(DeviceCommand.uzbekLatin(plain)).matches();
    }

    private static Step device(DeviceCommand command, String raw) throws JSONException {
        JSONObject args = new JSONObject();
        String cleaned = DeviceCommand.clean(raw);
        String lower = cleaned + " | " + DeviceCommand.uzbekLatin(cleaned);
        if (command.kind.navigation != null)
            return new Step("navigate", args.put("action", command.kind.navigation.name().toLowerCase(Locale.ROOT)), raw);
        switch (command.kind) {
            case HELP: return new Step("help", args, raw);
            case TIME: return new Step("get_datetime", args.put("part", "time"), raw);
            case DATE: return new Step("get_datetime", args.put("part", "date"), raw);
            case BATTERY: return new Step("get_battery", args, raw);
            case FLASH_ON: return new Step("flashlight", args.put("on", true), raw);
            case FLASH_OFF: return new Step("flashlight", args.put("on", false), raw);
            case LOUDER: case QUIETER:
                int steps = A_BIT.matcher(lower).find() ? 1 : A_LOT.matcher(lower).find() ? 4 : 2;
                return new Step("set_volume", args.put("action", command.kind == DeviceCommand.Kind.LOUDER ? "up" : "down").put("steps", steps), raw);
            case MUTE: return new Step("set_volume", args.put("action", "mute"), raw);
            case UNMUTE: return new Step("set_volume", args.put("action", "unmute"), raw);
            case VOLUME:
                args.put("action", "set");
                if (command.value >= 0) args.put("percent", command.value);
                return new Step("set_volume", args, raw);
            case TIMER:
                // without a heard duration the step is unknown: correction, the cloud or a question handles it
                if (command.value < 1) return null;
                return new Step("set_timer", args.put("seconds", command.value), raw);
            case ALARM:
                if (command.value < 0) return null;
                return new Step("set_alarm", args.put("hour", command.value / 60).put("minute", command.value % 60), raw);
            case APP: return new Step("open_app", args.put("name", command.name), raw);
            case CLOCK: return new Step("open_screen", args.put("page", "alarms"), raw);
            default:
                return new Step("open_screen", args.put("page", command.kind.name().toLowerCase(Locale.ROOT)), raw);
        }
    }

    private static final Pattern TIMER_CANCEL = Pattern.compile("^(?:(?:отмени|отключи|выключи|останови|удали|сбрось|убери|стоп)(?:те)? " +
        "(?:все |мой |мои )?(?:таймер\\p{L}*|сигнал таймера)|таймер (?:стоп|отмена|выключи|отключи)|" +
        "(?:cancel|stop|turn off|delete|remove|clear|kill|end)(?: all)?(?: the| my)? timers?|timers? off|" +
        "(?:taymer\\p{L}*|tayma\\p{L}*|timer\\p{L}*)(?:ni)? (?:o'chir|bekor qil|to'xtat|olib tashla)(?:ing|ib qo'y|ib qo'ying)?)$", FLAGS);
    private static final Pattern TIMER_STATUS = Pattern.compile("^(?:сколько (?:времени )?осталось(?: на таймере| до конца таймера| таймеру)?|" +
        "сколько на таймере|how much time (?:is )?left(?: on (?:the|my) timer)?|how long (?:is )?left(?: on the timer)?|time left(?: on the timer)?|" +
        "taymer(?:da|ga)? (?:qancha|necha) (?:vaqt |daqiqa )?qoldi|qancha vaqt qoldi)$", FLAGS);
    private static final Pattern ALARM_CANCEL = Pattern.compile("^(?:(?:отмени|отключи|выключи|удали|убери)(?:те)? " +
        "(?:мой |ближайший |следующий )?будильник(?: на (.+))?|(?:cancel|turn off|disable|delete|remove)(?: my| the| next)? alarm(?: (?:for|at) (.+))?|" +
        "(?:soat )?(?:(.+?) ?(?:dagi|ga) )?budilnik(?:ni)? (?:o'chir|bekor qil|olib tashla)(?:ing)?)$", FLAGS);

    private static Step clock(String raw) throws JSONException {
        String plain = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(raw)).replace('ё', 'е');
        String latin = DeviceCommand.uzbekLatin(plain);
        if (TIMER_CANCEL.matcher(plain).matches() || TIMER_CANCEL.matcher(latin).matches()) return new Step("cancel_timer", new JSONObject(), raw);
        if (TIMER_STATUS.matcher(plain).matches() || TIMER_STATUS.matcher(latin).matches()) return new Step("timer_status", new JSONObject(), raw);
        Matcher alarm = ALARM_CANCEL.matcher(plain);
        if (!alarm.matches()) alarm = ALARM_CANCEL.matcher(latin);
        if (alarm.matches()) {
            JSONObject args = new JSONObject();
            String when = group(alarm);
            int clock = when == null ? -1 : DeviceCommand.time(DeviceCommand.clean(when));
            if (when != null && clock < 0) return null;
            if (clock >= 0) args.put("hour", clock / 60).put("minute", clock % 60);
            return new Step("cancel_alarm", args, raw);
        }
        return null;
    }

    private static Step memory(String raw) throws JSONException {
        String text = SofiLanguageEngine.unaddressed(raw).replaceAll("[.!?]+$", "").trim();
        String lower = text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[‘’ʻʼ`´]", "'");
        String latin = DeviceCommand.uzbekLatin(lower);
        String plain = SofiLanguageEngine.normalize(lower);
        String plainLatin = DeviceCommand.uzbekLatin(plain);
        if (RECALL.matcher(plain).matches() || RECALL.matcher(plainLatin).matches()) return new Step("recall", new JSONObject(), raw);
        if (FORGET_ALL.matcher(plain).matches() || FORGET_ALL.matcher(plainLatin).matches())
            return new Step("forget", new JSONObject().put("all", true), raw);
        if (NOTE_LIST.matcher(plain).matches() || NOTE_LIST.matcher(plainLatin).matches()) return new Step("note_list", new JSONObject(), raw);
        if (NOTE_CLEAR.matcher(plain).matches() || NOTE_CLEAR.matcher(plainLatin).matches())
            return new Step("note_delete", new JSONObject().put("all", true), raw);
        Step reminder = reminder(raw, plain, plainLatin);
        if (reminder != null) return reminder;
        String fact = group(REMEMBER.matcher(lower));
        if (fact == null) fact = group(REMEMBER.matcher(latin));
        if (fact != null) return new Step("remember", new JSONObject().put("fact", original(text, fact)), raw);
        String note = group(NOTE_ADD.matcher(lower));
        if (note == null) note = group(NOTE_ADD.matcher(latin));
        if (note != null) return new Step("note_add", new JSONObject().put("text", original(text, note)), raw);
        String forget = group(FORGET.matcher(lower));
        if (forget == null && !latin.equals(lower)) forget = group(FORGET.matcher(latin));
        if (forget == null) forget = group(FORGET.matcher(plainLatin));
        if (forget != null) return new Step("forget", new JSONObject().put("fact", forget), raw);
        return null;
    }

    private static Step reminder(String raw, String plain, String latin) throws JSONException {
        Matcher ru = REMIND_RU.matcher(plain);
        if (ru.matches()) return ru.group(1) != null ? remindIn(raw, ru.group(1), true) : remindAt(raw, ru.group(2), true);
        Matcher en = REMIND_EN_TASK_FIRST.matcher(plain);
        if (en.matches()) {
            String when = en.group(2);
            int seconds = DeviceCommand.duration(when);
            if (seconds >= 60) return remindStep(raw, en.group(1), seconds / 60, -1);
            int clock = DeviceCommand.time(when);
            if (clock >= 0) return remindStep(raw, en.group(1), -1, clock);
        }
        en = REMIND_EN.matcher(plain);
        if (en.matches()) {
            String rest = en.group(1) != null ? en.group(1) : en.group(2);
            rest = rest.replaceFirst(" to ", " ");
            return en.group(1) != null ? remindIn(raw, rest, true) : remindAt(raw, rest, true);
        }
        Matcher uz = REMIND_UZ_IN.matcher(latin);
        if (uz.matches()) {
            int seconds = DeviceCommand.duration(uz.group(1));
            if (seconds >= 60) return remindStep(raw, uz.group(2), seconds / 60, -1);
        }
        uz = REMIND_UZ_AT.matcher(latin);
        if (uz.matches()) {
            int clock = DeviceCommand.time(uz.group(1).replaceFirst(" ?(?:soat|da)$", ""));
            if (clock >= 0) return remindStep(raw, uz.group(2), -1, clock);
        }
        return null;
    }

    /** "через 10 минут позвонить маме": the longest leading duration, the rest is the task. */
    private static Step remindIn(String raw, String rest, boolean leading) throws JSONException {
        String[] words = rest.split(" ");
        for (int i = Math.min(words.length - 1, 6); i >= 1; i--) {
            int seconds = DeviceCommand.duration(String.join(" ", java.util.Arrays.copyOfRange(words, 0, i)));
            if (seconds >= 60) return remindStep(raw, task(String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length))), seconds / 60, -1);
        }
        return null;
    }

    private static Step remindAt(String raw, String rest, boolean leading) throws JSONException {
        String[] words = rest.split(" ");
        for (int i = Math.min(words.length - 1, 4); i >= 1; i--) {
            int clock = DeviceCommand.time(String.join(" ", java.util.Arrays.copyOfRange(words, 0, i)).replaceFirst("^(?:at|в) ", ""));
            if (clock >= 0) return remindStep(raw, task(String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length))), -1, clock);
        }
        return null;
    }

    private static String task(String text) {
        return text.replaceFirst("^(?:что (?:нужно |надо )?|о том что |про |о |об |to |that )", "").trim();
    }

    private static Step remindStep(String raw, String task, int minutes, int clock) throws JSONException {
        if (task.trim().isEmpty()) return null;
        JSONObject args = new JSONObject().put("text", task.trim());
        if (minutes > 0) args.put("in_minutes", Math.min(1440, minutes));
        else args.put("hour", clock / 60).put("minute", clock % 60);
        return new Step("set_reminder", args, raw);
    }

    private static String group(Matcher matcher) {
        if (!matcher.matches()) return null;
        for (int i = 1; i <= matcher.groupCount(); i++) if (matcher.group(i) != null && !matcher.group(i).trim().isEmpty()) return matcher.group(i).trim();
        return null;
    }

    /** Recovers the user's original capitalisation for a fragment found in the lower-cased text. */
    private static String original(String text, String fragment) {
        int at = text.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[‘’ʻʼ`´]", "'").indexOf(fragment);
        return at >= 0 ? text.substring(at, at + fragment.length()).trim() : fragment;
    }
}
