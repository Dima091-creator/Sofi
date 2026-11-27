package dev.jarvis;

import java.text.NumberFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Safe arithmetic evaluator and spoken-math converter for Uzbek, Russian and English. */
final class SofiMath {
    private static final Pattern QUESTION = Pattern.compile(
        "^(?:сколько будет|сколько|посчитай|вычисли|подсчитай|реши|how much is|what is|what's|calculate|compute|" +
            "hisobla(?:ng|b ber)?|necha bo'ladi|qancha bo'ladi) ");
    private static final Pattern UZ_SUFFIX = Pattern.compile(" ?(?:necha bo'ladi|qancha bo'ladi|nechchi|necha|hisobla(?:ng)?|teng)$");
    private static final Pattern UZ_VERB = Pattern.compile(
        "^(.+?)(?: ?ni)? (.+?)(?: ?ga) (ko'paytir|bo'l|qo'sh)(?:ing|sak|ganda|ilsa|sa)?$");
    private static final Pattern UZ_SUBTRACT = Pattern.compile("^(.+?)(?: ?dan) (.+?)(?: ?ni)? ayir(?:ing|sak|ganda|ilsa|sa)?$");

    private SofiMath() {}

    /** Converts a spoken question like "сколько будет два плюс два" to "2+2"; null when it is not arithmetic. */
    static String spoken(String text) {
        String plain = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(text)).replace('ё', 'е');
        String result = convert(plain);
        if (result == null && plain.matches(".*[\\p{IsCyrillic}].*")) result = convert(DeviceCommand.uzbekLatin(plain));
        return result;
    }

    private static String convert(String t) {
        boolean asked = QUESTION.matcher(t).find() || UZ_SUFFIX.matcher(t).find();
        t = QUESTION.matcher(t).replaceFirst("");
        t = UZ_SUFFIX.matcher(t).replaceFirst("").trim();
        Matcher verb = UZ_VERB.matcher(t);
        if (verb.matches()) t = verb.group(1) + " " + (verb.group(3).equals("ko'paytir") ? "*" : verb.group(3).equals("bo'l") ? "/" : "+") + " " + verb.group(2);
        Matcher subtract = UZ_SUBTRACT.matcher(t);
        if (subtract.matches()) t = subtract.group(1) + " - " + subtract.group(2);
        t = (" " + t + " ")
            .replaceAll(" (?:квадратный )?корень(?: квадратный)? из | square root of | (?:kvadrat )?ildiz(?:i)? ", " sqrt ")
            .replaceAll(" (?:умножить|умножь|помножить) на | multiplied by | times | x | ko'paytirish | ko'paytirilsa | karra ", " * ")
            .replaceAll(" (?:разделить|раздели|делить|поделить) на | divided by | over | bo'lish | bo'linsa ", " / ")
            .replaceAll(" плюс | plus | qo'shish | qo'shilsa | va ", " + ")
            .replaceAll(" минус | minus | ayirish | ayirilsa ", " - ")
            .replaceAll(" в степени | to the power of | darajasi ", " ^ ")
            .replaceAll(" в квадрате | squared | kvadrati ", " ^ 2 ")
            .replaceAll("(?<=\\d),(?=\\d)", ".")
            .replaceAll(" +", " ").trim();
        StringBuilder expression = new StringBuilder();
        String[] words = t.split(" ");
        boolean operator = false;
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (word.matches("[0-9]+(?:\\.[0-9]+)?|[-+*/^()]|sqrt")) {
                if (word.matches("[-+*/^]")) operator = true;
                expression.append(word.equals("sqrt") ? "sqrt" : word);
                continue;
            }
            if (word.matches("[0-9.+\\-*/^()]+") && word.matches(".*[0-9].*")) {
                if (word.matches(".*[0-9][-+*/^][0-9(].*")) operator = true;
                expression.append(word);
                continue;
            }
            int value = i + 1 < words.length ? DeviceCommand.number(word + " " + words[i + 1]) : -1;
            if (value >= 0) { expression.append(value); i++; continue; }
            value = DeviceCommand.number(word);
            if (value < 0) return null;
            expression.append(value);
        }
        if (expression.length() == 0 || (!operator && !expression.toString().contains("sqrt"))) return null;
        String result = expression.toString();
        if (!asked && !result.matches(".*[0-9].*[-+*/^].*[0-9(].*")) return null;
        try { evaluate(result); } catch (IllegalArgumentException invalid) { return null; }
        return result;
    }

    static double evaluate(String expression) {
        Parser parser = new Parser(expression.replace(" ", "").replace('×', '*').replace('÷', '/').replace(',', '.'));
        double value = parser.sum();
        if (parser.at != parser.text.length()) throw new IllegalArgumentException("Unexpected " + parser.at);
        return value;
    }

    static String format(double value, Locale locale) {
        if (Math.abs(value - Math.rint(value)) < 1e-9 && Math.abs(value) < 1e15) return String.valueOf((long) Math.rint(value));
        NumberFormat format = NumberFormat.getNumberInstance(locale);
        format.setMaximumFractionDigits(6);
        format.setGroupingUsed(false);
        return format.format(value);
    }

    static String duration(int seconds, String language) {
        int hours = seconds / 3600, minutes = seconds % 3600 / 60, rest = seconds % 60;
        StringBuilder text = new StringBuilder();
        if (hours > 0) text.append(hours).append(SofiReplies.pick(language, " ч", " h", " soat"));
        if (minutes > 0) text.append(text.length() > 0 ? " " : "").append(minutes).append(SofiReplies.pick(language, " мин", " min", " daqiqa"));
        if (rest > 0 || text.length() == 0) text.append(text.length() > 0 ? " " : "").append(rest).append(SofiReplies.pick(language, " с", " s", " soniya"));
        return text.toString();
    }

    private static final class Parser {
        final String text;
        int at;
        int depth;

        Parser(String text) {
            if (text.isEmpty() || text.length() > 200) throw new IllegalArgumentException("Empty expression");
            this.text = text;
        }

        double sum() {
            double value = product();
            while (at < text.length()) {
                char c = text.charAt(at);
                if (c == '+') { at++; value += product(); }
                else if (c == '-') { at++; value -= product(); }
                else break;
            }
            return value;
        }

        double product() {
            double value = power();
            while (at < text.length()) {
                char c = text.charAt(at);
                if (c == '*') { at++; value *= power(); }
                else if (c == '/') { at++; value /= power(); }
                else break;
            }
            return value;
        }

        double power() {
            double base = unary();
            if (at < text.length() && text.charAt(at) == '^') { at++; return Math.pow(base, power()); }
            return base;
        }

        double unary() {
            if (at < text.length() && text.charAt(at) == '-') { at++; return -unary(); }
            if (at < text.length() && text.charAt(at) == '+') { at++; return unary(); }
            return atom();
        }

        double atom() {
            if (++depth > 40) throw new IllegalArgumentException("Too deep");
            try {
                if (text.startsWith("sqrt", at)) { at += 4; return Math.sqrt(atom()); }
                if (at < text.length() && text.charAt(at) == '(') {
                    at++;
                    double value = sum();
                    if (at >= text.length() || text.charAt(at) != ')') throw new IllegalArgumentException("Missing )");
                    at++;
                    return value;
                }
                int start = at;
                while (at < text.length() && (Character.isDigit(text.charAt(at)) || text.charAt(at) == '.')) at++;
                if (start == at) throw new IllegalArgumentException("Number expected at " + at);
                return Double.parseDouble(text.substring(start, at));
            } finally { depth--; }
        }
    }
}
