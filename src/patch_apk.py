import json
import re
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DECODED = ROOT / "work" / "release-decoded"
APP = DECODED / "smali_classes3" / "dev" / "jarvis"
ACTIVITY = "Ldev/jarvis/MainActivity;"
PREFS = "Landroid/content/SharedPreferences;"


def once(source, old, new):
    if source.count(old) != 1:
        raise ValueError(f"Expected exactly one patch anchor: {old[:160]!r}")
    return source.replace(old, new, 1)


def between(source, start, end, replacement):
    i = source.index(start)
    j = source.index(end, i + len(start))
    return source[:i] + replacement + source[j:]


def method(source, signature, change):
    start = re.search(r"(?m)^\.method [^\n]* " + re.escape(signature) + r"$", source).start()
    stop = source.index("\n.end method", start)
    return source[:start] + change(source[start:stop]) + source[stop:]


def smali_string(text):
    return json.dumps(text, ensure_ascii=True)


def after_locals(body, extra):
    return re.sub(r"(\.locals \d+\n)", r"\g<1>" + extra, body, count=1)


def activity(source):
    source = once(source, ".super Landroid/app/Activity;",
                  ".super Landroid/app/Activity;\n.implements Ldev/jarvis/SofiVoice$Callback;")

    def ask(body):
        body = once(body, ".line 424\n    sget-object", f""".line 424
    invoke-static {{p0}}, Ldev/jarvis/SofiVoice;->stop(Ldev/jarvis/SofiVoice$Callback;)V

    iget-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0, p1}}, Ldev/jarvis/AssistantViewModel;->setQuestion(Ljava/lang/String;)V
    const-string v1, ""
    invoke-virtual {{v0, v1}}, Ldev/jarvis/AssistantViewModel;->setAnswer(Ljava/lang/String;)V

    invoke-static {{p0, p1}}, Ldev/jarvis/DeviceActions;->handle(Landroid/app/Activity;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    const/4 v1, 0x0
    if-nez v0, :goto_0

    sget-object""")
        return once(body, f":cond_5\n    invoke-direct {{p0}}, {ACTIVITY}->readKey()",
                    f""":cond_5
    invoke-direct {{p0}}, {ACTIVITY}->configured()Z
    move-result v0
    if-nez v0, :sofi_cloud_allowed
    return-void

    :sofi_cloud_allowed
    invoke-direct {{p0}}, {ACTIVITY}->readKey()""")

    def begin_voice(body):
        body = between(body, f"    invoke-direct {{p0}}, {ACTIVITY}->configured()Z\n",
                       "    .line 279", "")
        body = once(body, '    .line 282\n    const/4 v1, 0x0', f"""    .line 282
    iget-boolean v1, p0, {ACTIVITY}->retryLocal:Z
    if-eqz v1, :sofi_preferred_mode
    const/4 p1, 0x1
    :sofi_preferred_mode
    const/4 v1, 0x0""")
        body = between(body, f"    sget-object v4, Ldev/jarvis/DictationPack;->Companion:", "    .line 287\n", f"""
    invoke-direct {{p0}}, {ACTIVITY}->getGroqRepo()Ldev/jarvis/SettingsRepository;
    move-result-object v4
    invoke-virtual {{v4}}, Ldev/jarvis/SettingsRepository;->getPrefs(){PREFS}
    move-result-object v4
    invoke-static {{p0, v4, v3}}, Ldev/jarvis/SofiVoice;->shouldUseCloud(Landroid/content/Context;{PREFS}Z)Z
    move-result v3

    const/4 v11, 0x0

""")
        body = once(body, '    .local v11, "local":Ljava/io/File;\n', "")
        return once(body, "    if-nez v11, :cond_6\n", "    if-nez p1, :cond_6\n")

    def run_voice(body):
        return between(body, "    :cond_3\n    if-eqz p4", "    .line 311\n", f"""    :cond_3
    invoke-direct {{p1}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v0
    invoke-direct {{p1}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v1
    const-string v2, "offlineAutoLanguage"
    const/4 v3, 0x1
    invoke-interface {{v1, v2, v3}}, {PREFS}->getBoolean(Ljava/lang/String;Z)Z
    move-result v1
    invoke-static {{p1, p1, v0, v1}}, Ldev/jarvis/SofiVoice;->start(Landroid/app/Activity;Ldev/jarvis/SofiVoice$Callback;Ljava/lang/String;Z)V

""")

    source = method(source, "ask(Ljava/lang/String;Ljava/lang/String;)V", ask)
    source = method(source, "beginVoice(Z)V", begin_voice)
    source = method(source, "beginVoice$lambda$40(ILdev/jarvis/MainActivity;ZZLjava/io/File;)V", run_voice)
    for signature in ("cancel()V", "onDestroy()V"):
        source = method(source, signature, lambda body: after_locals(
            body, "\n    invoke-static {p0}, Ldev/jarvis/SofiVoice;->stop(Ldev/jarvis/SofiVoice$Callback;)V\n"))

    for signature, register, label in (
            ("home$lambda$26(Ldev/jarvis/MainActivity;)Lkotlin/Unit;", "v3", "cond_5"),
            ("onResume()V", "v3", "cond_1")):
        source = method(source, signature, lambda body: once(body,
            f"    invoke-direct {{p0}}, {ACTIVITY}->configured()Z\n\n    move-result {register}\n\n    if-eqz {register}, :{label}\n", ""))

    button = f"    invoke-direct {{p0, v1, v0}}, {ACTIVITY}->button(Ljava/lang/String;Lkotlin/jvm/functions/Function0;)Landroid/widget/Button;"
    source = method(source, "home()V", lambda body: once(body,
        button + "\n\n    .line 190",
        button + f"\n    move-result-object v0\n    invoke-direct {{p0, v0}}, {ACTIVITY}->sofiHome(Landroid/widget/Button;)V\n\n    .line 190"))

    def render(body):
        for register, name in (("v3", "Question"), ("v8", "Answer")):
            body = once(body, f"invoke-virtual {{v2, {register}}}, Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V",
                f"invoke-static {{v2, {register}}}, Ldev/jarvis/SofiUi;->update{name}(Landroid/widget/TextView;Ljava/lang/CharSequence;)V")
        for old, new in (("Закончить фразу", "Готово"), ("Включить микрофон", "Говорить"), ("Остановить", "Стоп")):
            body = body.replace(smali_string(old), smali_string(new))
        return body

    source = method(source, "render()V", render)

    def show_settings(body):
        body = between(body, "    .line 557\n", "    .line 559\n", "")
        body = between(body, "    .line 560\n", "    .line 581\n    :cond_9\n", f"""    const-string v1, {smali_string("Автовыбор языка офлайн")}
    const-string v2, "offlineAutoLanguage"
    const/4 v3, 0x1
    const/4 v4, 0x0
    const/16 v5, 0x8
    const/4 v6, 0x0
    move-object/from16 v0, p0
    invoke-static/range {{v0 .. v6}}, {ACTIVITY}->toggle$default({ACTIVITY}Ljava/lang/String;Ljava/lang/String;ZLkotlin/jvm/functions/Function0;ILjava/lang/Object;)V

    const-string v0, {smali_string("Русский, узбекский и английский доступны без интернета. Без автовыбора используется выбранный язык.")}
    iget v1, v7, {ACTIVITY}->muted:I
    invoke-direct {{v7, v0, v13, v1}}, {ACTIVITY}->label(Ljava/lang/String;II)Landroid/widget/TextView;

    const-string v1, {smali_string("Микрофон")}
    const-string v2, "mic"
    const/4 v3, 0x1
    const/4 v4, 0x0
    const/16 v5, 0x8
    const/4 v6, 0x0
    move-object/from16 v0, p0
    invoke-static/range {{v0 .. v6}}, {ACTIVITY}->toggle$default({ACTIVITY}Ljava/lang/String;Ljava/lang/String;ZLkotlin/jvm/functions/Function0;ILjava/lang/Object;)V

""")
        body = re.sub(r'    const-string v0, "Whisper [^\n]+', lambda _: "    const-string v0, " +
            smali_string("Whisper отправляет запись в Groq. Без интернета или сохранённого ключа включается локальная диктовка."),
            body, count=1)
        return once(body, "    .line 630\n    return-void", f"""    iget-object v0, v7, {ACTIVITY}->root:Landroid/widget/LinearLayout;
    invoke-static {{v7, v0}}, Ldev/jarvis/SofiUi;->settings(Landroid/app/Activity;Landroid/widget/LinearLayout;)V

    .line 630
    return-void""")

    source = method(source, "showSettings()V", show_settings)
    return source + f"""
.method public localProcessing()V
    .locals 2
    sget-object v0, Ldev/jarvis/Phase;->PROCESSING:Ldev/jarvis/Phase;
    const-string v1, {smali_string("Распознаю речь на устройстве")}
    invoke-direct {{p0, v0, v1}}, {ACTIVITY}->setPhase(Ldev/jarvis/Phase;Ljava/lang/String;)V
    return-void
.end method

.method public localResult(Ljava/util/List;Ljava/lang/String;)V
    .locals 0
    invoke-direct {{p0, p1, p2}}, {ACTIVITY}->recognized(Ljava/util/List;Ljava/lang/String;)V
    return-void
.end method

.method public localError(Ljava/lang/String;)V
    .locals 0
    invoke-direct {{p0, p1}}, {ACTIVITY}->fail(Ljava/lang/String;)V
    return-void
.end method

.method private sofiHome(Landroid/widget/Button;)V
    .locals 10
    move-object v0, p0
    iget-object v1, p0, {ACTIVITY}->root:Landroid/widget/LinearLayout;
    move-object v2, p1
    iget-object v3, p0, {ACTIVITY}->action:Landroid/widget/Button;
    iget-object v4, p0, {ACTIVITY}->send:Landroid/widget/Button;
    iget-object v5, p0, {ACTIVITY}->input:Landroid/widget/EditText;
    iget-object v6, p0, {ACTIVITY}->last:Landroid/widget/TextView;
    iget-object v7, p0, {ACTIVITY}->answer:Landroid/widget/TextView;
    iget-object v8, p0, {ACTIVITY}->status:Landroid/widget/TextView;
    iget-object v9, p0, {ACTIVITY}->pulse:Landroid/widget/ProgressBar;
    invoke-static/range {{v0 .. v9}}, Ldev/jarvis/SofiUi;->home(Landroid/app/Activity;Landroid/widget/LinearLayout;Landroid/widget/Button;Landroid/widget/Button;Landroid/widget/Button;Landroid/widget/EditText;Landroid/widget/TextView;Landroid/widget/TextView;Landroid/widget/TextView;Landroid/widget/ProgressBar;)V
    return-void
.end method
"""


