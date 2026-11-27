package dev.jarvis;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.view.accessibility.AccessibilityEvent;

/** System navigation only. This service neither subscribes to events nor retrieves window contents. */
public final class SofiNavigation extends AccessibilityService {
    enum Action {
        HOME(GLOBAL_ACTION_HOME), BACK(GLOBAL_ACTION_BACK), RECENTS(GLOBAL_ACTION_RECENTS),
        NOTIFICATION_SHADE(GLOBAL_ACTION_NOTIFICATIONS), QUICK_SETTINGS(GLOBAL_ACTION_QUICK_SETTINGS),
        SCREENSHOT(GLOBAL_ACTION_TAKE_SCREENSHOT);

        final int id;
        Action(int id) { this.id = id; }
    }

    private static volatile SofiNavigation connected;
    @Override protected void onServiceConnected() { connected = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() {
        if (connected == this) connected = null;
        super.onDestroy();
    }

    static SofiToolResult perform(Context app, String language, Action action) {
        SofiNavigation service = connected;
        if (service == null) return SofiToolResult.failed("navigation_off", SofiReplies.pick(language,
            "В специальных возможностях Android включи «Софи · управление телефоном».",
            "Enable “Sofi · phone controls” in Android accessibility settings.",
            "Android maxsus imkoniyatlarida «Софи · управление телефоном» xizmatini yoqing."));
        KeyguardManager lock = app.getSystemService(KeyguardManager.class);
        if (lock != null && lock.isKeyguardLocked()) return SofiToolResult.failed("locked", SofiReplies.pick(language,
            "Сначала разблокируй экран.", "Unlock the screen first.", "Avval ekranni qulfdan chiqaring."));
        if (!service.performGlobalAction(action.id)) return SofiToolResult.failed("unavailable", SofiReplies.pick(language,
            "Android не смог выполнить эту команду.", "Android couldn't perform this action.", "Android bu amalni bajara olmadi."));
        return SofiToolResult.unverified("accepted", SofiReplies.pick(language,
            "Команда передана Android.", "Android accepted the command.", "Android buyruqni qabul qildi."));
    }
}
