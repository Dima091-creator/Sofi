package dev.jarvis;

import java.util.List;

/** Language helpers and short fixed replies in Uzbek, Russian and English. */
final class SofiReplies {
    private SofiReplies() {}

    static String shortLanguage(String language) {
        if (language == null) return "ru";
        String value = language.toLowerCase(java.util.Locale.ROOT);
        if (value.startsWith("uz")) return "uz";
        if (value.startsWith("en")) return "en";
        return "ru";
    }

    static String fullLocale(String language) {
        switch (shortLanguage(language)) {
            case "uz": return DeviceCommand.UZ;
            case "en": return DeviceCommand.EN;
            default: return DeviceCommand.RU;
        }
    }

    static String pick(String language, String ru, String en, String uz) {
        switch (shortLanguage(language)) {
            case "uz": return uz;
            case "en": return en;
            default: return ru;
        }
    }

    /** Normalized text in its own script plus, after a tab, its Uzbek Latin transliteration. */
    private static String plain(String text) {
        String normalized = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(text));
        return normalized + "\t" + SofiLanguageEngine.uzbek(normalized);
    }

    private static boolean either(String both, String regex) {
        int tab = both.indexOf('\t');
        return both.substring(0, tab).matches(regex) || both.substring(tab + 1).matches(regex);
    }

    static boolean yes(String text) {
        String word = "(?:да|ага|угу|конечно|подтверждаю|давай|выполняй|делай|точно|yes|yeah|yep|sure|confirm|ok|okay|do it|go ahead|" +
            "ha|xa|albatta|tasdiqlayman|mayli|bajar|bajaring|bo'pti|xo'p)";
        return either(plain(text), word + "(?: " + word + ")?(?: (?:пожалуйста|please|iltimos))?");
    }

    static boolean no(String text) {
        return either(plain(text), "(?:нет|не надо|не нужно|отмена|отмени|не делай|no|nope|cancel|don't|do not|stop|" +
            "yo'q|yoq|kerak emas|bekor qil|bekor qiling|qilma|qilmang)(?: (?:пожалуйста|please|iltimos))?");
    }

    static String didYouMean(String language, String text) {
        return pick(language, "Вы имели в виду «" + text + "»? Скажите да или нет.", "Did you mean “" + text + "”? Say yes or no.",
            "“" + text + "” demoqchimisiz? Ha yoki yo'q deng.");
    }

    static String cancelled(String language) { return pick(language, "Хорошо, отменила.", "Okay, cancelled.", "Mayli, bekor qildim."); }

    static String needsInternet(String language) {
        return pick(language, "Для этого нужен интернет, а сейчас его нет. Команды устройства работают и без него.",
            "That needs the internet, and I'm offline right now. Device commands still work.",
            "Buning uchun internet kerak, hozir esa u yo‘q. Qurilma buyruqlari internetsiz ham ishlaydi.");
    }

    static String partlyOffline(String language, List<String> skipped) {
        String list = String.join("; ", skipped);
        return pick(language, "Без интернета не смогла понять: " + list + ".",
            "Without internet I couldn't understand: " + list + ".",
            "Internetsiz tushunolmadim: " + list + ".");
    }

    static String cloudStopped(String language) {
        return pick(language, "Связь с облаком прервалась, дальше обработала команду на устройстве.",
            "The cloud connection dropped, so I finished on the device.",
            "Bulut bilan aloqa uzildi, qolganini qurilmada bajardim.");
    }

    static String cloudTimeout(String language) {
        return pick(language, "Облачная модель не ответила вовремя. Повтори, пожалуйста, или скажи короче.",
            "The cloud model didn't answer in time. Please try again.",
            "Bulut modeli o‘z vaqtida javob bermadi. Iltimos, qayta ayting.");
    }

    static String cloudFailedAfterActions(String language) {
        return pick(language, "Облачная модель не ответила, но часть действий уже выполнена.",
            "The cloud model stopped responding, but some actions were already done.",
            "Bulut modeli javob bermadi, lekin ayrim amallar bajarildi.");
    }

    /** Offline replies to simple conversational phrases; null when the phrase is not small talk. */
    static String smallTalk(String text, String language) {
        String name = "(?:sofi|sofiya|софи|софия)";
        String normalized = SofiLanguageEngine.normalize(text).replaceFirst("^(?:эй |hey )?" + name + " ", "")
            .replaceFirst(" " + name + "$", "");
        String t = normalized + "\t" + SofiLanguageEngine.uzbek(normalized);
        if (either(t, "(?:привет|здравствуй|здравствуйте|добрый (?:день|вечер)|доброе утро|hello|hi|hey|good (?:morning|evening|afternoon)|" +
            "salom|assalomu alaykum|assalomu aleykum|xayrli (?:tong|kun|kech))(?: (?:sofi|софи))?"))
            return pick(language, "Привет! Чем помочь?", "Hi! How can I help?", "Salom! Qanday yordam beray?");
        if (either(t, "(?:как (?:у тебя )?дела|как ты|how are you(?: doing)?|how's it going|qalaysan|qalaysiz|ishlar qalay|yaxshimisan|yaxshimisiz)"))
            return pick(language, "Всё хорошо, спасибо! Готова помочь.", "I'm doing well, thanks! Ready to help.",
                "Yaxshi, rahmat! Yordam berishga tayyorman.");
        if (either(t, "(?:спасибо|благодарю|спасибо большое|thanks|thank you|thank you very much|rahmat|katta rahmat|tashakkur)(?: (?:sofi|софи))?"))
            return pick(language, "Пожалуйста!", "You're welcome!", "Arzimaydi!");
        if (either(t, "(?:пока|до свидания|спокойной ночи|bye|goodbye|good night|xayr|xayrli tun|ko'rishguncha)"))
            return pick(language, "До встречи!", "See you!", "Ko‘rishguncha!");
        return null;
    }
}
