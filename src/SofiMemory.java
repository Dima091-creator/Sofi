package dev.jarvis;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Private on-device long-term memory: facts about the user, notes and reminders. */
final class SofiMemory {
    static final String FACTS = "facts", NOTES = "notes", REMINDERS = "reminders";
    private static final int LIMIT = 200;
    private static SofiMemory instance;
    private final File file;
    private JSONObject data;

    private SofiMemory(File file) {
        this.file = file;
        this.data = read(file);
    }

    static synchronized SofiMemory get(Context context) {
        if (instance == null) instance = new SofiMemory(new File(context.getApplicationContext().getFilesDir(), "sofi_memory.json"));
        return instance;
    }

    /** For tests: an isolated store in a given file. */
    static SofiMemory at(File file) { return new SofiMemory(file); }

    private static JSONObject read(File file) {
        try {
            if (file.isFile() && file.length() < 2_000_000)
                return new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (Exception damaged) {
            android.util.Log.w("SofiMemory", "Memory file unreadable, starting empty", damaged);
        }
        return new JSONObject();
    }

    private void write() throws java.io.IOException {
        File temporary = new File(file.getPath() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(data.toString().getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        }
        if (!temporary.renameTo(file)) throw new java.io.IOException("Memory file not replaced");
    }

    /** Refuses secrets such as passwords, card numbers and one-time codes. */
    static boolean sensitive(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return t.matches("(?s).*(?:парол|password|passcode|parol|pin ?код|pin code|cvv|cvc|код из смс|sms code|tasdiqlash kodi|секретн|secret key|api key|ключ api).*")
            || t.replaceAll("[ -]", "").matches("(?s).*\\d{12,}.*");
    }

    synchronized List<String> list(String kind) {
        List<String> result = new ArrayList<>();
        JSONArray items = data.optJSONArray(kind);
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null) result.add(item.optString("text"));
        }
        return result;
    }

    /** Adds an item unless an equal one exists; returns false for secrets. Verifies by reading the file back. */
    synchronized boolean add(String kind, String text) throws Exception {
        String value = text.trim();
        if (value.isEmpty() || value.length() > 400 || sensitive(value)) return false;
        JSONArray items = data.optJSONArray(kind);
        if (items == null) data.put(kind, items = new JSONArray());
        for (int i = 0; i < items.length(); i++) {
            String existing = items.optJSONObject(i).optString("text");
            if (value.equalsIgnoreCase(existing)) return verify(kind, existing);
        }
        items.put(new JSONObject().put("text", value).put("time", System.currentTimeMillis()));
        while (items.length() > LIMIT) items.remove(0);
        write();
        return verify(kind, value);
    }

    private boolean verify(String kind, String value) {
        JSONArray stored = read(file).optJSONArray(kind);
        if (stored == null) return false;
        for (int i = 0; i < stored.length(); i++) if (value.equals(stored.optJSONObject(i).optString("text"))) return true;
        return false;
    }

    /** Removes the items that contain every word of the query; returns the removed texts. */
    synchronized List<String> remove(String kind, String query) throws Exception {
        List<String> removed = new ArrayList<>();
        JSONArray items = data.optJSONArray(kind);
        if (items == null) return removed;
        String[] words = key(query).split(" ");
        JSONArray kept = new JSONArray();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            String text = item.optString("text");
            boolean match = !query.trim().isEmpty();
            for (String word : words) if (word.length() > 1 && !key(text).contains(word)) match = false;
            if (match) removed.add(text); else kept.put(item);
        }
        if (!removed.isEmpty()) { data.put(kind, kept); write(); }
        return removed;
    }

    synchronized String removeAt(String kind, int index) throws Exception {
        JSONArray items = data.optJSONArray(kind);
        if (items == null || index < 1 || index > items.length()) return null;
        String text = items.optJSONObject(index - 1).optString("text");
        items.remove(index - 1);
        write();
        return text;
    }

    synchronized int clear(String kind) throws Exception {
        JSONArray items = data.optJSONArray(kind);
        int count = items == null ? 0 : items.length();
        data.remove(kind);
        write();
        return count;
    }

    void addReminder(String text, int hour, int minute) {
        try { add(REMINDERS, String.format(Locale.ROOT, "%02d:%02d %s", hour, minute, text)); }
        catch (Exception ignored) { /* the alarm itself is already set */ }
    }

    /** Facts for the model prompt, newest last, limited in size. */
    synchronized String promptFacts() {
        List<String> facts = list(FACTS);
        StringBuilder text = new StringBuilder();
        for (int i = Math.max(0, facts.size() - 40); i < facts.size(); i++) {
            if (text.length() + facts.get(i).length() > 3000) break;
            text.append("- ").append(facts.get(i)).append('\n');
        }
        return text.toString();
    }

    private static String key(String text) {
        return DeviceCommand.uzbekLatin(SofiLanguageEngine.normalize(text)).replace("'", "");
    }

    static JSONArray json(List<String> items) {
        JSONArray array = new JSONArray();
        for (String item : items) array.put(item);
        return array;
    }

    static String enumerate(List<String> items) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < items.size(); i++) text.append(i == 0 ? "" : "; ").append(i + 1).append(". ").append(items.get(i));
        return text.toString();
    }
}
