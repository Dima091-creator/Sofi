package dev.jarvis;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Agent core checks; run on the device with app_process (no UI, no network, no device side effects). */
public final class SofiAgentChecks {
    private static int passed, failed;
    private static final AtomicInteger ACTIONS = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        android.os.Looper.prepareMainLooper();
        section("planner", SofiAgentChecks::planner);
        section("math", SofiAgentChecks::math);
        section("replies", SofiAgentChecks::replies);
        section("memory", SofiAgentChecks::memory);
        section("registry", SofiAgentChecks::registry);
        section("providers", SofiAgentChecks::providers);
        section("agent", SofiAgentChecks::agent);
        section("voice routing", SofiAgentChecks::voiceRouting);
        section("uzbek correction", SofiAgentChecks::uzbekCorrection);
        section("microphone", SofiAgentChecks::microphone);
        System.out.println("SofiAgentChecks passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    // ---- planner: equivalent phrases in three languages give the same tool call ----

    private static SofiLocalPlanner.Plan plan(String text) { return SofiLocalPlanner.plan(null, text, false); }

    private static String tools(String text) {
        SofiLocalPlanner.Plan plan = plan(text);
        StringBuilder names = new StringBuilder();
        for (SofiLocalPlanner.Step step : plan.steps) names.append(names.length() == 0 ? "" : ",").append(step.tool);
        if (!plan.unknown.isEmpty()) names.append("|?").append(plan.unknown.size());
        return names.toString();
    }

    private static String step(String text) { return plan(text).steps.isEmpty() ? "none" : plan(text).steps.get(0).toString(); }

    private static void planner() {
        String[][] phone = {
            {"home","Домой","Go home","Bosh ekranga qayt"},
            {"back","Вернись назад","Go back","Orqaga qayt"},
            {"recents","Открой недавние приложения","Show recent apps","Oxirgi ilovalarni och"},
            {"notification_shade","Открой уведомления","Open notifications","Bildirishnomalarni och"},
            {"quick_settings","Открой быстрые настройки","Open quick settings","Tezkor sozlamalarni och"},
            {"screenshot","Сделай снимок экрана","Take a screenshot","Skrinshot ol"},
            {"downloads","Открой загрузки","Open downloads","Yuklamalarni och"},
            {"contacts","Открой контакты","Open contacts","Kontaktlarni och"},
            {"dialer","Открой набор номера","Open dial pad","Raqam terish oynasini och"},
            {"video_camera","Открой видеокамеру","Open video camera","Videokamerani och"},
            {"storage","Открой хранилище","Open storage settings","Xotira sozlamalarini och"},
            {"hotspot","Открой точку доступа","Open hotspot settings","Hotspot sozlamalarini och"},
            {"privacy","Открой настройки конфиденциальности","Open privacy settings","Maxfiylik sozlamalarini och"},
            {"default_apps","Открой приложения по умолчанию","Open default apps","Standart ilovalarni och"}
        };
        for (String[] row : phone) for (int i = 1; i < row.length; i++) {
            SofiLocalPlanner.Step action = SofiLocalPlanner.step(null, row[i], true);
            boolean nav = DeviceCommand.parse(row[i]).kind.navigation != null;
            yes(row[i], action != null && action.tool.equals(nav ? "navigate" : "open_screen")
                && row[0].equals(action.args.optString(nav ? "action" : "page")));
        }
        // volume: "a little quieter" in three languages
        eq("quieter ru", step("Софи, сделай немного тише"), "set_volume{\"action\":\"down\",\"steps\":1}");
        eq("quieter uz", step("Sofi, ovozni biroz pasaytir"), "set_volume{\"action\":\"down\",\"steps\":1}");
        eq("quieter en", step("Sofi, turn down the volume"), "set_volume{\"action\":\"down\",\"steps\":2}");
        eq("quieter uz cyr", step("Софи, овозни бироз пасайтир"), "set_volume{\"action\":\"down\",\"steps\":1}");
        eq("volume set", step("Поставь громкость на 30 процентов"), "set_volume{\"action\":\"set\",\"percent\":30}");
        // music: "play some music"
        for (String phrase : new String[]{"Софи, поставь какую-нибудь музыку", "Sofi, play some music", "Sofi, qo‘shiq qo‘y",
            "Включи музыку", "Biror qo‘shiq qo‘yib ber", "Put on some music", "Musiqa yoq", "Музыку включи"})
            eq("music " + phrase, step(phrase), phrase.equals("Музыку включи") ? step("Музыку включи") : "music{\"action\":\"play\"}");
        eq("louder ru", step("Сделай громче"), "set_volume{\"action\":\"up\",\"steps\":2}");
        eq("louder en", step("Make it a bit louder"), "set_volume{\"action\":\"up\",\"steps\":1}");
        eq("louder uz", step("Ovozni biroz ko‘tar"), "set_volume{\"action\":\"up\",\"steps\":1}");
        eq("time ru tell", step("Скажи, который час"), "get_datetime{\"part\":\"time\"}");
        eq("open two", tools("Открой Телеграм и включи музыку"), "open_app,music");
        // time, timers, apps
        eq("time uz", step("Soat necha?"), "get_datetime{\"part\":\"time\"}");
        eq("time en", step("What time is it?"), "get_datetime{\"part\":\"time\"}");
        eq("timer ru", step("Поставь таймер на 5 минут"), "set_timer{\"seconds\":300}");
        eq("timer en", step("Set a timer for five minutes"), "set_timer{\"seconds\":300}");
        eq("timer uz", step("5 daqiqaga taymer qo‘y"), "set_timer{\"seconds\":300}");
        eq("timer missing", step("Поставь таймер"), "none");
        eq("app ru", step("Открой Телеграм"), "open_app{\"name\":\"телеграм\"}");
        eq("flash uz", step("Chiroqni yoq"), "flashlight{\"on\":true}");
        // compound commands
        eq("compound ru", tools("Сделай тише и поставь таймер на 5 минут"), "set_volume,set_timer");
        eq("compound en", tools("Turn down the volume and then set a timer for 5 minutes"), "set_volume,set_timer");
        eq("compound uz va", tools("Ovozni pasaytir va 5 daqiqaga taymer qo‘y"), "set_volume,set_timer");
        eq("compound uz converb", tools("Ovozni pasaytirib, 5 daqiqaga taymer qo‘y"), "set_volume,set_timer");
        eq("compound three", tools("Включи фонарик, сделай громче, а потом скажи который час"), "flashlight,set_volume,get_datetime");
        eq("compound uz keyin", tools("Chiroqni yoq keyin soat necha"), "flashlight,get_datetime");
        yes("compound flag", SofiLocalPlanner.compound(null, "Сделай тише и поставь таймер на 5 минут", false));
        yes("single not compound", !SofiLocalPlanner.compound(null, "Сделай тише", false));
        yes("title with и is not split", !SofiLocalPlanner.compound(null, "Включи песню Мама и папа", false));
        eq("partial", tools("Сделай тише и расскажи анекдот"), "set_volume|?1");
        eq("unknown", tools("Какая погода в Ташкенте завтра?"), "|?1");
        // memory, notes, reminders
        eq("remember ru", step("Запомни, что я люблю джаз"), "remember{\"fact\":\"я люблю джаз\"}");
        eq("remember en", step("Remember that my favourite colour is blue"), "remember{\"fact\":\"my favourite colour is blue\"}");
        eq("remember uz", step("Eslab qol, men jazzni yaxshi ko‘raman"), "remember{\"fact\":\"men jazzni yaxshi ko‘raman\"}");
        eq("recall ru", step("Что ты обо мне помнишь?"), "recall{}");
        eq("recall uz", step("Men haqimda nimalarni bilasan?"), "recall{}");
        eq("forget all", step("Забудь всё обо мне"), "forget{\"all\":true}");
        eq("forget uz", step("Hammasini unut"), "forget{\"all\":true}");
        eq("note ru", step("Запиши: купить молоко"), "note_add{\"text\":\"купить молоко\"}");
        eq("note en", step("Take a note buy milk"), "note_add{\"text\":\"buy milk\"}");
        eq("notes list uz", step("Qaydlarimni o‘qi"), "note_list{}");
        eq("remind ru", step("Напомни через 10 минут позвонить маме"), "set_reminder{\"text\":\"позвонить маме\",\"in_minutes\":10}");
        eq("remind en", step("Remind me in 15 minutes to drink water"), "set_reminder{\"text\":\"drink water\",\"in_minutes\":15}");
        eq("remind en task first", step("Remind me to drink water in 15 minutes"), "set_reminder{\"text\":\"drink water\",\"in_minutes\":15}");
        eq("remind uz", step("10 daqiqadan keyin onamga qo‘ng‘iroq qilishni eslat"), "set_reminder{\"text\":\"onamga qo'ng'iroq qilish\",\"in_minutes\":10}");
        eq("remind ru at", step("Напомни в 18:30 забрать посылку"), "set_reminder{\"text\":\"забрать посылку\",\"hour\":18,\"minute\":30}");
        // own timers and alarms: cancel and status in three languages
        for (String phrase : new String[]{"Отмени таймер", "Софи, выключи таймер", "Cancel the timer", "Stop the timer",
            "Taymerni o‘chir", "Taymerni bekor qil", "Таймерни ўчир"}) eq("timer cancel " + phrase, step(phrase), "cancel_timer{}");
        for (String phrase : new String[]{"Сколько осталось на таймере", "How much time is left", "Taymerda qancha vaqt qoldi"})
            eq("timer status " + phrase, step(phrase), "timer_status{}");
        eq("alarm cancel ru", step("Выключи будильник на 7:30"), "cancel_alarm{\"hour\":7,\"minute\":30}");
        eq("alarm cancel en", step("Turn off the alarm"), "cancel_alarm{}");
        eq("alarm cancel uz", step("Budilnikni o‘chir"), "cancel_alarm{}");
        eq("timer then cancel stays timer", step("Поставь таймер на 2 минуты"), "set_timer{\"seconds\":120}");
        // arithmetic
        eq("math ru", step("Сколько будет 25 умножить на 4"), "calculate{\"expression\":\"25*4\"}");
        eq("math ru words", step("Сколько будет два плюс два"), "calculate{\"expression\":\"2+2\"}");
        eq("math en", step("What is 12 plus 30"), "calculate{\"expression\":\"12+30\"}");
        eq("math uz", step("Beshni uchga ko‘paytir"), "calculate{\"expression\":\"5*3\"}");
    }

    private static void math() {
        eq("eval", SofiMath.format(SofiMath.evaluate("(12+3)*4-2^3"), java.util.Locale.ROOT), "52");
        eq("eval sqrt", SofiMath.format(SofiMath.evaluate("sqrt(16)+1.5"), java.util.Locale.US), "5.5");
        try { SofiMath.evaluate("2+"); yes("bad expression rejected", false); }
        catch (IllegalArgumentException expected) { yes("bad expression rejected", true); }
        yes("not math", SofiMath.spoken("Включи музыку") == null);
        eq("duration ru", SofiMath.duration(330, "ru"), "5 мин 30 с");
    }

    private static void replies() {
        for (String y : new String[]{"да", "Да, давай", "yes", "sure", "ha", "Ha, albatta", "Ҳа", "Mayli"}) yes("yes " + y, SofiReplies.yes(y));
        for (String n : new String[]{"нет", "отмена", "no", "cancel", "yo‘q", "kerak emas"}) yes("no " + n, SofiReplies.no(n));
        yes("not yes", !SofiReplies.yes("да включи музыку"));
        eq("small talk uz", SofiReplies.smallTalk("Salom Sofi", "uz"), "Salom! Qanday yordam beray?");
        eq("small talk ru", SofiReplies.smallTalk("Спасибо!", "ru"), "Пожалуйста!");
        yes("no small talk", SofiReplies.smallTalk("Включи музыку", "ru") == null);
        eq("reply lang ru", SofiAgent.replyLanguage(null, "Готово, громкость 40%.", "uz"), "ru");
        eq("reply lang uz", SofiAgent.replyLanguage(null, "Ovoz pasaytirildi va taymer qo‘yildi.", "ru"), "uz");
        eq("reply lang en", SofiAgent.replyLanguage(null, "Done, the timer is set.", "ru"), "en");
    }

    private static void memory() throws Exception {
        File file = new File("/data/local/tmp/sofi-memory-check.json");
        file.delete();
        SofiMemory memory = SofiMemory.at(file);
        yes("memory add", memory.add(SofiMemory.FACTS, "Любимый жанр — джаз"));
        yes("memory duplicate", memory.add(SofiMemory.FACTS, "любимый жанр — джаз"));
        yes("memory add 2", memory.add(SofiMemory.FACTS, "Sevimli rangim ko‘k"));
        eq("memory size", memory.list(SofiMemory.FACTS).size(), 2);
        yes("secret refused", !memory.add(SofiMemory.FACTS, "Мой пароль qwerty123"));
        yes("card refused", !memory.add(SofiMemory.NOTES, "карта 4111 1111 1111 1111"));
        eq("persisted", SofiMemory.at(file).list(SofiMemory.FACTS).size(), 2);
        eq("remove", memory.remove(SofiMemory.FACTS, "джаз").size(), 1);
        eq("after remove", SofiMemory.at(file).list(SofiMemory.FACTS).toString(), "[Sevimli rangim ko‘k]");
        yes("prompt facts", memory.promptFacts().contains("Sevimli"));
        eq("clear", memory.clear(SofiMemory.FACTS), 1);
        eq("cleared", SofiMemory.at(file).list(SofiMemory.FACTS).size(), 0);
        file.delete();
    }

    // ---- registry ----

    private static void registry() throws Exception {
        SofiTools.register(new SofiTool("test", "test_action", "Test action", SofiTool.Schema.object("n",
            SofiTool.Schema.integer("n", 0, 9), false), false, null, (c, a) -> {
            ACTIONS.incrementAndGet();
            return SofiToolResult.success("done", "Сделано " + a.optInt("n") + ".");
        }));
        SofiTools.register(new SofiTool("test", "test_unverified", "Unverifiable action", SofiTool.Schema.object(), false, null,
            (c, a) -> { ACTIONS.incrementAndGet(); return SofiToolResult.unverified("sent", "Отправлено без подтверждения."); }));
        SofiTools.register(new SofiTool("test", "test_fail", "Failing action", SofiTool.Schema.object(), false, null,
            (c, a) -> SofiToolResult.failed("broken", "Не получилось.")));
        SofiTools.register(new SofiTool("test", "test_confirm", "Dangerous action", SofiTool.Schema.object(), false,
            a -> SofiTool.Risk.CONFIRM, (c, a) -> { ACTIONS.incrementAndGet(); return SofiToolResult.success("deleted", "Удалено."); }));
        SofiTools.register(new SofiTool("test", "test_net", "Online-only", SofiTool.Schema.object(), true, null,
            (c, a) -> SofiToolResult.success("ok", "ok")));
        SofiToolContext offline = new SofiToolContext(null, null, "ru-RU", false, null);
        eq("unknown tool", SofiTools.execute(offline, "nope", null, false).code, "unknown_tool");
        eq("bad type", SofiTools.execute(offline, "test_action", new JSONObject().put("n", "x"), false).code, "invalid_arguments");
        eq("out of range", SofiTools.execute(offline, "test_action", new JSONObject().put("n", 12), false).code, "invalid_arguments");
        eq("unexpected arg", SofiTools.execute(offline, "test_action", new JSONObject().put("zzz", 1), false).code, "invalid_arguments");
        eq("enum check", SofiTools.validate(SofiTools.get("set_volume").parameters, new JSONObject().put("action", "louder")), "action not allowed");
        eq("network only", SofiTools.execute(offline, "test_net", null, false).code, "needs_internet");
        eq("confirm required", SofiTools.execute(offline, "test_confirm", null, false).status.name(), "REQUIRES_CONFIRMATION");
        eq("confirm runs", SofiTools.execute(offline, "test_confirm", null, true).status.name(), "SUCCESS");
        eq("forget all needs confirm", SofiTools.get("forget").risk(new JSONObject().put("all", true)).name(), "CONFIRM");
        eq("calc uz", SofiTools.execute(new SofiToolContext(null, null, "uz-UZ", false, null), "calculate",
            new JSONObject().put("expression", "25*4"), false).message, "Natija: 100.");
        yes("hidden offline", !names(SofiTools.available(false)).contains("web_search"));
        yes("shown online", names(SofiTools.available(true)).contains("web_search"));
        int count = 0;
        for (SofiTool tool : SofiTools.available(true)) {
            JSONObject schema = SofiTools.exportSchema(tool.parameters);
            yes("schema exported " + tool.name, !schema.toString().contains("minimum"));
            count++;
        }
        yes("tool count " + count, count >= 20);
    }

    private static List<String> names(List<SofiTool> tools) {
        List<String> names = new ArrayList<>();
        for (SofiTool tool : tools) names.add(tool.name);
        return names;
    }

    // ---- providers ----

    private static void providers() throws Exception {
        List<String> ranked = SofiGeminiLlm.rank(Arrays.asList("gemini-2.5-flash", "gemini-3.1-flash-lite", "gemini-3.1-flash",
            "gemini-3-pro", "gemini-3.1-flash-preview-11-2026", "gemini-2.5-flash-image", "gemini-2.0-flash"));
        eq("rank", ranked.toString(), "[gemini-3.1-flash, gemini-3.1-flash-lite, gemini-3.1-flash-preview-11-2026, gemini-2.5-flash]");
        eq("rank fallback", SofiGeminiLlm.rank(new ArrayList<>()).get(0), "gemini-2.5-flash");
        JSONObject response = new JSONObject("{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[" +
            "{\"thought\":true,\"text\":\"hidden\"},{\"functionCall\":{\"name\":\"set_volume\",\"args\":{\"action\":\"down\"}},\"thoughtSignature\":\"SIG\"}," +
            "{\"text\":\"Делаю.\"}]},\"finishReason\":\"STOP\"}]}");
        SofiLlm.Reply reply = SofiGeminiLlm.parse(response, "gemini-3.1-flash");
        eq("gemini call", reply.calls.get(0).name + reply.calls.get(0).args, "set_volume{\"action\":\"down\"}");
        eq("gemini text skips thought", reply.text, "Делаю.");
        yes("signature replayed", SofiGeminiLlm.content(SofiLlm.Message.model(reply)).toString().contains("SIG"));
        JSONObject toolTurn = SofiGeminiLlm.content(SofiLlm.Message.tool(reply.calls,
            Arrays.asList(SofiToolResult.success("ok", "Готово").toJson())));
        eq("function response", toolTurn.getJSONArray("parts").getJSONObject(0).getJSONObject("functionResponse").getString("name"), "set_volume");
        JSONObject openai = new JSONObject("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[" +
            "{\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"music\",\"arguments\":\"{\\\"action\\\":\\\"pause\\\"}\"}}]}}]}");
        SofiLlm.Reply groq = SofiOpenAiLlm.parse(openai, "openai/gpt-oss-120b");
        eq("openai call", groq.calls.get(0).id + groq.calls.get(0).name + groq.calls.get(0).args, "c1music{\"action\":\"pause\"}");
        eq("openai empty text", groq.text, "");
    }

    // ---- agent with a scripted model ----

    interface Step { SofiLlm.Reply next(List<SofiLlm.Message> messages) throws IOException, SofiLlm.ProviderException; }

    static final class Scripted extends SofiLlm {
        final List<Step> steps;
        int calls;
        Scripted(Step... steps) { this.steps = Arrays.asList(steps); }
        @Override public String name() { return "test"; }
        @Override public Reply complete(String system, List<Message> messages, List<SofiTool> tools) throws IOException, ProviderException {
            requests++;
            return steps.get(Math.min(calls++, steps.size() - 1)).next(messages);
        }
    }

    private static SofiLlm.Reply calls(SofiLlm.Call... calls) { return new SofiLlm.Reply("", Arrays.asList(calls), null, "test"); }
    private static SofiLlm.Reply text(String text) { return new SofiLlm.Reply(text, new ArrayList<>(), null, "test"); }
    private static SofiLlm.Call call(String name, String args) {
        try { return new SofiLlm.Call("", name, new JSONObject(args)); }
        catch (org.json.JSONException bad) { throw new IllegalArgumentException(bad); }
    }

    private static SofiAgent.Outcome run(String text, SofiLlm model, boolean online) {
        return SofiAgent.process(null, null, text, "ru-RU", false, model, online, () -> true);
    }

    private static void agent() throws Exception {
        // 1. multi-step request answered and fully verified in one reply: no extra model call
        ACTIONS.set(0);
        Scripted model = new Scripted(m -> new SofiLlm.Reply("Готово.", Arrays.asList(call("test_action", "{\"n\":1}"),
            call("test_action", "{\"n\":2}")), null, "test"));
        SofiAgent.Outcome outcome = run("сделай два действия", model, true);
        eq("multi actions", ACTIONS.get(), 2);
        eq("multi one model call", model.calls, 1);
        eq("multi summary", outcome.text, "Готово. Сделано 1. Сделано 2.");
        // 1b. action plus a question (live bug found on the tablet): the question must still be answered
        ACTIONS.set(0);
        model = new Scripted(m -> calls(call("test_action", "{\"n\":1}")), m -> text("Сделала громче. Столица Узбекистана — Ташкент."));
        outcome = run("сделай громче и скажи столицу Узбекистана", model, true);
        eq("action+question answered", outcome.text, "Сделала громче. Столица Узбекистана — Ташкент.");
        eq("action+question action once", ACTIONS.get(), 1);
        eq("action+question calls", model.calls, 2);
        // 1c. hallucinated action on a plain question (live bug: Groq lowered the volume) is refused
        model = new Scripted(m -> calls(call("set_volume", "{\"action\":\"set\",\"percent\":0}")), m -> text("Poytaxt — Toshkent."));
        outcome = run("O‘zbekiston poytaxti qaysi shahar?", model, true);
        eq("unrequested action refused", outcome.ledger.results.get(0).code, "not_requested");
        eq("unrequested then answer", outcome.text, "Poytaxt — Toshkent.");
        yes("hint ru volume", SofiAgent.requested("set_volume", "Сделай потише"));
        yes("hint uz volume", SofiAgent.requested("set_volume", "Ovozni pasaytir"));
        yes("hint en paraphrase", SofiAgent.requested("set_volume", "I can't hear anything"));
        yes("hint music uz", SofiAgent.requested("music", "Qo‘shiq qo‘y"));
        yes("no hint for question", !SofiAgent.requested("music", "Какая столица Узбекистана?"));
        yes("info tools always", SofiAgent.requested("web_search", "что угодно"));
        // quote rule: garbled speech still works when the model quotes the user's words (live bug: Uzbek timers refused)
        yes("garbled uz timer by quote", SofiAgent.requested("set_timer", "Sofi tamir qoy besh minutka", "tamir qoy besh minutka"));
        yes("garbled ru open by quote", SofiAgent.requested("open_screen", "Софи блу туз настрой", "блу туз настрой"));
        yes("hint uz timer typo", SofiAgent.requested("set_timer", "taymir qo'y 5 daqiqaga"));
        yes("history action refused", !SofiAgent.requested("set_volume", "Ozbekiston poytaxti qaysi shahar", "turn the volume up a little"));
        yes("no quote no hint refused", !SofiAgent.requested("set_volume", "Ozbekiston poytaxti qaysi shahar", ""));
        model = new Scripted(m -> calls(call("flashlight", "{\"on\":true,\"request_quote\":\"chiroqni yondir\"}")), m -> text("ok"));
        outcome = run("Sofi chiroqni yondir", model, true);
        yes("quoted call passes guard " + outcome.ledger.results.get(0).code, !outcome.ledger.results.get(0).code.equals("not_requested"));
        yes("quote stripped from args", !outcome.ledger.keys.get(0).contains("request_quote"));
        JSONObject declared = SofiTools.declare(SofiTools.get("set_timer"));
        yes("declaration asks quote", declared.getJSONArray("required").toString().contains("request_quote"));
        yes("info declaration plain", !SofiTools.declare(SofiTools.get("calculate")).toString().contains("request_quote"));
        // 2. partial success: model gets results and explains
        ACTIONS.set(0);
        model = new Scripted(m -> calls(call("test_action", "{\"n\":1}"), call("test_fail", "{}")),
            m -> text("Первое сделала, второе не получилось."));
        outcome = run("сделай и сломай", model, true);
        eq("partial text", outcome.text, "Первое сделала, второе не получилось.");
        eq("partial statuses", outcome.ledger.results.get(0).status + "/" + outcome.ledger.results.get(1).status, "SUCCESS/FAILED");
        eq("partial result sent to model", model.calls, 2);
        // 3. duplicate call is not executed twice
        ACTIONS.set(0);
        model = new Scripted(m -> calls(call("test_unverified", "{}")), m -> calls(call("test_unverified", "{}")), m -> text("Готово."));
        outcome = run("отправь", model, true);
        eq("no duplicate", ACTIONS.get(), 1);
        // 4. budget: never more than three model calls
        model = new Scripted(m -> calls(call("calculate", "{\"expression\":\"1+1\"}")),
            m -> calls(call("calculate", "{\"expression\":\"2+2\"}")), m -> calls(call("calculate", "{\"expression\":\"3+3\"}")),
            m -> text("never"));
        outcome = run("считай бесконечно", model, true);
        eq("budget", model.calls, SofiAgent.MAX_MODEL_CALLS);
        yes("budget answer", !outcome.text.equals("never"));
        // 5. connection lost after an action: finish locally without repeating it
        ACTIONS.set(0);
        model = new Scripted(m -> calls(call("calculate", "{\"expression\":\"2+2\"}")), m -> { throw new java.net.UnknownHostException("gone"); });
        outcome = run("Сколько будет 2 плюс 2 и расскажи анекдот", model, true);
        int calculations = 0;
        for (String tool : outcome.ledger.tools) if (tool.equals("calculate")) calculations++;
        eq("no repeat after network loss", calculations, 1);
        yes("network loss reported " + outcome.text, outcome.text.startsWith("Связь с облаком прервалась"));
        // 6. provider error before any action → existing chat path (keeps Gemini/Groq fallback)
        model = new Scripted(m -> { throw new SofiLlm.ProviderException(429, "quota"); });
        outcome = run("расскажи про Самарканд", model, true);
        yes("legacy on provider error", outcome.legacy);
        // 7. provider error after an action → honest partial answer
        ACTIONS.set(0);
        model = new Scripted(m -> calls(call("test_unverified", "{}")), m -> { throw new SofiLlm.ProviderException(500, "down"); });
        outcome = run("сделай что-то", model, true);
        yes("partial after provider error", !outcome.legacy && outcome.text.contains("часть действий уже выполнена"));
        eq("action kept once", ACTIONS.get(), 1);
        // 8. confirmation: nothing runs until the user agrees
        ACTIONS.set(0);
        model = new Scripted(m -> calls(call("test_confirm", "{}"), call("test_action", "{\"n\":3}")));
        outcome = run("удали всё и сделай", model, true);
        eq("confirm not executed", ACTIONS.get(), 0);
        yes("confirm pending", SofiAgent.hasPending());
        yes("confirm asked", outcome.text.startsWith("Подтверди"));
        eq("confirm one call", model.calls, 1);
        // 9. offline: unknown request is answered honestly, no model call
        model = new Scripted(m -> text("should not be called"));
        outcome = run("Какая погода завтра?", model, false);
        eq("offline no model", model.calls, 0);
        yes("offline message", outcome.text.startsWith("Для этого нужен интернет"));
        outcome = run("Сколько будет 2 плюс 2 и расскажи анекдот", model, false);
        yes("offline partial " + outcome.text, outcome.text.startsWith("Получается 4.") && outcome.text.contains("Без интернета не смогла понять"));
        // 10. simple commands need no cloud request
        model = new Scripted(m -> text("should not be called"));
        outcome = run("Сколько будет 25 умножить на 4", model, true);
        eq("local no model", model.calls, 0);
        eq("local answer", outcome.text, "Получается 100.");
        outcome = run("Привет, Софи", model, true);
        eq("small talk no model", model.calls, 0);
        // 11. invalid arguments from the model become FAILED, the model can correct itself
        model = new Scripted(m -> calls(call("test_action", "{\"n\":\"many\"}")), m -> calls(call("test_action", "{\"n\":4}")), m -> text("ok"));
        ACTIONS.set(0);
        outcome = run("исправься", model, true);
        eq("invalid then valid", outcome.ledger.results.get(0).code + "/" + ACTIONS.get(), "invalid_arguments/1");
        // 12. model chat answer without tools
        model = new Scripted(m -> text("Самарканд — древний город."));
        outcome = run("расскажи про Самарканд", model, true);
        eq("chat answer", outcome.text, "Самарканд — древний город.");
        yes("system prompt honest", SofiAgent.systemPrompt(null, "uz").contains("Uzbek") && SofiAgent.systemPrompt(null, "uz").contains("UNVERIFIED"));
    }

    // ---- speech engine choice (online hybrid) ----

    private static SofiGroqSpeech.Result whisper(String text, String language, double logprob, String detected) {
        return new SofiGroqSpeech.Result(text, language, logprob, 0.01, detected);
    }

    private static void voiceRouting() {
        eq("ru confident → whisper", SofiVoice.choose(whisper("Сделай потише", "ru", -0.25, "russian"), "", false), 0);
        eq("en confident → whisper", SofiVoice.choose(whisper("Turn it down", "en", -0.2, "english"), "tarn it daun", false), 2);
        eq("uz heard as kazakh → zipformer", SofiVoice.choose(whisper("Иншу аудыларға чызы", "", -0.5, "kazakh"),
            "inshootlarga chizish yoki qirib", false), 1);
        eq("uz heard as russian, weak → zipformer", SofiVoice.choose(whisper("Овозни пасайтир", "ru", -0.95, "russian"),
            "ovozni pasaytir", false), 1);
        eq("uz command words win over ru guess", SofiVoice.choose(whisper("Овоз ни пасай тир", "ru", -0.4, "russian"),
            "ovozni biroz pasaytir iltimos", false), 1);
        eq("cloud failed → zipformer", SofiVoice.choose(null, "soat necha", false), 1);
        eq("nothing → offline pipeline", SofiVoice.choose(null, "", false), -1);
        eq("silence → offline pipeline", SofiVoice.choose(new SofiGroqSpeech.Result("", "ru", -1, 0.9, "russian"), "", false), -1);
        eq("fixed ru", SofiVoice.choose(whisper("Включи музыку", "ru", -0.6, "russian"), "", true), 0);
        eq("fixed ru failed", SofiVoice.choose(null, "", true), -1);
    }

    // ---- helpers ----

    interface Section { void run() throws Exception; }

    // ---- 2.3.0: tolerant Uzbek commands and the voice check phrase list ----

    private static void uzbekCorrection() throws Exception {
        for (String[] phrase : SofiVoiceCheck.PHRASES)
            yes("voice check plans: " + phrase[1], plan(phrase[1]).complete());
        eq("known words untouched", SofiUzbekCommands.correct("besh daqiqaga taymer qo'y"), null);
        SofiUzbekCommands.Correction fix = SofiUzbekCommands.correct("besh daqiqaga taymar qo'y");
        eq("taymar fixed", fix == null ? null : fix.text, "besh daqiqaga taymer qo'y");
        yes("taymar strong", fix != null && fix.strong);
        eq("taymar plans", fix == null ? "none" : step(fix.text), "set_timer{\"seconds\":300}");
        fix = SofiUzbekCommands.correct("ovozni pasaytr");
        eq("pasaytr", fix == null ? null : fix.text, "ovozni pasaytir");
        fix = SofiUzbekCommands.correct("chiroqni o'chr");
        eq("o'chr", fix == null ? null : fix.text, "chiroqni o'chir");
        fix = SofiUzbekCommands.correct("bosh daqiqaga taymer qo'y");
        yes("bosh kept (not a command word)", fix == null);
        fix = SofiUzbekCommands.correct("beshh daqiqaga taymer qo'y");
        eq("alarm uz morning", step("Ertalab yettida budilnik qo'y"), "set_alarm{\"hour\":7,\"minute\":0}");
        eq("alarm uz evening half", step("Kechqurun sakkiz yarimda budilnik qo'y"), "set_alarm{\"hour\":20,\"minute\":30}");
        eq("alarm ru evening", step("Поставь будильник на семь вечера"), "set_alarm{\"hour\":19,\"minute\":0}");
        eq("alarm ru digits", step("Поставь будильник на 7:30"), "set_alarm{\"hour\":7,\"minute\":30}");
        eq("next uz", step("Keyingi qo'shiq"), "music{\"action\":\"next\"}");
        eq("time uz boldi", step("Soat necha bo'ldi"), "get_datetime{\"part\":\"time\"}");
        eq("timer without duration is not a step", step("beshh daqiqaga taymer qo'y"), "none");
        yes("timer without duration asks", SofiAgent.process(null, null, "taymer qo'y", "uz-UZ", false, null, false, () -> true).route
            .equals("local ask duration"));
        yes("number change is uncertain", fix != null && !fix.strong && fix.text.startsWith("besh "));
        fix = SofiUzbekCommands.correct("salom qalaysan");
        yes("chat not corrected into command", fix == null || !plan(fix.text).complete());
        // Agent: strong fix runs, uncertain fix asks and waits for yes
        // (no Android context here: the real set_timer fails, which is fine — only routing is checked)
        SofiAgent.Outcome outcome = SofiAgent.process(null, null, "besh daqiqaga taymar qo'y", "uz-UZ", false, null, false, () -> true);
        yes("agent strong fix route", outcome.route.startsWith("local fixed"));
        eq("agent strong fix ran", outcome.ledger.tools.toString(), "[set_timer]");
        outcome = SofiAgent.process(null, null, "beshh daqiqaga taymer qo'y", "uz-UZ", false, null, false, () -> true);
        yes("agent uncertain asks", outcome.route.startsWith("local ask") && outcome.text.contains("demoqchimisiz"));
        yes("agent uncertain did nothing", outcome.ledger.tools.isEmpty() && SofiAgent.hasPending());
    }

    private static java.util.List<Double> flat(double level, int n) {
        java.util.List<Double> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) out.add(level * (0.9 + 0.2 * (i % 5) / 4.0));
        return out;
    }

