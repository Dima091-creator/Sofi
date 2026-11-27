package dev.jarvis;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class SofiDictionary {
    private static final String ASSET = "sofi-language-v2.db";
    private static SQLiteDatabase database;

    private SofiDictionary() {}

    private static synchronized SQLiteDatabase open(Context context) {
        if (database != null) return database;
        File file = new File(context.getNoBackupFilesDir(), ASSET);
        File temporary = new File(file.getPath() + ".tmp");
        try {
            if (!file.exists()) {
                try (InputStream source = context.getAssets().open(ASSET);
                     FileOutputStream target = new FileOutputStream(temporary)) {
                    byte[] bytes = new byte[32 * 1024];
                    int count;
                    while ((count = source.read(bytes)) != -1) target.write(bytes, 0, count);
                }
                if (!temporary.renameTo(file)) throw new IOException("Cannot install language dictionary");
            }
            database = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            database.execSQL("PRAGMA cache_size=-1024");
        } catch (IOException | RuntimeException failure) {
            android.util.Log.w("SofiDictionary", "Local language database unavailable", failure);
            temporary.delete();
        }
        return database;
    }

    static SofiLanguageEngine.Command match(Context context, String original, boolean fuzzy) {
        SQLiteDatabase db = open(context);
        if (db == null) return null;
        String phrase = SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(original));
        if (phrase.isEmpty() || phrase.length() > 100) return null;
        String romanized = SofiLanguageEngine.hasUzbekCyrillic(phrase) ? SofiLanguageEngine.uzbek(phrase) : phrase;
        try (Cursor row = db.rawQuery("SELECT action FROM commands WHERE phrase=?", new String[]{phrase})) {
            if (row.moveToFirst()) return command(row.getString(0), 1, "");
        }
        if (!romanized.equals(phrase)) {
            try (Cursor row = db.rawQuery("SELECT action FROM commands WHERE phrase=?", new String[]{romanized})) {
                if (row.moveToFirst()) return command(row.getString(0), 1, romanized);
            }
        }
        if (fuzzy && romanized.length() <= 50 && romanized.contains(" ")) {
            String standard = dialect(db, romanized);
            if (!standard.equals(romanized)) {
                try (Cursor row = db.rawQuery("SELECT action FROM commands WHERE phrase=?", new String[]{standard})) {
                    if (row.moveToFirst()) return command(row.getString(0), 0.96, standard);
                }
            }
        }
        if (!fuzzy || romanized.length() < 7 || romanized.split(" ").length > 5) return null;
        String sound = SofiLanguageEngine.sound(romanized);
        try (Cursor rows = db.rawQuery("SELECT phrase,action FROM commands WHERE sound=? LIMIT 12", new String[]{sound})) {
            SofiLanguageEngine.Command match = unique(rows, romanized, 3, 0.94);
            if (match != null) return match;
        }
        if (sound.length() < 9 || !romanized.contains(" ")) return null;
        String prefix = sound.substring(0, 4);
        try (Cursor rows = db.rawQuery(
            "SELECT phrase,action FROM commands WHERE sound>=? AND sound<? AND abs(length(sound)-?)<=1 LIMIT 42",
            new String[]{prefix, prefix + "\uffff", Integer.toString(sound.length())})) {
            return unique(rows, romanized, 2, 0.70);
        }
    }

    private static String dialect(SQLiteDatabase db, String phrase) {
        String[] words = phrase.split(" ");
        if (words.length > 5) return phrase;
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (!word.matches("[a-z'][a-z']{2,20}")) continue;
            String corrected = dialectWord(db, word);
            if (corrected == null && word.length() > 4 && word.endsWith("ni")) {
                String stem = dialectWord(db, word.substring(0, word.length() - 2));
                if (stem != null) corrected = stem + "ni";
            }
            if (corrected != null) words[i] = corrected;
        }
        return String.join(" ", words);
    }

    private static String dialectWord(SQLiteDatabase db, String word) {
        try (Cursor row = db.rawQuery(
            "SELECT standard FROM khorezm WHERE word=? AND NOT EXISTS (SELECT 1 FROM lex WHERE lang='en' AND word=? AND tier=2)",
            new String[]{word, word})) {
            return row.moveToFirst() ? row.getString(0) : null;
        }
    }

    private static SofiLanguageEngine.Command unique(Cursor rows, String raw, int maxDistance, double confidence) {
        String bestPhrase = "";
        String bestAction = "";
        int best = maxDistance + 1;
        int other = Integer.MAX_VALUE;
        while (rows.moveToNext()) {
            String phrase = rows.getString(0);
            String action = rows.getString(1);
            int distance = SofiLanguageEngine.distance(SofiLanguageEngine.uzbek(raw), SofiLanguageEngine.uzbek(phrase));
            if (distance < best) {
                if (!action.equals(bestAction)) other = best;
                best = distance;
                bestPhrase = phrase;
                bestAction = action;
            } else if (!action.equals(bestAction)) other = Math.min(other, distance);
        }
        return best <= maxDistance && best < other ? command(bestAction, confidence, bestPhrase) : null;
    }

    private static SofiLanguageEngine.Command command(String action, double confidence, String correction) {
        return new SofiLanguageEngine.Command(SofiLanguageEngine.Action.valueOf(action), "", 0, confidence, correction);
    }

    static String language(Context context, String text, String fallback) {
        String normalized = SofiLanguageEngine.normalize(text);
        if (normalized.isEmpty() || normalized.length() > 120) return fallback;
        if (SofiLanguageEngine.hasUzbekCyrillic(normalized)) return DeviceCommand.UZ;
        SQLiteDatabase db = open(context);
        if (db == null) return fallback;
        int[] votes = new int[3];
        for (String token : normalized.split(" ")) {
            if (token.length() <= 1) continue;
            if (token.matches("[а-я]+")) {
                votes[0] += 3;
                continue;
            }
            if (token.matches("q[aou].*|.*(?:g'|o'|moqda$).*")) votes[1] += 2;
            try (Cursor word = db.rawQuery(
                "SELECT lang,tier FROM lex WHERE (lang='uz' AND word=?) OR (lang='en' AND word=?)",
                new String[]{SofiLanguageEngine.uzbek(token), token})) {
                while (word.moveToNext())
                    votes["uz".equals(word.getString(0)) ? 1 : 2] += word.getInt(1) == 2 ? 2 : 1;
            }
        }
        String[] languages = {DeviceCommand.RU, DeviceCommand.UZ, DeviceCommand.EN};
        votes[1] += SofiUzbekRecognizer.markers(normalized) * 2;
        int best = 0;
        int runnerUp = 0;
        String chosen = fallback;
        for (int i = 0; i < votes.length; i++) {
            if (votes[i] > best || (votes[i] == best && languages[i].equals(fallback))) {
                chosen = languages[i];
                runnerUp = best;
                best = votes[i];
            } else runnerUp = Math.max(runnerUp, votes[i]);
        }
        return best >= 2 && best - runnerUp >= 2 ? chosen : fallback;
    }

    static List<String> neighbors(Context context, String word, String language) {
        List<String> result = new ArrayList<>();
        String normalized = SofiLanguageEngine.normalize(word);
        if (normalized.length() < 4 || normalized.length() > 30 || normalized.contains(" ")) return result;
        SQLiteDatabase db = open(context);
        if (db == null) return result;
        String lang = language.startsWith("uz") ? "uz" : language.startsWith("en") ? "en" : "ru";
        try (Cursor rows = db.rawQuery("SELECT word FROM lex WHERE lang=? AND sound=? ORDER BY tier,rank LIMIT 5",
            new String[]{lang, SofiLanguageEngine.sound(normalized)})) {
            while (rows.moveToNext()) {
                String candidate = rows.getString(0);
                if (!candidate.equals(normalized) && SofiLanguageEngine.distance(candidate, normalized) <= 2)
                    result.add(candidate);
            }
        }
        return result;
    }
}
