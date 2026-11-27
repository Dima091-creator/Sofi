# Sofi QA Lab — архитектура локальных MCP-модулей

Статус: **проект, согласован с Codex** (ревью от 2026-11-26, сессия Codex `01a21803-c041-7fe2-98fc-8a23c5919969`).
На этом этапе ничего не установлено и не изменено. Все пакеты ниже ставятся только после отдельного одобрения пользователя.

## 0. Решения коротко

| Модуль | Решение | Причина |
|---|---|---|
| **Sofi Bridge** | Свой тонкий SQLite-mailbox + аренда устройства. Пробуждение Codex через `codex queue --resume` | Готовые решения (mcp_agent_mail и др.) рассчитаны на много агентов, требуют HTTP-демон и git. Нам нужны типизированные отчёты об ошибках и аренда планшета |
| **Sofi Vision** | Свой слой семантики Sofi поверх ADB. Универсальный контроль экрана не пишем | Тесты уже работают на `adb` + `uiautomator`. Нужны состояния Sofi, а не «ещё один tap». Картинку оценивает сам мультимодальный агент, локальная VLM не нужна |
| **Sofi Audio** | Своя оркестрация из готовых библиотек: scrcpy, sounddevice, silero-vad, faster-whisper, sherpa-onnx, Piper | Готовых MCP с нужным сочетанием нет: Android-захват, узбекский, метрики латентности и перебивания |
| **Sofi Debug** | Свой тонкий слой над logcat/dumpsys + **единый исполнитель сценариев** + структурированный трейс `SofiTrace` в lab-сборке Sofi | Фильтр logcat тривиален. Главная ценность — события самой Sofi |

Роли: **Codex** собирает и исправляет. **Claude** независимо воспроизводит, прогоняет сценарии и ставит `verified`. Инструменты доступны обоим.

## 1. Исходные условия

- Sofi: пакет `dev.jarvis.sofi18`, uz/ru/en, Vosk + Zipformer, системный Android TTS, Яндекс Музыка, фоновый `SofiWakeService`.
- Устройства: Xiaomi Pad 6 (`pipa`, Android 14, adb `24de7f0a`, подключён), Samsung SM-T350 (Android 11 / LineageOS, пока не подключён).
- ПК: Windows 11, RTX 3050 Laptop 6 ГБ, Python 3.12.2 (из нужного установлен только Pillow), Node 22, ADB 37, scrcpy 5.0.1. ffmpeg и uv не установлены. Git-репозитория нет.
- Имеющиеся тесты: `src/tests/ui_smoke.py`, `src/tests/sofi2_ui.py`, Java-проверки движка. Базовый WER: Vosk 22,4%, Zipformer 14,2% на 16 записях FLEURS Uz.

## 2. Что уже существует — и что берём