def groq(source):
    def transcribe(body):
        body = between(body, "    if-nez p3, :cond_1\n", "    invoke-direct {v1, v2, v3, v7},",
                       "    move-object/from16 v7, p3\n\n")
        return between(body, "    :cond_2\n", "    .line 67\n", "    :cond_2\n")
    return method(source, "transcribe(Ljava/lang/String;[BLjava/lang/String;Ljava/lang/String;Lkotlin/jvm/functions/Function0;)Ldev/jarvis/GroqProvider$Transcript;", transcribe)


def wake(source):
    source = between(source, "    .line 19\n    const/4 v0, 0x3", "    iput-object v0, p0, Ldev/jarvis/WakeWordManager;->names", """    .line 19
    invoke-static {}, Ldev/jarvis/WakePhrases;->names()Ljava/util/Set;
    move-result-object v0

""")
    return re.sub(r'    const-string v3, "\[.*\[unk\].*"', lambda _: """    invoke-static {}, Ldev/jarvis/WakePhrases;->grammar()Ljava/lang/String;
    move-result-object v3""", source, count=1)


def instructions(source):
    text = ("For ordinary answers, start with the direct answer in the language the user used. "
            "Explain technical terms when needed, provide steps or a short worked example when useful, and state assumptions when they matter. "
            "Use readable Markdown with headings, bullets, tables or fenced code only where they help. "
            "Use LaTeX delimiters \\(...\\) for inline math and \\[...\\] for equations on their own line. "
            "For math, explain each meaningful calculation and state the result with units when applicable. "
            "Keep any needed Markdown and LaTeX inside the answer string when returning JSON.")
    return once(source, "Answer content should be natural speech.", smali_string(text)[1:-1])


def report_network_errors(source):
    signature = "async$lambda$70$lambda$69(Ldev/jarvis/MainActivity;ILjava/lang/Object;Lkotlin/jvm/functions/Function1;Lkotlin/jvm/functions/Function1;)V"
    return method(source, signature, lambda body: body.split("\n", 1)[0] + f"""
    .locals 2
    iget-boolean v0, p0, {ACTIVITY}->visible:Z
    if-eqz v0, :finished
    iget v0, p0, {ACTIVITY}->generation:I
    if-ne p1, v0, :finished
    invoke-static {{p2}}, Lkotlin/Result;->exceptionOrNull-impl(Ljava/lang/Object;)Ljava/lang/Throwable;
    move-result-object v0
    if-nez v0, :failed
    invoke-interface {{p3, p2}}, Lkotlin/jvm/functions/Function1;->invoke(Ljava/lang/Object;)Ljava/lang/Object;
    return-void

    :failed
    invoke-static {{p0, v0}}, Ldev/jarvis/SofiNetwork;->describe(Landroid/content/Context;Ljava/lang/Throwable;)Ljava/lang/String;
    move-result-object v1
    invoke-interface {{p4, v1}}, Lkotlin/jvm/functions/Function1;->invoke(Ljava/lang/Object;)Ljava/lang/Object;

    :finished
    return-void""")


def speak_math(source):
    signature = "ask$lambda$59(Ldev/jarvis/MainActivity;Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;"
    anchor = """    invoke-virtual {v4}, Ldev/jarvis/Understanding$SpokenAnswer;->getLanguage()Ljava/lang/String;

    move-result-object v7
"""
    added = """    invoke-static {v6, v7}, Ldev/jarvis/SofiSpeech;->forAnswer(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v6
"""
    return method(source, signature, lambda body: once(body, anchor, anchor + "\n" + added))


def recover_network(source):
    def retry(body):
        builder = "Lokhttp3/OkHttpClient$Builder;"
        def setter(name, args):
            return f"    invoke-virtual {{v0, {args}}}, {builder}->{name}"
        body = once(body, "    const/4 v1, 0x0\n\n" + setter("retryOnConnectionFailure", "v1"),
                    "    const/4 v1, 0x1\n\n" + setter("retryOnConnectionFailure", "v1"))
        body = once(body, setter("followRedirects", "v1"),
                    "    const/4 v1, 0x0\n\n" + setter("followRedirects", "v1"))
        return once(body, f"    invoke-virtual {{v0}}, {builder}->build", f"""    new-instance v1, Ldev/jarvis/ProviderDns;
    invoke-direct {{v1}}, Ldev/jarvis/ProviderDns;-><init>()V
    invoke-virtual {{v0, v1}}, {builder}->dns(Lokhttp3/Dns;){builder}
    move-result-object v0

    const-wide/16 v1, 0x6
    invoke-virtual {{v0, v1, v2, v3}}, {builder}->connectTimeout(JLjava/util/concurrent/TimeUnit;){builder}
    move-result-object v0

    const-wide/16 v1, 0x28
    invoke-virtual {{v0, v1, v2, v3}}, {builder}->readTimeout(JLjava/util/concurrent/TimeUnit;){builder}
    move-result-object v0

    const-wide/16 v1, 0x3c
    invoke-virtual {{v0, v1, v2, v3}}, {builder}->callTimeout(JLjava/util/concurrent/TimeUnit;){builder}
    move-result-object v0

    invoke-virtual {{v0}}, {builder}->build""")
    return method(source, "<init>(Lokhttp3/HttpUrl;)V", retry)


DNS_ADAPTER = """.class public final Ldev/jarvis/ProviderDns;
.super Ljava/lang/Object;
.implements Lokhttp3/Dns;

.method public constructor <init>()V
    .locals 0
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    return-void
.end method

.method public lookup(Ljava/lang/String;)Ljava/util/List;
    .locals 1
    sget-object v0, Lokhttp3/Dns;->SYSTEM:Lokhttp3/Dns;
    invoke-interface {v0, p1}, Lokhttp3/Dns;->lookup(Ljava/lang/String;)Ljava/util/List;
    move-result-object v0
    invoke-static {v0}, Ldev/jarvis/SofiNetwork;->alternateAddressFamilies(Ljava/util/List;)Ljava/util/List;
    move-result-object v0
    return-object v0
.end method
"""


