package dev.jarvis;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Single registry of tools shared by the online and offline planners. */
public final class SofiTools {
    private static final Map<String, SofiTool> TOOLS = new LinkedHashMap<>();
    private static boolean builtins;

    private SofiTools() {}

    /** Adds or replaces a tool. External integrations call this once at start-up. */
    public static synchronized void register(SofiTool tool) { TOOLS.put(tool.name, tool); }

    public static synchronized void unregister(String name) { TOOLS.remove(name); }

    public static synchronized SofiTool get(String name) {
        ensureBuiltins();
        return TOOLS.get(name);
    }

    /** Tools that can run now; network-only tools are hidden while offline. */
    public static synchronized List<SofiTool> available(boolean online) {
        ensureBuiltins();
        List<SofiTool> result = new ArrayList<>();
        for (SofiTool tool : TOOLS.values()) if (online || !tool.needsNetwork) result.add(tool);
        return result;
    }

    private static void ensureBuiltins() {
        if (builtins) return;
        builtins = true;
        SofiDeviceTools.registerAll();
        SofiMemoryTools.registerAll();
    }

    /**
     * Validates and runs one call. Never throws: failures become FAILED results. Calls that need user
     * approval return REQUIRES_CONFIRMATION unless {@code confirmed} is set.
     */
    public static SofiToolResult execute(SofiToolContext context, String name, JSONObject args, boolean confirmed) {
        SofiTool tool = get(name);
        if (tool == null) return SofiToolResult.failed("unknown_tool",
            context.t("Такого действия у меня нет.", "I don't have that action.", "Menda bunday amal yo‘q."));
        JSONObject arguments = args == null ? new JSONObject() : args;
        String problem = validate(tool.parameters, arguments);
        if (problem != null) return SofiToolResult.failed("invalid_arguments",
            context.t("Не хватает данных для команды.", "Some details for that command are missing.",
                "Buyruq uchun ma’lumot yetarli emas.")).with("problem", problem);
        if (tool.needsNetwork && !context.online) return SofiToolResult.failed("needs_internet",
            context.t("Для этого нужен интернет.", "That needs an internet connection.", "Buning uchun internet kerak."));
        if (!confirmed && tool.risk(arguments) == SofiTool.Risk.CONFIRM) {
            return new SofiToolResult(SofiToolResult.Status.REQUIRES_CONFIRMATION, "confirm",
                context.t("Подтверди: выполнить это действие? Скажи «да» или «нет».",
                    "Please confirm: should I do that? Say yes or no.",
                    "Tasdiqlang: buni bajaraymi? «Ha» yoki «yo‘q» deng."), null);
        }
        long started = android.os.SystemClock.elapsedRealtime();
        SofiToolResult result;
        try {
            result = tool.run(context, arguments);
            if (result == null) result = SofiToolResult.failed("no_result",
                context.t("Действие не вернуло результат.", "The action returned no result.", "Amal natija qaytarmadi."));
        } catch (SecurityException denied) {
            result = SofiToolResult.failed("permission_denied", context.t("Android не дал разрешения на это действие.",
                "Android denied permission for that action.", "Android bu amalga ruxsat bermadi."));
        } catch (Exception failure) {
            android.util.Log.w("SofiTools", "Tool " + name + " failed", failure);
            result = SofiToolResult.failed("error", context.t("Не получилось выполнить действие.",
                "I couldn't complete that action.", "Amalni bajarib bo‘lmadi.")).with("error", failure.getClass().getSimpleName());
        }
        SofiDiagnostics.entry("Инструмент " + name + " " + arguments + " → " + result.status + " " + result.code + " · "
            + (android.os.SystemClock.elapsedRealtime() - started) + " мс");
        return result;
    }

    /** Returns null when the arguments match the schema, otherwise a short English description. */
    static String validate(JSONObject schema, JSONObject args) {
        JSONObject properties = schema.optJSONObject("properties");
        JSONArray required = schema.optJSONArray("required");
        if (required != null) for (int i = 0; i < required.length(); i++) {
            String key = required.optString(i);
            if (!args.has(key) || args.isNull(key)) return "missing " + key;
        }
        if (properties == null) return null;
        for (Iterator<String> keys = args.keys(); keys.hasNext();) {
            String key = keys.next();
            JSONObject spec = properties.optJSONObject(key);
            if (spec == null) return "unexpected " + key;
            Object value = args.opt(key);
            String type = spec.optString("type");
            switch (type) {
                case "string":
                    if (!(value instanceof String) || ((String) value).length() > 500) return key + " must be text";
                    JSONArray options = spec.optJSONArray("enum");
                    if (options != null && !contains(options, (String) value)) return key + " not allowed";
                    break;
                case "integer":
                    if (!(value instanceof Number) || ((Number) value).doubleValue() != Math.rint(((Number) value).doubleValue()))
                        return key + " must be integer";
                    long number = ((Number) value).longValue();
                    if (spec.has("minimum") && number < spec.optLong("minimum")) return key + " too small";
                    if (spec.has("maximum") && number > spec.optLong("maximum")) return key + " too large";
                    break;
                case "boolean":
                    if (!(value instanceof Boolean)) return key + " must be boolean";
                    break;
                default: break;
            }
        }
        return null;
    }

    private static boolean contains(JSONArray options, String value) {
        for (int i = 0; i < options.length(); i++) if (value.equals(options.optString(i))) return true;
        return false;
    }

    /** Arguments schema sent to a cloud model; device-changing tools also ask for the user's own words. */
    static JSONObject declare(SofiTool tool) {
        JSONObject schema = exportSchema(tool.parameters);
        if (!SofiAgent.needsQuote(tool.name)) return schema;
        try {
            JSONObject properties = schema.optJSONObject("properties");
            if (properties == null) schema.put("properties", properties = new JSONObject());
            properties.put(SofiAgent.QUOTE, new JSONObject().put("type", "string")
                .put("description", "Exact words from the user's LATEST message that ask for this action, copied as written"));
            JSONArray required = schema.optJSONArray("required");
            if (required == null) schema.put("required", required = new JSONArray());
            required.put(SofiAgent.QUOTE);
        } catch (org.json.JSONException impossible) { /* keep the plain schema */ }
        return schema;
    }

    /** Schema copy without keys some providers reject (minimum/maximum are enforced locally). */
    static JSONObject exportSchema(JSONObject schema) {
        try {
            JSONObject copy = new JSONObject(schema.toString());
            JSONObject properties = copy.optJSONObject("properties");
            if (properties != null) for (Iterator<String> keys = properties.keys(); keys.hasNext();) {
                JSONObject spec = properties.optJSONObject(keys.next());
                if (spec == null) continue;
                if (spec.has("minimum") || spec.has("maximum")) {
                    spec.put("description", spec.optString("description") + " (" + spec.optLong("minimum") + "–" + spec.optLong("maximum") + ")");
                    spec.remove("minimum");
                    spec.remove("maximum");
                }
            }
            return copy;
        } catch (org.json.JSONException impossible) { return schema; }
    }
}