| Проект | Что умеет | Вердикт |
|---|---|---|
| [mobile-next/mobile-mcp](https://github.com/mobile-next/mobile-mcp) | Android/iOS: a11y-снимок, tap по ссылке, fallback на скриншот, `npx` | Не нужен на этапе 1. Позже — как универсальный исследовательский контроль, только с фиксированной версией и после аудита |
| CursorTouch Android-MCP, mcadb, android-mcp-server (npm) | ADB-скриншоты, дерево UI, tap | Дублируют наш `ui_smoke.py`. Не берём |
| DroidRun, uiautomator2-mcp | Нужен Portal APK / агент на устройстве | Лишняя установка на планшет. Не берём |
| [Maestro MCP](https://docs.maestro.dev/get-started/maestro-mcp) | Встроен в Maestro CLI, YAML-флоу | Требует Java 17 и свой DSL. Голос не покрывает. Не берём |
| [mcp_agent_mail](https://github.com/Dicklesworthstone/mcp_agent_mail) | Почта агентов, file leases, поиск, веб-UI | Избыточен для двух агентов: HTTP-демон + git-архив. Идеи схемы заимствуем |
| agent-inbox, AgentMail (tmux), cross-agent relay | Обмен сообщениями | Сырые, AgentMail требует tmux. Не берём |
| [VoiceMode](https://mcpservers.org/servers/mbailey/voicemode) | Голосовой диалог агента: whisper.cpp + Kokoro | Это голос *для агента*, а не тестовый стенд Android. Не берём |
| Audio-MCP-Server (GongRzhe), whisper-transcribe-mcp | Запись/воспроизведение, транскрипция файлов | Узкие. Берём библиотеки, а не серверы |
| admcp, us-all/android-mcp-server, PawSift, trace-mcp | logcat, Perfetto, crash triage | Хорошие идеи: флаги `ALLOW_WRITE/ALLOW_SHELL`, сводки трасс. Реализуем тонко сами. Perfetto — официальный `perfetto` (trace_processor) по требованию |

Нативные возможности агентов, проверенные по локальной справке:
- Codex 0.172.0: **нет** `codex mcp-server`. Есть `codex exec [resume]`, `codex queue --thread <id> --message <text> [--resume]`, `codex mcp add`.
- Claude Code 2.1.332: `claude mcp serve`, `claude -p --resume`.
- scrcpy 5.0.1: `--audio-source=output|playback|mic|mic-voice-recognition|mic-voice-communication|…`, `--audio-dup` (только с `playback`, Android 13+), `--audio-codec=raw`, `--record-format=wav` → **ffmpeg не нужен**.

## 3. Общая архитектура

```
   Claude Code (QA)                         Codex (разработка)
        │ stdio                                   │ stdio
 ┌──────┴───────────────────────────────────────────┴──────┐
 │  sofi-bridge   sofi-vision   sofi-audio   sofi-debug     │  4 Python MCP-процесса на агента
 │        └───────────┴──── sofi_lab (общий пакет) ─┘       │  (официальный SDK `mcp`, FastMCP)
 └───────────────┬──────────────────────┬──────────────────┘
                 │                      │
   work/lab/lab.db (SQLite WAL)   work/lab/runs/<run_id>/…   ← сообщения, аренда, прогоны, артефакты
                 │
       ADB-обёртка (проверка serial + аренды) ── scrcpy ── sounddevice (колонка/микрофон ПК)
                 │
        Xiaomi Pad 6 / SM-T350  ──  Sofi (release | lab)
```

Принципы:
- **Без демонов.** Каждый агент запускает свои stdio-процессы. Общее состояние только в SQLite WAL и в папке артефактов.
- **Аренда устройства с поколением (fencing token).** Любое управляющее действие проверяет `serial`, срок и поколение аренды. Это касается и старых тестов, и scrcpy.
- **Один исполнитель сценариев** живёт в Debug. Vision только наблюдает и вводит текст. Audio владеет захватом и воспроизведением. Bridge хранит сообщения и аренду.
- **Мало инструментов** (5–8 на сервер): каждое описание расходует контекст обоих агентов.
- **Ленивые модели**: STT/VAD/TTS грузятся при первом вызове и выгружаются после 5 мин простоя.
- Логи серверов — только в stderr/файл. stdout занят протоколом MCP.

## 4. Sofi Bridge — двусторонняя связь агентов

Таблицы:
- `messages(id, thread_id, from, to, kind, title, body_md, payload_json, status, created, updated)`
  - `kind`: `task | build_ready | test_request | test_result | bug_report | question | answer | note`
  - `status`: `open → ack → in_progress → fixed → verified | wontfix | reopened`
- `artifacts(id, run_id, message_id, path, sha256, kind)` — только ссылки на файлы в `work/lab/runs`.
- `leases(serial, holder, generation, expires_at, purpose)`.
- `agents(name, wake_cmd, last_seen)`.

Инструменты: `post`, `inbox(unread_only)`, `thread(id)`, `set_status(id, status, note)`, `lease(serial, minutes)` / `release(serial)`, `wake(peer, message_id)`.

Пробуждение:
- Codex: `codex queue --thread <id> --message "bridge #<N>: <title>" --resume`. Сбой пробуждения даёт только предупреждение при коде 0, поэтому **доставку подтверждает `ack` в БД**, а не код выхода. `codex exec resume <id>` — только для явно назначенного отдельного запуска.
- Claude: читает `inbox` в начале каждого шага. Для фонового ожидания — локальный монитор БД.
- Пробуждение не испытано на практике. Это пункт проверки 13.6.

## 5. Sofi Vision — восприятие и управление

Инструменты:
- `sofi_state()` →
  `{activity_phase: IDLE|LISTENING|PROCESSING|SPEAKING|ERROR|unknown, mascot_state: …|unknown, screen, mic, net, theme, chat_tail[{role, text, seq}], observed_via: a11y|trace|ocr}`.
  `Phase` (Activity) и состояние маскота (`THINKING`) разделены. Недоступное поле — `unknown`, а не догадка.
- `send_text(text)` — текстовый ввод в поле чата (для не-голосовых регрессий).
- `wait_for(condition, timeout_ms)` — ждёт **новую** реплику после отметки `seq`. Старый `ui_smoke.command()` ищет текст во всём дереве, поэтому прошлый ответ даёт ложный успех. Это исправляется здесь.
- `tap(target)` — по `content-desc`/`text`/`resource-id` из разрешённого списка экранов Sofi.
- `screenshot(region?)` → PNG как image-content MCP. Визуальную оценку делает агент.
- `visual_diff(baseline_id, threshold)` — Pillow/numpy, эталоны 10 скинов × 2 ориентации.
- `ocr(region)` — RapidOCR (ONNX, CPU), **опционально**, только где a11y-дерево не даёт текста.
- `record_video(start|stop)` — `scrcpy --no-playback --no-audio --record=…mp4`. `--no-audio` обязателен, иначе запись экрана изменит звуковой тракт.

Запрещено: разблокировка экрана, `pm clear`, удаление пакетов, системные настройки вне белого списка, ввод в чужие приложения кроме Яндекс Музыки в музыкальных сценариях.

## 6. Sofi Audio — голос, запись, анализ

### 6.1 Два независимых тракта (результаты не смешиваются)

**A. Акустический E2E** — отвечает на вопрос «услышит ли планшет живого человека»:
`фраза → колонка ПК (sounddevice) → микрофон планшета → вся цепочка Sofi → динамик планшета → микрофон ПК`.
- Основной захват ответа — **микрофон ПК при включённом динамике планшета**. Только так честно проверяются AEC, стоп-слово и перебивание. Команда и ответ попадают **на одну запись**, захват стартует до команды. Так латентность считается без синхронизации часов.
- Дополнительно — `scrcpy --no-video --audio-source=playback --audio-dup --audio-codec=raw --record=x.wav`: чистая копия ответа. Android 13+, приложение может запретить захват. На Xiaomi проверить, слышен ли системный TTS. На SM-T350 (Android 11) `--audio-dup` недоступен, сразу планируем комнатную запись.
- `--audio-source=output` даёт чистый звук, но глушит планшет. Только для разборчивости TTS, не для AEC/стопа.
- `--audio-source=mic-voice-recognition` открывает отдельный захват, Android может заглушить один из потоков. **Не использовать** во время акустических тестов, только в отдельной диагностике.

**B. Детерминированный STT** — отвечает на вопрос «стала ли модель распознавать лучше или хуже»:
- В lab-сборке тестовая instrumentation передаёт активной Activity id фикстуры из **приватного каталога приложения**. Фикстура подаётся в существующий `SofiVoice.retryRecording(...)`. Публичный broadcast и `/sdcard` не используются.
- Формат фикстуры канонический: WAV PCM16 mono 16 кГц, 44-байтовый заголовок.
- Этот вход пропускает микрофон и детектор конца речи. При переданной записи код пропускает получение ключа Gemini Audio. **Облачный WER** — отдельный прогон той же записи через облачную ветку с фиксацией провайдера и fallback.
- Эталон WER — ручная транскрипция.

### 6.2 Источники тестовых фраз (по приоритету)
1. **Записи владельца** — 6 запрошенных фраз, затем расширение. Главный источник правды.
2. FLEURS Uz (16 записей, базовая линия) + ручные транскрипции.
3. Синтез: **Piper** (ru/en, CPU, MIT). Для узбекского — **MMS-TTS uzb** через sherpa-onnx. У него только кириллица и лицензия CC-BY-NC-4.0: допустим только для внутренних тестов, не для распространения. Синтетика — для широты покрытия, не для итоговых метрик.
4. Аугментации numpy: громкость (−30…0 дБ), музыка Яндекс Музыки на фоне (−25…−10 дБ), шум, разговор рядом, скорость ±10%, слитное «Софи, …» без паузы.

### 6.3 Анализ ответа
- Сегментация — **silero-vad** (ONNX, ~2 МБ, CPU).
- STT ответа: **faster-whisper small** int8 на GPU (~1 ГБ VRAM) для ru/en. Для uz — **sherpa-onnx Zipformer**, та же модель, что в Sofi. Для синтезированного TTS ответа корреляция ошибок не мешает.
- Метрики: латентность «конец команды → начало слышимого ответа», длительность, клиппинг, тишина/обрыв, RMS/LUFS, перекрытие с музыкой, перебит ли TTS, WER/CER относительно текста ответа в чате (jiwer), язык ответа.

Инструменты: `speak(text|fixture, lang, voice, level_db, background)`, `capture(start|stop, source)`, `inject(fixture_id)` (тракт B), `transcribe(file, lang)`, `analyze(file, expect)`, `make_variant(fixture, ops)`.

## 7. Sofi Debug — диагностика и автотесты

Инструменты:
- `install(apk, variant)` — проверяет SHA-256, package ID и сертификат варианта (`release`/`lab`). Устанавливает без очистки данных.
- `trace(since_mark, filter)` — разбор `SofiTrace` из logcat по `run_id/turn_id`.
- `logcat_window(since_mark, level, tags)` — короткая выдержка для отчёта.
- `health()` — FATAL EXCEPTION, ANR, tombstones, PSS, CPU, `dumpsys audio` (активные AudioRecord), `media_session`, `activity services` (foreground `SofiWakeService`).
- `run_suite(ids|tags, device, variant, repeat=N)` — **единый исполнитель сценариев**. Вызывает Vision/Audio через общий пакет `sofi_lab`, а не через MCP.
- `run_legacy(name)` — `ui_smoke.py`, `sofi2_ui.py`, Java-проверки. Под арендой.
- `report(run_id)` → Markdown + JSON.
- `file_bug(run_id, check_id)` → `bug_report` в Bridge + `wake(codex)`.
- `perfetto(seconds, categories)` — по требованию, сводка через `trace_processor`.

### 7.1 SofiTrace (только lab-сборка)
JSON-строки в logcat, тег `SofiTrace`. Поля: `run_id`, `turn_id`, `utterance_id`, `t_mono_ms` (монотонное время устройства), `ev`, данные.

Точки, привязанные к реальным событиям в коде:
- `wake_accepted{path: activity|service}` — `WakeWordManager` и `SofiWakeService`. Это **два разных пути**, сервис потом запускает `SofiVoice.startBackground`.
- `record_end{ms, reason}`.
- `stt_selected{alts, lang, model, conf}` — `SofiVoice`.
- `route{intent, local|cloud}` → `provider{name, ms, ok, fallback}`.
- `phase{from, to}` — `MainActivity.setPhase`.
- `tts{start|done|error|interrupted}` — callbacks `AndroidVoiceEngine` и фонового TTS. В фоновом TTS `onError` сейчас вызывает `onDone`, поэтому исход фиксируется **до** этого вызова.
- `stop_listener{ready|skipped{reason: no_aec|answer_contains_stop|model_loading}|heard{word, conf}}`.
- `error{where, msg}`.

## 8. Голосовой цикл — главный сценарий

```
Codex:  сборка lab-APK ─► Bridge.build_ready{apk, sha256, variant, changed_areas}
Claude: Bridge.lease(xiaomi) ─► Debug.install(verify) ─► Debug.run_suite(tags=[voice])
  для каждого сценария × N повторов:
    Debug.mark(run_id, turn_id)
    Audio.capture(start, pc_mic [+ scrcpy playback])
    Audio.speak(фраза владельца | синтез, уровень, фон)      ← тракт A
      или Audio.inject(fixture)                               ← тракт B
    Vision.wait_for(новая реплика | phase=IDLE)  +  Debug.trace(since mark)
    Audio.capture(stop) ─► Audio.analyze(expect)
    сверка ожиданий: STT, intent, media_session, язык, латентность, TTS не оборван, стоп сработал
  провал ─► Debug.file_bug ─► Bridge(bug_report) ─► wake Codex
Codex:  ack ─► fixed + новая сборка ─► Claude повторяет упавшие ─► verified | reopened
```

Обязательные голосовые проверки:
- слитное «Софи, …» без паузы — при открытом и свёрнутом приложении;
- узбекский в ручном и автоматическом экономном режиме;
- акустический стоп во время TTS — отдельно от экранной кнопки, с причиной пропуска из трейса;
- ложные активации при музыке и разговоре рядом (длительное прослушивание);
- уровни громкости и дистанция.

## 9. Изменения в Sofi: вариант `lab` и защита `release`

Наблюдение Codex: `build_apk.ps1` не вызывает `patch_apk.py`. Он берёт `src/*.java`, архивирует весь `work/java-classes` и собирает уже изменённый `work/release-decoded`. `package_apk.py` объединяет DEX из нескольких источников. Поэтому изоляция нужна **на уровне входов сборки**:
- явный параметр `-Variant release|lab`;
- раздельные чистые каталоги классов, smali, DEX и упаковки. Lab-патч применяется только к копии контрольного дерева;
- для lab — отдельный package ID (например, `dev.jarvis.sofi18.lab`) и отдельный ключ. Следствие: у lab свои данные и свои разрешения. Доступ «Софи · поиск музыки» и уведомления выдаются lab-пакету отдельно;
- **страж выпуска**: сборка `release` падает, если в подписанном APK есть lab-компонент, `debuggable=true`, класс/строка `SofiTrace` или ссылка на хук в любом `classes*.dex`, а также при чужих package ID или сертификате.

## 10. Формат сценария и отчёта об ошибке

```yaml
id: music.pause.uz
device: [xiaomi]
lang_mode: [uz_fixed, auto_economy]
route: acoustic                      # acoustic | inject
input:
  fixture: owner/pause_uz_01.wav
  level_db: [-6, -18]
  background: {music: -20}
precondition: {media_session: PLAYING}
expect:
  stt_any: ["pauza qil", "to'xtat"]
  intent: media.pause
  media_session_transition: PLAYING->PAUSED
  answer_lang: [ru, uz]
  latency_ms_max: calibrated          # своя база для каждого устройства и маршрута
  tts_completed: true
repeat: 5
```

`bug_report`:
1. Упавшая проверка, ожидание, факт.
2. Минимальное воспроизведение, частота `n/N`.
3. SHA APK и SHA WAV, устройство и Android, режим языка, маршрут, `run_id/turn_id`.
4. Короткий фрагмент `SofiTrace` и logcat.
5. Ссылки на артефакты: WAV, PNG, MP4.

## 11. Ресурсы

| Компонент | Нагрузка |
|---|---|
| 4 MCP-процесса в простое | ~40–60 МБ RAM каждый, ×2 агента |
| silero-vad | ~2 МБ, CPU, миллисекунды |
| faster-whisper small int8 | ~1 ГБ VRAM, выгрузка через 5 мин |
| sherpa-onnx Zipformer uz | ~100–300 МБ RAM, CPU |
| Piper | ~60 МБ на голос, CPU, быстрее реального времени |
| scrcpy аудио | один процесс на время захвата |

Будущие пакеты (только после одобрения, с фиксированными версиями): `mcp`, `numpy`, `soundfile`, `sounddevice`, `onnxruntime`, `silero-vad` (ONNX-модель), `faster-whisper`, `sherpa-onnx`, `piper-tts`, `jiwer`, `pyyaml`. Опционально: `rapidocr-onnxruntime`, `perfetto`. ffmpeg и Node-пакеты не требуются.

## 12. Безопасность

- Только локально: никаких Gmail, облачных хранилищ, внешних MCP. Gemini/Groq Sofi вызывает сама, а облачные прогоны помечаются явно.
- ADB-обёртка с белым списком команд. Флаги `LAB_ALLOW_WRITE` / `LAB_ALLOW_SHELL` выключены по умолчанию.
- Громкость колонки ПК ограничена. Микрофон ПК пишет только внутри прогона. Артефакты лежат в `work/lab/runs` со сроком хранения.
- Записи владельца — личные биометрические данные. Они остаются локально и не уходят ни в Bridge-тексты, ни в облако.
- Сторонние MCP-серверы — только с фиксированной версией и после чтения исходников.

## 13. Проверки до реализации (эмпирические)

1. Слышит ли `scrcpy --audio-source=playback --audio-dup` системный TTS Sofi на Xiaomi (Android 14).
2. Работает ли `--audio-codec=raw --record=x.wav` с `--no-video` на 5.0.1 на обоих планшетах.
3. Устойчивая геометрия «колонка ПК → планшет»: расстояние, уровень, повторяемость RMS на микрофоне Sofi.
4. Доступен ли AEC на SM-T350. От этого зависит стоп-слово.
5. Калибровка латентности по устройствам и маршрутам.
6. Реальное пробуждение Codex через `codex queue --resume` и подтверждение `ack`.

## 14. Этапы

| Этап | Что | Критерий готовности |
|---|---|---|
| E0 | Проверки 13.1–13.6, запись 6 фраз владельца | Протокол измерений |
| E1 | `sofi_lab` + Bridge + Debug (`install/health/logcat/run_legacy`) | Старые тесты идут под арендой, отчёт попадает в Bridge |
| E2 | Lab-вариант сборки, страж release, `SofiTrace` | Release-страж ловит подложенный lab-класс |
| E3 | Vision (`sofi_state/wait_for/screenshot/diff`) | Нет ложного успеха на старом ответе |
| E4 | Audio тракт B (inject) | Повтор WER FLEURS совпадает с 22,4/14,2% |
| E5 | Audio тракт A + голосовые сценарии | Сценарии из раздела 8, `n/N` по каждому |
| E6 | SM-T350, длительные прогоны, PSS, музыка | Закрыты открытые пункты P2–P4 из SOFI_TASKS.md |

## 15. Источники

- mobile-mcp — https://github.com/mobile-next/mobile-mcp
- Maestro MCP — https://docs.maestro.dev/get-started/maestro-mcp
- mcp_agent_mail — https://github.com/Dicklesworthstone/mcp_agent_mail
- VoiceMode — https://mcpservers.org/servers/mbailey/voicemode
- Audio MCP Server — https://mcpservers.org/en/servers/GongRzhe/Audio-MCP-Server
- whisper-transcribe-mcp — https://pypi.org/project/whisper-transcribe-mcp
- admcp — https://mcpservers.org/servers/dima-xd/admcp
- us-all/android-mcp-server — https://glama.ai/mcp/servers/us-all/android-mcp-server
- PawSift — https://mcpservers.org/servers/dolphprefect/pawsift-mcp
- CursorTouch Android-MCP — https://claudemarketplaces.com/mcp/cursortouch/android-mcp
- uiautomator2-mcp-server — https://pypi.org/project/uiautomator2-mcp-server/0.4.0rc1/
- MMS-TTS uzb (CC-BY-NC-4.0) — https://huggingface.co/facebook/mms-tts-uzb-script_cyrillic
- sherpa-onnx TTS models — https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/vits.html
- scrcpy audio — https://github.com/Genymobile/scrcpy/blob/master/doc/audio.md
- Android shared audio input — https://developer.android.com/media/platform/sharing-audio-input
- FastMCP — https://gofastmcp.com/docs/getting-started/quickstart.md
