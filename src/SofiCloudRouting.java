package dev.jarvis;

import android.content.Context;
import android.os.SystemClock;
import java.io.IOException;
import java.net.ProtocolException;
import java.util.Locale;

public final class SofiCloudRouting {
    private SofiCloudRouting() {}

    public static boolean fallback(Context context, Throwable failed) {
        if (!SofiAssistantSettings.prefs(context).getBoolean("cloudFallback", false) ||
            !SofiDashboard.online(context) || !retryable(failed)) return false;
        SofiDiagnostics.entry("Облако · переключение на резервный сервис");
        SystemClock.sleep(250);
        return true;
    }

    static boolean retryable(Throwable failed) {
        for (int depth = 0; depth < 6 && failed != null; depth++, failed = failed.getCause()) {
            if (failed instanceof java.util.concurrent.CancellationException || failed instanceof InterruptedException ||
                failed instanceof ProtocolException) return false;
            String message = String.valueOf(failed.getMessage()).toLowerCase(Locale.ROOT);
            if (message.contains("отмен") || message.contains("cancel")) return false;
            if (failed instanceof IOException || message.matches("(?s).*(?:429|401|403|\\b5[0-9]{2}\\b|квот|лимит|quota|модель недоступна|invalid.{0,20}key|неподдерживаемая модель).*"))
                return true;
        }
        return false;
    }
}
