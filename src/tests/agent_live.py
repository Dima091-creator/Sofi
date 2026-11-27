"""Live agent scenarios on the unlocked tablet: typed commands, UI reply, SofiAgent route log and real device state."""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = r"C:\Program Files (x86)\Android\android-sdk\platform-tools\adb.exe"
PACKAGE = "dev.jarvis.sofi18"
COMPONENT = PACKAGE + "/dev.jarvis.MainActivity"
UI_FILE = "/sdcard/sofi-agent-live.xml"
results = []


def adb(*args, check=True):
    run = subprocess.run([ADB, *args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if check and run.returncode != 0:
        raise RuntimeError(run.stdout.decode("utf-8", "replace"))
    return run.stdout.decode("utf-8", "replace")


def shell(*args, check=True):
    return adb("shell", *args, check=check)


def snapshot():
    for _ in range(3):
        if "dumped" in shell("uiautomator", "dump", UI_FILE, check=False):
            return list(ET.fromstring(adb("exec-out", "cat", UI_FILE)).iter("node"))
        time.sleep(0.5)
    raise RuntimeError("uiautomator dump failed")


def tap(target):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", target.attrib["bounds"]))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def screen_text():
    return " ".join(n.attrib.get("text", "") for n in snapshot())


def volume():
    match = re.search(r"volume is (\d+)", shell("cmd", "media_session", "volume", "--stream", "3", "--get"))
    return int(match.group(1))


def torch_on():
    status = shell("dumpsys", "media.camera")
    return bool(re.search(r"Torch status.*?(?:AVAILABLE_ON|TORCH_STATUS_AVAILABLE_ON)", status, re.S)) or "on: true" in status.lower()


def agent_lines():
    return [line for line in adb("logcat", "-d", "-s", "SofiAgent:I").splitlines() if "SofiAgent" in line]


def command(text, wait=6.0):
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
    before = len(agent_lines())
    tap(next(n for n in page if n.get("class") == "android.widget.EditText"))
    shell("input", "text", text.replace(" ", "%s"))
    page = snapshot()
    if not any(n.get("content-desc") == "Отправить" for n in page):
        shell("input", "keyevent", "KEYCODE_BACK")
        page = snapshot()
    tap(next(n for n in page if n.get("content-desc") == "Отправить"))
    deadline = time.time() + wait
    while time.time() < deadline:
        time.sleep(0.6)
        lines = agent_lines()
        if len(lines) > before:
            time.sleep(1.5)
            return lines[-1].split("SofiAgent:", 1)[-1].strip(), screen_text()
    return "(no agent route)", screen_text()


def check(name, condition, detail):
    results.append((name, bool(condition), detail))
    print(("PASS " if condition else "FAIL ") + name + " | " + detail)


def run(offline):
    shell("svc", "power", "stayon", "usb")
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    adb("logcat", "-c")
    original = volume()
    shell("cmd", "media_session", "volume", "--stream", "3", "--set", "80")  # scale is 0..150 on Xiaomi Pad 6
    try:
        # 1. English, two steps, local plan, verified volume change
        start = volume()
        route, text = command("turn down the volume a bit and then tell me what time it is")
        check("en compound route", route.startswith("local 2") and "set_volume=SUCCESS" in route and "get_datetime=SUCCESS" in route, route)
        check("en compound volume", volume() < start, f"{start} -> {volume()}")
        check("en compound reply", "Volume is" in text and "It’s" in text, text[-160:])
        # 2. Uzbek converb, two steps
        start = volume()
        route, text = command("Ovozni biroz pasaytirib, soat necha")
        check("uz converb route", route.startswith("local 2") and "lang=uz" in route, route)
        check("uz converb volume", volume() < start, f"{start} -> {volume()}")
        check("uz converb reply", "Ovoz" in text and "Hozir soat" in text, text[-160:])
        # 3. Uzbek flashlight + louder, then flashlight off
        start = volume()
        route, text = command("Chiroqni yoq va ovozni kotar")
        check("uz torch+louder route", "flashlight=SUCCESS" in route and "set_volume=SUCCESS" in route, route)
        check("uz louder volume", volume() > start, f"{start} -> {volume()}")
        route, text = command("Chiroqni ochir")
        check("uz torch off", "flashlight=SUCCESS/off" in route, route)
        # 4. Arithmetic without cloud
        route, text = command("what is 25 times 4")
        check("en math", "calculate=SUCCESS" in route and "100" in text, route)
        # 5. Long-term memory with confirmation
        route, text = command("Remember that my favourite genre is jazz")
        check("remember", "remember=SUCCESS" in route, route)
        route, text = command("What do you remember about me")
        check("recall", "recall=SUCCESS" in route and "jazz" in text, text[-160:])
        route, text = command("Forget everything")
        check("forget all asks", "forget=REQUIRES_CONFIRMATION" in route and "confirm" in text.lower(), route)
        route_before = len(agent_lines())
        shell("am", "start", "-W", "-n", COMPONENT)
        _, text = command("no", wait=3)
        check("forget all cancelled", "cancelled" in text, text[-120:])
        route, text = command("What do you remember about me")
        check("memory kept after no", "jazz" in text, text[-160:])
        route, text = command("Forget that my favourite genre is jazz")
        check("forget one", "forget=SUCCESS" in route, route)
        # 6. Notes
        route, text = command("Take a note buy milk")
        check("note add", "note_add=SUCCESS" in route, route)
        route, text = command("read my notes")
        check("note list", "note_list=SUCCESS" in route and "buy milk" in text, text[-160:])
        route, text = command("delete all my notes")
        check("notes delete asks", "REQUIRES_CONFIRMATION" in route, route)
        _, text = command("yes", wait=4)
        check("notes deleted after yes", "All notes deleted" in text, text[-120:])
        # 7. Mixed local + cloud request (cloud only if a free key is configured)
        start = volume()
        route, text = command("turn the volume up a little and tell me the capital of Uzbekistan", wait=25)
        print("INFO mixed route:", route, "|", text[-200:])
        check("mixed volume once", route.count("set_volume=") == 1 and volume() > start, f"{start} -> {volume()} | {route}")
        check("mixed question answered", route.startswith("cloud") and re.search(r"Tashkent|Toshkent", text), text[-200:])
        route, text = command("Ozbekiston poytaxti qaysi shahar", wait=25)
        print("INFO uz cloud route:", route, "|", text[-200:])
        check("uz cloud answer", route.startswith("cloud") and re.search(r"To[sʻ']?hkent|Tashkent", text), text[-160:])
        check("uz question changed nothing", "SUCCESS" not in route.split("lang=")[-1] or "set_volume=SUCCESS" not in route, route)
        if offline:
            shell("cmd", "wifi", "set-wifi-enabled", "disabled")
            for _ in range(20):
                time.sleep(1)
                if "VALIDATED" not in shell("dumpsys", "connectivity", check=False).split("Active default network")[-1][:400]:
                    break
            time.sleep(2)
            start = volume()
            route, text = command("turn up the volume and what is the weather tomorrow")
            check("offline partial route", route.startswith("local partial") and "set_volume=SUCCESS" in route, route)
            check("offline partial honest", "Without internet I couldn't understand" in text, text[-200:])
            check("offline volume", volume() > start, f"{start} -> {volume()}")
            route, text = command("what is the weather tomorrow")
            check("offline needs internet", route.startswith("offline") and "needs the internet" in text, route + " | " + text[-120:])
    finally:
        if offline:
            shell("cmd", "wifi", "set-wifi-enabled", "enabled", check=False)
        if torch_on():
            command("Chiroqni ochir")
        shell("cmd", "media_session", "volume", "--stream", "3", "--set", str(original), check=False)
        shell("svc", "power", "stayon", "false", check=False)
        shell("rm", "-f", UI_FILE, check=False)
    passed = sum(1 for _, ok, _ in results if ok)
    print(f"Agent live: {passed}/{len(results)} passed")
    return passed == len(results)


if __name__ == "__main__":
    sys.exit(0 if run("--offline" in sys.argv) else 1)


def adb_bytes(*args):
    return subprocess.run([ADB, *args], stdout=subprocess.PIPE, check=True).stdout
