"""Smoke-test Android app integration with the already authorized test tablet."""

import re
import subprocess
import time
import xml.etree.ElementTree as ET

ADB = r"C:\Program Files (x86)\Android\android-sdk\platform-tools\adb.exe"
PACKAGE = "dev.jarvis.sofi18"
COMPONENT = PACKAGE + "/dev.jarvis.MainActivity"
UI_FILE = "/sdcard/sofi-ui-smoke.xml"


def adb(*args):
    return subprocess.check_output([ADB, *args], stderr=subprocess.STDOUT)


def shell(*args):
    return adb("shell", *args)


def snapshot():
    shell("uiautomator", "dump", UI_FILE)
    return list(ET.fromstring(adb("exec-out", "cat", UI_FILE)).iter("node"))


def node(nodes, attr, value):
    return next(x for x in nodes if x.attrib.get(attr) == value)


def tap(target):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", target.attrib["bounds"]))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def setting(name):
    for _ in range(5):
        page = snapshot()
        matches = [n for n in page if n.get("text") == name]
        if matches:
            tap(matches[0])
            return
        scroll = node(page, "class", "android.widget.ScrollView")
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", scroll.get("bounds")))
        x = str((x1 + x2) // 2)
        shell("input", "swipe", x, str(y2 - 160), x, str(y1 + 150), "380")
    raise AssertionError(name)


def command(text, expected, stay=True):
    shell("am", "start", "-W", "-n", COMPONENT)
    page = snapshot()
    back = [n for n in page if n.get("content-desc") == "Вернуться к ассистенту"]
    if back:
        tap(back[0])
        page = snapshot()
    home = [n for n in page if n.get("content-desc") == "Sofi"]
    if home and not home[0].get("selected") == "true":
        tap(home[0])
        page = snapshot()
    tap(node(page, "class", "android.widget.EditText"))
    shell("input", "text", text.replace(" ", "%s"))
    page = snapshot()
    if not any(n.get("content-desc") == "Отправить" for n in page):
        shell("input", "keyevent", "KEYCODE_BACK")
        page = snapshot()
    tap(node(page, "content-desc", "Отправить"))
    time.sleep(3.1)
    if not stay:
        shell("am", "start", "-W", "-n", COMPONENT)
    for attempt in range(4):
        nodes = snapshot()
        result = " ".join(x.attrib.get("text", "") for x in nodes)
        if any(fragment in result for fragment in expected) or attempt == 3:
            return result
        time.sleep(1.5)


def playback(expected):
    sessions = shell("dumpsys", "media_session").decode("utf-8", errors="replace")
    player = sessions.split("package=ru.yandex.music", 1)[1].split("active item id", 1)[0]
    assert f"state={expected}(" in player, expected


def run():
    shell("am", "start", "-W", "-n", COMPONENT)
    playing = command("Play music", ("Играет", "Уже играет"))
    assert "Играет" in playing or "Уже играет" in playing, playing
    playback("PLAYING")
    paused = command("muzikani pause qil", ("Воспроизведение остановлено",))
    assert "Воспроизведение остановлено" in paused, paused
    playback("PAUSED")
    current = command("What is playing", ("Сейчас выбран",))
    assert "Сейчас выбран" in current, current
    named = command("Play track Bohemian Rhapsody Queen", ("Открыт поиск",), False)
    assert "Открыт поиск" in named and "Выбор трека в Яндекс Музыке" in named, named
    playback("PAUSED")
    tap(node(snapshot(), "content-desc", "Настройки"))
    settings = snapshot()
    assert any(n.get("text") == "Экономная диктовка" for n in settings)
    tap(node(settings, "text", "Персональный словарь"))
    assert any(n.get("text") == "Добавить исправление" for n in snapshot())
    shell("input", "keyevent", "KEYCODE_BACK")
    setting("Фоновый режим колонки")
    tap(node(snapshot(), "text", "Запустить"))
    try:
        time.sleep(2)
        service = shell("dumpsys", "activity", "services", PACKAGE).decode("utf-8", errors="replace")
        assert "SofiWakeService" in service and "isForeground=true" in service, "microphone service did not start"
    finally:
        setting("Фоновый режим колонки")
        stop = [n for n in snapshot() if n.get("text") == "Остановить"]
        if stop:
            tap(stop[0])
    print("Android UI: media playback, mixed-language pause, track metadata, named-search fallback, personal dictionary, foreground microphone service.")


if __name__ == "__main__":
    try:
        run()
    finally:
        shell("rm", "-f", UI_FILE)
