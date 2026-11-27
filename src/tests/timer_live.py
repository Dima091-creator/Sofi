"""Live check of Sofi's own timers on the unlocked tablet: start, verify in AlarmManager, cancel, ring and stop."""

import sys
import time

import agent_live as L


def alarm_entries():
    dump = L.shell("dumpsys", "alarm")
    pending = dump.split("Pending user blocked background alarms", 1)[0]  # history and stats come later
    return pending.count("dev.jarvis.sofi.TIMER_FIRE")


def ringing():
    dump = L.shell("dumpsys", "notification", "--noredact")
    return any("pkg=dev.jarvis.sofi18" in line and "id=7400" in line for line in dump.splitlines())


def run():
    L.shell("svc", "power", "stayon", "usb")
    L.shell("input", "keyevent", "KEYCODE_WAKEUP")
    L.adb("logcat", "-c")
    try:
        before = alarm_entries()
        route, text = L.command("set a timer for 2 minutes")
        L.check("timer set", "set_timer=SUCCESS/timer_set" in route, route)
        L.check("timer in AlarmManager", alarm_entries() > before, f"{before} -> {alarm_entries()}")
        route, text = L.command("how much time is left")
        L.check("timer status", "timer_status=SUCCESS" in route and "left" in text, text[-80:])
        route, text = L.command("cancel the timer")
        L.check("timer cancelled", "cancel_timer=SUCCESS/cancelled" in route, route)
        L.check("timer removed from AlarmManager", alarm_entries() == before, f"now {alarm_entries()}")
        route, text = L.command("Taymerni 5 soniyaga qoy")
        L.check("uz short timer", "set_timer=SUCCESS" in route, route)
        deadline = time.time() + 20
        while time.time() < deadline and not ringing():
            time.sleep(1)
        L.check("timer rings", ringing(), "ring notification id 7400")
        route, text = L.command("stop", wait=3)
        time.sleep(1)
        L.check("ring stopped by voice command", not ringing(), text[-80:])
    finally:
        L.command("cancel the timer", wait=3)
        L.shell("svc", "power", "stayon", "false", check=False)
    passed = sum(1 for _, ok, _ in L.results if ok)
    print(f"Timer live: {passed}/{len(L.results)} passed")
    return passed == len(L.results)


if __name__ == "__main__":
    sys.exit(0 if run() else 1)
