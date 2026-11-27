package dev.jarvis;

import java.util.List;
import org.json.JSONObject;
import static dev.jarvis.SofiTool.Schema.*;

/** Tools for managing what Sofi remembers about the user, notes and reminders. */
final class SofiMemoryTools {
    private SofiMemoryTools() {}

    static void registerAll() {
        SofiTools.register(new SofiTool("memory", "remember",
            "Save a lasting fact or preference about the user (only when asked or clearly useful later; never secrets).",
            object("fact", string("Short fact in the user's language, e.g. 'Любимый жанр — джаз'"), true), false, null, SofiMemoryTools::remember));
        SofiTools.register(new SofiTool("memory", "recall", "List what Sofi remembers about the user.",
            object("query", string("Optional words to filter by"), false), false, null, SofiMemoryTools::recall));
        SofiTools.register(new SofiTool("memory", "forget", "Delete remembered facts that match a description, or all facts when all=true.",
            object("fact", string("Words of the fact to delete"), false, "all", bool("Delete everything"), false), false,
            args -> args.optBoolean("all") ? SofiTool.Risk.CONFIRM : SofiTool.Risk.SAFE, SofiMemoryTools::forget));
        SofiTools.register(new SofiTool("notes", "note_add", "Save a short note on the device.",
            object("text", string("Note text"), true), false, null, SofiMemoryTools::noteAdd));
        SofiTools.register(new SofiTool("notes", "note_list", "Read the saved notes and reminders.",
            object(), false, null, SofiMemoryTools::noteList));
        SofiTools.register(new SofiTool("notes", "note_delete", "Delete a note by number (from note_list), by words, or all notes.",
            object("index", integer("Note number", 1, 500), false, "text", string("Words of the note"), false,
                "all", bool("Delete every note"), false), false,
            args -> args.optBoolean("all") ? SofiTool.Risk.CONFIRM : SofiTool.Risk.SAFE, SofiMemoryTools::noteDelete));
    }

    private static SofiToolResult remember(SofiToolContext c, JSONObject a) throws Exception {
        String fact = a.getString("fact").trim();
        if (SofiMemory.sensitive(fact)) return SofiToolResult.failed("sensitive",
            c.t("Пароли, коды и номера карт я не запоминаю.", "I don't store passwords, codes or card numbers.",
                "Parol, kod va karta raqamlarini eslab qolmayman."));
        if (!SofiMemory.get(c.app).add(SofiMemory.FACTS, fact)) return SofiToolResult.failed("not_saved",
            c.t("Не получилось сохранить.", "I couldn't save that.", "Saqlab bo‘lmadi."));
        return SofiToolResult.success("saved", c.t("Запомнила: " + fact + ".", "Got it, I'll remember: " + fact + ".",
            "Eslab qoldim: " + fact + ".")).with("fact", fact);
    }

    private static SofiToolResult recall(SofiToolContext c, JSONObject a) {
        List<String> facts = SofiMemory.get(c.app).list(SofiMemory.FACTS);
        String query = a.optString("query").trim().toLowerCase(java.util.Locale.ROOT);
        if (!query.isEmpty()) facts.removeIf(fact -> !fact.toLowerCase(java.util.Locale.ROOT).contains(query));
        if (facts.isEmpty()) return SofiToolResult.success("empty", c.t("Я пока ничего о тебе не запомнила.",
            "I haven't remembered anything about you yet.", "Hozircha siz haqingizda hech narsa eslab qolmadim."));
        return SofiToolResult.success("ok", c.t("Я помню: ", "I remember: ", "Eslab qolganlarim: ") + SofiMemory.enumerate(facts) + ".")
            .with("facts", SofiMemory.json(facts));
    }

