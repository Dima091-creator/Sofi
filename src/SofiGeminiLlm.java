package dev.jarvis;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Gemini API with function calling and Google Search grounding. */
final class SofiGeminiLlm extends SofiLlm {
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/";
    private static final Pattern FAST = Pattern.compile("gemini-(\\d+)(?:\\.(\\d+))?-(flash|flash-lite)(-preview(?:-[0-9-]+)?|-latest)?");
    private static final String[] DEFAULTS = {"gemini-2.5-flash", "gemini-2.5-flash-lite"};
    private final Context app;
    private final String key;
    private List<String> order;
    private String model = "";

    SofiGeminiLlm(Context app, String key) {
        this.app = app == null ? null : app.getApplicationContext();
        this.key = key;
    }

    @Override public String name() { return "Gemini" + (model.isEmpty() ? "" : " " + model); }

    private Map<String, String> headers() {
        Map<String, String> headers = new HashMap<>();
        headers.put("x-goog-api-key", key);
        return headers;
    }

    /** Fast models available to this key, best first; cached for a day so commands don't pay for the listing. */
    synchronized List<String> models() {
        if (order != null) return order;
        SharedPreferences prefs = app == null ? null : SofiAssistantSettings.prefs(app);
        String cached = prefs == null ? "" : prefs.getString("agentGeminiModels", "");
        long when = prefs == null ? 0 : prefs.getLong("agentGeminiModelsTime", 0);
        List<String> names = new ArrayList<>();
        boolean fresh = !cached.isEmpty() && System.currentTimeMillis() - when < 86_400_000L;
        if (fresh) {
            Collections.addAll(names, cached.split(","));
        } else {
            try {
                JSONArray models = get(BASE + "models?pageSize=1000", headers()).optJSONArray("models");
                for (int i = 0; models != null && i < models.length(); i++) {
                    JSONObject item = models.getJSONObject(i);
                    JSONArray methods = item.optJSONArray("supportedGenerationMethods");
                    if (methods == null || !methods.toString().contains("generateContent")) continue;
                    names.add(item.getString("name").replaceFirst("^models/", ""));
                }
            } catch (Exception unavailable) {
                SofiDiagnostics.entry("Агент · список моделей Gemini недоступен: " + unavailable.getClass().getSimpleName());
            }
        }
        order = rank(names);
        if (prefs != null && !names.isEmpty() && !fresh)
            prefs.edit().putString("agentGeminiModels", String.join(",", order)).putLong("agentGeminiModelsTime", System.currentTimeMillis()).apply();
        return order;
    }

    /** Keeps fast text models: newest version first, stable before preview, flash before flash-lite. */
    static List<String> rank(List<String> names) {
        List<String> fast = new ArrayList<>();
        for (String name : names) if (FAST.matcher(name).matches() && !fast.contains(name)) fast.add(name);
        fast.sort((a, b) -> {
            Matcher x = FAST.matcher(a), y = FAST.matcher(b);
            x.matches(); y.matches();
            int major = Integer.parseInt(y.group(1)) - Integer.parseInt(x.group(1));
            if (major != 0) return major;
            int minor = Integer.parseInt(y.group(2) == null ? "0" : y.group(2)) - Integer.parseInt(x.group(2) == null ? "0" : x.group(2));
            if (minor != 0) return minor;
            int stable = (x.group(4) == null ? 0 : 1) - (y.group(4) == null ? 0 : 1);
            if (stable != 0) return stable;
            return (x.group(3).equals("flash") ? 0 : 1) - (y.group(3).equals("flash") ? 0 : 1);
        });
        if (fast.isEmpty()) Collections.addAll(fast, DEFAULTS);
        return fast.size() > 4 ? new ArrayList<>(fast.subList(0, 4)) : fast;
    }

    private static JSONObject thinking(String model) throws JSONException {
        if (model.startsWith("gemini-3")) return new JSONObject().put("thinkingLevel", "low");
        if (model.startsWith("gemini-2.5-flash") && !model.contains("lite")) return new JSONObject().put("thinkingBudget", 512);
        return null;
    }

