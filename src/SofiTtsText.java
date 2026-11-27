package dev.jarvis;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SofiTtsText {
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\p{N}.,:/-])([0-9]|1[0-9]|20)(?![\\p{L}\\p{N}]|[.,:/-][0-9])");
    private static final String[][] SMALL = {
        {"ноль","один","два","три","четыре","пять","шесть","семь","восемь","девять","десять","одиннадцать","двенадцать","тринадцать","четырнадцать","пятнадцать","шестнадцать","семнадцать","восемнадцать","девятнадцать","двадцать"},
        {"nol","bir","ikki","uch","to‘rt","besh","olti","yetti","sakkiz","to‘qqiz","o‘n","o‘n bir","o‘n ikki","o‘n uch","o‘n to‘rt","o‘n besh","o‘n olti","o‘n yetti","o‘n sakkiz","o‘n to‘qqiz","yigirma"},
        {"zero","one","two","three","four","five","six","seven","eight","nine","ten","eleven","twelve","thirteen","fourteen","fifteen","sixteen","seventeen","eighteen","nineteen","twenty"}
    };

    private SofiTtsText() {}

    public static String forAnswer(String text, String locale) {
        if (text == null || text.isEmpty()) return "";
        String cleaned = clean(text, locale);
        SofiDiagnostics.entry("TTS · " + locale + " · " + cleaned);
        return cleaned;
    }

    static String clean(String text, String locale) {
        int lang = locale.startsWith("uz") ? 1 : locale.startsWith("en") ? 2 : 0;
        String onScreen = new String[]{"Код показан на экране.", "Kod ekranda ko‘rsatilgan.", "The code is on screen."}[lang];
        String plain = text.replaceAll("(?ms)^\\s*(?:```|~~~)[^\\r\\n]*[\\r\\n].*?(?:^\\s*(?:```|~~~)[^\\r\\n]*|\\z)", Matcher.quoteReplacement(onScreen));
        plain = SofiSpeech.forAnswer(plain, locale)
            .replaceAll("!\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
            .replaceAll("\\[([^\\]]+)\\]\\((?:https?://|mailto:)[^)]*\\)", "$1")
            .replaceAll("(?i)(?:https?://|www\\.)[^\\s<>()]+", "")
            .replaceAll("(?i)<(?:br|/p|/li|/h[1-6])\\s*/?>", "\n")
            .replaceAll("<[A-Za-z/][^<>]{0,110}>", "")
            .replace("&amp;", new String[]{" и ", " va ", " and "}[lang]).replace("&nbsp;", " ")
            .replaceAll("(?m)^\\s{0,3}(?:#{1,6}\\s+|>[ ]?|[-*+] +|\\d+[.)] +)", "")
            .replaceAll("(?m)^\\s*\\|?(?:[ :|-]*---[ :|-]*)\\s*$", "")
            .replaceAll("(?m)^\\s*[-*_]{3,}\\s*$", "")
            .replaceAll("(?:\\*\\*|__|~~|`+)", "").replaceAll("(?<!\\w)[*_](?=\\S)|(?<=\\S)[*_](?!\\w)", "")
            .replaceAll("(?m)^\\s*\\||\\|\\s*$", "")
            .replace(" | ", ", ")
            .replaceAll("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27FF}\\x{FE0F}\\x{200D}]", "")
            .replaceAll("[ \\t]*[\\r\\n]+[ \\t]*", "\n")
            .replaceAll("[ \\t]{2,}", " ").trim();
        if (plain.startsWith("{") && plain.endsWith("}") &&
            plain.matches("(?s).*\"(?:music|command|internal_action)\"\\s*:.*")) return "";
        Matcher found = NUMBER.matcher(plain);
        StringBuffer spoken = new StringBuffer();
        while (found.find()) found.appendReplacement(spoken, SMALL[lang][Integer.parseInt(found.group(1))]);
        return found.appendTail(spoken).toString().trim();
    }
}
