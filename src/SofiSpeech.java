package dev.jarvis;

public final class SofiSpeech {
    private static final String[][] DELIMITERS = {
        {"\\[", "\\]"}, {"$$", "$$"}, {"\\(", "\\)"}, {"$", "$"}
    };

    private SofiSpeech() {}

    public static String forAnswer(String text, String locale) {
        SpokenEquation.Language language = SpokenEquation.Language.from(locale);
        StringBuilder spoken = new StringBuilder(text.length());
        boolean previousFallback = false;
        for (int pos = 0; pos < text.length(); ) {
            char current = text.charAt(pos);
            if (current == '`' || startsFence(text, pos)) {
                int end = codeEnd(text, pos);
                spoken.append(text, pos, end);
                pos = end;
                previousFallback = false;
                continue;
            }
            int marker = markerAt(text, pos);
            if (marker < 0) {
                spoken.append(current);
                if (!Character.isWhitespace(current)) previousFallback = false;
                ++pos;
                continue;
            }
            String open = DELIMITERS[marker][0];
            String close = DELIMITERS[marker][1];
            int begin = pos + open.length();
            int end = closingDelimiter(text, close, begin);
            if (end <= begin || (marker == 3 && !validDollarMath(text, begin, end))) {
                spoken.append(open);
                pos = begin;
                previousFallback = false;
                continue;
            }
            boolean display = marker <= 1;
            String math = SpokenEquation.read(text.substring(begin, end), language);
            if (math != null) {
                if (display) separate(spoken);
                else spaceIfAdjacent(spoken);
                spoken.append(math);
                previousFallback = false;
            } else if (display) {
                if (!previousFallback) {
                    separate(spoken);
                    spoken.append(language.onScreen);
                }
                previousFallback = true;
            } else {
                spaceIfAdjacent(spoken);
                spoken.append(language.inlineFallback);
                previousFallback = false;
            }
            pos = end + close.length();
            if (display && math == null && pos < text.length() && text.charAt(pos) == '.') ++pos;
            if (display && pos < text.length() && !isSentencePunctuation(text.charAt(pos))) {
                if (!previousFallback) spoken.append('.');
                spoken.append(' ');
            } else if (!display && pos < text.length() && Character.isLetterOrDigit(text.charAt(pos))) {
                spoken.append(' ');
            }
        }
        return spoken.toString().trim();
    }

    private static int markerAt(String text, int pos) {
        if (escaped(text, pos)) return -1;
        for (int i = 0; i < DELIMITERS.length; ++i) {
            if (text.startsWith(DELIMITERS[i][0], pos)) return i;
        }
        return -1;
    }

    private static int closingDelimiter(String text, String close, int from) {
        for (int at = text.indexOf(close, from); at >= 0; at = text.indexOf(close, at + close.length())) {
            if (!escaped(text, at)) return at;
        }
        return -1;
    }

    private static boolean escaped(String text, int at) {
        int count = 0;
        for (int i = at - 1; i >= 0 && text.charAt(i) == '\\'; --i) ++count;
        return count % 2 != 0;
    }

    private static boolean validDollarMath(String text, int begin, int end) {
        if (Character.isWhitespace(text.charAt(begin)) || Character.isWhitespace(text.charAt(end - 1))) return false;
        if (end + 1 < text.length() && Character.isDigit(text.charAt(end + 1))) return false;
        for (int i = begin; i < end; ++i) {
            if (text.charAt(i) == '\n' || text.charAt(i) == '\r') return false;
        }
        return true;
    }

    private static boolean startsFence(String text, int pos) {
        return text.startsWith("~~~", pos) && (pos == 0 || text.charAt(pos - 1) == '\n');
    }

    private static int codeEnd(String text, int start) {
        char fence = text.charAt(start);
        int width = 1;
        while (start + width < text.length() && text.charAt(start + width) == fence) ++width;
        String marker = text.substring(start, start + width);
        int close = text.indexOf(marker, start + width);
        if (close >= 0) return close + width;
        return width >= 3 ? text.length() : start + width;
    }

    private static void separate(StringBuilder spoken) {
        int last = spoken.length() - 1;
        while (last >= 0 && Character.isWhitespace(spoken.charAt(last))) --last;
        if (last < 0 || last < spoken.length() - 1) return;
        if (!isSentencePunctuation(spoken.charAt(last))) spoken.append('.');
        spoken.append(' ');
    }

    private static void spaceIfAdjacent(StringBuilder spoken) {
        if (spoken.length() > 0 && Character.isLetterOrDigit(spoken.charAt(spoken.length() - 1))) spoken.append(' ');
    }

    private static boolean isSentencePunctuation(char c) {
        return c == '.' || c == ',' || c == ':' || c == ';' || c == '!' || c == '?';
    }
}