def automatic_dictation(source):
    local_signature = "beginVoice$lambda$40(ILdev/jarvis/MainActivity;ZZLjava/io/File;)V"
    source = method(source, local_signature, lambda body: between(
        body, '    const-string v2, "offlineAutoLanguage"\n', "    .line 311\n", f"""    invoke-static {{p1, p1, v1, v0}}, Ldev/jarvis/SofiVoice;->startConfigured(Landroid/app/Activity;Ldev/jarvis/SofiVoice$Callback;{PREFS}Ljava/lang/String;)V

"""))
    source = method(source, "beginVoice(Z)V", lambda body: between(
        body, '    const-string v5, "systemVoice"\n', "    if-eqz v4, :cond_6\n", f"""    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v5
    invoke-static {{v4, v5}}, Ldev/jarvis/SofiVoiceOptions;->allowSystemDictation({PREFS}Ljava/lang/String;)Z
    move-result v4

"""))
    source = method(source, "openSystemVoice()V", lambda body: once(
        body, "    move-result-object v2\n\n    invoke-virtual {v1, v2}, Ldev/jarvis/Understanding;->recognizerIntent",
        f"""    move-result-object v2
    invoke-direct {{p0}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v3
    invoke-static {{v3, v2}}, Ldev/jarvis/SofiVoiceOptions;->systemLocale({PREFS}Ljava/lang/String;)Ljava/lang/String;
    move-result-object v2

    invoke-virtual {{v1, v2}}, Ldev/jarvis/Understanding;->recognizerIntent"""))
    source = method(source, "onResume()V", lambda body: once(
        body, f"    invoke-static {{p0, v1, v2, v4, v2}}, {ACTIVITY}->recognized$default({ACTIVITY}Ljava/util/List;Ljava/lang/String;ILjava/lang/Object;)V",
        f"""    invoke-direct {{p0}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v3
    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v4
    invoke-static {{v3, v4}}, Ldev/jarvis/SofiVoiceOptions;->systemLocale({PREFS}Ljava/lang/String;)Ljava/lang/String;
    move-result-object v4
    invoke-direct {{p0, v1, v4}}, {ACTIVITY}->recognized(Ljava/util/List;Ljava/lang/String;)V"""))

    listening = "Говорите · отправлю после паузы"

    def whisper_start(body):
        body = between(body, "    .line 354\n    :cond_3\n", "    iget-object v4, p0, " + ACTIVITY + "->vm", f"""    .line 354
    :cond_3
    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v5
    invoke-direct {{p0}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v6
    invoke-static {{v6, v5}}, Ldev/jarvis/SofiVoiceOptions;->cloudPreference({PREFS}Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    .local v1, "preferred":Ljava/lang/String;
    invoke-static {{v6, v5}}, Ldev/jarvis/SofiVoiceOptions;->cloudLocale({PREFS}Ljava/lang/String;)Ljava/lang/String;
    move-result-object v3
    .local v3, "language":Ljava/lang/String;

""")
        return once(body, smali_string("Говорите, затем нажмите «Закончить фразу»"), smali_string(listening))

    source = method(source, "startWhisper()V", whisper_start)
    source = method(source, "render()V", lambda body: once(
        body, smali_string("Микрофон включён · говорите"), smali_string(listening)))

    def retry_last_recording(body):
        body = once(body, "    .locals 1\n", "    .locals 4\n")
        return once(body, "    .line 349\n", f"""    .line 349
    iget-object v3, p0, {ACTIVITY}->lastRecording:[B
    if-eqz v3, :voice_failed
    invoke-direct {{p0}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v0
    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v1
    invoke-static {{p0, p0, v0, v1, v3}}, Ldev/jarvis/SofiVoice;->retryRecording(Landroid/app/Activity;Ldev/jarvis/SofiVoice$Callback;{PREFS}Ljava/lang/String;[B)Z
    move-result v2
    if-eqz v2, :voice_failed
    return-void

    :voice_failed
""")

    source = method(source, f"startWhisper$failed({ACTIVITY}Ljava/lang/String;)V", retry_last_recording)
    source = method(source, f"startWhisper$lambda$47({ACTIVITY}Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;[B)Lkotlin/Unit;",
        lambda body: once(body,
            smali_string("Запись не получилась. Начните заново и нажмите «Закончить фразу» после последних слов."),
            smali_string("Не услышала фразу. Нажмите микрофон и попробуйте ещё раз.")))

    def settings(body):
        body = once(body, smali_string("Язык · "), smali_string("Язык ответов · "))
        body = between(body, "    .line 555\n", "    .line 559\n", '    const-string v14, "uz-UZ"\n\n')
        body = between(body, f"    const-string v1, {smali_string('Автовыбор языка офлайн')}\n",
            f"    const-string v1, {smali_string('Микрофон')}\n", f"""    iget-object v0, v7, {ACTIVITY}->root:Landroid/widget/LinearLayout;
    invoke-direct {{v7}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v1
    invoke-direct {{v7}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v2
    invoke-static {{v7, v0, v1, v2}}, Ldev/jarvis/SofiVoiceOptions;->addLanguageButton(Landroid/app/Activity;Landroid/widget/LinearLayout;{PREFS}Ljava/lang/String;)V

    const-string v0, {smali_string("Русский, O‘zbekcha и English доступны без интернета. Выберите язык диктовки, если автоопределение путает фразы.")}
    iget v1, v7, {ACTIVITY}->muted:I
    invoke-direct {{v7, v0, v13, v1}}, {ACTIVITY}->label(Ljava/lang/String;II)Landroid/widget/TextView;

""")
        return body

    return method(source, "showSettings()V", settings)


def finish_whisper_after_pause(source):
    def record(body):
        body = once(body, "    .locals 8\n", "    .locals 9\n")
        body = once(body, "    .line 89\n    :goto_0\n", """    new-instance v8, Ldev/jarvis/PhraseEndpoint;
    invoke-direct {v8, v0}, Ldev/jarvis/PhraseEndpoint;-><init>(I)V

    .line 89
    :goto_0
""")
        body = once(body, "    add-int/2addr v2, v3\n", """    invoke-virtual {v8, v1, v2, v3}, Ldev/jarvis/PhraseEndpoint;->addShorts([SII)Z
    move-result v4
    add-int/2addr v2, v3
    if-nez v4, :cond_2
""")
        body = once(body, "    if-lez v2, :cond_3\n", """    invoke-virtual {v8}, Ldev/jarvis/PhraseEndpoint;->hasSpeech()Z
    move-result v4
    if-eqz v4, :cond_3
""")
        return once(body, """    sget-object v4, Ldev/jarvis/WhisperAudio;->INSTANCE:Ldev/jarvis/WhisperAudio;

    invoke-virtual {v4, v1, v2, v0}, Ldev/jarvis/WhisperAudio;->reduceNoise([SII)V""", """    invoke-virtual {v8, v1, v2}, Ldev/jarvis/PhraseEndpoint;->trimSamples([SI)I
    move-result v2""")
    return method(source, "record(Ldev/jarvis/WhisperRecorder$Capture;)V", record)


def normalize_whisper_uzbek(source):
    source = once(source, "    invoke-virtual {v0, v1}, Ldev/jarvis/WhisperLanguage;->toUzbekLatin(Ljava/lang/String;)Ljava/lang/String;",
        "    invoke-static {v1}, Ldev/jarvis/SofiUzbekRecognizer;->normalize(Ljava/lang/String;)Ljava/lang/String;")
    return once(source, smali_string("Oʻzbek tilidagi nutq, lotin yozuvida."),
        smali_string("Oʻzbekcha ogʻzaki nutq. Oʻzbek lotin yozuvi va Oʻ, Gʻ harflaridan foydalaning."))


