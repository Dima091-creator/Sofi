package dev.jarvis;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** Groq Whisper speech-to-text for one recorded phrase (16 kHz mono PCM). */
final class SofiGroqSpeech {
    static final String LARGE = "whisper-large-v3";
    static final String TURBO = "whisper-large-v3-turbo";
    private static final String ENDPOINT = "https://api.groq.com/openai/v1/audio/transcriptions";
    private static final String UZ_PROMPT = "Oʻzbekcha ogʻzaki nutq: Sofi, ovozni pasaytir, qoʻshiq qoʻy, taymer qoʻy, soat necha.";
    private static final String RU_PROMPT = "Софи, сделай тише, поставь таймер на пять минут, включи музыку.";

    static final class Result {
        final String text;
        final String language; // "uz", "ru", "en" or "" when another language was detected
        final double logprob;  // mean avg_logprob over segments
        final double noSpeech;
        final String detected; // raw Whisper language name, e.g. "kazakh"
        Result(String text, String language, double logprob, double noSpeech, String detected) {
            this.text = text; this.language = language; this.logprob = logprob; this.noSpeech = noSpeech; this.detected = detected;
        }
    }

    private SofiGroqSpeech() {}

    /** @param language "uz", "ru", "en" or null for automatic detection. */
    static Result transcribe(String key, byte[] pcm, String language, String model) throws IOException {
        String boundary = "----sofi" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream body = new ByteArrayOutputStream(pcm.length + 2048);
        field(body, boundary, "model", model);
        field(body, boundary, "response_format", "verbose_json");
        field(body, boundary, "temperature", "0");
        if (language != null) field(body, boundary, "language", language);
        if ("uz".equals(language)) field(body, boundary, "prompt", UZ_PROMPT);
        else if ("ru".equals(language)) field(body, boundary, "prompt", RU_PROMPT);
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n" +
            "Content-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(SofiCloudAudio.wav(pcm));
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] request = body.toByteArray();
        HttpsURLConnection connection = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + key);
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(request.length);
            SofiDiagnostics.request("Groq Whisper");
            try (OutputStream output = connection.getOutputStream()) { output.write(request); }
            int code = connection.getResponseCode();
            if (code != 200) throw new IOException("Groq Whisper HTTP " + code);
            JSONObject data;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int n; (n = input.read(buffer)) != -1;) {
                    if (bytes.size() + n > 262144) throw new IOException("Response too large");
                    bytes.write(buffer, 0, n);
                }
                data = new JSONObject(bytes.toString("UTF-8"));
            } catch (org.json.JSONException malformed) {
                throw new IOException("Malformed Groq Whisper response");
            }
            String detected = data.optString("language", "").toLowerCase(java.util.Locale.ROOT);
            String lang = detected.startsWith("uz") ? "uz" : detected.startsWith("ru") ? "ru" : detected.startsWith("en") ? "en" : "";
            JSONArray segments = data.optJSONArray("segments");
            double logprob = 0, noSpeech = 0;
            int count = 0;
            for (int i = 0; segments != null && i < segments.length(); i++) {
                JSONObject segment = segments.optJSONObject(i);
                if (segment == null) continue;
                logprob += segment.optDouble("avg_logprob", -1);
                noSpeech += segment.optDouble("no_speech_prob", 0);
                count++;
            }
            String text = data.optString("text", "").trim();
            if ("uz".equals(lang) || "uz".equals(language)) text = SofiUzbekRecognizer.normalize(text);
            return new Result(text, lang.isEmpty() && language != null ? language : lang,
                count == 0 ? -1 : logprob / count, count == 0 ? 1 : noSpeech / count, detected);
        } finally {
            connection.disconnect();
        }
    }

    private static void field(ByteArrayOutputStream body, String boundary, String name, String value) throws IOException {
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n")
            .getBytes(StandardCharsets.UTF_8));
    }
}
