package dev.jarvis;

import android.content.Context;
import android.media.AudioManager;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.vosk.Recognizer;
import org.vosk.Model;
import java.io.IOException;

public final class WakePhrases {
    private static final Set<String> PHRASES;
    private static final double[] QUIET_CONFIDENCE = {0.79, 0.60, 0.42};
    private static final double[] MUSIC_NAME_CONFIDENCE = {0.97, 0.93, 0.85};
    private static final double[] MUSIC_ADDRESS_CONFIDENCE = {0.89, 0.71, 0.63};
    static {
        Set<String> phrases = new LinkedHashSet<>();
        Collections.addAll(phrases, "софи", "софии", "софия", "эй софи", "привет софи",
            "привет софия", "хей софи", "салом софи", "салам софи");
        PHRASES = Collections.unmodifiableSet(phrases);
    }

    private WakePhrases() {}

    public static Set<String> names() {
        return PHRASES;
    }

    public static String grammar() {
        return new JSONArray(PHRASES).put("[unk]").toString();
    }

    public static Recognizer recognizer(Model model, float rate) throws IOException {
        Recognizer recognizer = new Recognizer(model, rate, grammar()) {
            @Override public boolean acceptWaveForm(short[] samples, int length) {
                QuietSpeech.boostWake(samples, length);
                return super.acceptWaveForm(samples, length);
            }
        };
        configure(recognizer);
        return recognizer;
    }

    public static void configure(Recognizer recognizer) {
        recognizer.setWords(true);
        recognizer.setEndpointerMode(Recognizer.EndpointerMode.SHORT);
    }

    public static boolean accept(Context context, String json, String field) {
        if (!"text".equals(field)) return false;
        int sensitivity = SofiAssistantSettings.prefs(context).getInt("wakeSensitivity", 1);
        AudioManager audio = context.getSystemService(AudioManager.class);
        return matches(json, sensitivity, audio != null && audio.isMusicActive());
    }

    static boolean matches(String json, int sensitivity, boolean music) {
        try {
            JSONObject result = new JSONObject(json);
            String phrase = result.optString("text").trim();
            JSONArray evidence = result.optJSONArray("result");
            if (evidence == null) return false;
            int count = evidence.length();
            if ("эй софи эй".equals(phrase) && count == 3 && shortTrailingParticle(evidence.getJSONObject(2))) {
                phrase = "эй софи";
                count--;
            }
            if (!PHRASES.contains(phrase) || count != phrase.split(" ").length) return false;
            int level = Math.max(0, Math.min(2, sensitivity));
            boolean nameOnly = count == 1;
            double threshold = music ? (nameOnly ? MUSIC_NAME_CONFIDENCE : MUSIC_ADDRESS_CONFIDENCE)[level]
                : QUIET_CONFIDENCE[level];
            double confidence = 0;
            for (int i = 0; i < count; i++) {
                JSONObject word = evidence.getJSONObject(i);
                double score = word.optDouble("conf", -1);
                boolean name = i == count - 1;
                if (!(score >= (name ? threshold : Math.max(0.35, threshold - 0.22)) && score <= 1)) return false;
                confidence += score;
            }
            if (confidence / count < threshold) return false;
            double length = evidence.getJSONObject(count - 1).optDouble("end", Double.NaN) -
                evidence.getJSONObject(0).optDouble("start", Double.NaN);
            double minimum = music ? (nameOnly ? 0.26 : 0.30) : (nameOnly ? 0.15 : 0.20);
            return length + 0.000001 >= minimum && length <= 2.2;
        } catch (JSONException invalid) {
            return false;
        }
    }

    private static boolean shortTrailingParticle(JSONObject word) {
        double duration = word.optDouble("end", Double.NaN) - word.optDouble("start", Double.NaN);
        double confidence = word.optDouble("conf", 1);
        return "эй".equals(word.optString("word")) && duration > 0 && duration <= 0.18 &&
            confidence >= 0 && confidence < 0.72;
    }
}