def direct_commands(source):
    result = "reportCommandResult(Ljava/lang/String;Ljava/lang/String;)V"
    music = "performSuggestedMusic(Ljava/lang/String;Ldev/jarvis/MusicPhrase;Ljava/lang/String;)V"
    old_music = "confirmMusic(Ljava/lang/String;Ldev/jarvis/MusicPhrase;Ljava/lang/String;)V"

    def recognized(body):
        index = body.index("    :cond_4\n    sget-object v2, Ldev/jarvis/Understanding;")
        return body[:index] + f"""    :cond_4
    invoke-direct {{p0, v1, p2}}, {ACTIVITY}->ask(Ljava/lang/String;Ljava/lang/String;)V
    return-void"""

    source = method(source, "recognized(Ljava/util/List;Ljava/lang/String;)V", recognized)
    source = method(source, "ask(Ljava/lang/String;Ljava/lang/String;)V", lambda body: between(
        body, "    .line 426\n", "    .line 428\n", f"""    .line 426
    invoke-direct {{p0, p1, v0}}, {ACTIVITY}->{result}
    return-void

"""))
    source = method(source, "ask$lambda$59(Ldev/jarvis/MainActivity;Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;",
        lambda body: once(body, f"{ACTIVITY}->{old_music}", f"{ACTIVITY}->{music}"))
    source = method(source, old_music, lambda _: f""".method private final {music}
    .locals 3
    invoke-virtual {{p2}}, Ldev/jarvis/MusicPhrase;->getAction()Ldev/jarvis/PlayerAction;
    move-result-object v0
    invoke-virtual {{v0}}, Ljava/lang/Enum;->name()Ljava/lang/String;
    move-result-object v0
    invoke-virtual {{p2}}, Ldev/jarvis/MusicPhrase;->getTitle()Ljava/lang/String;
    move-result-object v1
    invoke-static {{p1, v0, v1}}, Ldev/jarvis/CommandRequest;->acceptsMusic(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z
    move-result v2
    if-eqz v2, :unclear

    invoke-direct {{p0, p2}}, {ACTIVITY}->executeMusic(Ldev/jarvis/MusicPhrase;)Ljava/lang/String;
    move-result-object v0
    if-nez v0, :show

    :unclear
    invoke-static {{p3}}, Ldev/jarvis/CommandRequest;->unclearMusic(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0

    :show
    invoke-direct {{p0, p1, v0}}, {ACTIVITY}->{result}
    return-void""")
    return source + f"""
.method private final {result}
    .locals 4
    iget-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0}}, Ldev/jarvis/AssistantViewModel;->getHistory()Ldev/jarvis/ConversationManager;
    move-result-object v1
    new-instance v2, Ldev/jarvis/Turn;
    invoke-direct {{v2, p1, p2}}, Ldev/jarvis/Turn;-><init>(Ljava/lang/String;Ljava/lang/String;)V
    invoke-virtual {{v1, v2}}, Ldev/jarvis/ConversationManager;->add(Ldev/jarvis/Turn;)V
    invoke-virtual {{v0, p1}}, Ldev/jarvis/AssistantViewModel;->setQuestion(Ljava/lang/String;)V
    invoke-virtual {{v0, p2}}, Ldev/jarvis/AssistantViewModel;->setAnswer(Ljava/lang/String;)V
    const/4 v1, 0x0
    iput-boolean v1, p0, {ACTIVITY}->voiceSession:Z
    sget-object v2, Ldev/jarvis/Phase;->IDLE:Ldev/jarvis/Phase;
    const/4 v3, 0x2
    invoke-static {{p0, v2, v1, v3, v1}}, {ACTIVITY}->setPhase$default({ACTIVITY}Ldev/jarvis/Phase;Ljava/lang/String;ILjava/lang/Object;)V
    return-void
.end method
"""


def direct_music_instructions(source):
    return once(source, "For an explicit current request to control music, even if paraphrased, return ONLY a JSON object",
        "The app executes permitted music commands immediately. "
        "For an explicit current request to control music, even if paraphrased, return ONLY a JSON object")

def assistant_engine(source):
    callback = "Ldev/jarvis/SofiAssistant$Callback;"
    foreground = "Ldev/jarvis/SofiWakeService$Foreground;"
    source = once(source, ".implements Ldev/jarvis/SofiVoice$Callback;",
                  f".implements Ldev/jarvis/SofiVoice$Callback;\n.implements {callback}\n.implements {foreground}")
    source = once(source, ".method private final ask(Ljava/lang/String;Ljava/lang/String;)V",
                  ".method public final existingQuestion(Ljava/lang/String;Ljava/lang/String;)V")
    source = method(source, "existingQuestion(Ljava/lang/String;Ljava/lang/String;)V", lambda body: once(body,
        f"    invoke-direct {{p0, v0}}, {ACTIVITY}->executeMusic(Ldev/jarvis/MusicPhrase;)Ljava/lang/String;",
        f"""    invoke-virtual {{v0}}, Ldev/jarvis/MusicPhrase;->getAction()Ldev/jarvis/PlayerAction;
    move-result-object v4
    invoke-virtual {{v4}}, Ljava/lang/Enum;->name()Ljava/lang/String;
    move-result-object v4
    invoke-virtual {{v0}}, Ldev/jarvis/MusicPhrase;->getTitle()Ljava/lang/String;
    move-result-object v5
    invoke-static {{p0, p0, p1, v4, v5}}, Ldev/jarvis/SofiAssistant;->legacyMusic(Landroid/app/Activity;{callback}Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z
    move-result v4
    if-eqz v4, :old_music_execute
    return-void
    :old_music_execute
    invoke-direct {{p0, v0}}, {ACTIVITY}->executeMusic(Ldev/jarvis/MusicPhrase;)Ljava/lang/String;"""))
    source = method(source, "performSuggestedMusic(Ljava/lang/String;Ldev/jarvis/MusicPhrase;Ljava/lang/String;)V", lambda body: once(body,
        f"    invoke-direct {{p0, p2}}, {ACTIVITY}->executeMusic(Ldev/jarvis/MusicPhrase;)Ljava/lang/String;",
        f"""    invoke-static {{p0, p0, p1, v0, v1}}, Ldev/jarvis/SofiAssistant;->legacyMusic(Landroid/app/Activity;{callback}Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z
    move-result v2
    if-eqz v2, :old_proposed_music
    return-void
    :old_proposed_music
    invoke-direct {{p0, p2}}, {ACTIVITY}->executeMusic(Ldev/jarvis/MusicPhrase;)Ljava/lang/String;"""))
    source = method(source, "ask$lambda$59(Ldev/jarvis/MainActivity;Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;",
        lambda body: once(body, "    check-cast p3, Ljava/lang/String;", """    check-cast p3, Ljava/lang/String;
    invoke-static {p3}, Ldev/jarvis/SofiDiagnostics;->providerResult(Ljava/lang/String;)V"""))
    source = method(source, "recognized(Ljava/util/List;Ljava/lang/String;)V", lambda body: once(body,
        '    .param p2, "language"    # Ljava/lang/String;',
        '    .param p2, "language"    # Ljava/lang/String;\n\n    invoke-static {p1, p2}, Ldev/jarvis/SofiDiagnostics;->selected(Ljava/util/List;Ljava/lang/String;)V'))
    source = method(source, "showSettings()V", lambda body: once(body,
        "    invoke-static {v7, v0}, Ldev/jarvis/SofiUi;->settings",
        f"""    invoke-direct {{v7}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v1
    invoke-direct {{v7}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v2
    invoke-static {{v7, v0, v1, v2}}, Ldev/jarvis/SofiAssistantSettings;->controls(Landroid/app/Activity;Landroid/widget/LinearLayout;{PREFS}Ljava/lang/String;)V
    invoke-static {{v7, v0}}, Ldev/jarvis/SofiUi;->settings"""))
    source = method(source, "onActivityResult(IILandroid/content/Intent;)V", lambda body: once(body,
        "    .line 240", """    invoke-static {p0, p1, p2, p3}, Ldev/jarvis/SofiAssistantSettings;->result(Landroid/app/Activity;IILandroid/content/Intent;)Z
    move-result v0
    if-eqz v0, :other_result
    return-void
    :other_result
    .line 240"""))
    source = method(source, "onResume()V", lambda body: once(body,
        f"    iput-boolean v0, p0, {ACTIVITY}->resumed:Z",
        f"""    iput-boolean v0, p0, {ACTIVITY}->resumed:Z
    invoke-static {{p0, v0}}, Ldev/jarvis/SofiWakeService;->foreground({foreground}Z)V
    invoke-static {{p0}}, Ldev/jarvis/SofiDiagnostics;->restore(Landroid/content/Context;)V"""))
    source = method(source, "onPause()V", lambda body: once(body,
        f"    iput-boolean v0, p0, {ACTIVITY}->resumed:Z",
        f"""    iput-boolean v0, p0, {ACTIVITY}->resumed:Z
    invoke-static {{p0, v0}}, Ldev/jarvis/SofiWakeService;->foreground({foreground}Z)V"""))
    source = method(source, "beginVoice(Z)V", lambda body: once(body,
        "    .line 279\n    :cond_0",
        """    .line 279
    :cond_0
    const/4 v0, 0x1
    invoke-static {v0}, Ldev/jarvis/SofiWakeService;->activityPhase(Z)Z"""))
    source = method(source, "syncWake()V", lambda body: once(body,
        '    const-string v2, "wake"',
        f"""    const-string v2, "wake"
    if-eqz v0, :cond_2
    iget-object v3, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;
    sget-object v4, Ldev/jarvis/Phase;->IDLE:Ldev/jarvis/Phase;
    if-ne v3, v4, :wake_held
    invoke-static {{v1}}, Ldev/jarvis/SofiWakeService;->activityPhase(Z)Z
    move-result v3
    if-nez v3, :cond_2
    goto :legacy_wake
    :wake_held
    const/4 v3, 0x1
    invoke-static {{v3}}, Ldev/jarvis/SofiWakeService;->activityPhase(Z)Z
    move-result v3
    if-nez v3, :cond_2
    :legacy_wake"""))
    return source + f"""
.method private final ask(Ljava/lang/String;Ljava/lang/String;)V
    .locals 4
    invoke-virtual {{p1}}, Ljava/lang/String;->isEmpty()Z
    move-result v0
    if-nez v0, :done
    invoke-direct {{p0}}, {ACTIVITY}->stopPreview()V
    invoke-static {{p0}}, Ldev/jarvis/SofiVoice;->stop(Ldev/jarvis/SofiVoice$Callback;)V
    iget-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0, p1}}, Ldev/jarvis/AssistantViewModel;->setQuestion(Ljava/lang/String;)V
    const-string v1, ""
    invoke-virtual {{v0, v1}}, Ldev/jarvis/AssistantViewModel;->setAnswer(Ljava/lang/String;)V
    sget-object v0, Ldev/jarvis/Phase;->PROCESSING:Ldev/jarvis/Phase;
    const/4 v1, 0x0
    const/4 v2, 0x2
    invoke-static {{p0, v0, v1, v2, v1}}, {ACTIVITY}->setPhase$default({ACTIVITY}Ldev/jarvis/Phase;Ljava/lang/String;ILjava/lang/Object;)V
    invoke-static {{p0, p0, p1, p2}}, Ldev/jarvis/SofiAssistant;->handle(Landroid/app/Activity;{callback}Ljava/lang/String;Ljava/lang/String;)V
    :done
    return-void
.end method

.method public final localCommandResult(Ljava/lang/String;Ljava/lang/String;)V
    .locals 3
    invoke-direct {{p0, p1, p2}}, {ACTIVITY}->reportCommandResult(Ljava/lang/String;Ljava/lang/String;)V
    return-void
.end method

.method public final wakeFromService()V
    .locals 2
    iget-boolean v0, p0, {ACTIVITY}->settings:Z
    if-nez v0, :done
    sget-object v0, Ldev/jarvis/Phase;->IDLE:Ldev/jarvis/Phase;
    iget-object v1, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;
    if-ne v0, v1, :done
    const/4 v0, 0x0
    invoke-direct {{p0, v0}}, {ACTIVITY}->beginVoice(Z)V
    :done
    return-void
.end method

.method public final refreshWake()V
    .locals 0
    invoke-direct {{p0}}, {ACTIVITY}->syncWake()V
    return-void
.end method
"""


