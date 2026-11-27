package dev.jarvis;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Everything a tool needs while it runs on a worker thread. */
public final class SofiToolContext {
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    public final Activity activity;
    public final Context app;
    /** Short language code of the request: "uz", "ru" or "en". */
    public final String language;
    public final boolean online;
    /** Cloud model that started the call, if any (used by tools such as web search). */
    public final SofiLlm llm;

    public SofiToolContext(Activity activity, Context app, String language, boolean online, SofiLlm llm) {
        this.activity = activity;
        this.app = app;
        this.language = SofiReplies.shortLanguage(language);
        this.online = online;
        this.llm = llm;
    }

    public String t(String ru, String en, String uz) { return SofiReplies.pick(language, ru, en, uz); }

    public Locale locale() { return Locale.forLanguageTag(language.equals("uz") ? "uz-Latn-UZ" : language.equals("en") ? "en-US" : "ru-RU"); }

    /** Runs work on the main thread and waits for its result (tools themselves run on a worker thread). */
    public <T> T onMain(Callable<T> work, long timeoutMs) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) return work.call();
        AtomicReference<T> value = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        MAIN.post(() -> {
            try { value.set(work.call()); }
            catch (Exception failure) { error.set(failure); }
            finally { done.countDown(); }
        });
        if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) throw new java.util.concurrent.TimeoutException("Main thread busy");
        if (error.get() != null) throw error.get();
        return value.get();
    }

    public static void pause(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }
}