    private static SofiToolResult forget(SofiToolContext c, JSONObject a) throws Exception {
        SofiMemory memory = SofiMemory.get(c.app);
        if (a.optBoolean("all")) {
            int count = memory.clear(SofiMemory.FACTS);
            if (!memory.list(SofiMemory.FACTS).isEmpty()) return SofiToolResult.failed("not_cleared", c.t("Память не очистилась.",
                "Memory wasn't cleared.", "Xotira tozalanmadi."));
            return SofiToolResult.success("cleared", c.t("Забыла всё, что помнила о тебе.", "I've forgotten everything I knew about you.",
                "Siz haqingizdagi hamma narsani unutdim.")).with("count", count);
        }
        String fact = a.optString("fact").trim();
        if (fact.isEmpty()) return SofiToolResult.failed("missing_fact", c.t("Что именно забыть?", "What should I forget?", "Nimani unutay?"));
        List<String> removed = memory.remove(SofiMemory.FACTS, fact);
        if (removed.isEmpty()) return SofiToolResult.failed("not_found", c.t("Такого я не помню.", "I don't have that saved.", "Bunday narsa eslab qolinmagan."));
        return SofiToolResult.success("forgotten", c.t("Забыла: ", "Forgotten: ", "Unutdim: ") + String.join("; ", removed) + ".")
            .with("removed", SofiMemory.json(removed));
    }

    private static SofiToolResult noteAdd(SofiToolContext c, JSONObject a) throws Exception {
        String text = a.getString("text").trim();
        if (SofiMemory.sensitive(text)) return SofiToolResult.failed("sensitive",
            c.t("Пароли и номера карт в заметки не записываю.", "I don't put passwords or card numbers in notes.",
                "Parol va karta raqamlarini qaydlarga yozmayman."));
        if (!SofiMemory.get(c.app).add(SofiMemory.NOTES, text)) return SofiToolResult.failed("not_saved",
            c.t("Заметка не сохранилась.", "The note wasn't saved.", "Qayd saqlanmadi."));
        return SofiToolResult.success("saved", c.t("Записала.", "Note saved.", "Yozib qo‘ydim.")).with("text", text);
    }

    private static SofiToolResult noteList(SofiToolContext c, JSONObject a) {
        SofiMemory memory = SofiMemory.get(c.app);
        List<String> notes = memory.list(SofiMemory.NOTES);
        List<String> reminders = memory.list(SofiMemory.REMINDERS);
        if (notes.isEmpty() && reminders.isEmpty()) return SofiToolResult.success("empty",
            c.t("Заметок пока нет.", "There are no notes yet.", "Hozircha qaydlar yo‘q."));
        StringBuilder text = new StringBuilder();
        if (!notes.isEmpty()) text.append(c.t("Заметки: ", "Notes: ", "Qaydlar: ")).append(SofiMemory.enumerate(notes)).append(". ");
        if (!reminders.isEmpty()) text.append(c.t("Напоминания: ", "Reminders: ", "Eslatmalar: ")).append(SofiMemory.enumerate(reminders)).append('.');
        return SofiToolResult.success("ok", text.toString().trim()).with("notes", SofiMemory.json(notes))
            .with("reminders", SofiMemory.json(reminders));
    }

    private static SofiToolResult noteDelete(SofiToolContext c, JSONObject a) throws Exception {
        SofiMemory memory = SofiMemory.get(c.app);
        if (a.optBoolean("all")) {
            int count = memory.clear(SofiMemory.NOTES);
            return SofiToolResult.success("cleared", c.t("Все заметки удалены.", "All notes deleted.", "Barcha qaydlar o‘chirildi.")).with("count", count);
        }
        String removed = null;
        if (a.has("index")) removed = memory.removeAt(SofiMemory.NOTES, a.getInt("index"));
        else if (!a.optString("text").trim().isEmpty()) {
            List<String> matches = memory.remove(SofiMemory.NOTES, a.optString("text"));
            if (!matches.isEmpty()) removed = String.join("; ", matches);
        }
        if (removed == null) return SofiToolResult.failed("not_found", c.t("Такой заметки нет.", "There's no such note.", "Bunday qayd yo‘q."));
        return SofiToolResult.success("deleted", c.t("Удалила заметку: ", "Deleted the note: ", "Qayd o‘chirildi: ") + removed + ".");
    }
}