def provider_diagnostics(source, provider):
    return re.sub(r"(?m)^    invoke-interface \{(v\d+)\}, Lokhttp3/Call;->execute\(\)Lokhttp3/Response;$",
                  lambda match: f"""    invoke-static {{}}, Ldev/jarvis/SofiDiagnostics;->trace{provider}()V
{match[0]}""", source)

def economy_wake(source):
    wake = "Ldev/jarvis/WakeWordManager;"
    source = method(source, "stop()V", lambda body: once(body, "    .line 57\n    return-void",
        f"""    iget-object v1, p0, {wake}->context:Landroid/content/Context;
    invoke-static {{v1}}, Ldev/jarvis/SofiAssistantSettings;->releaseWakeModel(Landroid/content/Context;)Z
    move-result v1
    if-eqz v1, :wake_return
    iget-object v1, p0, {wake}->model:Lorg/vosk/Model;
    if-eqz v1, :wake_return
    invoke-virtual {{v1}}, Lorg/vosk/Model;->close()V
    iput-object v0, p0, {wake}->model:Lorg/vosk/Model;
    :wake_return
    .line 57
    return-void"""))
    return method(source, "start$lambda$0(Ldev/jarvis/WakeWordManager;Lorg/vosk/Model;)V",
        lambda body: once(body, f"    if-eqz v0, :cond_1\n\n    invoke-virtual {{p0}}, {wake}->start()V",
            f"""    if-nez v0, :wake_start
    iget-object v0, p0, {wake}->context:Landroid/content/Context;
    invoke-static {{v0}}, Ldev/jarvis/SofiAssistantSettings;->releaseWakeModel(Landroid/content/Context;)Z
    move-result v0
    if-eqz v0, :cond_1
    invoke-virtual {{p1}}, Lorg/vosk/Model;->close()V
    const/4 v0, 0x0
    iput-object v0, p0, {wake}->model:Lorg/vosk/Model;
    goto :cond_1
    :wake_start
    invoke-virtual {{p0}}, {wake}->start()V"""))


def assistant_speech(source):
    sentence = smali_string("Локально")
    source = method(source, "ask$lambda$59(Ldev/jarvis/MainActivity;Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;",
        lambda body: once(body, "    invoke-static {p3}, Ldev/jarvis/SofiDiagnostics;->providerResult(Ljava/lang/String;)V",
            f"""    const-string v1, {sentence}
    invoke-virtual {{v1, v0}}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
    move-result v1
    if-nez v1, :local_model_reply
    invoke-static {{p3}}, Ldev/jarvis/SofiDiagnostics;->providerResult(Ljava/lang/String;)V
    :local_model_reply"""))
    source = method(source, "localCommandResult(Ljava/lang/String;Ljava/lang/String;)V", lambda body: once(body,
        f"    invoke-direct {{p0, p1, p2}}, {ACTIVITY}->reportCommandResult",
        f"""    iget-boolean v0, p0, {ACTIVITY}->voiceSession:Z
    if-eqz v0, :typed_command
    iget-boolean v0, p0, {ACTIVITY}->visible:Z
    if-eqz v0, :typed_command
    const-string v1, {sentence}
    new-instance v2, Lkotlin/Pair;
    invoke-direct {{v2, v1, p2}}, Lkotlin/Pair;-><init>(Ljava/lang/Object;Ljava/lang/Object;)V
    const-string v1, "ru-RU"
    invoke-static {{p0, p1, v1, v2}}, {ACTIVITY}->ask$lambda$59({ACTIVITY}Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;
    return-void
    :typed_command
    invoke-direct {{p0, p1, p2}}, {ACTIVITY}->reportCommandResult"""))
    return source


def wake_while_composing(source):
    callback = "Ldev/jarvis/SofiUi;->composing(Landroid/widget/EditText;)Z"
    source = method(source, "syncWake()V", lambda body: once(body,
        f"    iget-object v3, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;",
        f"""    iget-object v3, p0, {ACTIVITY}->input:Landroid/widget/EditText;
    invoke-static {{v3}}, {callback}
    move-result v3
    if-nez v3, :wake_held
    iget-object v3, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;"""))
    source = method(source, "wakeFromService()V", lambda body: once(body,
        f"    iget-boolean v0, p0, {ACTIVITY}->settings:Z",
        f"""    iget-object v0, p0, {ACTIVITY}->input:Landroid/widget/EditText;
    invoke-static {{v0}}, {callback}
    move-result v0
    if-nez v0, :done
    iget-boolean v0, p0, {ACTIVITY}->settings:Z"""))
    return method(source, "onCreate$lambda$4(Ldev/jarvis/MainActivity;)Lkotlin/Unit;", lambda body: once(body,
        "    .line 102\n    const/4 v0, 0x1",
        f"""    iget-object v0, p0, {ACTIVITY}->input:Landroid/widget/EditText;
    invoke-static {{v0}}, {callback}
    move-result v0
    if-eqz v0, :wake_start
    sget-object v0, Lkotlin/Unit;->INSTANCE:Lkotlin/Unit;
    return-object v0
    :wake_start
    .line 102
    const/4 v0, 0x1"""))


def wake_evidence(source):
    wake = "Ldev/jarvis/WakeWordManager;"
    source = method(source, "start()V", lambda body: between(body,
        "    new-instance v2, Lorg/vosk/Recognizer;", "    .line 36",
        """    const/high16 v4, 0x467a0000    # 16000.0f
    invoke-static {v1, v4}, Ldev/jarvis/WakePhrases;->recognizer(Lorg/vosk/Model;F)Lorg/vosk/Recognizer;
    move-result-object v2

"""))
    return source + f"""
.method final acceptWake(Ljava/lang/String;Ljava/lang/String;)Z
    .locals 1
    iget-object v0, p0, {wake}->context:Landroid/content/Context;
    invoke-static {{v0, p1, p2}}, Ldev/jarvis/WakePhrases;->accept(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)Z
    move-result v0
    return v0
.end method
"""


def wake_callback(source):
    owner = "Ldev/jarvis/WakeWordManager$start$3;"
    wake = "Ldev/jarvis/WakeWordManager;"
    return method(source, "checkText(Ljava/lang/String;Ljava/lang/String;)V", lambda body: between(body,
        f"    iget-object v0, p0, {owner}->this$0:{wake}",
        "    if-eqz v0, :cond_0",
        f"""    iget-object v0, p0, {owner}->this$0:{wake}
    invoke-virtual {{v0, p1, p2}}, {wake}->acceptWake(Ljava/lang/String;Ljava/lang/String;)Z
    move-result v0

"""))

