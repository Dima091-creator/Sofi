package dev.jarvis;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SpokenEquation {
    enum Language {
        RU("Формула показана на экране.", "это выражение"),
        UZ("Formula ekranda ko‘rsatilgan.", "bu ifoda"),
        EN("The formula is shown on screen.", "this expression");

        final String onScreen;
        final String inlineFallback;

        Language(String onScreen, String inlineFallback) {
            this.onScreen = onScreen;
            this.inlineFallback = inlineFallback;
        }

        static Language from(String locale) {
            String code = locale == null ? "" : Locale.forLanguageTag(locale).getLanguage();
            if ("uz".equals(code)) return UZ;
            return "en".equals(code) ? EN : RU;
        }

        String say(String ru, String uz, String en) {
            if (this == UZ) return uz;
            return this == EN ? en : ru;
        }
    }

    private static final Pattern SUPER = Pattern.compile("[⁰¹²³⁴⁵⁶⁷⁸⁹⁻]+");
    private static final Pattern LAYOUT = Pattern.compile(
        "\\\\(?:left|right|big|Big|bigl|bigr|Bigl|Bigr|displaystyle|textstyle|quad|qquad|limits|nolimits)(?![A-Za-z])|\\\\[,;!: ]");
    private static final String[] LETTERS_RU = {"а", "бэ", "цэ", "дэ", "э", "эф", "гэ", "аш", "и",
        "джей", "ка", "эль", "эм", "эн", "о", "пэ", "ку", "эр", "эс", "тэ", "у", "вэ", "дубль вэ", "икс", "игрек", "зет"};
    private static final String[] LETTERS_UZ = {"a", "be", "se", "de", "e", "ef", "ge", "ash", "i",
        "jey", "ka", "el", "em", "en", "o", "pe", "ku", "er", "es", "te", "u", "ve", "dubl ve", "iks", "igrek", "zet"};

    private final String input;
    private final Language language;
    private int position;
    private int depth;

    private SpokenEquation(String input, Language language) {
        this.input = input;
        this.language = language;
    }

    static String read(String formula, Language language) {
        if (formula.length() > 420) return null;
        String input = normalize(formula).trim();
        if (input.isEmpty()) return null;
        try {
            SpokenEquation reader = new SpokenEquation(input, language);
            Form answer = reader.relation();
            reader.spaces();
            return reader.position == input.length() && answer.text.length() <= 650 ? answer.text : null;
        } catch (UnsupportedEquation ignored) {
            return null;
        }
    }

    private static String normalize(String input) {
        String digits = input.replaceAll("(?<=\\d)(?:\\\\,|[\\u2009\\u202f])(?=\\d{3}(?!\\d))", "");
        String value = LAYOUT.matcher(digits).replaceAll(" ").replace('−', '-').replace('×', '*')
            .replace('·', '*').replace('⋅', '*').replace('÷', '/')
            .replace("\\%", "%").replace("\\{", "(").replace("\\}", ")")
            .replace("\\lvert", "|").replace("\\rvert", "|");
        Matcher matcher = SUPER.matcher(value);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            StringBuilder exponent = new StringBuilder();
            for (char c : matcher.group().toCharArray()) {
                exponent.append(c == '⁻' ? '-' : (char) ('0' + "⁰¹²³⁴⁵⁶⁷⁸⁹".indexOf(c)));
            }
            matcher.appendReplacement(output, "^{" + exponent + "}");
        }
        return matcher.appendTail(output).toString();
    }

    private Form relation() throws UnsupportedEquation {
        if (++depth > 25) throw new UnsupportedEquation();
        try {
            Form left = sum();
            for (String operator; (operator = takeAny("\\leq", "\\le", "\\geq", "\\ge", "\\neq", "\\ne",
                "\\approx", "\\simeq", "\\equiv", "<=", ">=", "!=", "≤", "≥", "≠", "≈", "=", "<", ">")) != null; ) {
                left = combine(left, relationWord(operator), sum(), 1);
            }
            return left;
        } finally {
            --depth;
        }
    }

    private Form sum() throws UnsupportedEquation {
        Form left = product();
        for (String operator; (operator = takeAny("+", "-", "\\pm", "±")) != null; ) {
            String verb = "+".equals(operator) ? language.say("плюс", "plyus", "plus")
                : "-".equals(operator) ? language.say("минус", "minus", "minus")
                : language.say("плюс или минус", "plyus yoki minus", "plus or minus");
            Form right = product();
            left = combine(left, verb, right, 2, "+".equals(operator) ? 2 : 3);
        }
        return left;
    }

    private Form product() throws UnsupportedEquation {
        Form left = unary();
        while (true) {
            String operator = takeAny("*", "/", "\\times", "\\cdot", "\\div");
            if ("/".equals(operator) || "\\div".equals(operator)) {
                left = combine(left, language.say("разделить на", "taqsim", "divided by"), unary(), 3, 4);
            } else if (operator != null || startsAtom()) {
                Form right = unary();
                left = operator == null && (left.literal || right.literal)
                    ? new Form(left.text + " " + right.text, Math.min(left.priority, right.priority))
                    : combine(left, language.say("умножить на", "karra", "times"), right, 3);
            } else {
                return left;
            }
        }
    }

    private Form unary() throws UnsupportedEquation {
        String operator = takeAny("+", "-");
        Form value = power();
        if (operator == null) return value;
        String word = "-".equals(operator) ? language.say("минус", "minus", "negative")
            : language.say("плюс", "plyus", "positive");
        return new Form(word + " " + group(value, 4), 4);
    }

    private Form power() throws UnsupportedEquation {
        Form base = atom();
        for (String marker; (marker = takeAny("^", "_", "%", "'")) != null; ) {
            if ("%".equals(marker)) {
                base = new Form(group(base, 4) + language.say(" процентов", " foiz", " percent"), 4);
            } else if ("'".equals(marker)) {
                base = new Form(group(base, 4) + language.say(" штрих", " shtrix", " prime"), 4);
            } else {
                Form exponent = argument();
                if ("_".equals(marker)) {
                    base = new Form(group(base, 4) + language.say(" с индексом ", " indeks ", " subscript ") + exponent.text, 4);
                } else {
                    base = raised(base, exponent);
                }
            }
        }
        return base;
    }

    private Form atom() throws UnsupportedEquation {
        spaces();
        if (position == input.length()) throw new UnsupportedEquation();
        char current = input.charAt(position++);
        if (current == '(' || current == '{' || current == '[' || current == '|') {
            Form inner = relation();
            require(current == '(' ? ')' : current == '{' ? '}' : current == '[' ? ']' : '|');
            if (current == '|') return new Form(language.say("модуль выражения ", "modul ichida ", "absolute value of ") + inner.text, 4);
            return inner;
        }
        if (Character.isDigit(current)) return number(position - 1);
        if (current == '\\') return command();
        if (current == '√') return radical(false);
        if (current == '∞') return new Form(language.say("бесконечность", "cheksizlik", "infinity"), 5);
        if (Character.isLetter(current)) return variable(current);
        throw new UnsupportedEquation();
    }

    private Form number(int start) {
        boolean point = false;
        while (position < input.length()) {
            char next = input.charAt(position);
            if (!point && (next == ',' || next == '.') && position + 1 < input.length()
                && Character.isDigit(input.charAt(position + 1))) {
                point = true;
            } else if (!Character.isDigit(next)) {
                break;
            }
            ++position;
        }
        String value = input.substring(start, position);
        return new Form(language == Language.EN ? value.replace(',', '.') : value.replace('.', ','), 5);
    }

    private Form argument() throws UnsupportedEquation {
        spaces();
        if (position < input.length() && Character.isDigit(input.charAt(position))) {
            return new Form(String.valueOf(input.charAt(position++)), 5);
        }
        return atom();
    }

    private Form command() throws UnsupportedEquation {
        int start = position;
        while (position < input.length() && isAsciiLetter(input.charAt(position))) ++position;
        String name = input.substring(start, position);
        switch (name) {
            case "frac": case "dfrac": case "tfrac":
                return fraction(argument(), argument());
            case "sqrt":
                return radical(true);
            case "text": case "textrm": case "mathrm":
                return mathText();
            case "boxed": case "mathbf": case "mathit": case "mathsf": case "mathbb": case "boldsymbol":
                return argument();
            case "sin": case "cos": case "tan": case "tg": case "log": case "ln": case "exp":
                return function(name);
            case "infty":
                return new Form(language.say("бесконечность", "cheksizlik", "infinity"), 5);
            default:
                String symbol = greek(name);
                if (symbol != null) return new Form(symbol, 5);
                throw new UnsupportedEquation();
        }
    }

    private Form mathText() throws UnsupportedEquation {
        require('{');
        int end = input.indexOf('}', position);
        if (end < 0) throw new UnsupportedEquation();
        String value = input.substring(position, end).trim();
        if (value.isEmpty() || !value.matches("[\\p{L}\\p{M}\\p{N}\\s.,%'’–-]{1,100}")) throw new UnsupportedEquation();
        position = end + 1;
        return new Form(value, 5, true);
    }

    private Form variable(char c) throws UnsupportedEquation {
        char lower = Character.toLowerCase(c);
        if (lower >= 'a' && lower <= 'z') {
            String text = language.say(LETTERS_RU[lower - 'a'], LETTERS_UZ[lower - 'a'], String.valueOf(c));
            return new Form(text, 5);
        }
        int index = "αβγδεζηθικλμνξοπρστυφχψω".indexOf(lower);
        if (index >= 0) {
            String[] names = {"alpha","beta","gamma","delta","epsilon","zeta","eta","theta","iota","kappa",
                "lambda","mu","nu","xi","omicron","pi","rho","sigma","tau","upsilon","phi","chi","psi","omega"};
            return new Form(greek(names[index]), 5);
        }
        if (lower >= 'а' && lower <= 'я') return new Form(String.valueOf(c), 5);
        throw new UnsupportedEquation();
    }

    private String greek(String name) {
        name = name.toLowerCase(Locale.ROOT);
        switch (name) {
            case "alpha": return language.say("альфа", "alfa", "alpha");
            case "beta": return language.say("бета", "beta", "beta");
            case "gamma": return language.say("гамма", "gamma", "gamma");
            case "delta": return language.say("дельта", "delta", "delta");
            case "epsilon": case "varepsilon": return language.say("эпсилон", "epsilon", "epsilon");
            case "zeta": return language.say("дзета", "dzeta", "zeta");
            case "eta": return language.say("эта", "eta", "eta");
            case "theta": case "vartheta": return language.say("тета", "teta", "theta");
            case "iota": return language.say("йота", "yota", "iota");
            case "kappa": return language.say("каппа", "kappa", "kappa");
            case "lambda": return language.say("лямбда", "lambda", "lambda");
            case "mu": return language.say("мю", "myu", "mu");
            case "nu": return language.say("ню", "nyu", "nu");
            case "xi": return language.say("кси", "ksi", "xi");
            case "omicron": return language.say("омикрон", "omikron", "omicron");
            case "pi": case "varpi": return language.say("пи", "pi", "pi");
            case "rho": return language.say("ро", "ro", "rho");
            case "sigma": return language.say("сигма", "sigma", "sigma");
            case "tau": return language.say("тау", "tau", "tau");
            case "upsilon": return language.say("ипсилон", "ipsilon", "upsilon");
            case "phi": case "varphi": return language.say("фи", "fi", "phi");
            case "chi": return language.say("хи", "xi", "chi");
            case "psi": return language.say("пси", "psi", "psi");
            case "omega": return language.say("омега", "omega", "omega");
            default: return null;
        }
    }

    private Form function(String name) throws UnsupportedEquation {
        String word;
        switch (name) {
            case "sin": word = language.say("синус", "sinus", "sine of"); break;
            case "cos": word = language.say("косинус", "kosinus", "cosine of"); break;
            case "tan": case "tg": word = language.say("тангенс", "tangens", "tangent of"); break;
            case "log": word = language.say("логарифм", "logarifm", "log of"); break;
            case "ln": word = language.say("натуральный логарифм", "natural logarifm", "natural log of"); break;
            default: word = language.say("экспонента", "eksponenta", "exponential of");
        }
        spaces();
        char next = position < input.length() ? input.charAt(position) : 0;
        Form value = (next == '(' || next == '{' || next == '[') ? atom() : boundedUnary();
        return new Form(word + " " + group(value, 3), 4);
    }

    private Form boundedUnary() throws UnsupportedEquation {
        if (++depth > 25) throw new UnsupportedEquation();
        try {
            return unary();
        } finally {
            --depth;
        }
    }

    private Form radical(boolean latex) throws UnsupportedEquation {
        Form index = null;
        if (latex && takeAny("[") != null) {
            index = relation();
            require(']');
        }
        Form radicand = argument();
        boolean simple = radicand.priority >= 3;
        String target = simple ? radicand.text : language.say("выражения ", "ifoda ", "the expression ") + radicand.text;
        if (index == null || "2".equals(index.text)) return new Form(language.say(
            "квадратный корень из ", "kvadrat ildiz ostida ", "the square root of ") + target, 4);
        if ("3".equals(index.text)) return new Form(language.say(
            "кубический корень из ", "kub ildiz ostida ", "the cube root of ") + target, 4);
        return new Form(language.say("корень степени ", "darajasi ", "root of degree ")
            + index.text + language.say(" из ", ", ildiz ostida ", " of ") + target, 4);
    }

    private Form fraction(Form top, Form bottom) {
        if ("1".equals(top.text) && "2".equals(bottom.text)) {
            return new Form(language.say("одна вторая", "ikkidan bir", "one half"), 5);
        }
        if ("1".equals(top.text) && "3".equals(bottom.text)) {
            return new Form(language.say("одна треть", "uchdan bir", "one third"), 5);
        }
        if (top.priority >= 4 && bottom.priority >= 4) {
            return combine(top, language.say("разделить на", "taqsim", "divided by"), bottom, 3);
        }
        return new Form(language.say("дробь, в числителе ", "kasr, suratda ", "a fraction with numerator ")
            + top.text + language.say(", в знаменателе ", ", maxrajda ", " and denominator ") + bottom.text, 4);
    }

    private Form raised(Form base, Form exponent) {
        String operand = group(base, 5);
        if ("2".equals(exponent.text)) {
            String text = base.priority == 5 ? operand + language.say(" в квадрате", " kvadrati", " squared")
                : language.say("квадрат выражения " + base.text, operand + " kvadrati", "the square of " + operand);
            return new Form(text, 4);
        }
        if ("3".equals(exponent.text)) {
            String text = base.priority == 5 ? operand + language.say(" в кубе", " kubi", " cubed")
                : language.say("куб выражения " + base.text, operand + " kubi", "the cube of " + operand);
            return new Form(text, 4);
        }
        return new Form(operand + language.say(" в степени ", " darajasi ", " to the power of ") + group(exponent, 3), 4);
    }

    private String relationWord(String operator) {
        switch (operator) {
            case "<": return language.say("меньше", "kichik", "is less than");
            case ">": return language.say("больше", "katta", "is greater than");
            case "\\le": case "\\leq": case "<=": case "≤":
                return language.say("меньше или равно", "kichik yoki teng", "is less than or equal to");
            case "\\ge": case "\\geq": case ">=": case "≥":
                return language.say("больше или равно", "katta yoki teng", "is greater than or equal to");
            case "\\ne": case "\\neq": case "!=": case "≠":
                return language.say("не равно", "teng emas", "does not equal");
            case "\\approx": case "\\simeq": case "≈":
                return language.say("приблизительно равно", "taxminan teng", "is approximately equal to");
            case "\\equiv": return language.say("тождественно равно", "aynan teng", "is identically equal to");
            default: return language.say("равно", "teng", "equals");
        }
    }

    private Form combine(Form left, String operator, Form right, int priority) {
        return combine(left, operator, right, priority, priority);
    }

    private Form combine(Form left, String operator, Form right, int priority, int rightPriority) {
        return new Form(group(left, priority) + " " + operator + " " + group(right, rightPriority), priority);
    }

    private String group(Form value, int priority) {
        return value.priority < priority ? language.say("выражение ", "ifoda ", "the expression ") + value.text : value.text;
    }

    private boolean startsAtom() {
        spaces();
        if (position == input.length()) return false;
        char c = input.charAt(position);
        if (Character.isLetterOrDigit(c) || c == '(' || c == '[' || c == '{' || c == '√' || c == '∞') return true;
        if (c != '\\') return false;
        int saved = position;
        String separator = takeAny("\\leq", "\\le", "\\geq", "\\ge", "\\neq", "\\ne", "\\approx", "\\simeq", "\\equiv", "\\pm");
        position = saved;
        return separator == null;
    }

    private String takeAny(String... candidates) {
        spaces();
        for (String token : candidates) {
            if (!input.startsWith(token, position)) continue;
            int end = position + token.length();
            if (token.charAt(0) == '\\' && end < input.length() && isAsciiLetter(input.charAt(end))) continue;
            position = end;
            return token;
        }
        return null;
    }

    private void require(char token) throws UnsupportedEquation {
        spaces();
        if (position == input.length() || input.charAt(position++) != token) throw new UnsupportedEquation();
    }

    private void spaces() {
        while (position < input.length() && Character.isWhitespace(input.charAt(position))) ++position;
    }

    private static boolean isAsciiLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    private static final class Form {
        final String text;
        final int priority;
        final boolean literal;

        Form(String text, int priority) {
            this(text, priority, false);
        }

        Form(String text, int priority, boolean literal) {
            this.text = text;
            this.priority = priority;
            this.literal = literal;
        }
    }

    private static final class UnsupportedEquation extends Exception {}
}