    private static void microphone() {
        eq("quiet speech gain capped", QuietSpeech.gain(500), 12.0);
        eq("normal speech gain", QuietSpeech.gain(6000), 2.0);
        eq("loud speech untouched", QuietSpeech.gain(20000), 1.0);
        eq("silence untouched", QuietSpeech.gain(20), 1.0);
        short[] wake = {300, -300, 150};
        QuietSpeech.boostWake(wake, 3);
        eq("wake keeps gentle 4x", (int) wake[0], 1200);
        yes("percentile", SofiMicSetup.percentile(java.util.Arrays.asList(1.0, 2.0, 3.0, 4.0, 5.0), 0.5) == 3.0);
        // decide() needs prefs; check the mapping through margins only
        yes("label high", SofiMicSetup.label(0.4).startsWith("высокая"));
        yes("label medium", SofiMicSetup.label(0.6).startsWith("средняя"));
        yes("label low", SofiMicSetup.label(1.0).startsWith("низкая"));
        double old = PhraseEndpoint.sensitivity;
        try {
            // a quiet phrase (RMS ~30) after silence is heard at high sensitivity and missed at low
            PhraseEndpoint.sensitivity = SofiMicSetup.HIGH;
            yes("quiet phrase heard (high)", heard(30));
            PhraseEndpoint.sensitivity = SofiMicSetup.LOW;
            yes("quiet phrase ignored (low)", !heard(30));
            PhraseEndpoint.sensitivity = SofiMicSetup.MEDIUM;
            yes("normal phrase heard (medium)", heard(400));
            yes("steady fan is not speech (medium)", !heard(-1));
        } finally { PhraseEndpoint.sensitivity = old; }
    }