def wake_sensitivity_update(source):
    return method(source, "start()V", lambda body: once(body,
        "    const/4 v5, 0x1\n    invoke-virtual {v2, v5}, Lorg/vosk/Recognizer;->setWords(Z)V",
        "    invoke-static {v2}, Ldev/jarvis/WakePhrases;->configure(Lorg/vosk/Recognizer;)V"))

def evolution_voice(source):
    source = once(source, ".implements Ldev/jarvis/SofiVoice$Callback;",
        ".implements Ldev/jarvis/SofiVoice$Callback;\n.implements Ldev/jarvis/SofiVoice$AudioCredentials;")
    source = method(source, "onResume()V", lambda body: once(body,
        "    invoke-static {p0}, Ldev/jarvis/SofiDiagnostics;->restore",
        "    invoke-static {p0}, Ldev/jarvis/SofiIdentity;->load(Landroid/content/Context;)V\n"
        "    invoke-static {p0}, Ldev/jarvis/SofiDiagnostics;->restore"))
    source = method(source, "beginVoice(Z)V", lambda body: once(body, "    if-nez p1, :cond_6\n",
        """    if-nez p1, :cond_6
    invoke-static {p0}, Ldev/jarvis/SofiCloudAudio;->enabled(Landroid/content/Context;)Z
    move-result v4
    if-nez v4, :cond_6
"""))
    source = method(source, "ask$lambda$59(Ldev/jarvis/MainActivity;Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;",
        lambda body: once(once(body, "Ldev/jarvis/SofiSpeech;->forAnswer", "Ldev/jarvis/SofiTtsText;->forAnswer"),
            "    invoke-static {p3}, Ldev/jarvis/SofiDiagnostics;->providerResult", 
            "    invoke-static {v0}, Ldev/jarvis/SofiIdentity;->actualEngine(Ljava/lang/String;)V\n"
            "    invoke-static {p3}, Ldev/jarvis/SofiDiagnostics;->providerResult"))
    source = method(source, "localCommandResult(Ljava/lang/String;Ljava/lang/String;)V", lambda body: once(body,
        '    const-string v1, "ru-RU"',
        f"""    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v1
    invoke-static {{p2, v1}}, Ldev/jarvis/SofiIdentity;->answerLocale(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1"""))
    return source + f"""
.method public final geminiAudioKey()Ljava/lang/String;
    .locals 4
    iget-object v0, p0, {ACTIVITY}->repo:Ldev/jarvis/SettingsRepository;
    if-eqz v0, :missing
    invoke-virtual {{v0}}, Ldev/jarvis/SettingsRepository;->getPrefs(){PREFS}
    move-result-object v1
    const-string v2, "free"
    const/4 v3, 0x0
    invoke-interface {{v1, v2, v3}}, {PREFS}->getBoolean(Ljava/lang/String;Z)Z
    move-result v1
    if-eqz v1, :missing
    invoke-virtual {{v0}}, Ldev/jarvis/SettingsRepository;->key()Ljava/lang/String;
    move-result-object v0
    return-object v0
    :missing
    const/4 v0, 0x0
    return-object v0
.end method

.method public final stopAssistant()V
    .locals 0
    invoke-static {{p0}}, Ldev/jarvis/SofiAssistant;->cancelPending(Ldev/jarvis/SofiAssistant$Callback;)V
    invoke-direct {{p0}}, {ACTIVITY}->cancel()V
    return-void
.end method

.method public final repeatAnswer()V
    .locals 5
    invoke-static {{}}, Ldev/jarvis/SofiIdentity;->lastAnswer()Ljava/lang/String;
    move-result-object v0
    invoke-virtual {{v0}}, Ljava/lang/String;->isEmpty()Z
    move-result v2
    if-eqz v2, :speech
    invoke-direct {{p0}}, {ACTIVITY}->cancel()V
    return-void
    :speech
    invoke-direct {{p0}}, {ACTIVITY}->cancel()V
    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v1
    invoke-static {{v0, v1}}, Ldev/jarvis/SofiIdentity;->answerLocale(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v1
    const-string v2, {smali_string("Локально")}
    new-instance v3, Lkotlin/Pair;
    invoke-direct {{v3, v2, v0}}, Lkotlin/Pair;-><init>(Ljava/lang/Object;Ljava/lang/Object;)V
    const-string v4, {smali_string("Повтори ответ")}
    invoke-static {{p0, v4, v1, v3}}, {ACTIVITY}->ask$lambda$59({ACTIVITY}Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;
    return-void
.end method
"""


def evolution_identity(source):
    return method(source, "instruction(Ljava/lang/String;)Ljava/lang/String;", lambda body: once(body,
        "    return-object v0", """    invoke-static {v0}, Ldev/jarvis/SofiIdentity;->prompt(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    return-object v0"""))


def evolution_dashboard(source):
    source = once(source, ".implements Ldev/jarvis/SofiVoice$AudioCredentials;",
        ".implements Ldev/jarvis/SofiVoice$AudioCredentials;\n.implements Ldev/jarvis/SofiDashboard$Actions;")
    for signature in ("home()V", "onDestroy()V"):
        source = method(source, signature, lambda body: after_locals(body, f"""
    iget-object v0, p0, {ACTIVITY}->answer:Landroid/widget/TextView;
    invoke-static {{v0}}, Ldev/jarvis/SofiUi;->releaseAnswer(Landroid/widget/TextView;)V
"""))
    source = method(source, "render()V", lambda body: after_locals(body, f"""
    iget-object v0, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;
    invoke-virtual {{v0}}, Ljava/lang/Enum;->name()Ljava/lang/String;
    move-result-object v0
    invoke-static {{p0, v0}}, Ldev/jarvis/SofiDashboard;->phase(Landroid/app/Activity;Ljava/lang/String;)V
"""))
    source = method(source, "existingQuestion(Ljava/lang/String;Ljava/lang/String;)V", lambda body: once(body,
        "    .line 431\n",
        """    const-string v3, "THINKING"
    invoke-static {p0, v3}, Ldev/jarvis/SofiDashboard;->phase(Landroid/app/Activity;Ljava/lang/String;)V
    .line 431
"""))
    return source + f"""
.method public final sendDashboardCommand(Ljava/lang/String;)V
    .locals 1
    invoke-direct {{p0}}, {ACTIVITY}->getLang()Ljava/lang/String;
    move-result-object v0
    invoke-direct {{p0, p1, v0}}, {ACTIVITY}->ask(Ljava/lang/String;Ljava/lang/String;)V
    return-void
.end method

.method public final refreshDashboard()V
    .locals 0
    invoke-direct {{p0}}, {ACTIVITY}->home()V
    return-void
.end method

.method public final readConversation()[Ljava/lang/String;
    .locals 8
    iget-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0}}, Ldev/jarvis/AssistantViewModel;->getHistory()Ldev/jarvis/ConversationManager;
    move-result-object v0
    invoke-virtual {{v0}}, Ldev/jarvis/ConversationManager;->snapshot()Ljava/util/List;
    move-result-object v0
    invoke-interface {{v0}}, Ljava/util/List;->size()I
    move-result v1
    new-array v2, v1, [Ljava/lang/String;
    const/4 v3, 0x0
    :next
    if-ge v3, v1, :complete
    invoke-interface {{v0, v3}}, Ljava/util/List;->get(I)Ljava/lang/Object;
    move-result-object v4
    check-cast v4, Ldev/jarvis/Turn;
    new-instance v5, Ljava/lang/StringBuilder;
    invoke-direct {{v5}}, Ljava/lang/StringBuilder;-><init>()V
    invoke-virtual {{v4}}, Ldev/jarvis/Turn;->getQuestion()Ljava/lang/String;
    move-result-object v6
    invoke-virtual {{v5, v6}}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    const-string v6, "\\n"
    invoke-virtual {{v5, v6}}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {{v4}}, Ldev/jarvis/Turn;->getAnswer()Ljava/lang/String;
    move-result-object v6
    invoke-virtual {{v5, v6}}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;
    invoke-virtual {{v5}}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;
    move-result-object v7
    aput-object v7, v2, v3
    add-int/lit8 v3, v3, 0x1
    goto :next
    :complete
    return-object v2
.end method

.method public final clearConversation()V
    .locals 3
    invoke-virtual {{p0}}, {ACTIVITY}->stopAssistant()V
    iget-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0}}, Ldev/jarvis/AssistantViewModel;->getHistory()Ldev/jarvis/ConversationManager;
    move-result-object v1
    invoke-virtual {{v1}}, Ldev/jarvis/ConversationManager;->clear()V
    const-string v2, ""
    invoke-static {{v2}}, Ldev/jarvis/SofiIdentity;->rememberAnswer(Ljava/lang/String;)V
    invoke-virtual {{v0, v2}}, Ldev/jarvis/AssistantViewModel;->setQuestion(Ljava/lang/String;)V
    invoke-virtual {{v0, v2}}, Ldev/jarvis/AssistantViewModel;->setAnswer(Ljava/lang/String;)V
    invoke-direct {{p0}}, {ACTIVITY}->render()V
    return-void
.end method
"""

