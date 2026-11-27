"""Screenshots of every main Sofi screen: python -X utf8 src/tests/ui_shots.py OUT_DIR"""
import os, sys, time
sys.path.insert(0, os.path.dirname(__file__))
import agent_live as L

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)


def shot(name):
    time.sleep(1.2)
    data = L.adb_bytes("exec-out", "screencap", "-p")
    open(os.path.join(OUT, name + ".png"), "wb").write(data)
    print("saved", name)


def by(pred):
    for n in L.snapshot():
        if pred(n):
            return n
    return None


def tap_label(*labels):
    node = by(lambda n: (n.get("text") or "") in labels or (n.get("content-desc") or "") in labels)
    if node is None:
        print("missing", labels)
        return False
    L.tap(node)
    return True


def scroll_to(text):
    for _ in range(8):
        node = by(lambda n: (n.get("text") or "").startswith(text))
        if node is not None:
            return node
        L.shell("input", "swipe", "1400", "1500", "1400", "600", "350")
        time.sleep(0.7)
    return None


L.shell("svc", "power", "stayon", "usb")
ORIGINAL_NIGHT = L.shell("cmd", "uimode", "night").strip().lower()
if "--day" in sys.argv:
    L.shell("cmd", "uimode", "night", "no")
L.shell("input", "keyevent", "KEYCODE_WAKEUP")
L.shell("am", "force-stop", L.PACKAGE)
L.shell("am", "start", "-W", "-n", L.COMPONENT)
time.sleep(2.5)
shot("01-home")
for i, label in enumerate(["Диалог", "Музыка", "Скины"], 2):
    if tap_label(label):
        shot(f"0{i}-{label}")
tap_label("Главная", "Sofi")
if tap_label("Настройки"):
    shot("05-settings")
    node = scroll_to("Чувствительность микрофона")
    if node is not None:
        shot("06-settings-voice")
        L.tap(node)
        shot("07-mic-dialog")
        L.shell("input", "keyevent", "KEYCODE_BACK")
    node = scroll_to("Проверка голоса")
    if node is not None:
        L.tap(node)
        shot("08-voice-check")
        L.shell("input", "keyevent", "KEYCODE_BACK")
    node = scroll_to("Скины Sofi")
    shot("09-settings-appearance")
    L.shell("input", "keyevent", "KEYCODE_BACK")
if "--night" in sys.argv:
    before = L.shell("cmd", "uimode", "night").strip()
    L.shell("cmd", "uimode", "night", "yes")
    L.shell("am", "force-stop", L.PACKAGE)
    L.shell("am", "start", "-W", "-n", L.COMPONENT)
    time.sleep(2.5)
    shot("10-home-night")
L.shell("cmd", "uimode", "night", "yes" if ORIGINAL_NIGHT.endswith("yes") else "auto" if "auto" in ORIGINAL_NIGHT else "no")
L.shell("am", "force-stop", L.PACKAGE)
L.shell("am", "start", "-W", "-n", L.COMPONENT)
L.shell("svc", "power", "stayon", "false")
