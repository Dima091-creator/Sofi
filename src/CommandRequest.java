package dev.jarvis;

import java.util.regex.Pattern;

public final class CommandRequest {
    private static final Pattern ADDRESS = Pattern.compile(
        "^(?:(?:эй|софи(?:я|и)?|пожалуйста|давай|будь добр(?:а)?|(?:а |ты )?можешь(?: ли ты)?|"
            + "не мог(?:ла)? бы(?: ты)?|hey|sofi(?:ya)?|sophie|please|would you mind|(?:can|could|would|will) you|iltimos|menga) )+");
    private static final Pattern EXPLANATION = Pattern.compile(
        "^(?:как|почему|зачем|что|объясни|переведи|расскажи|скажи как|покажи как|например|не|"
            + "how|why|what|explain|translate|tell me|show me how|do not|don't|never|"
            + "qanday|nega|nima uchun|tushuntir(?:ing)?|tarjima|misol)(?: |$)");
    private static final Pattern UZBEK_NEGATION = Pattern.compile(
        "(?:^| )(?:ochma|yoqma|qo'yma|chalma|boshlama|topma|qidirma|izlama|"
            + "o'chirma|to'xtatma|tushirma|o'tma|almashtirma)(?:ng|nglar)?(?: |$)");
    private static final Pattern MUSIC = Pattern.compile(
        "(?:^| )(?:яндекс|музык\\p{L}*|музон|пес\\p{L}*|трек\\p{L}*|плейлист\\p{L}*|плеер\\p{L}*|"
            + "yandex|yandeks|music|song|track|playlist|player|playback|musiqa\\p{L}*|muzika\\p{L}*|qo'shi[\\p{L}']*|trek\\p{L}*)(?: |$)");
    private static final Pattern OPEN = Pattern.compile(
        "^(?:открой(?:те)?|открыть|запусти(?:те)?|запустить|зайди в|перейди в|open(?: up)?|opening|launch|start) |"
            + "(?:^| )(?:och(?:ing|ib ber(?:ing|asanmi|asizmi)?|asanmi|asizmi)?|ishga tushir(?:ing|ib ber(?:ing)?)?)$");
    private static final Pattern PLAY = Pattern.compile(
        "^(?:включи(?:те|ть)?|поставь(?:те)?|поставить|воспроизведи(?:те)?|сыграй(?:те)?|вруби|"
            + "возобнови(?:те)?|продолжи(?:те)?|хочу послушать|послушаем|play|playing|put on|resume|continue|"
            + "start playing|i want to listen to|let's listen to) |"
            + "(?:^| )(?:yoq|qo'y|chal|ijro et|boshla|davom ettir)(?:ing|ib ber(?:ing)?|asanmi|asizmi)?$");
    private static final Pattern PAUSE = Pattern.compile(
        "^(?:пауза|поставь на паузу|сделай паузу|приостанови(?:те)?|останови(?:те)?|выключи(?:те)?|"
            + "pause|pausing|stop|hold)(?: |$)|"
            + "(?:^| )(?:pauza(?:ga qo'y| qil)?|to'xtat|o'chir)(?:ing|ib ber(?:ing)?|asanmi|asizmi)?$");
    private static final Pattern NEXT = Pattern.compile(
        "^(?:(?:переключи(?:те)?|перейди(?:те)?) на |на |go to (?:the )?)?"
            + "(?:следующ\\p{L}*|трек вперед|пропусти(?:те)?|next|skip|keyingi)(?: |$)");
    private static final Pattern PREVIOUS = Pattern.compile(
        "^(?:(?:переключи(?:те)?|перейди(?:те)?) на |на |go to (?:the )?)?"
            + "(?:предыдущ\\p{L}*|трек назад|previous|go back|oldingi|avvalgi)(?: |$)");
    private static final Pattern SEARCH = Pattern.compile(
        "^(?:найди(?:те)?|найти|поищи(?:те)?|отыщи(?:те)?|find|search(?: for)?|look (?:for|up)) |"
            + "(?:^| )(?:top|qidir|izla)(?:ng|ing|ib ber(?:ing)?|asanmi|asizmi)?$");

    private CommandRequest() {}

    public static boolean acceptsMusic(String original, String action, String title) {
        String request = stripAddress(DeviceCommand.clean(original));
        if (request.length() < 3 || EXPLANATION.matcher(request).find()) return false;
        String latin = DeviceCommand.uzbekLatin(request);
        if (EXPLANATION.matcher(latin).find() || UZBEK_NEGATION.matcher(latin).find()) return false;
        String target = DeviceCommand.clean(title);
        if (!target.isEmpty() && !hasWords(request, target)
            && !hasWords(latin, DeviceCommand.uzbekLatin(target))) return false;
        boolean music = MUSIC.matcher(request).find() || MUSIC.matcher(latin).find();
        switch (action) {
            case "OPEN": return music && matches(OPEN, request, latin);
            case "PLAY": return (music || !target.isEmpty()) && matches(PLAY, request, latin);
            case "PAUSE": return (music || request.equals("pause") || request.equals("пауза") || latin.equals("pauza"))
                    && matches(PAUSE, request, latin);
            case "NEXT": return music && matches(NEXT, request, latin);
            case "PREVIOUS": return music && matches(PREVIOUS, request, latin);
            case "SEARCH": return !target.isEmpty() && music && matches(SEARCH, request, latin);
            default: return false;
        }
    }

    public static String unclearMusic(String language) {
        if (DeviceCommand.UZ.equals(language)) return "Musiqa bilan nima qilishni aniqroq ayting.";
        if (DeviceCommand.EN.equals(language)) return "Tell me which track or playback action you want.";
        return "Скажи, какой трек включить или что сделать с музыкой.";
    }

    private static String stripAddress(String text) {
        return ADDRESS.matcher(text).replaceFirst("");
    }

    private static boolean hasWords(String text, String phrase) {
        return (" " + text + " ").contains(" " + phrase + " ");
    }

    private static boolean matches(Pattern pattern, String request, String latin) {
        return pattern.matcher(request).find() || pattern.matcher(latin).find();
    }
}
