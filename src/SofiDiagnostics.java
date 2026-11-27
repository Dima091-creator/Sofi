package dev.jarvis;

import android.content.Context;
import android.os.Debug;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class SofiDiagnostics {
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();
    private static final AtomicInteger NETWORK = new AtomicInteger();
    private static volatile boolean enabled;

    private SofiDiagnostics() {}

    static boolean enabled() { return enabled; }

    static void enabled(Context context, boolean value) {
        context.getSharedPreferences("sofi_language", Context.MODE_PRIVATE).edit().putBoolean("diagnostics", value).apply();
        enabled = value;
        if (!value) synchronized (LOG) { LOG.clear(); }
    }

    public static void restore(Context context) {
        enabled = context.getSharedPreferences("sofi_language", Context.MODE_PRIVATE).getBoolean("diagnostics", false);
    }

    static void recognition(List<String> alternatives, String language, long start) {
        if (!enabled) return;
        entry("Распознавание " + language + " · " + alternatives + " · " +
            (SystemClock.elapsedRealtime() - start) + " мс");
    }

    public static void selected(List<?> alternatives, String language) {
        if (enabled) entry("Вход " + language + " · " + alternatives);
    }

    public static void request(String provider) {
        NETWORK.incrementAndGet();
        entry("Запрос к " + provider);
    }

    public static void traceGemini() { request("Gemini"); }
    public static void traceGroq() { request("Groq"); }

    public static void providerResult(String response) { entry("Ответ ИИ · " + response); }

    static void entry(String text) {
        if (!enabled) return;
        String clean = text.replaceAll("(?i)(?:AI" +
            "za[\\w-]{20,}|(?:gsk_|ovz_|sk-(?:proj-)?)[\\w-]{10,}|Bearer\\s+[\\w.-]{10,}|x-goog-api-key[\\s=:]+[\\w.-]{10,})", "[скрыто]");
        if (clean.length() > 600) clean = clean.substring(0, 600) + "…";
        synchronized (LOG) {
            if (LOG.size() == 24) LOG.removeFirst();
            LOG.addLast(clean);
        }
    }

    static String snapshot() {
        synchronized (LOG) {
            return "PSS " + Math.round(Debug.getPss() / 1024.0) + " МБ. Вызовов провайдеров " +
                NETWORK.get() + ".\n\n" + android.text.TextUtils.join("\n\n", LOG);
        }
    }
}