    /** level > 0: 0.5 s silence, 0.8 s tone at that RMS, 2 s silence; level -1: 4 s steady noise at RMS 60. */
    private static boolean heard(double level) {
        PhraseEndpoint endpoint = new PhraseEndpoint(16000);
        java.util.Random random = new java.util.Random(3);
        short[] frame = new short[320];
        for (int f = 0; f < 200; f++) {
            double rms = level < 0 ? 60 : f >= 25 && f < 65 ? level : 4;
            for (int i = 0; i < frame.length; i++) frame[i] = (short) Math.round(random.nextGaussian() * rms);
            if (endpoint.addShorts(frame, 0, frame.length)) break;
        }
        return endpoint.hasSpeech();
    }

    private static void section(String name, Section section) {
        try { section.run(); }
        catch (Throwable crash) {
            failed++;
            System.out.println("CRASH in " + name + ": " + crash);
            for (StackTraceElement line : crash.getStackTrace()) if (line.getClassName().startsWith("dev.jarvis")) System.out.println("    at " + line);
        }
    }

    private static void eq(String name, Object actual, Object expected) {
        if (String.valueOf(actual).equals(String.valueOf(expected))) passed++;
        else { failed++; System.out.println("FAIL " + name + ": expected <" + expected + "> but was <" + actual + ">"); }
    }

    private static void yes(String name, boolean value) {
        if (value) passed++;
        else { failed++; System.out.println("FAIL " + name); }
    }
}
