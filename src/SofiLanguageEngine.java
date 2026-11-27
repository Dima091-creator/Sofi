package dev.jarvis;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SofiLanguageEngine {
    enum Action {
        PLAY, RESUME, PAUSE, STOP, NEXT, PREVIOUS, RESTART, SEEK, SEEK_DELTA, RANDOM, WAVE,
        SHUFFLE, REPEAT, LIKE, DISLIKE, UNLIKE, FAVORITE, COLLECTION, HISTORY, CURRENT,
        REMAINING, UP_NEXT, QUEUE, OTHER, VOLUME_MAX, NIGHT, SLEEP, SLEEP_CANCEL,
        SEARCH, TRACK, ARTIST, ALBUM, PLAYLIST, PODCAST, GENRE, SUGGEST, MOOD, FAVORITE_STATUS, PLAYLIST_INFO
    }

    static final class Command {
        final Action action;
        final String parameter;
        final int number;
        final double confidence;
        final String correction;

        Command(Action action, String parameter, int number, double confidence, String correction) {
            this.action = action;
            this.parameter = parameter;
            this.number = number;
            this.confidence = confidence;
            this.correction = correction;
        }

        static Command of(Action action) { return new Command(action, "", 0, 1, ""); }
    }

    private static final String CYRILLIC = "абвгдеёжзийклмнопрстуфхцчшщъьэюяўқғҳ";
    private static final String[] LATIN =
        "a b v g d e yo j z i y k l m n o p r s t u f x ts ch sh shch ' _ e yu ya o' q g' h".split(" ");
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern PREFIX = Pattern.compile(
        "^(?:(?:эй софи|hey (?:sofi|sophie)|salom sofi|софи(?:я)?|sofi(?:ya)?|sophie|пожалуйста|please|iltimos|теперь|endi|can you|could you|would you(?: mind)?)\\b[\\s,!.:—-]*)+", FLAGS);
    private static final Pattern TRAILING_POLITE = Pattern.compile("[, ]+(?:please|пожалуйста|iltimos)[.!?]*$", FLAGS);
    private static final Pattern END = Pattern.compile("[.!?]+$");
    private static final Pattern NAMED = Pattern.compile(
        "^(найди|поищи|search for|find|включи|поставь|запусти|проиграй|хочу послушать|play|start playing|put on|i want to listen to) (.{1,160})$", FLAGS);
    private static final Pattern UZ_NAMED = Pattern.compile(
        "^(.{1,160}?) (qo['‘’ʻʼ]?y(?:ing|ib ber(?:ing)?)?|yoq(?:ing)?|eshittir(?:ing)?|qidir(?:ing)?|top(?:ib ber|ing)?)$", FLAGS);
    private static final Pattern CATEGORY = Pattern.compile(
        "^(?:(album|альбом|albom(?:ni)?|playlist|плейлист|pleylist(?:ni)?|podcast|подкаст|podkast(?:ni)?|artist|музыку исполнителя|исполнителя|ijrochi(?:ni)?|жанр|genre|janr(?:ni)?|песню|песня|трек|композицию|song|track|саундтрек|soundtrack|qo['‘’ʻʼ]?shiq(?:ni)?) +)(.+)$", FLAGS);
    private static final Pattern SLEEP = Pattern.compile(
        "^(?:выключи (?:музыку )?через (.+)|через (.+) выключи(?: музыку)?|stop (?:the )?music in (.+)|(?:music )?sleep timer (?:for )?(.+)|(.+?) dan keyin musiqa(?:ni)? o'chir(?:ing)?)$");
    private static final Pattern SEEK = Pattern.compile(
        "^(?:перемотай назад на|перемотай вперед на|перемотай на|перейди на|seek to|rewind|skip back|fast forward|skip ahead|oldinga|orqaga|vaqtga o't) ([0-9]{1,4})(?::([0-5][0-9])| (секунд(?:у|ы)?|seconds?|soniya|минут(?:у|ы)?|minutes?|daqiqa))?$");
    private static final Pattern DURATION = Pattern.compile(
        "^([0-9]{1,3}|[\\p{L}']{1,16})(?: ?)(минут(?:у|ы|а)?|min(?:utes?)?|m|дақиқа|daqiqa|секунд(?:у|ы|а)?|sec(?:onds?)?|s|soniya|час(?:а|ов)?|hours?|soat)$");
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{Nd}']+");
    private static final Pattern REPEATS = Pattern.compile("(.)\\1+");
    private static final Pattern MOOD = Pattern.compile("^(?:(?:включи|поставь|хочу послушать) " +
        "(?:что нибудь |музыку )?|(?:play|put on|i want to listen to) (?:some )?)" +
        "(спокойное|спокойную музыку|энергичную музыку|веселую музыку|грустную музыку|для учебы|для работы|для сна|для тренировок|для игр|" +
        "relaxing music|calm music|energetic music|happy music|sad music|music for studying|music for work|sleep music|workout music|gaming music)$");

    private SofiLanguageEngine() {}

    static String normalize(String text) {
        return NON_WORD.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replace('’', '\'').replace('‘', '\'').replace('ʻ', '\'').replace('ʼ', '\'')
            .replace('`', '\'').replace('´', '\'').replace('ё', 'е')).replaceAll(" ").trim();
    }

    static String uzbek(String text) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int index = CYRILLIC.indexOf(c);
            if (index >= 0) {
                if (!"_".equals(LATIN[index])) result.append(LATIN[index]);
            } else if (c == 'ş') result.append("sh");
            else if (c == 'ç') result.append("ch");
            else if (c == 'ö') result.append("o'");
            else if (c == 'ğ') result.append("g'");
            else result.append(c);
        }
        return result.toString();
    }

    static String sound(String text) {
        String romanized = uzbek(text).replace("sh", "š").replace("ch", "č").replace("'", "").replace(" ", "");
        return REPEATS.matcher(romanized.replace('q', 'k').replace('x', 'h')
            .replace('w', 'v').replace('f', 'p')).replaceAll("$1");
    }

    static String unaddressed(String text) {
        return TRAILING_POLITE.matcher(PREFIX.matcher(text.trim()).replaceFirst("")).replaceFirst("").trim();
    }

    static Command extract(String raw, boolean musicContext) {
        String plain = unaddressed(raw);
        String normalized = normalize(plain);
        String uz = hasUzbekCyrillic(normalized) ? uzbek(normalized) : normalized;
        if (uz.matches("(?:ну )?мне скучно|скучно|я хочу спать|i(?:'m| am) bored|i want to sleep|zerikdim|uyqum kelyapti"))
            return Command.of(Action.SUGGEST);
        if (uz.matches("мне (?:очень )?не нравится (?:эта песня|этот трек)|i don'?t like this (?:song|track)|bu qo'shiq menga yoqmadi"))
            return new Command(Action.SUGGEST, "dislike", 0, 1, "");
        if (uz.matches("мне нравится (?:эта песня|этот трек)|i like this (?:song|track)|bu qo'shiq menga yoqdi"))
            return new Command(Action.SUGGEST, "like", 0, 1, "");
        if (uz.matches("убери лайк|сними лайк|убери эту песню из избранного|remove (?:the )?like|unlike this song|laykni olib tashla"))
            return Command.of(Action.UNLIKE);
        if (uz.matches("сделай немного тише|сделай чуть тише|a bit quieter|biroz pastroq qil"))
            return new Command(Action.OTHER, "quieter", 0, 1, "");
        if (uz.matches("keyingi(?: qo'shiq(?:qa|ni)?| trek(?:ka|ni)?)?(?: o't(?:kaz)?(?:ing)?| qo'y(?:ing)?)?|keyingisi(?:ga o't(?:ing)?)?"))
            return Command.of(Action.NEXT);
        if (uz.matches("oldingi(?: qo'shiq(?:qa|ni)?| trek(?:ka|ni)?)?(?: o't(?:ing)?| qo'y(?:ing)?)?|oldingisi(?:ga o't(?:ing)?)?"))
            return Command.of(Action.PREVIOUS);
        if (uz.matches("(?:hozir )?qaysi qo'shiq (?:yangrayapti|chalinyapti|o'ynayapti)"))
            return Command.of(Action.CURRENT);
        if (uz.matches("поставь что нибудь другое|play something else"))
            return Command.of(Action.OTHER);
        Matcher mood = MOOD.matcher(uz);
        if (mood.matches()) return new Command(Action.MOOD, mood.group(1), 0, 1, "");
        if (uz.matches("(?:tinch|sokin|quvnoq|g'amgin|o'qish uchun|ish uchun|uyqu uchun|mashq uchun|o'yin uchun) (?:musiqa|ashula) (?:qo'y|yoq)(?:ing)?"))
            return new Command(Action.MOOD, uz.replaceFirst(" (?:qo'y|yoq)(?:ing)?$", ""), 0, 1, "");
        Matcher sleep = SLEEP.matcher(uz);
        if (sleep.matches()) {
            String duration = firstGroup(sleep);
            boolean saysMusic = uz.contains("музыку") || uz.contains("music") || uz.contains("musiqa") || uz.contains("sleep timer");
            int seconds = duration(duration);
            if ((musicContext || saysMusic) && seconds > 0)
                return new Command(Action.SLEEP, "", seconds, 1, "");
        }
        Matcher seek = SEEK.matcher(plain.toLowerCase(Locale.ROOT).replace('ё', 'е').replace('‘', '\'').replace('’', '\''));
        if (seek.matches()) {
            int seconds = Integer.parseInt(seek.group(1));
            if (seek.group(2) != null) seconds = seconds * 60 + Integer.parseInt(seek.group(2));
            if (seek.group(3) != null && seek.group(3).matches("минут.*|minutes?|daqiqa")) seconds *= 60;
            if (seconds <= 86400) {
                String prefix = seek.group(0).substring(0, seek.start(1));
                boolean back = prefix.matches(".*(?:назад|rewind|back|orqaga).*");
                boolean forward = prefix.matches(".*(?:вперед|forward|ahead|oldinga).*");
                return new Command(back || forward ? Action.SEEK_DELTA : Action.SEEK, "",
                    back ? -seconds : seconds, 1, "");
            }
        }
        if (uz.matches("выключи перемешивание|отключи перемешивание|turn off shuffle|aralashtirishni o'chir"))
            return new Command(Action.SHUFFLE, "off", 0, 1, "");
        if (uz.matches("выключи повтор|отключи повтор|turn off repeat|takrorlashni o'chir"))
            return new Command(Action.REPEAT, "off", 0, 1, "");
        if (uz.matches("повторяй весь плейлист|включи повтор плейлиста|repeat the playlist|pleylistni takrorla"))
            return new Command(Action.REPEAT, "all", 0, 1, "");

        plain = END.matcher(plain).replaceFirst("").trim();
        Matcher named = NAMED.matcher(plain);
        String title;
        boolean search;
        if (named.matches()) {
            search = normalize(named.group(1)).matches("найди|поищи|search for|find");
            title = named.group(2);
        } else {
            named = UZ_NAMED.matcher(plain);
            if (!named.matches()) return null;
            search = normalize(named.group(2)).matches("qidir.*|top.*");
            title = named.group(1);
        }
        Action action = search ? Action.SEARCH : Action.TRACK;
        Matcher category = CATEGORY.matcher(title);
        boolean explicitCategory = category.matches();
        if (explicitCategory) {
            String type = uzbek(normalize(category.group(1)));
            title = category.group(2);
            if (!search) {
                if (type.matches("album|albom(?:ni)?")) action = Action.ALBUM;
                else if (type.matches("playlist|pleylist(?:ni)?")) action = Action.PLAYLIST;
                else if (type.matches("podcast|podkast(?:ni)?")) action = Action.PODCAST;
                else if (type.matches("artist|(?:muzyku )?ispolnitelya|ijrochi(?:ni)?")) action = Action.ARTIST;
                else if (type.matches("janr(?:ni)?|genre|zhanr")) action = Action.GENRE;
            }
        }
        String slot = normalize(title);
        if (slot.isEmpty() || slot.matches("это|того|все|что нибудь|anything|something|buni|shuni"))
            return null;
        if (!explicitCategory && (search || DeviceCommand.parse(plain) != null)) return null;
        boolean titleAndArtist = title.matches("(?iu).+ (?:от|by) .+");
        if (!explicitCategory && !(musicContext || titleAndArtist || plain.matches("(?iu)^play .+")) &&
            !Character.isUpperCase(title.codePointAt(0))) return null;
        return new Command(action, title, 0, 1, "");
    }

    static boolean negative(String normalized) {
        return normalized.matches("^(?:не|don't|do not|never|как|почему|зачем|how to|why|qanday|nega)(?: .*)?") ||
            normalized.matches(".*(?:^| )(?:qo'yma|yoqma|o'chirma|ochma|eshittirma)(?:ng)?(?: |$).*");
    }

    static boolean hasUzbekCyrillic(String text) {
        return text.indexOf('ў') >= 0 || text.indexOf('қ') >= 0 || text.indexOf('ғ') >= 0 || text.indexOf('ҳ') >= 0;
    }

    static String firstGroup(Matcher matcher) {
        for (int i = 1; i <= matcher.groupCount(); i++) if (matcher.group(i) != null) return matcher.group(i);
        return "";
    }

    private static int duration(String duration) {
        if (duration.matches("полчаса|half an hour|thirty minutes|yarim soat")) return 1800;
        Matcher match = DURATION.matcher(duration);
        if (!match.matches()) return -1;
        int number = DeviceCommand.number(match.group(1));
        if (number < 1) return -1;
        String unit = match.group(2);
        int seconds = number * (unit.matches("час.*|hour.*|soat") ? 3600 :
            unit.matches("мин.*|min.*|m|дақиқа|daqiqa") ? 60 : 1);
        return seconds <= 86400 ? seconds : -1;
    }

    static int distance(String left, String right) {
        int[] previous = new int[right.length() + 1];
        int[] next = new int[previous.length];
        for (int j = 0; j < previous.length; j++) previous[j] = j;
        for (int i = 1; i <= left.length(); i++) {
            next[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                next[j] = Math.min(Math.min(next[j - 1], previous[j]) + 1,
                    previous[j - 1] + (left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1));
            }
            int[] swap = previous;
            previous = next;
            next = swap;
        }
        return previous[right.length()];
    }
}