def evolution_cloud(source):
    args = f"Ldev/jarvis/AIProvider;{ACTIVITY}Ljava/lang/String;ILjava/util/List;Ljava/lang/String;Ljava/lang/String;"
    original = f"ask$lambda$56({args})Lkotlin/Pair;"
    reuse = f"tryCloudProvider({args})Lkotlin/Pair;"
    source = once(source, ".method private static final " + original, ".method private static final " + reuse)
    return source + f"""
.method private static final {original}
    .locals 9
    :primary
    invoke-static/range {{p0 .. p6}}, {ACTIVITY}->{reuse}
    move-result-object v0
    :primary_end
    return-object v0
    .catch Ljava/lang/Exception; {{:primary .. :primary_end}} :fallback

    :fallback
    move-exception v8
    invoke-static {{p1, v8}}, Ldev/jarvis/SofiCloudRouting;->fallback(Landroid/content/Context;Ljava/lang/Throwable;)Z
    move-result v0
    if-eqz v0, :failed
    iget v0, p1, {ACTIVITY}->generation:I
    if-ne v0, p3, :failed
    iget-object v0, p1, {ACTIVITY}->groq:Ldev/jarvis/GroqProvider;
    if-ne v0, p0, :groq
    iget-object v0, p1, {ACTIVITY}->gemini:Ldev/jarvis/GeminiProvider;
    iget-object v7, p1, {ACTIVITY}->repo:Ldev/jarvis/SettingsRepository;
    goto :read_key
    :groq
    invoke-direct {{p1}}, {ACTIVITY}->getGroqRepo()Ldev/jarvis/SettingsRepository;
    move-result-object v7
    :read_key
    if-eqz v7, :failed
    invoke-virtual {{v7}}, Ldev/jarvis/SettingsRepository;->getPrefs(){PREFS}
    move-result-object v1
    const-string v2, "free"
    const/4 v3, 0x0
    invoke-interface {{v1, v2, v3}}, {PREFS}->getBoolean(Ljava/lang/String;Z)Z
    move-result v3
    if-eqz v3, :failed
    invoke-virtual {{v7}}, Ldev/jarvis/SettingsRepository;->key()Ljava/lang/String;
    move-result-object v2
    if-eqz v2, :failed
    invoke-virtual {{v2}}, Ljava/lang/String;->isEmpty()Z
    move-result v3
    if-nez v3, :failed
    move-object v1, p1
    move v3, p3
    move-object v4, p4
    move-object v5, p5
    move-object v6, p6
    invoke-static/range {{v0 .. v6}}, {ACTIVITY}->{reuse}
    move-result-object v0
    return-object v0
    :failed
    throw v8
.end method
"""
def stability_21(source):
    source = method(source, "syncWake()V", lambda body: once(body,
        "    :goto_2\n    return-void", f"""    :goto_2
    const/4 v0, 0x0
    iget-boolean v1, p0, {ACTIVITY}->resumed:Z
    if-eqz v1, :sofi_stop_listener
    iget-object v1, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;
    sget-object v2, Ldev/jarvis/Phase;->SPEAKING:Ldev/jarvis/Phase;
    if-ne v1, v2, :sofi_stop_listener
    invoke-direct {{p0}}, {ACTIVITY}->getPrefs(){PREFS}
    move-result-object v1
    const-string v2, "mic"
    const/4 v3, 0x1
    invoke-interface {{v1, v2, v3}}, {PREFS}->getBoolean(Ljava/lang/String;Z)Z
    move-result v0
    :sofi_stop_listener
    invoke-static {{p0, p0, v0}}, Ldev/jarvis/SofiStopListener;->sync(Landroid/app/Activity;Ldev/jarvis/SofiAssistant$Callback;Z)V
    return-void"""))
    source = method(source, "stopAssistant()V", lambda body: once(body,
        "    .locals 0", f"""    .locals 2
    iget-object v0, p0, {ACTIVITY}->phase:Ldev/jarvis/Phase;
    sget-object v1, Ldev/jarvis/Phase;->SPEAKING:Ldev/jarvis/Phase;
    if-ne v0, v1, :sofi_stop_request
    invoke-static {{p0}}, Ldev/jarvis/SofiAssistant;->interrupted(Ldev/jarvis/SofiAssistant$Callback;)V
    :sofi_stop_request"""))
    source = method(source, f"ask$lambda$59({ACTIVITY}Ljava/lang/String;Ljava/lang/String;Lkotlin/Pair;)Lkotlin/Unit;",
        lambda body: once(body, '    .line 449\n    :cond_4\n', """    .line 449
    :cond_4
    invoke-virtual {v4}, Ldev/jarvis/Understanding$SpokenAnswer;->getLanguage()Ljava/lang/String;
    move-result-object v2
    invoke-static {v2}, Ldev/jarvis/SofiStopListener;->responseLanguage(Ljava/lang/String;)V
"""))
    source = method(source, "existingQuestion(Ljava/lang/String;Ljava/lang/String;)V", lambda body: once(body,
        "    :cond_5\n    invoke-direct", f"""    :cond_5
    invoke-static {{p0}}, Ldev/jarvis/SofiVoice;->online(Landroid/content/Context;)Z
    move-result v0
    if-nez v0, :sofi_network_ready
    invoke-static {{p2}}, Ldev/jarvis/SofiAssistant;->offlineMessage(Ljava/lang/String;)Ljava/lang/String;
    move-result-object v4
    iget-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0, v4}}, Ldev/jarvis/AssistantViewModel;->setAnswer(Ljava/lang/String;)V
    const/4 v0, 0x0
    iput-boolean v0, p0, {ACTIVITY}->voiceSession:Z
    sget-object v0, Ldev/jarvis/Phase;->IDLE:Ldev/jarvis/Phase;
    invoke-direct {{p0, v0, v4}}, {ACTIVITY}->setPhase(Ldev/jarvis/Phase;Ljava/lang/String;)V
    return-void
    :sofi_network_ready
    invoke-direct"""))
    old = f"    invoke-direct {{p0}}, {ACTIVITY}->cancel()V\n\n    goto :goto_0\n\n    .line 170"
    return once(source, old,
        old.replace(f"invoke-direct {{p0}}, {ACTIVITY}->cancel()", f"invoke-virtual {{p0}}, {ACTIVITY}->stopAssistant()"))


def attach_conversation(source):
    return method(source, "onCreate(Landroid/os/Bundle;)V", lambda body: once(body,
        f"    iput-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;\n", f"""    iput-object v0, p0, {ACTIVITY}->vm:Ldev/jarvis/AssistantViewModel;
    invoke-virtual {{v0}}, Ldev/jarvis/AssistantViewModel;->getHistory()Ldev/jarvis/ConversationManager;
    move-result-object v0
    invoke-virtual {{v0, p0}}, Ldev/jarvis/ConversationManager;->attach(Landroid/content/Context;)V
"""))


def conversation_store(source):
    owner = "Ldev/jarvis/ConversationManager;"
    turn = "Ldev/jarvis/Turn;"
    queue = "Lkotlin/collections/ArrayDeque;"
    source = once(source, "# direct methods", ".field private storageContext:Landroid/content/Context;\n\n# direct methods")
    for signature in (f"add({turn})V", "clear()V"):
        source = method(source, signature, lambda body: once(body, "    return-void", f"""
    invoke-direct {{p0}}, {owner}->saveTurns()V
    return-void"""))
    return source + f"""

.method public final attach(Landroid/content/Context;)V
    .locals 8
    iget-object v0, p0, {owner}->storageContext:Landroid/content/Context;
    if-nez v0, :complete
    invoke-virtual {{p1}}, Landroid/content/Context;->getApplicationContext()Landroid/content/Context;
    move-result-object v0
    iput-object v0, p0, {owner}->storageContext:Landroid/content/Context;
    iget-object v1, p0, {owner}->turns:{queue}
    invoke-virtual {{v1}}, {queue}->isEmpty()Z
    move-result v2
    if-eqz v2, :complete
    invoke-static {{v0}}, Ldev/jarvis/SofiConversationStore;->load(Landroid/content/Context;)[[Ljava/lang/String;
    move-result-object v2
    array-length v3, v2
    const/4 v4, 0x0
    :next
    if-ge v4, v3, :complete
    aget-object v5, v2, v4
    const/4 v6, 0x0
    aget-object v6, v5, v6
    const/4 v7, 0x1
    aget-object v7, v5, v7
    new-instance v5, {turn}
    invoke-direct {{v5, v6, v7}}, {turn}-><init>(Ljava/lang/String;Ljava/lang/String;)V
    invoke-virtual {{v1, v5}}, {queue}->addLast(Ljava/lang/Object;)V
    add-int/lit8 v4, v4, 0x1
    goto :next
    :complete
    return-void
.end method

.method private final saveTurns()V
    .locals 8
    iget-object v0, p0, {owner}->storageContext:Landroid/content/Context;
    if-eqz v0, :complete
    iget-object v1, p0, {owner}->turns:{queue}
    invoke-virtual {{v1}}, {queue}->size()I
    move-result v2
    new-array v3, v2, [[Ljava/lang/String;
    const/4 v4, 0x0
    :next
    if-ge v4, v2, :write
    invoke-virtual {{v1, v4}}, {queue}->get(I)Ljava/lang/Object;
    move-result-object v5
    check-cast v5, {turn}
    invoke-virtual {{v5}}, {turn}->getQuestion()Ljava/lang/String;
    move-result-object v6
    invoke-virtual {{v5}}, {turn}->getAnswer()Ljava/lang/String;
    move-result-object v7
    filled-new-array {{v6, v7}}, [Ljava/lang/String;
    move-result-object v5
    aput-object v5, v3, v4
    add-int/lit8 v4, v4, 0x1
    goto :next
    :write
    invoke-static {{v0, v3}}, Ldev/jarvis/SofiConversationStore;->save(Landroid/content/Context;[[Ljava/lang/String;)V
    :complete
    return-void
.end method
"""