    @Override
    public Reply complete(String system, List<Message> messages, List<SofiTool> tools) throws IOException, ProviderException {
        try {
            JSONArray contents = new JSONArray();
            for (Message message : messages) contents.put(content(message));
            JSONArray declarations = new JSONArray();
            for (SofiTool tool : tools) declarations.put(new JSONObject().put("name", tool.name)
                .put("description", tool.description).put("parameters", SofiTools.declare(tool)));
            JSONObject body = new JSONObject()
                .put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", system))))
                .put("contents", contents);
            if (declarations.length() > 0) body.put("tools", new JSONArray().put(new JSONObject().put("functionDeclarations", declarations)))
                .put("toolConfig", new JSONObject().put("functionCallingConfig", new JSONObject().put("mode", "AUTO")));
            return call(body, 12000);
        } catch (JSONException impossible) {
            throw new ProviderException(-2, "Request could not be built");
        }
    }

    private Reply call(JSONObject body, int timeout) throws IOException, ProviderException, JSONException {
        ProviderException last = null;
        List<String> candidates = new ArrayList<>(models());
        if (!model.isEmpty()) { candidates.remove(model); candidates.add(0, model); }
        for (int attempt = 0; attempt < Math.min(2, candidates.size()); attempt++) {
            String name = candidates.get(attempt);
            JSONObject config = new JSONObject().put("temperature", 0.3).put("maxOutputTokens", 1024);
            JSONObject thinking = thinking(name);
            if (thinking != null) config.put("thinkingConfig", thinking);
            body.put("generationConfig", config);
            try {
                JSONObject response = post(BASE + "models/" + name + ":generateContent", headers(), body, timeout);
                model = name;
                SofiIdentity.actualEngine(name);
                return parse(response, name);
            } catch (ProviderException failure) {
                last = failure;
                if (failure.status != 404 && failure.status != 429 && failure.status != 503 && failure.status != 500) throw failure;
                SofiDiagnostics.entry("Агент · " + name + " · HTTP " + failure.status + " · следующая модель");
            }
        }
        throw last == null ? new ProviderException(-1, "No Gemini model") : last;
    }

    static Reply parse(JSONObject response, String model) throws JSONException {
        JSONArray candidates = response.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) return new Reply("", new ArrayList<>(), null, model);
        JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
        List<Call> calls = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        for (int i = 0; parts != null && i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought")) continue;
            JSONObject function = part.optJSONObject("functionCall");
            if (function != null) calls.add(new Call(function.optString("id", ""), function.getString("name"), function.optJSONObject("args")));
            else if (part.has("text")) text.append(part.getString("text"));
        }
        if (content != null && !content.has("role")) content.put("role", "model");
        return new Reply(text.toString(), calls, content, model);
    }

    static JSONObject content(Message message) throws JSONException {
        if (message.role.equals("model") && message.raw instanceof JSONObject) return (JSONObject) message.raw;
        JSONArray parts = new JSONArray();
        if (message.role.equals("tool")) {
            for (int i = 0; i < message.calls.size(); i++) {
                Call call = message.calls.get(i);
                JSONObject response = new JSONObject().put("name", call.name).put("response", message.results.get(i));
                if (!call.id.isEmpty()) response.put("id", call.id);
                parts.put(new JSONObject().put("functionResponse", response));
            }
            return new JSONObject().put("role", "user").put("parts", parts);
        }
        if (!message.text.isEmpty()) parts.put(new JSONObject().put("text", message.text));
        for (Call call : message.calls) parts.put(new JSONObject().put("functionCall", new JSONObject().put("name", call.name).put("args", call.args)));
        return new JSONObject().put("role", message.role.equals("model") ? "model" : "user").put("parts", parts);
    }

    @Override
    public SearchResult search(String query, String language) throws IOException, ProviderException {
        try {
            String instruction = "Use Google Search and answer in 1-3 short spoken sentences in " +
                SofiReplies.pick(language, "Russian", "English", "Uzbek (Latin script)") + ", without markdown or links. Question: " + query;
            JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                    .put("parts", new JSONArray().put(new JSONObject().put("text", instruction)))))
                .put("tools", new JSONArray().put(new JSONObject().put("google_search", new JSONObject())));
            Reply reply = call(body, 25000);
            List<String> sources = new ArrayList<>();
            return new SearchResult(reply.text, sources);
        } catch (JSONException impossible) {
            throw new ProviderException(-2, "Request could not be built");
        }
    }
}
