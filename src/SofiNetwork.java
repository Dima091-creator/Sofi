package dev.jarvis;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.util.Log;
import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NoRouteToHostException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;
import org.json.JSONException;

public final class SofiNetwork {
    private static final Pattern KNOWN_PROVIDER_MESSAGE = Pattern.compile(
        "^(?:Gemini |Groq |Ошибка (?:Gemini|Groq)|Исчерпана квота (?:Gemini|Groq)|"
            + "Модель недоступна|Модель Groq|Пустой ответ (?:Gemini|Groq)|Провайдер не вернул|"
            + "Диктовка отменена|Запрос отменён|Запись не получилась|Groq:|Whisper ).{0,240}$");

    private SofiNetwork() {}

    public static List<InetAddress> alternateAddressFamilies(List<InetAddress> addresses) {
        if (addresses.size() < 2) return addresses;
        boolean ipv4First = addresses.get(0) instanceof Inet4Address;
        List<InetAddress> first = new ArrayList<>();
        List<InetAddress> second = new ArrayList<>();
        for (InetAddress address : addresses) {
            ((address instanceof Inet4Address) == ipv4First ? first : second).add(address);
        }
        if (second.isEmpty()) return addresses;
        List<InetAddress> ordered = new ArrayList<>(addresses.size());
        int length = Math.max(first.size(), second.size());
        for (int i = 0; i < length; ++i) {
            if (i < first.size()) ordered.add(first.get(i));
            if (i < second.size()) ordered.add(second.get(i));
        }
        return ordered;
    }

    public static String describe(Context context, Throwable error) {
        String message = error.getMessage();
        if (message != null && KNOWN_PROVIDER_MESSAGE.matcher(message).matches()) return message;
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities network = connectivity == null ? null
            : connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        return describe(error, network != null && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
    }

    static String describe(Throwable error, boolean connected) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 8; ++depth, cause = cause.getCause()) {
            if (cause instanceof UnknownHostException) {
                return connected
                    ? "DNS не находит адрес сервиса ИИ. Попробуй другую сеть или проверь настройки частного DNS и VPN."
                    : "Интернет сейчас недоступен. Локальные команды Софи можно использовать без сети.";
            }
            if (cause instanceof SSLException) {
                return "Не удалось установить защищённое соединение с сервисом ИИ (TLS). Проверь дату и время устройства или попробуй другую сеть.";
            }
            if (cause instanceof SocketTimeoutException || cause instanceof InterruptedIOException) {
                return "Сервис ИИ не ответил вовремя. Попробуй отправить вопрос ещё раз.";
            }
            if (cause instanceof ConnectException || cause instanceof NoRouteToHostException || cause instanceof SocketException) {
                return connected
                    ? "Планшет подключён к сети, но соединение с сервисом ИИ не устанавливается. Попробуй другую сеть."
                    : "Интернет сейчас недоступен. Локальные команды Софи можно использовать без сети.";
            }
            if (cause instanceof JSONException || cause instanceof ProtocolException || cause instanceof EOFException) {
                return "Пришёл неполный или неожиданный ответ от сервиса ИИ. Попробуй повторить запрос.";
            }
        }
        Log.w("SofiNetwork", "Provider failure class: " + error.getClass().getName());
        if (error instanceof IOException && !connected) {
            return "Интернет сейчас недоступен. Локальные команды Софи можно использовать без сети.";
        }
        return "Не удалось получить ответ от сервиса ИИ. Попробуй повторить запрос или проверь провайдера в настройках.";
    }
}
