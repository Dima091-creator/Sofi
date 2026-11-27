"""Device checks for the Sofi tablet shell (2.5 manga page) with an already unlocked Android screen."""

import time
from ui_smoke import COMPONENT, UI_FILE, command, node, playback, shell, snapshot, tap

STATE_WORDS = {"Я здесь", "Слушаю", "Думаю", "Делаю", "Говорю", "Готово", "Ой", "Без сети", "Играет", "Тихо"}


def open_tab(name):
    tap(node(snapshot(), "content-desc", name))
    return snapshot()


def check():
    window = shell("dumpsys", "window").decode("utf-8", errors="replace")
    if "isKeyguardShowing=true" in window:
        raise SystemExit("Unlock the tablet manually before this test")
    shell("am", "start", "-W", "-n", COMPONENT)
    home = snapshot()
    for tab in ("Sofi", "Диалог", "Музыка", "Настройки", "Микрофон"):
        node(home, "content-desc", tab)
    assert STATE_WORDS & {n.get("text") for n in home}, "The state word is missing on the home page"
    answer = command("Who are you", ("I'm Sofi", "I’m Sofi"))
    assert "Sofi, your personal voice assistant" in answer, answer
    dialogue = open_tab("Диалог")
    tap(node(dialogue, "text", "История"))
    assert any("Who are you" in n.get("text", "") for n in snapshot())
    shell("input", "keyevent", "KEYCODE_BACK")
    music = open_tab("Музыка")
    node(music, "text", "Яндекс Музыка")
    node(music, "text", "Моя волна")
    node(music, "text", "Случайный трек")
    play = [n for n in music if n.get("content-desc") == "Воспроизвести"]
    if play:
        tap(play[0])
        time.sleep(2)
        playback("PLAYING")
        tap(node(snapshot(), "content-desc", "Пауза"))
        time.sleep(2)
        playback("PAUSED")
    open_tab("Sofi")
    print("Sofi tablet shell UI checks passed")


if __name__ == "__main__":
    try:
        check()
    finally:
        shell("rm", "-f", UI_FILE)
