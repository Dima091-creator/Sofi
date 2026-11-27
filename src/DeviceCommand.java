package dev.jarvis;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DeviceCommand {
    enum Kind {
        HELP, TIME, DATE, BATTERY, SETTINGS, WIFI, BLUETOOTH, SOUND, DISPLAY,
        MOBILE_NETWORK, AIRPLANE, LOCATION, ACCESSIBILITY, FLASH_ON, FLASH_OFF,
        LOUDER, QUIETER, MUTE, UNMUTE, VOLUME, TIMER, ALARM, CLOCK, CALENDAR, CAMERA, APP,
        DOWNLOADS, CONTACTS, DIALER, VIDEO_CAMERA, STORAGE, HOTSPOT, PRIVACY, DEFAULT_APPS,
        HOME(SofiNavigation.Action.HOME), BACK(SofiNavigation.Action.BACK), RECENTS(SofiNavigation.Action.RECENTS),
        NOTIFICATION_SHADE(SofiNavigation.Action.NOTIFICATION_SHADE), QUICK_SETTINGS(SofiNavigation.Action.QUICK_SETTINGS),
        SCREENSHOT(SofiNavigation.Action.SCREENSHOT);

        final SofiNavigation.Action navigation;
        Kind() { this(null); }
        Kind(SofiNavigation.Action navigation) { this.navigation = navigation; }
    }

    static final String RU = "ru-RU";
    static final String EN = "en-US";
    static final String UZ = "uz-UZ";
    private static final List<Rule> RULES = new ArrayList<>();
    private static final Map<String, Integer> NUMBERS = new HashMap<>();
    private static final Pattern PREFIX = Pattern.compile(
        "^(?:(?:эй с[оа]фи(?:я|и)?|hey (?:sofi|sophie)|salom (?:sofi|sophi|sofiya)|с[оа]фи(?:я|и)?|sofi(?:ya)?|sophie|sophy|sophi|пожалуйста|плиз|please|iltimos|мне|menga|can you|could you|would you|не мог(?:ла)? бы ты|можешь(?: ли ты)?|будь добр(?:а)?|давай) )+");
    private static final Pattern SUFFIX = Pattern.compile(
        " (?:пожалуйста|плиз|please|iltimos)$");
    private static final String NUMBER = "([\\p{L}0-9' -]{1,44}?)";
    private static final String RU_OPEN = "(?:открой(?:те)?|запусти(?:те)?|покажи(?:те)?|зайди в) ";
    private static final String EN_OPEN = "(?:open|launch|show(?: me)?|go to) (?:the )?";
    private static final String UZ_OPEN = " (?:och(?:ing|ib ber(?:ing)?)?|ishga tushir(?:ing)?|ko'?rsat(?:ing|ib ber(?:ing)?)?)";

    static {
        add(Kind.HELP, "(?:что ты умеешь|какие команды(?: ты знаешь)?|покажи команды|список команд|офлайн команды|помощь)",
            "(?:what can you do|(?:show(?: me)? )?(?:the )?(?:voice |offline )?commands|help)",
            "(?:nima qila olasan|nimalarni qila olasan|qanday buyruqlar bor|buyruqlar(?: ro'yxati)?|oflayn buyruqlar|yordam)");
        add(Kind.TIME, "(?:(?:скажи|подскажи)(?: мне)? )?(?:сколько (?:сейчас )?времени(?: сейчас)?|который (?:сейчас )?час(?: сейчас)?)|(?:скажи|покажи|назови)(?: мне)? (?:текущее )?время",
            "(?:what(?:'s| is) the time(?: now)?|(?:tell me )?what time it is(?: now)?|what time is it(?: now)?|(?:tell|show) me the time|current time)",
            "(?:soat (?:hozir )?nech(?:a|i|chi)(?: bo'ldi)?|hozir soat nech(?:a|i|chi)(?: bo'ldi)?|vaqt necha(?: bo'ldi)?|(?:hozirgi )?vaqtni (?:ayt|ko'?rsat)(?:ing|ib ber(?:ing)?)?)");
        add(Kind.DATE, "(?:какое (?:сегодня )?число(?: сегодня)?|какая (?:сегодня )?дата(?: сегодня)?|какой (?:сегодня )?день(?: недели)?(?: сегодня)?|(?:скажи|назови|покажи)(?: мне)? (?:сегодняшнюю )?дату)",
            "(?:what(?:'s| is) (?:the |today's )?date(?: today)?|what day is it(?: today)?|(?:tell|show) me (?:today's|the) date|today's date)",
            "(?:bugun (?:qaysi kun|qanaqa kun|nechanchi sana)|bugun sana necha|(?:bugungi )?sanani (?:ayt|ko'?rsat)(?:ing|ib ber(?:ing)?)?)");
        add(Kind.BATTERY, "(?:сколько (?:еще )?(?:осталось )?заряда(?: осталось)?|сколько процентов (?:заряда|батареи)|(?:покажи|скажи|проверь)(?: мне)? (?:заряд|уровень заряда)(?: батареи)?|заряд батареи)",
            "(?:battery (?:level|percentage|status)|how much battery(?: is)? left|what(?:'s| is) (?:my |the )?battery (?:level|percentage)|(?:show(?: me)?|check) (?:the |my )?battery(?: level)?)",
            "(?:batareya(?:ning)? (?:zaryadi )?(?:necha foiz|qancha)|(?:qancha|necha foiz) zaryad qoldi|(?:batareya )?zaryadini (?:ayt|ko'?rsat|tekshir)(?:ing)?|batareya darajasi)");
        settings(Kind.SETTINGS, "(?:системные )?настройки(?: устройства| телефона| планшета)?", "(?:device |phone |system )?settings", "(?:telefon |qurilma |tizim )?sozlamalar(?:i?ni)?");
        settings(Kind.WIFI, "(?:настройки )?(?:вай ?фай|wi ?fi|вайфая|беспроводной сети)", "(?:wi ?fi|wireless)(?: settings)?", "(?:wi ?fi|vay ?fay)(?: sozlamalarini|ni)?");
        settings(Kind.BLUETOOTH, "(?:настройки )?(?:bluetooth|блютуз(?:а)?|блютус(?:а)?)", "bluetooth(?: settings)?", "(?:bluetooth|blutuz)(?: sozlamalarini|ni)?");
        settings(Kind.SOUND, "настройки (?:звука|громкости)", "(?:sound|audio|volume) settings", "(?:ovoz|tovush) sozlamalarini");
        settings(Kind.DISPLAY, "настройки (?:экрана|дисплея|яркости)", "(?:display|screen|brightness) settings", "(?:ekran|yorqinlik) sozlamalarini");
        settings(Kind.MOBILE_NETWORK, "(?:настройки )?(?:мобильную сеть|мобильной сети|мобильного интернета|мобильные данные)", "(?:mobile|cellular) (?:network|data)(?: settings)?", "(?:mobil tarmoq|mobil internet)(?:ni| sozlamalarini)?");
        settings(Kind.AIRPLANE, "(?:настройки )?(?:авиарежим|режим полета|режим в самолете)", "(?:airplane|flight) mode(?: settings)?", "(?:samolyot|parvoz) rejimi(?:ni| sozlamalarini)?");
        settings(Kind.LOCATION, "(?:настройки )?(?:местоположения|геолокации|геолокацию|местоположение)", "location(?: settings)?", "(?:joylashuv|geolokatsiya)(?:ni| sozlamalarini)?");
        settings(Kind.ACCESSIBILITY, "(?:настройки )?(?:специальных возможностей|специальные возможности)", "accessibility(?: settings)?", "maxsus imkoniyatlar(?:ni| sozlamalarini)?");
        add(Kind.FLASH_ON, "(?:включи(?:те)?|зажги) (?:мне )?(?:фонарик|фонарь)",
            "(?:(?:turn|switch) on (?:the )?(?:flash ?light|torch)|(?:turn|switch) (?:the )?(?:flash ?light|torch) on)",
            "(?:fonar(?:ik)?|chiroq)(?:ni)? (?:yoq(?:ing|ib ber(?:ing)?)?|yondir(?:ing)?)");
        add(Kind.FLASH_OFF, "(?:выключи(?:те)?|погаси) (?:мне )?(?:фонарик|фонарь)",
            "(?:(?:turn|switch) off (?:the )?(?:flash ?light|torch)|(?:turn|switch) (?:the )?(?:flash ?light|torch) off)",
            "(?:fonar(?:ik)?|chiroq)(?:ni)? (?:o'?chir(?:ing|ib ber(?:ing)?)?)");
        String ruBit = "(?:(?:немного|немножко|чуть|чуть-чуть|чуть чуть|слегка|ещё|еще|намного|гораздо) )?";
        String enBit = "(?: a (?:little|bit)(?: more)?| slightly| a lot| some more)?";
        String uzBit = "(?:(?:sal|biroz|ozgina|picha|ancha|yana) )?";
        add(Kind.LOUDER, "(?:сделай(?:те)? (?:звук |музыку )?" + ruBit + "(?:по)?громче|прибавь(?:те)? " + ruBit + "(?:звук|громкость)|" +
                "(?:увеличь|подними)(?:те)? " + ruBit + "(?:звук|громкость)|" + ruBit + "(?:по)?громче)",
            "(?:(?:turn (?:up the volume|the volume up|it up|the sound up|up the sound)|(?:raise|increase) (?:the )?volume)|volume up|" +
                "(?:make it )?(?:a (?:little |bit )|slightly )?louder)" + enBit,
            "(?:(?:ovoz|tovush)(?:i?ni)? " + uzBit + "(?:ko'?tar|oshir|baland qil|balandlat)(?:ing)?|" + uzBit + "balandroq(?: qil(?:ing)?)?)");
        add(Kind.QUIETER, "(?:сделай(?:те)? (?:звук |музыку )?" + ruBit + "(?:по)?тише|убавь(?:те)? " + ruBit + "(?:звук|громкость)|" +
                "(?:уменьши|снизь|понизь)(?:те)? " + ruBit + "(?:звук|громкость)|" + ruBit + "(?:по)?тише)",
            "(?:(?:turn (?:down the volume|the volume down|it down|the sound down|down the sound)|(?:lower|decrease|reduce) (?:the )?volume)|" +
                "volume down|(?:make it )?(?:a (?:little |bit )|slightly )?quieter)" + enBit,
            "(?:(?:ovoz|tovush)(?:i?ni)? " + uzBit + "(?:pasaytir|kamaytir|pastroq qil|pasaytir)(?:ing)?|" + uzBit + "pastroq(?: qil(?:ing)?)?)");
        add(Kind.MUTE, "(?:(?:выключи|отключи|убери)(?:те)? звук|без звука|выключи громкость)",
            "(?:mute(?: (?:the )?(?:sound|volume|audio))?|turn (?:off (?:the )?sound|(?:the )?sound off))",
            "(?:ovoz(?:ni)? (?:o'?chir|o'?chirib qo'?y)(?:ing)?|ovozsiz qil(?:ing)?)");
        add(Kind.UNMUTE, "(?:(?:включи|верни)(?:те)? звук|восстанови громкость)",
            "(?:unmute(?: (?:the )?(?:sound|volume|audio))?|turn (?:on (?:the )?sound|(?:the )?sound on))",
            "(?:ovoz(?:ni)? (?:yoq|qaytar)(?:ing)?)");
        add(Kind.VOLUME, "(?:поставь|установи|сделай)(?:те)? (?:громкость|звук) (?:на )?" + NUMBER + "(?: процент(?:а|ов)?|%)?",
            "(?:set|put) (?:the )?(?:volume|sound) (?:to |at )?" + NUMBER + "(?: percent|%)?",
            "(?:ovoz|tovush)(?:ni)? " + NUMBER + "(?: foiz)?(?:ga)? (?:qo'?y|qil|o'?rnat)(?:ing)?");
        add(Kind.TIMER, "(?:(?:поставь|запусти|установи|включи)(?:те)?(?: мне)? )?таймер на (.+)",
            "(?:(?:set|start) (?:a |the )?)?timer for (.+)",
            "(.+?) (?:ga )?taymer(?:ni)? (?:qo'?y|o'?rnat|boshlat|ishga tushir)(?:ing)?");
        add(Kind.TIMER, "на (.+) (?:поставь|запусти) таймер", "(?:set|start) (?:a )?(.+?) timer", "taymer(?:ni)? (.+?) (?:qo'?y|o'?rnat|boshlat)(?:ing)?");
        add(Kind.TIMER, "(?:поставь|запусти|установи|включи)(?:те)? таймер", "(?:set|start) (?:a |the )?timer",
            "taymer(?:ni)? (?:qo'?y|o'?rnat|boshlat|ishga tushir)(?:ing)?");
        add(Kind.ALARM, "(?:(?:поставь|заведи|установи)(?:те)?(?: мне)? )?будильник на (.+)",
            "(?:(?:set|create) (?:an |the )?)?alarm (?:for|at) (.+)",
            "(?:soat )?(.+?)(?:ga| da)? (?:budilnik|uyg'otgich)(?:ni)? (?:qo'?y|o'?rnat)(?:ing)?");
        settings(Kind.CLOCK, "(?:часы|будильник|таймер|секундомер)", "(?:clock|alarms|timer|stopwatch)", "(?:soat|budilnik|taymer|sekundomer)(?:ni)?");
        settings(Kind.CALENDAR, "календарь", "calendar", "(?:taqvim|kalendar)(?:ni)?");
        settings(Kind.CAMERA, "камеру", "camera", "kamera(?:ni)?");
        add(Kind.HOME, "(?:домой|на главный экран|вернись (?:домой|на главный экран)|открой главный экран)",
            "(?:go home|go to (?:the )?home screen|open (?:the )?home screen)", "(?:bosh|asosiy) ekran(?:ga qayt|ni och)");
        add(Kind.BACK, "(?:назад|вернись назад|шаг назад)", "(?:go back|back)", "orqaga(?: qayt(?:ing)?)?");
        settings(Kind.RECENTS, "(?:недавние|последние|открытые) приложения", "(?:recent apps|recent applications|app switcher)", "oxirgi ilovalar(?:ni)?");
        settings(Kind.NOTIFICATION_SHADE, "(?:панель уведомлений|уведомления|шторку уведомлений)", "(?:notifications|notification (?:shade|panel))", "bildirishnomalar(?:ni| panelini)?");
        settings(Kind.QUICK_SETTINGS, "(?:быстрые настройки|шторку|панель управления)", "(?:quick settings|control (?:panel|center))", "tezkor sozlamalar(?:ni)?");
        add(Kind.SCREENSHOT, "(?:сделай|сними) (?:скриншот|снимок экрана)", "(?:take|capture) (?:a |the )?screenshot", "(?:skrinshot|ekran suratini) (?:ol|oling)");
        settings(Kind.DOWNLOADS, "(?:мои )?загрузки", "(?:my )?downloads", "yuklamalar(?:ni)?|yuklab olingan fayllarni");
        settings(Kind.CONTACTS, "(?:мои )?контакты|телефонную книгу", "(?:my )?contacts|phone book", "kontaktlar(?:im)?(?:ni)?");
        settings(Kind.DIALER, "набор номера|номеронабиратель", "(?:phone )?dialer|dial pad", "raqam terish(?: oynasini)?");
        settings(Kind.VIDEO_CAMERA, "видеокамеру|камеру для видео", "video camera", "videokamera(?:ni)?");
        settings(Kind.STORAGE, "хранилище|настройки хранилища", "storage(?: settings)?", "xotira sozlamalarini");
        settings(Kind.HOTSPOT, "(?:настройки )?точки доступа|точку доступа", "(?:mobile )?hotspot(?: settings)?", "(?:hotspot|ulanish nuqtasi)(?:ni| sozlamalarini)?");
        settings(Kind.PRIVACY, "(?:настройки )?конфиденциальности", "privacy(?: settings)?", "maxfiylik sozlamalarini");
        settings(Kind.DEFAULT_APPS, "приложения по умолчанию", "default apps", "standart ilovalar(?:ni)?");
        add(Kind.APP, RU_OPEN + "(?:приложение )?(.+)", EN_OPEN + "(?:app )?(.+)", "(.+?)" + UZ_OPEN);

        number(0,"ноль|нуль|zero|nol"); number(1,"один|одна|одну|one|bir");
        number(2,"два|две|two|ikki"); number(3,"три|three|uch");
        number(4,"четыре|four|to'rt|tort"); number(5,"пять|five|besh");
        number(6,"шесть|six|olti"); number(7,"семь|seven|yetti");
        number(8,"восемь|eight|sakkiz"); number(9,"девять|nine|to'qqiz|toqqiz");
        number(10,"десять|ten|o'n|on"); number(11,"одиннадцать|eleven"); number(12,"двенадцать|twelve");
        number(13,"тринадцать|thirteen"); number(14,"четырнадцать|fourteen"); number(15,"пятнадцать|fifteen");
        number(16,"шестнадцать|sixteen"); number(17,"семнадцать|seventeen"); number(18,"восемнадцать|eighteen");
        number(19,"девятнадцать|nineteen"); number(20,"двадцать|twenty|yigirma");
        number(30,"тридцать|thirty|o'ttiz|ottiz"); number(40,"сорок|forty|qirq");
        number(50,"пятьдесят|fifty|ellik"); number(60,"шестьдесят|sixty|oltmish");
        number(70,"семьдесят|seventy|yetmish"); number(80,"восемьдесят|eighty|sakson");
        number(90,"девяносто|ninety|to'qson|toqson"); number(100,"сто|one hundred|a hundred|yuz|bir yuz");
    }

    final Kind kind;
    final String language;
    final int value;
    final String name;

    private DeviceCommand(Kind kind, String language, int value, String name) {
        this.kind = kind;
        this.language = language;
        this.value = value;
        this.name = name;
    }

    static DeviceCommand parse(String spoken) {
        if (spoken == null || spoken.length() > 220) return null;
        String original = clean(spoken);
        String latin = uzbekLatin(original);
        for (Rule rule : RULES) {
            String text = UZ.equals(rule.language) ? latin : original.replace('ё', 'е');
            Matcher match = rule.pattern.matcher(stripPoliteness(text));
            if (!match.matches()) continue;
            String arg = match.groupCount() == 0 ? "" : match.group(1).trim();
            int value = 0;
            switch (rule.kind) {
                case TIMER: value = duration(arg); break;
                case ALARM: value = time(arg); break;
                case VOLUME: value = number(arg); if (value > 100) value = -1; break;
                case APP:
                    if (arg.length() > 48 || arg.split(" ").length > 5 || arg.matches(
                        ".*(?:яндекс\\s*музык\\p{L}*|yandex\\s*music|yandeks\\s*muzi?q[aa]\\p{L}*).*")) return null;
                    if (UZ.equals(rule.language)) arg = arg.replaceFirst("(?: ilovasini| ilovas(i)?| dasturini)$", "");
                    break;
                default: break;
            }
            return new DeviceCommand(rule.kind, rule.language, value, arg);
        }
        return null;
    }

    static String clean(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replaceAll("[‘’ʻʼ`´]", "'")
            .replaceAll("(?<=\\d)[.,](?=\\d{2}\\b)", ":")
            .replaceAll("[^\\p{L}\\p{N}':%]+", " ").replaceAll(" +", " ").trim();
    }

    static String uzbekLatin(String value) {
        String cyrillic = "абвгдеёжзийклмнопрстуфхцчшъьэюяўқғҳ";
        String[] latin = {"a","b","v","g","d","e","yo","j","z","i","y","k","l","m","n","o","p","r","s","t","u","f","x","ts","ch","sh","'","","e","yu","ya","o'","q","g'","h"};
        StringBuilder output = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); ++i) {
            char c = value.charAt(i);
            int at = cyrillic.indexOf(c);
            output.append(at < 0 ? String.valueOf(c) : latin[at]);
        }
        return output.toString();
    }

    private static String stripPoliteness(String text) {
        return SUFFIX.matcher(PREFIX.matcher(text).replaceFirst("")).replaceFirst("");
    }

    private static void settings(Kind kind, String ru, String en, String uz) {
        add(kind, RU_OPEN + "(?:" + ru + ")", EN_OPEN + "(?:" + en + ")", "(?:" + uz + ")" + UZ_OPEN);
    }

    private static void add(Kind kind, String ru, String en, String uz) {
        RULES.add(new Rule(kind, RU, ru));
        RULES.add(new Rule(kind, EN, en));
        RULES.add(new Rule(kind, UZ, uz));
    }

    private static void number(int value, String words) {
        for (String word : words.split("\\|")) NUMBERS.put(word, value);
    }

    static int number(String words) {
        words = words.trim();
        if (words.matches("[0-9]{1,4}")) return Integer.parseInt(words);
        Integer exact = NUMBERS.get(words);
        if (exact != null) return exact;
        String[] parts = words.split(" ");
        if (parts.length != 2) return -1;
        int tens = NUMBERS.getOrDefault(parts[0], -1);
        int units = NUMBERS.getOrDefault(parts[1], -1);
        return tens >= 10 && tens < 100 && tens % 10 == 0 && units >= 0 && units < 10 ? tens + units : -1;
    }

    static int duration(String words) {
        Matcher match = Pattern.compile("(.+?) (секунд(?:у|ы|а)?|сек|seconds?|secs?|soniya(?:ga)?|секунда|минут(?:у|ы|а)?|мин|minutes?|mins?|daqiqa(?:ga)?|minut(?:ga)?|час(?:а|ов)?|hours?|soat(?:ga)?)").matcher(words);
        int seconds = 0;
        int end = 0;
        int lastFactor = 3601;
        while (match.find()) {
            if (match.start() != end) return -1;
            String amount = match.group(1).trim().replaceFirst("^(?:and |и |va )", "");
            int count = amount.equals("a") || amount.equals("an") ? 1 : number(amount);
            String unit = match.group(2);
            int factor = unit.matches("час.*|hour.*|soat.*") ? 3600 :
                unit.matches("мин.*|min.*|daqiqa.*") ? 60 : 1;
            if (count < 0 || factor >= lastFactor) return -1;
            lastFactor = factor;
            seconds += count * factor;
            end = match.end();
        }
        return end == words.length() && seconds >= 1 && seconds <= 86400 ? seconds : -1;
    }

    /** Clock time in minutes; accepts spoken parts of day ("ertalab yettida", "в семь вечера", "kechqurun soat 8"). */
    static int time(String words) {
        int exact = clock(words);
        if (exact >= 0) return exact;
        String w = " " + words.trim() + " ";
        boolean evening = w.matches(".* (?:kechqurun|kechki|kechasi|tushdan keyin|вечера|вечером|дня|evening|in the evening) .*");
        w = w.replaceAll(" (?:ertalab|tongda|tonggi|kechqurun|kechki|kechasi|tushdan keyin|kunduzi|soat|утра|утром|вечера|вечером|дня|ночи|в|in the morning|in the evening|morning|evening) ", "  ")
            .replaceAll(" (?:ertalab|tongda|kechqurun|kechasi|soat|утра|вечера|ночи|в) ", " ").trim().replaceAll(" +", " ");
        int half = w.matches(".* yarim(?:da|ga)?") ? 30 : 0;
        if (half > 0) w = w.replaceFirst(" yarim(?:da|ga)?$", "");
        int value = clock(w);
        if (value < 0) value = clock(w.replaceAll("(?<=\\p{L}|\\d)(?:da|ga|ta)(?= |$)", ""));
        if (value < 0 || value + half >= 24 * 60) return -1;
        value += half;
        if (evening && value < 12 * 60) value += 12 * 60;
        return value;
    }

    private static int clock(String words) {
        Matcher digits = Pattern.compile("([0-9]{1,2})(?::([0-9]{2}))?(?: (am|pm))?").matcher(words);
        if (digits.matches()) {
            int hour = Integer.parseInt(digits.group(1));
            int minute = digits.group(2) == null ? 0 : Integer.parseInt(digits.group(2));
            String part = digits.group(3);
            if (part != null) {
                if (hour < 1 || hour > 12) return -1;
                hour = hour % 12 + ("pm".equals(part) ? 12 : 0);
            }
            return hour < 24 && minute < 60 ? 60 * hour + minute : -1;
        }
        int hour = number(words);
        if (hour >= 0 && hour < 24) return hour * 60;
        for (int i = words.indexOf(' '); i > 0; i = words.indexOf(' ', i + 1)) {
            hour = number(words.substring(0, i));
            String rest = words.substring(i + 1);
            int minute = number(rest.replaceFirst("^(?:oh |ноль |nol )", ""));
            if (hour >= 0 && hour < 24 && minute >= 0 && minute < 60) return hour * 60 + minute;
        }
        return -1;
    }

    private static final class Rule {
        final Kind kind;
        final String language;
        final Pattern pattern;
        Rule(Kind kind, String language, String pattern) {
            this.kind = kind;
            this.language = language;
            this.pattern = Pattern.compile(pattern);
        }
    }
}
