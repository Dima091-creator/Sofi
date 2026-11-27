package dev.jarvis;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One stream of Sofi's state for the interface, the mascot and a future Live2D character:
 * listening, thinking, acting, speaking, emotion, errors and online/offline mode.
 */
public final class SofiEvents {
    public enum State { IDLE, LISTENING, THINKING, ACTING, SPEAKING, ERROR }
    public enum Emotion { NEUTRAL, HAPPY, SORRY, CURIOUS, CONCERNED }

    public static final class Event {
        public final State state;
        public final Emotion emotion;
        public final boolean online;
        /** Tool name while acting, error text on error, otherwise empty. */
        public final String detail;
        public final long time;

        Event(State state, Emotion emotion, boolean online, String detail) {
            this.state = state; this.emotion = emotion; this.online = online;
            this.detail = detail == null ? "" : detail;
            this.time = android.os.SystemClock.elapsedRealtime();
        }

        @Override public String toString() { return state + "/" + emotion + (online ? "/online" : "/offline") + (detail.isEmpty() ? "" : " " + detail); }
    }

    public interface Listener { void onSofiEvent(Event event); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Event current = new Event(State.IDLE, Emotion.NEUTRAL, true, "");
    private static boolean watching;

    private SofiEvents() {}

    public static Event current() { return current; }

    public static void listen(Listener listener) {
        LISTENERS.addIfAbsent(listener);
        Event now = current;
        MAIN.post(() -> listener.onSofiEvent(now));
    }

    public static void stopListening(Listener listener) { LISTENERS.remove(listener); }

    /** Called from MainActivity.setPhase for every phase change of the existing app. */
    public static void phase(Context context, String phase, String message) {
        watchNetwork(context);
        State state;
        switch (phase == null ? "" : phase) {
            case "LISTENING": state = State.LISTENING; break;
            case "PROCESSING": state = current.state == State.ACTING ? State.ACTING : State.THINKING; break;
            case "SPEAKING": state = State.SPEAKING; break;
            case "ERROR": state = State.ERROR; break;
            default: state = State.IDLE; break;
        }
        Emotion emotion = state == State.ERROR ? Emotion.SORRY : state == State.LISTENING ? Emotion.CURIOUS :
            state == State.IDLE && current.state == State.SPEAKING ? Emotion.NEUTRAL : current.emotion;
        publish(new Event(state, emotion, current.online, state == State.ERROR ? message : ""));
    }

    static void state(State state, String detail) { publish(new Event(state, current.emotion, current.online, detail)); }

    static void emotion(Emotion emotion) { publish(new Event(current.state, emotion, current.online, current.detail)); }

    static void online(boolean online) {
        if (current.online != online) publish(new Event(current.state, current.emotion, online, current.detail));
    }

    private static void publish(Event event) {
        current = event;
        if (SofiDiagnostics.enabled()) SofiDiagnostics.entry("Состояние · " + event);
        for (Listener listener : LISTENERS) MAIN.post(() -> listener.onSofiEvent(event));
    }

    private static synchronized void watchNetwork(Context context) {
        if (watching || context == null) return;
        ConnectivityManager manager = context.getApplicationContext().getSystemService(ConnectivityManager.class);
        if (manager == null) return;
        watching = true;
        online(SofiVoice.online(context.getApplicationContext()));
        try {
            manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                    online(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                }
                @Override public void onLost(Network network) { online(false); }
            }, MAIN);
        } catch (RuntimeException unavailable) {
            watching = false;
        }
    }
}
