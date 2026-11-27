package dev.jarvis;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One action or information source available to Sofi, used by both the cloud planner (as a function
 * declaration) and the offline planner. New integrations (cameras, smart home, other services) register
 * their own instances through {@link SofiTools#register(SofiTool)}.
 */
public final class SofiTool {
    public enum Risk { SAFE, CONFIRM }

    public interface Runner { SofiToolResult run(SofiToolContext context, JSONObject args) throws Exception; }
    public interface RiskRule { Risk of(JSONObject args); }

    public final String name;
    public final String description;
    /** JSON schema of the arguments: type, description, enum, properties, required, minimum, maximum. */
    public final JSONObject parameters;
    public final boolean needsNetwork;
    public final String category;
    private final RiskRule risk;
    private final Runner runner;

    public SofiTool(String category, String name, String description, JSONObject parameters,
                    boolean needsNetwork, RiskRule risk, Runner runner) {
        if (!name.matches("[a-z][a-z0-9_]{1,40}")) throw new IllegalArgumentException("Bad tool name " + name);
        this.category = category;
        this.name = name;
        this.description = description;
        this.parameters = parameters == null ? Schema.object() : parameters;
        this.needsNetwork = needsNetwork;
        this.risk = risk == null ? args -> Risk.SAFE : risk;
        this.runner = runner;
    }

    public Risk risk(JSONObject args) { return risk.of(args); }

    SofiToolResult run(SofiToolContext context, JSONObject args) throws Exception { return runner.run(context, args); }

    /** Small helpers for building argument schemas. */
    public static final class Schema {
        private Schema() {}

        public static JSONObject object(Object... properties) {
            JSONObject props = new JSONObject();
            JSONArray required = new JSONArray();
            try {
                for (int i = 0; i + 2 < properties.length; i += 3) {
                    String name = (String) properties[i];
                    props.put(name, properties[i + 1]);
                    if (Boolean.TRUE.equals(properties[i + 2])) required.put(name);
                }
                JSONObject schema = new JSONObject().put("type", "object").put("properties", props);
                if (required.length() > 0) schema.put("required", required);
                return schema;
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }

        public static JSONObject string(String description) { return typed("string", description); }
        public static JSONObject bool(String description) { return typed("boolean", description); }

        public static JSONObject integer(String description, int min, int max) {
            try { return typed("integer", description).put("minimum", min).put("maximum", max); }
            catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }

        public static JSONObject choice(String description, String... values) {
            try {
                JSONArray options = new JSONArray();
                for (String value : values) options.put(value);
                return typed("string", description).put("enum", options);
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }

        private static JSONObject typed(String type, String description) {
            try { return new JSONObject().put("type", type).put("description", description); }
            catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
    }
}
