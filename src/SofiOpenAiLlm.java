package dev.jarvis;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Any OpenAI-compatible chat completions endpoint with tool calls (Groq today, others later). */
final class SofiOpenAiLlm extends SofiLlm {
    private final String provider;
    private final String endpoint;
    private final String key;
    private final String[] models;
    private String model = "";

    SofiOpenAiLlm(String provider, String endpoint, String key, String[] models) {
        this.provider = provider;
        this.endpoint = endpoint;
        this.key = key;
        this.models = models;
    }

    @Override public String name() { return provider + (model.isEmpty() ? "" : " " + model); }

    @Override
    public Reply complete(String system, List<Message> messages, List<SofiTool> tools) throws IOException, ProviderException {
        try {
            JSONArray chat = new JSONArray().put(new JSONObject().put("role", "system").put("content", system));
            for (Message message : messages) {
                if (message.role.equals("tool")) {
                    for (int i = 0; i < message.calls.size(); i++) chat.put(new JSONObject().put("role", "tool")
                        .put("tool_call_id", message.calls.get(i).id).put("content", message.results.get(i).toString()));
                } else if (message.role.equals("model")) {
                    JSONObject item = new JSONObject().put("role", "assistant").put("content", message.text);
                    if (!message.calls.isEmpty()) {
                        JSONArray calls = new JSONArray();
                        for (Call call : message.calls) calls.put(new JSONObject().put("id", call.id).put("type", "function")
                            .put("function", new JSONObject().put("name", call.name).put("arguments", call.args.toString())));
                        item.put("tool_calls", calls);
                    }
                    chat.put(item);
                } else chat.put(new JSONObject().put("role", "user").put("content", message.text));
            }
            JSONArray declarations = new JSONArray();
            for (SofiTool tool : tools) declarations.put(new JSONObject().put("type", "function").put("function",
                new JSONObject().put("name", tool.name).put("description", tool.description).put("parameters", SofiTools.declare(tool))));
            Map<String, String> headers = new HashMap<>();
            headers.put("Authorization", "Bearer " + key);
            ProviderException last = null;
            for (int attempt = 0; attempt < Math.min(2, models.length); attempt++) {
                String name = model.isEmpty() ? models[attempt] : attempt == 0 ? model : models[0].equals(model) ? models[1] : models[0];
                JSONObject body = new JSONObject().put("model", name).put("messages", chat).put("temperature", 0.3)
                    .put("max_completion_tokens", 1024);
                if (declarations.length() > 0) body.put("tools", declarations).put("tool_choice", "auto");
                if (name.startsWith("openai/gpt-oss")) body.put("reasoning_effort", "low"); // voice needs a fast answer
                try {
                    JSONObject response = post(endpoint, headers, body, 12000);
                    model = name;
                    SofiIdentity.actualEngine(name);
                    return parse(response, name);
                } catch (ProviderException failure) {
                    last = failure;
                    if (failure.status != 404 && failure.status != 429 && failure.status != 503 && failure.status != 500) throw failure;
                }
            }
            throw last;
        } catch (JSONException malformed) {
            throw new ProviderException(-2, "Malformed response");
        }
    }

    static Reply parse(JSONObject response, String model) throws JSONException {
        JSONObject message = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message");
        List<Call> calls = new ArrayList<>();
        JSONArray toolCalls = message.optJSONArray("tool_calls");
        for (int i = 0; toolCalls != null && i < toolCalls.length(); i++) {
            JSONObject call = toolCalls.getJSONObject(i);
            JSONObject function = call.getJSONObject("function");
            String arguments = function.optString("arguments", "{}");
            JSONObject args;
            try { args = new JSONObject(arguments.isEmpty() ? "{}" : arguments); }
            catch (JSONException invalid) { args = new JSONObject(); }
            calls.add(new Call(call.optString("id", "call_" + i), function.getString("name"), args));
        }
        String text = message.isNull("content") ? "" : message.optString("content");
        return new Reply(text, calls, null, model);
    }
}
