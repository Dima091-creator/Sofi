package dev.jarvis;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;

public final class SofiConversationStore {
    private static final String TURNS = "turns";

    private SofiConversationStore() {}

    public static String[][] load(Context context) {
        return decode(preferences(context).getString(TURNS, ""));
    }

    public static void save(Context context, String[][] turns) {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (turns.length == 0) editor.remove(TURNS);
        else editor.putString(TURNS, encode(turns));
        editor.apply();
    }

    static String encode(String[][] turns) {
        JSONArray data = new JSONArray();
        for (String[] turn : turns) data.put(new JSONArray().put(turn[0]).put(turn[1]));
        return data.toString();
    }

    static String[][] decode(String stored) {
        if (stored.isEmpty() || stored.length() > 150000) return new String[0][];
        try {
            JSONArray data = new JSONArray(stored);
            if (data.length() > 6) return new String[0][];
            String[][] turns = new String[data.length()][2];
            int size = 0;
            for (int i = 0; i < data.length(); i++) {
                JSONArray turn = data.getJSONArray(i);
                turns[i][0] = turn.getString(0);
                turns[i][1] = turn.getString(1);
                size += turns[i][0].length() + turns[i][1].length();
            }
            return size <= 24000 ? turns : new String[0][];
        } catch (JSONException invalid) {
            return new String[0][];
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("sofi_conversation", Context.MODE_PRIVATE);
    }
}
