package dev.jarvis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Uzbek command vocabulary: biasing words for the Zipformer decoder and a tolerant corrector that maps
 * misrecognized words to the nearest command word ("taymar" → "taymer"). Corrections are only used when the
 * original text was not understood; uncertain ones (numbers, short words, two-letter edits) need a "yes".
 */
final class SofiUzbekCommands {
    private SofiUzbekCommands() {}

    static final String[] COMMANDS = {
        "taymer", "taymerni", "taymerga", "taymerlar", "taymerda", "qo'y", "qo'ying", "qo'yib", "qo'ygin",
        "o'chir", "o'chiring", "o'chirib", "o'chirgin", "yoq", "yoqing", "yoqib", "yoqgin", "och", "oching", "ochib",
        "to'xtat", "to'xtating", "to'xtatib", "davom", "ettir", "ettiring", "bekor", "qil", "qiling", "qilib",
        "ovoz", "ovozni", "ovozini", "ovozsiz", "pasaytir", "pasaytiring", "pasaytirib", "ko'tar", "ko'taring", "ko'tarib",
        "baland", "balandroq", "balandlat", "past", "pastroq", "biroz", "ozgina", "chiroq", "chiroqni", "fonar", "fonarni",
        "batareya", "batareyani", "zaryad", "necha", "nechi", "qancha", "soat", "soatga", "daqiqa", "daqiqaga",
        "daqiqadan", "minut", "minutga", "soniya", "soniyaga", "sekund", "budilnik", "budilnikni", "uyg'otgich",
        "eslat", "eslatma", "eslatmani", "eslatmalar", "eslatib", "eslatgin", "qo'shiq", "qo'shiqni", "qo'shiqqa",
        "musiqa", "musiqani", "keyingi", "keyingisi", "oldingi", "oldingisi", "pauza", "ilova", "ilovani",
        "sozlamalar", "sozlamalarni", "sozlamalarini", "bluetooth", "wifi", "internet", "kamera", "galereya",
        "qoldi", "bo'ldi", "hozir", "vaqt", "sana", "bugun", "ertaga", "trek", "yana", "takrorla", "tasodifiy",
        "yorqinlik", "eslab", "qol", "yodda", "tut", "unut", "yozib", "yoz", "hisobla", "ko'paytir", "qo'sh", "ayir",
    };
    static final String[] NUMBERS = {
        "bir", "ikki", "uch", "to'rt", "besh", "olti", "yetti", "sakkiz", "to'qqiz", "o'n", "yigirma", "o'ttiz",
        "qirq", "ellik", "oltmish", "yetmish", "sakson", "to'qson", "yuz", "yarim",
    };
    /** Frequent non-command words that must never be "corrected" into commands. */
    private static final String[] KEEP = {
        "va", "keyin", "so'ng", "iltimos", "menga", "meni", "mening", "nima", "uchun", "bilan", "sofi", "sofiya", "hey",
        "ham", "endi", "shu", "bu", "u", "bor", "yo'q", "ha", "kerak", "emas", "qanday", "qaysi", "qachon", "nega",
        "salom", "rahmat", "yaxshi", "juda", "bosh", "sahifa", "uy", "ish", "kun", "tun", "kecha",
    };
    /** Words that bias the Uzbek decoder towards the command vocabulary ("/" separates entries). */
    static final String HOTWORDS = String.join("/", Arrays.asList(
        "taymer", "taymerni", "qo'y", "o'chir", "yoq", "och", "to'xtat", "davom ettir", "bekor qil", "ovozni",
        "pasaytir", "ko'tar", "chiroqni", "qo'shiq", "musiqa", "daqiqa", "daqiqaga", "soniya", "budilnik", "eslat",
        "batareya", "sozlamalar", "keyingi", "oldingi", "necha", "qancha"));

    private static final Map<String, String> KNOWN = new HashMap<>();
    private static final Set<String> NUMBER_KEYS = new HashSet<>();
    private static final List<String> TARGETS = new ArrayList<>();

    static {
        for (String word : COMMANDS) { KNOWN.put(key(word), word); TARGETS.add(word); }
        for (String word : NUMBERS) { KNOWN.put(key(word), word); TARGETS.add(word); NUMBER_KEYS.add(key(word)); }
        for (String word : KEEP) KNOWN.put(key(word), word);
    }

    static final class Correction {
        final String text;
        final boolean strong;
        final List<String> changes;
        Correction(String text, boolean strong, List<String> changes) { this.text = text; this.strong = strong; this.changes = changes; }
    }

    /** Returns the corrected command text, or null when no word needed a correction. */
    static Correction correct(String text) {
        if (text == null) return null;
        String[] words = normalize(text).split(" ");
        List<String> changes = new ArrayList<>();
        boolean strong = true;
        StringBuilder out = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            String replacement = word;
            String k = key(word);
            if (!KNOWN.containsKey(k) && k.length() >= 4 && k.chars().allMatch(Character::isLetter)) {
                int allowed = k.length() <= 5 ? 1 : 2;
                String best = null;
                int bestDistance = Integer.MAX_VALUE;
                boolean tie = false;
                for (String target : TARGETS) {
                    String t = key(target);
                    if (Math.abs(t.length() - k.length()) > allowed) continue;
                    int d = distance(k, t);
                    if (d < bestDistance) { bestDistance = d; best = target; tie = false; }
                    else if (d == bestDistance && !key(best).equals(t)) {
                        // speech recognizers mostly drop letters: prefer the longer word, a same-length rival is a tie
                        if (t.length() > key(best).length()) { best = target; tie = false; }
                        else if (t.length() == key(best).length()) tie = true;
                    }
                }
                if (best != null && !tie && bestDistance <= allowed) {
                    replacement = best;
                    changes.add(word + "→" + best);
                    boolean number = NUMBER_KEYS.contains(key(best));
                    if (number || bestDistance > 1 || k.length() < 5 || k.charAt(0) != key(best).charAt(0)) strong = false;
                }
            }
            out.append(out.length() == 0 ? "" : " ").append(replacement);
        }
        return changes.isEmpty() ? null : new Correction(out.toString(), strong, changes);
    }

    static String normalize(String text) {
        return SofiUzbekRecognizer.normalize(text).toLowerCase(Locale.ROOT)
            .replaceAll("[‘’ʻʼ`´]", "'").replaceAll("[^\\p{L}\\p{N}' ]+", " ").replaceAll(" +", " ").trim();
    }

    private static String key(String word) { return word.toLowerCase(Locale.ROOT).replace("'", "").replace("‘", ""); }

    static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] current = new int[b.length() + 1];
            current[0] = i;
            for (int j = 1; j <= b.length(); j++)
                current[j] = Math.min(Math.min(previous[j] + 1, current[j - 1] + 1), previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            previous = current;
        }
        return previous[b.length()];
    }
}
