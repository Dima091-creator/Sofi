package dev.jarvis;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.os.Debug;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

public final class SofiEngineChecks {
    private static int verified;

    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper();
        File dir = new File(args[1]);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Cannot open fixture directory");
        Class<?> apkAssets = Class.forName("android.content.res.ApkAssets");
        Object installed = apkAssets.getMethod("loadFromPath", String.class).invoke(null, args[0]);
        Class<?> builderClass = Class.forName("android.content.res.AssetManager$Builder");
        Object builder = builderClass.getConstructor().newInstance();
        builderClass.getMethod("addApkAssets", apkAssets).invoke(builder, installed);
        try (AssetManager assets = (AssetManager)builderClass.getMethod("build").invoke(builder)) {
            Context app = new ContextWrapper(null) {
                @Override public AssetManager getAssets() { return assets; }
                @Override public File getNoBackupFilesDir() { return dir; }
                @Override public Context getApplicationContext() { return this; }
                @Override public File getDatabasePath(String name) { return new File(dir, name); }
                @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                    SQLiteDatabase.CursorFactory factory, DatabaseErrorHandler errors) {
                    return SQLiteDatabase.openDatabase(getDatabasePath(name).getPath(), factory,
                        SQLiteDatabase.CREATE_IF_NECESSARY, errors);
                }
            };
            run(app);
        }
    }

    private static void run(Context app) throws Exception {
        String[] play = {"Qo‘shiq qo‘y", "Musiqa qo‘y", "Muzika qo‘y", "Ashula qo‘y", "Musiqa yoq", "Muzikani yoq",
            "Включи музыку", "Поставь песню", "Play music", "Play a song", "Sofi, Қўшиқ қўй", "K O shiqi O U I",
            "Sofi, ashula qo'yvor"};
        long pss = Debug.getPss();
        long coldStart = SystemClock.elapsedRealtimeNanos();
        expect(app, play[0], false, "PLAY", "", 0);
        double cold = (SystemClock.elapsedRealtimeNanos() - coldStart) / 1e6;
        for (String phrase : play) expect(app, phrase, false, "PLAY", "", 0);
        expect(app, "Sofi, muzikani pause qil", false, "PAUSE", "", 0);
        expect(app, "Софи, следующий qo‘shiq", false, "NEXT", "", 0);
        expect(app, "Sofi, ovozni на максимум", false, "VOLUME_MAX", "", 0);
        expect(app, "Sofi, Zuqni на максимум", false, "VOLUME_MAX", "", 0);
        expect(app, "Sofi, random musiqa qo‘y", false, "RANDOM", "", 0);
        expect(app, "Sofi, keyingi qo‘shiqqa o‘t", true, "NEXT", "", 0);
        expect(app, "Sofi, Mening to‘lqinimni yoq", false, "WAVE", "", 0);
        expect(app, "Hozir nima chalyapti", false, "CURRENT", "", 0);
        expect(app, "Сколько осталось до конца песни?", false, "REMAINING", "", 0);
        expect(app, "Софи, теперь включи мою волну", true, "WAVE", "", 0);
        expect(app, "Через полчаса выключи", true, "SLEEP", "", 1800);
        expect(app, "Выключи музыку через 5 минут", false, "SLEEP", "", 300);
        expect(app, "music sleep timer for 90 seconds", false, "SLEEP", "", 90);
        expect(app, "перемотай назад на 30 секунд", true, "SEEK_DELTA", "", -30);
        expect(app, "seek to 2:30", true, "SEEK", "", 150);
        expect(app, "Нет, другую", true, "OTHER", "", 0);
        expect(app, "Следующую", true, "NEXT", "", 0);
        expect(app, "Следующую", false, null, "", 0);
        expect(app, "Мне скучно", false, "SUGGEST", "", 0);
        expect(app, "Мне не нравится эта песня", true, "SUGGEST", "dislike", 0);
        expect(app, "Поставь музыку для учёбы", false, "MOOD", "для учебы", 0);
        expect(app, "Sokin musiqa qo'y", false, "MOOD", "sokin musiqa", 0);
        expect(app, "Is this song liked?", true, "FAVORITE_STATUS", "", 0);
        expect(app, "Включи трек Bohemian Rhapsody — Queen", false, "TRACK", "Bohemian Rhapsody — Queen", 0);
        expect(app, "Play album The Dark Side of the Moon", false, "ALBUM", "The Dark Side of the Moon", 0);
        expect(app, "Find track Nightcall", false, "SEARCH", "Nightcall", 0);
        expect(app, "включи фонарик", false, null, "", 0);
        expect(app, "объясни как включить музыку", false, null, "", 0);
        expect(app, "не включи музыку", true, null, "", 0);
        expect(app, "Do not play music", true, null, "", 0);
        expect(app, "qo‘shiq qo‘yma", true, null, "", 0);
        expect(app, "через полчаса выключи", false, null, "", 0);
        require(SofiDictionary.language(app, "Қўшиқни қўйинг", "ru-RU").equals("uz-UZ"), "Uzbek Cyrillic language");
        require(SofiDictionary.language(app, "включи песню", "en-US").equals("ru-RU"), "Russian language");
        require(SofiDictionary.language(app, "would you tell me the current time", "uz-UZ").equals("en-US"), "English language");
        require(YandexMusicController.match("Bohemian Rhapsody Queen", "Bohemian Rhapsody", "Queen") >= 120, "exact track and artist");
        require(YandexMusicController.match("Bohemian Rhapsody Queen", "Bohemian Rhapsody", "Unrisen Queen") < 112, "distinguishes cover");
        require(YandexMusicController.match("Bohemian Rhapsody Queen", "Bohemian Rhapsody", "Idol artist") < 95, "rejects wrong singer");
        require(YandexMusicController.match("Bohemian Rhapsody", "Bohemian Rhapsody", "Queen") ==
            YandexMusicController.match("Bohemian Rhapsody", "Bohemian Rhapsody", "Idol artist"), "clarifies title-only tie");
        String nameEvidence = "{\"text\":\"софи\",\"result\":[{\"start\":0.1,\"end\":0.6,\"conf\":0.96}]}";
        String addressEvidence = "{\"text\":\"эй софи\",\"result\":[{\"start\":0.1,\"end\":0.27,\"conf\":0.98}," +
            "{\"start\":0.3,\"end\":0.85,\"conf\":0.96}]}";
        require(WakePhrases.matches(nameEvidence, 1, false), "wake in a quiet room");
        require(WakePhrases.matches(nameEvidence, 1, true), "clear standalone name during playback");
        require(!WakePhrases.matches(nameEvidence.replace("0.96", "0.89"), 1, true), "uncertain name during playback");
        require(WakePhrases.matches(nameEvidence.replace("0.96", "0.89"), 2, true), "high sensitivity during playback");
        require(WakePhrases.matches(nameEvidence.replace("0.96", "0.67").replace("0.6,", "0.27,"), 1, false), "quick quiet name");
        require(!WakePhrases.matches(nameEvidence.replace("0.6,", "0.27,"), 1, true), "music fragment below duration threshold");
        require(!WakePhrases.matches(nameEvidence.replace("софи", "софи [unk]"), 1, false), "unrelated text after name");
        String clippedAddress = "{\"text\":\"эй софи эй\",\"result\":[{\"start\":0.15,\"end\":0.36,\"conf\":1}," +
            "{\"start\":0.36,\"end\":0.82,\"conf\":0.722},{\"start\":0.82,\"end\":0.96,\"conf\":0.604,\"word\":\"эй\"}]}";
        require(WakePhrases.matches(clippedAddress, 1, true), "accept address after a brief weak decoder echo");
        require(!WakePhrases.matches(clippedAddress.replace("0.96", "1.15"), 1, true), "reject a real word after address");
        require(WakePhrases.matches(addressEvidence, 1, true), "full wake phrase during playback");
        require(!WakePhrases.matches(addressEvidence.replace("0.96", "0.40"), 2, true), "weak wake confidence");
        require(!WakePhrases.matches("{\"text\":\"эй софи\"}", 2, true), "wake without word evidence is rejected");
        SofiPersonalLexicon aliases = SofiPersonalLexicon.get(app);
        String name = "дворовая фраза";
        aliases.save(null, name, "play music");
        require(aliases.resolve(name).equals("play music"), "personal alias resolution");
        aliases.save(name, "проверка словаря", "pause music");
        require(aliases.resolve(name).equals(name), "editing removes old key");
        require(aliases.entries().containsKey("проверка словаря"), "entry listing");
        try {
            Map<String, String> invalid = new java.util.LinkedHashMap<>();
            invalid.put("league one", "play music");
            invalid.put("loop", "loop");
            aliases.merge(invalid, null);
            throw new AssertionError("invalid import accepted");
        } catch (IllegalArgumentException expected) {
            require(aliases.resolve("league one").equals("league one"), "invalid import rolls back");
        }
        aliases.delete("проверка словаря");
        require(aliases.entries().isEmpty(), "deletion");
        double[] times = new double[150];
        for (int i = 0; i < times.length; i++) {
            long start = SystemClock.elapsedRealtimeNanos();
            String phrase = play[i % play.length];
            SofiDictionary.language(app, phrase, "ru-RU");
            if (SofiAssistant.analyze(app, phrase, true) == null) throw new AssertionError(phrase);
            times[i] = (SystemClock.elapsedRealtimeNanos() - start) / 1e6;
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT,
            "%d checks passed, first lookup %.2f ms, warm language+intent p50 %.2f ms p95 %.2f ms, PSS delta %.2f MiB%n",
            verified, cold, times[75], times[142], (Debug.getPss() - pss) / 1024.0);
    }

    private static void expect(Context app, String phrase, boolean music, String action, String slot, int amount) {
        SofiLanguageEngine.Command result = SofiAssistant.analyze(app, phrase, music);
        require(action == null ? result == null : result != null && result.action.name().equals(action) &&
            result.parameter.equals(slot) && result.number == amount, phrase + " -> " +
            (result == null ? "none" : result.action + "/" + result.parameter + "/" + result.number) +
            ", expected " + action + "/" + slot + "/" + amount);
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        verified++;
    }
}
