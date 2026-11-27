package dev.jarvis;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.LinkedHashMap;
import java.util.Map;

final class SofiPersonalLexicon extends SQLiteOpenHelper {
    private static final int MAX = 500;
    private static SofiPersonalLexicon instance;

    private SofiPersonalLexicon(Context context) { super(context, "sofi-personal-words.db", null, 1); }

    static synchronized SofiPersonalLexicon get(Context context) {
        if (instance == null) instance = new SofiPersonalLexicon(context.getApplicationContext());
        return instance;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE aliases (phrase TEXT PRIMARY KEY, correction TEXT NOT NULL, uses INTEGER DEFAULT 0)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int old, int next) {
        throw new IllegalStateException("Unknown personal dictionary version");
    }

    String resolve(String phrase) {
        SQLiteDatabase db = getWritableDatabase();
        String[] args = {key(phrase)};
        try (Cursor row = db.rawQuery("SELECT correction FROM aliases WHERE phrase=?", args)) {
            if (!row.moveToFirst()) return phrase;
            String correction = row.getString(0);
            db.execSQL("UPDATE aliases SET uses=uses+1 WHERE phrase=?", args);
            return correction;
        }
    }

    Map<String, String> entries() {
        Map<String, String> entries = new LinkedHashMap<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
            "SELECT phrase,correction FROM aliases ORDER BY uses DESC, phrase", null)) {
            while (rows.moveToNext()) entries.put(rows.getString(0), rows.getString(1));
        }
        return entries;
    }

    void save(String previous, String phrase, String correction) {
        Map<String, String> entry = new LinkedHashMap<>();
        entry.put(phrase, correction);
        merge(entry, previous);
    }

    void merge(Map<String, String> entries, String previous) {
        if (entries.size() > MAX) throw new IllegalArgumentException("Too many entries");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (previous != null) db.delete("aliases", "phrase=?", new String[]{previous});
            for (Map.Entry<String, String> row : entries.entrySet()) {
                String phrase = key(row.getKey());
                String correction = row.getValue().trim();
                if (phrase.isEmpty() || correction.isEmpty() || phrase.length() > 100 || correction.length() > 160 ||
                    key(correction).equals(phrase)) throw new IllegalArgumentException("Invalid correction");
                ContentValues values = new ContentValues();
                values.put("phrase", phrase);
                values.put("correction", correction);
                db.insertWithOnConflict("aliases", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            }
            try (Cursor count = db.rawQuery("SELECT count(*) FROM aliases", null)) {
                if (count.moveToFirst() && count.getInt(0) > MAX) throw new IllegalArgumentException("Too many entries");
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    void delete(String phrase) { getWritableDatabase().delete("aliases", "phrase=?", new String[]{phrase}); }
    private static String key(String phrase) { return SofiLanguageEngine.normalize(SofiLanguageEngine.unaddressed(phrase)); }
}