def agent_core(source):
    """Sofi 2.2: agent credentials for SofiAgent and state events for SofiEvents."""
    source = once(source, ".implements Ldev/jarvis/SofiDashboard$Actions;",
                  ".implements Ldev/jarvis/SofiDashboard$Actions;\n.implements Ldev/jarvis/SofiAgent$Credentials;")
    source = method(source, "setPhase(Ldev/jarvis/Phase;Ljava/lang/String;)V", lambda body: once(body,
        "    .line 211\n    sget-object v0, Ldev/jarvis/Phase;->IDLE:Ldev/jarvis/Phase;",
        """    invoke-virtual {p1}, Ljava/lang/Enum;->name()Ljava/lang/String;
    move-result-object v0
    invoke-static {p0, v0, p2}, Ldev/jarvis/SofiEvents;->phase(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)V

    .line 211
    sget-object v0, Ldev/jarvis/Phase;->IDLE:Ldev/jarvis/Phase;"""))
    return source + f"""
.method public final agentCredentials()[Ljava/lang/String;
    .locals 4
    :try_start_agent
    invoke-direct {{p0}}, {ACTIVITY}->getProfile()Ldev/jarvis/SettingsRepository;
    move-result-object v0
    invoke-virtual {{v0}}, Ldev/jarvis/SettingsRepository;->getPrefs(){PREFS}
    move-result-object v1
    const-string v2, "free"
    const/4 v3, 0x0
    invoke-interface {{v1, v2, v3}}, {PREFS}->getBoolean(Ljava/lang/String;Z)Z
    move-result v1
    if-eqz v1, :agent_missing
    invoke-virtual {{v0}}, Ldev/jarvis/SettingsRepository;->key()Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :agent_missing
    invoke-direct {{p0}}, {ACTIVITY}->getProviderName()Ljava/lang/String;
    move-result-object v1
    filled-new-array {{v1, v0}}, [Ljava/lang/String;
    move-result-object v0
    return-object v0
    :try_end_agent
    .catch Ljava/lang/Exception; {{:try_start_agent .. :try_end_agent}} :agent_missing
    :agent_missing
    const/4 v0, 0x0
    return-object v0
.end method
"""


def render_after_result(source):
    """2.5: a command result written while the phase was already IDLE was not drawn until the next command."""
    call = "    invoke-static {p0, v2, v1, v3, v1}, Ldev/jarvis/MainActivity;->setPhase$default(Ldev/jarvis/MainActivity;Ldev/jarvis/Phase;Ljava/lang/String;ILjava/lang/Object;)V\n"
    return method(source, "reportCommandResult(Ljava/lang/String;Ljava/lang/String;)V", lambda body: once(body,
        call, call + "    invoke-direct {p0}, Ldev/jarvis/MainActivity;->render()V\n"))


if __name__ == "__main__":
    arguments = sys.argv[1:]
    incremental = arguments in (["--network-only"], ["--speech-only"], ["--voice-only"], ["--commands-only"], ["--assistant-only"],
                                ["--assistant-followup"], ["--wake-evidence"], ["--sofi2-voice"], ["--sofi2-ui"],
                                ["--sofi2-cloud"], ["--wake-sensitivity"], ["--stability-21"], ["--conversation-21"],
                                ["--agent-22"], ["--ui-25"])
    files = {"MainActivity.smali": report_network_errors, "GeminiProvider.smali": recover_network,
             "GroqProvider.smali": recover_network}
    if arguments == ["--speech-only"]:
        files = {"MainActivity.smali": speak_math}
    elif arguments == ["--voice-only"]:
        files = {"MainActivity.smali": automatic_dictation, "WhisperRecorder.smali": finish_whisper_after_pause,
                 "GroqProvider.smali": normalize_whisper_uzbek}
    elif arguments == ["--commands-only"]:
        files = {"MainActivity.smali": direct_commands, "Understanding.smali": direct_music_instructions}
    elif arguments == ["--assistant-only"]:
        files = {"MainActivity.smali": lambda source: wake_while_composing(assistant_speech(assistant_engine(source))),
                 "WakeWordManager.smali": lambda source: wake_evidence(economy_wake(source)),
                 "WakeWordManager$start$3.smali": wake_callback,
                 "GeminiProvider.smali": lambda source: provider_diagnostics(source, "Gemini"),
                 "GroqProvider.smali": lambda source: provider_diagnostics(source, "Groq")}
    elif arguments == ["--assistant-followup"]:
        files = {"MainActivity.smali": assistant_speech, "WakeWordManager.smali": economy_wake}
    elif arguments == ["--wake-evidence"]:
        files = {"MainActivity.smali": wake_while_composing, "WakeWordManager.smali": wake_evidence,
                 "WakeWordManager$start$3.smali": wake_callback}
    elif arguments == ["--sofi2-voice"]:
        files = {"MainActivity.smali": evolution_voice, "Understanding.smali": evolution_identity}
    elif arguments == ["--sofi2-ui"]:
        files = {"MainActivity.smali": evolution_dashboard}
    elif arguments == ["--sofi2-cloud"]:
        files = {"MainActivity.smali": evolution_cloud}
    elif arguments == ["--wake-sensitivity"]:
        files = {"WakeWordManager.smali": wake_sensitivity_update}
    elif arguments == ["--stability-21"]:
        files = {"MainActivity.smali": stability_21}
    elif arguments == ["--conversation-21"]:
        files = {"MainActivity.smali": attach_conversation, "ConversationManager.smali": conversation_store}
    elif arguments == ["--agent-22"]:
        files = {"MainActivity.smali": agent_core}
    elif arguments == ["--ui-25"]:
        files = {"MainActivity.smali": render_after_result}
    elif not incremental:
        files.update({
            "MainActivity.smali": lambda source: evolution_cloud(evolution_dashboard(evolution_voice(wake_while_composing(
                assistant_speech(assistant_engine(direct_commands(automatic_dictation(
                    speak_math(report_network_errors(activity(source))))))))))),
            "GeminiProvider.smali": lambda source: provider_diagnostics(recover_network(source), "Gemini"),
            "WakeWordManager.smali": lambda source: wake_evidence(economy_wake(wake(source))),
            "WakeWordManager$start$3.smali": wake_callback,
            "GroqProvider.smali": lambda source: provider_diagnostics(normalize_whisper_uzbek(recover_network(groq(source))), "Groq"),
            "Understanding.smali": lambda source: evolution_identity(direct_music_instructions(instructions(source))),
            "WhisperRecorder.smali": finish_whisper_after_pause,
        })
    patches = {APP / filename: fix((APP / filename).read_text(encoding="utf-8")) for filename, fix in files.items()}
    if not incremental or arguments == ["--network-only"]:
        patches[APP / "ProviderDns.smali"] = DNS_ADAPTER
    for path, contents in patches.items():
        path.write_text(contents, encoding="utf-8", newline="\n")
    if not incremental:
        removed = DECODED.parent / f"{DECODED.name}-original-libraries"
        removed.mkdir(exist_ok=True)
        (DECODED / "smali" / "org" / "vosk").rename(removed / "vosk")
        (DECODED / "smali" / "com" / "sun" / "jna").rename(removed / "jna")
