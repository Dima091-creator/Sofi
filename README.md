# Sofi

Голосовой ассистент для Android-планшета (RU / UZ / EN) с персонажем Sofi. Проект собирается патчингом существующего APK: Java-код из `src/` компилируется в dex, smali-патчи применяются скриптом `src/patch_apk.py`, сборка и подпись — `src/build_apk.ps1`.

- Правила и статус: `CLAUDE.md`, `SOFI_TASKS.md`, `SOFI_PROGRESS.md`, отчёты `SOFI_*_REPORT.md`.
- Продукт и дизайн: `PRODUCT.md`, `DESIGN.md` (визуальный язык «Страница манги», 2.5.0).
- Тесты: `src/tests/` (`run_device_checks.ps1`, `agent_live.py`, `timer_live.py`, `ui_shots.py`).

В репозиторий не входят: APK, рабочая папка `work/` (декодированный APK, модели распознавания, контрольные точки), ключ подписи и сторонние инструменты (`tools/`: apktool, jadx). Для сборки их нужно положить локально.

Шрифты Dela Gothic One и Pangolin — SIL Open Font License (`src/fonts/OFL-*.txt`).
