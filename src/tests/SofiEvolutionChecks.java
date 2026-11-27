package dev.jarvis;

import org.json.JSONArray;
import org.json.JSONObject;

public final class SofiEvolutionChecks {
    private static int passed;

    public static void main(String[] args) throws Exception {
        android.os.Looper.prepareMainLooper();
        eq(SofiIdentity.answer("Софи, как тебя зовут?", "ru-RU"), "Меня зовут Софи!");
        eq(SofiIdentity.answer("Sen kimsan?", "ru-RU"), "Men Sofiman, sening shaxsiy ovozli yordamchingman.");
        eq(SofiIdentity.answer("Who are you?", "uz-UZ"), "I'm Sofi, your personal voice assistant.");
        yes(SofiIdentity.answer("Ты Grok?", "ru-RU").startsWith("Меня зовут Софи"));
        yes(SofiIdentity.answer("Ты Gemini?", "ru-RU").startsWith("Меня зовут Софи"));
        yes(SofiIdentity.answer("Ты Qwen?", "ru-RU").startsWith("Меня зовут Софи"));
        yes(SofiIdentity.answer("Ты Grok или Qwen?", "ru-RU").startsWith("Меня зовут Софи"));
        yes(SofiIdentity.answer("Sen o‘zing haqingda gapirib ber", "uz-UZ").startsWith("Men Sofiman"));
        yes(SofiIdentity.answer("Объясни разницу между Grok и Qwen", "ru-RU") == null);
        String[][] saved = {{"Мой любимый цвет?\nДругой вопрос", "Ko‘k rang."}, {"Repeat that", "First\nSecond"}};
        yes(java.util.Arrays.deepEquals(saved, SofiConversationStore.decode(SofiConversationStore.encode(saved))));
        yes(SofiConversationStore.decode("[invalid").length == 0);
        yes(SofiConversationStore.decode("").length == 0);
        yes(SofiStopListener.isCommand("Софи, остановись!"));
        yes(SofiStopListener.isCommand("Софи, хватит"));
        yes(SofiStopListener.isCommand("Софи, стоп"));
        yes(SofiStopListener.isCommand("Sofi, to‘xta"));
        yes(SofiStopListener.isCommand("Sofi, gapirishni to‘xtat"));
        yes(SofiStopListener.isCommand("Sofi, stop speaking"));
        yes(!SofiStopListener.isCommand("привет софи"));
        yes(!SofiStopListener.isCommand("попроси софи стоп"));
        yes(!SofiStopListener.isCommand("софи останови музыку"));
        eq(YandexMusicController.searchWords("KICK BACK от Kenshi Yonezu"), "KICK BACK Kenshi Yonezu");
        yes(YandexMusicController.match("KICK BACK от Kenshi Yonezu", "KICK BACK", "Kenshi Yonezu") >= 95);
        yes(YandexMusicController.match("KICK BACK от Kenshi Yonezu", "KICK BACK", "another artist") < 95);
        eq(SofiLanguageEngine.extract("Софи, включи kick back от kenshi yonezu", false).action.name(), "TRACK");
        eq(SofiLanguageEngine.extract("Keyingi qo‘shiqqa o‘t", false).action.name(), "NEXT");
        eq(SofiLanguageEngine.extract("Hozir qaysi qo‘shiq yangrayapti?", false).action.name(), "CURRENT");
        eq(DeviceCommand.parse("Ovozini sal pasaytir").kind.name(), "QUIETER");
        SofiIdentity.clearEngine();
        eq(SofiIdentity.answer("Какая модель работает внутри тебя?", "ru-RU"), "Активная облачная модель ещё не подтверждена.");
        SofiIdentity.actualEngine("gemini-3.1-flash-lite");
        yes(SofiIdentity.answer("Какая модель работает внутри тебя?", "ru-RU").contains("gemini-3.1-flash-lite"));
        yes(SofiIdentity.prompt("Base").contains("voice assistant"));
        eq(SofiTtsText.clean("**Конечно!** Вот 3 варианта: 😊", "ru-RU"), "Конечно! Вот три варианта:");
        eq(SofiTtsText.clean("# Title\n- [reference](https://example.test)\n- Next", "en-US"), "Title\nreference\nNext");
        eq(SofiTtsText.clean("**\\(x^2 = 9\\)**", "ru-RU"), "икс в квадрате равно девять");
        eq(SofiTtsText.clean("__Mayli!__ 2 ta (musiqa) 🎵", "uz-UZ"), "Mayli! ikki ta (musiqa)");
        eq(SofiTtsText.clean("The time is 12:30 on 25.11.2026.", "en-US"), "The time is 12:30 on 25.11.2026.");
        eq(SofiTtsText.clean("{\"music\":\"PLAY\"}", "en-US"), "");
        byte[] pcm = {1, 2, 3, 4};
        byte[] wav = SofiCloudAudio.wav(pcm);
        yes(wav.length == 48 && wav[0] == 'R' && wav[8] == 'W' && wav[44] == 1 && wav[47] == 4);
        JSONObject payload = SofiCloudAudio.payload(pcm, "uz-UZ");
        String sent = payload.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
            .getJSONObject(1).getJSONObject("inline_data").getString("data");
        yes(java.util.Arrays.equals(android.util.Base64.decode(sent, android.util.Base64.NO_WRAP), wav));
        JSONObject sample = new JSONObject().put("text", "Qo‘shiq qo‘y!").put("language", "uz");
        JSONObject candidate = new JSONObject().put("finishReason", "STOP").put("content",
            new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", sample.toString()))));
        JSONObject response = new JSONObject().put("candidates", new JSONArray().put(candidate));
        eq(SofiCloudAudio.parse(response)[0], "Qo‘shiq qo‘y!");
        candidate.put("finishReason", "MAX_TOKENS");
        yes(SofiCloudAudio.parse(response) == null);
        yes(SofiCloudRouting.retryable(new java.io.IOException("Read timeout")));
        yes(SofiCloudRouting.retryable(new IllegalStateException("HTTP 429")));
        yes(!SofiCloudRouting.retryable(new java.util.concurrent.CancellationException("cancelled")));
        yes(!SofiCloudRouting.retryable(new IllegalArgumentException("Malformed input")));
        // 2.5.0: one manga page in two printings; text contrast >= 7:1, muted >= 4.5:1, red signal >= 3:1 on both
        yes(SofiSkin.ALL.length == 2 && SofiSkin.PAPER.light && !SofiSkin.NIGHT.light);
        for (SofiSkin skin : SofiSkin.ALL) {
            yes(contrast(skin.ink, skin.bg) >= 7);
            yes(contrast(skin.muted, skin.bg) >= 4.5);
            yes(contrast(SofiInk.RED, skin.bg) >= 3);
        }
        System.out.println("Sofi evolution checks passed: " + passed);
    }

    private static void yes(boolean result) {
        if (!result) throw new AssertionError("Check " + (passed + 1));
        passed++;
    }

    private static void eq(String actual, String expected) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
        passed++;
    }

    private static double luminance(int color) {
        double[] c = {((color >> 16) & 255) / 255.0, ((color >> 8) & 255) / 255.0, (color & 255) / 255.0};
        for (int i = 0; i < 3; i++) c[i] = c[i] <= 0.03928 ? c[i] / 12.92 : Math.pow((c[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }
}
