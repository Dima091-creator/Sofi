package dev.jarvis;

import org.json.JSONException;
import org.json.JSONObject;

/** Structured outcome of one tool call. The message is already in the user's language. */
public final class SofiToolResult {
    public enum Status { SUCCESS, FAILED, PARTIAL_SUCCESS, REQUIRES_CONFIRMATION, UNVERIFIED }

    public final Status status;
    /** Machine-readable reason, e.g. "volume_changed", "not_found", "needs_internet". */
    public final String code;
    /** Localized sentence suitable for speaking when no model rephrases it. */
    public final String message;
    public final JSONObject data;

    public SofiToolResult(Status status, String code, String message, JSONObject data) {
        this.status = status;
        this.code = code == null ? "" : code;
        this.message = message == null ? "" : message;
        this.data = data == null ? new JSONObject() : data;
    }

    public static SofiToolResult success(String code, String message) { return new SofiToolResult(Status.SUCCESS, code, message, null); }
    public static SofiToolResult failed(String code, String message) { return new SofiToolResult(Status.FAILED, code, message, null); }
    public static SofiToolResult unverified(String code, String message) { return new SofiToolResult(Status.UNVERIFIED, code, message, null); }

    public SofiToolResult with(String key, Object value) {
        try { data.put(key, value); } catch (JSONException ignored) { /* invalid numbers are skipped */ }
        return this;
    }

    /** True when the action had an effect on the device (or may have had one), so it must not be repeated. */
    public boolean acted() {
        return status == Status.SUCCESS || status == Status.PARTIAL_SUCCESS || status == Status.UNVERIFIED;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("status", status.name()).put("code", code).put("message", message);
            if (data.length() > 0) json.put("data", data);
        } catch (JSONException ignored) { /* strings only */ }
        return json;
    }

    @Override public String toString() { return status + " " + code + " · " + message; }
}
