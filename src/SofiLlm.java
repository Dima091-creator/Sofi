package dev.jarvis;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/**
 * Provider-neutral language model with tool calling. Sofi's agent only talks to this class, so another
 * provider (or an on-device model) can be added by implementing {@link #complete} and {@link #search}.
 */
public abstract class SofiLlm {
    public static final class Call {
        public final String id;
        public final String name;
        public final JSONObject args;
        public Call(String id, String name, JSONObject args) { this.id = id; this.name = name; this.args = args == null ? new JSONObject() : args; }
    }

    public static final class Message {
        public final String role; // "user", "model" or "tool"
        public final String text;
        public final List<Call> calls;
        public final List<JSONObject> results; // for role "tool": one result per call, same order
        public final Object raw; // provider-native form of a model message, replayed verbatim (keeps thought signatures)

        private Message(String role, String text, List<Call> calls, List<JSONObject> results, Object raw) {
            this.role = role; this.text = text; this.calls = calls; this.results = results; this.raw = raw;
        }
        public static Message user(String text) { return new Message("user", text, new ArrayList<>(), new ArrayList<>(), null); }
        public static Message model(String text) { return new Message("model", text, new ArrayList<>(), new ArrayList<>(), null); }
        public static Message model(Reply reply) { return new Message("model", reply.text, reply.calls, new ArrayList<>(), reply.raw); }
        public static Message tool(List<Call> calls, List<JSONObject> results) { return new Message("tool", "", calls, results, null); }
    }

    public static final class Reply {
        public final String text;
        public final List<Call> calls;
        public final Object raw;
        public final String model;
        public Reply(String text, List<Call> calls, Object raw, String model) { this.text = text == null ? "" : text.trim(); this.calls = calls; this.raw = raw; this.model = model; }
    }

    public static final class SearchResult {
        public final String text;
        public final List<String> sources;
        public SearchResult(String text, List<String> sources) { this.text = text == null ? "" : text.trim(); this.sources = sources; }
    }

    /** The provider answered with an error status (quota, bad key, unavailable model). */
    public static final class ProviderException extends Exception {
        public final int status;
        public ProviderException(int status, String message) { super(message); this.status = status; }
    }

    /** Counts HTTP requests so one command never exceeds its cloud budget. */
    int requests;
    int requestLimit = 5;

    public abstract String name();

    public abstract Reply complete(String system, List<Message> messages, List<SofiTool> tools) throws IOException, ProviderException;

    /** Looks up current information; returns null when the provider has no search. */
    public SearchResult search(String query, String language) throws IOException, ProviderException { return null; }

    protected JSONObject post(String url, Map<String, String> headers, JSONObject body, int readTimeoutMs)
            throws IOException, ProviderException {
        if (requests >= requestLimit) throw new ProviderException(-1, "Cloud request budget exhausted");
        requests++;
        HttpsURLConnection connection = null;
        try {
            byte[] request = body.toString().getBytes(StandardCharsets.UTF_8);
            connection = (HttpsURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(readTimeoutMs);
            connection.setRequestMethod("POST");
            for (Map.Entry<String, String> header : headers.entrySet()) connection.setRequestProperty(header.getKey(), header.getValue());
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(request.length);
            SofiDiagnostics.request(name());
            try (OutputStream output = connection.getOutputStream()) { output.write(request); }
            int code = connection.getResponseCode();
            if (code != 200) {
                String error = "";
                try (InputStream input = connection.getErrorStream()) { if (input != null) error = read(input, 4096); }
                catch (IOException ignored) { /* status code is enough */ }
                throw new ProviderException(code, "HTTP " + code + " " + error.replaceAll("\\s+", " "));
            }
            try (InputStream input = connection.getInputStream()) {
                return new JSONObject(read(input, 1_000_000));
            } catch (org.json.JSONException malformed) {
                throw new ProviderException(-2, "Malformed response");
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    protected static JSONObject get(String url, Map<String, String> headers) throws IOException, ProviderException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(8000);
            for (Map.Entry<String, String> header : headers.entrySet()) connection.setRequestProperty(header.getKey(), header.getValue());
            int code = connection.getResponseCode();
            if (code != 200) throw new ProviderException(code, "HTTP " + code);
            try (InputStream input = connection.getInputStream()) { return new JSONObject(read(input, 2_000_000)); }
            catch (org.json.JSONException malformed) { throw new ProviderException(-2, "Malformed response"); }
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n; (n = input.read(buffer)) != -1;) {
            if (bytes.size() + n > limit) throw new IOException("Response too large");
            bytes.write(buffer, 0, n);
        }
        return bytes.toString("UTF-8");
    }

    /** Creates the model for the provider chosen in Sofi's settings. */
    static SofiLlm create(android.content.Context app, String provider, String key) {
        if (key == null || key.trim().isEmpty()) return null;
        if ("Groq".equalsIgnoreCase(provider)) return new SofiOpenAiLlm("Groq", "https://api.groq.com/openai/v1/chat/completions",
            key.trim(), new String[]{"openai/gpt-oss-120b", "openai/gpt-oss-20b"});
        return new SofiGeminiLlm(app, key.trim());
    }
}
