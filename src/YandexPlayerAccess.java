package dev.jarvis;

import android.accessibilityservice.AccessibilityService;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class YandexPlayerAccess extends AccessibilityService {
    private static YandexPlayerAccess connected;

    static YandexPlayerAccess current() { return connected; }

    @Override protected void onServiceConnected() { connected = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() {
        if (connected == this) connected = null;
        super.onDestroy();
    }

    static final class Candidate {
        final String title;
        final String artist;
        final AccessibilityNodeInfo row;
        final int score;

        Candidate(String title, String artist, AccessibilityNodeInfo row, int score) {
            this.title = title;
            this.artist = artist;
            this.row = row;
            this.score = score;
        }

        String label() { return artist.isEmpty() ? title : title + " — " + artist; }
        boolean play() { return row.performAction(AccessibilityNodeInfo.ACTION_CLICK); }
    }

    List<Candidate> tracks(String visibleQuery, String trackQuery) {
        AccessibilityNodeInfo root = yandexRoot();
        Map<String, Candidate> tracks = new LinkedHashMap<>();
        if (root != null && findSearch(root, SofiLanguageEngine.normalize(visibleQuery), new int[]{340}) != null)
            scan(root, trackQuery, tracks, new int[]{450});
        return new ArrayList<>(tracks.values());
    }

    boolean replaceSearch(String currentQuery, String nextQuery) {
        AccessibilityNodeInfo root = yandexRoot();
        AccessibilityNodeInfo field = root == null ? null :
            findSearch(root, SofiLanguageEngine.normalize(currentQuery), new int[]{340});
        if (field == null || !field.isEditable()) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, nextQuery);
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    void selectTracks(String query) {
        AccessibilityNodeInfo root = yandexRoot();
        if (root != null && findSearch(root, SofiLanguageEngine.normalize(query), new int[]{340}) != null)
            click("треки|tracks|qo'shiqlar");
    }

    private AccessibilityNodeInfo yandexRoot() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        return root != null && YandexMusicController.PACKAGE.contentEquals(String.valueOf(root.getPackageName()))
            ? root : null;
    }

    private static void scan(AccessibilityNodeInfo node, String query, Map<String, Candidate> found, int[] budget) {
        if (budget[0]-- <= 0 || !node.isVisibleToUser()) return;
        if (node.isClickable() && node.isEnabled()) {
            List<String> labels = new ArrayList<>(3);
            if (trackLabels(node, labels, 4) && labels.size() >= 2 && labels.size() <= 3) {
                String title = labels.get(0);
                String artist = labels.get(1);
                int score = YandexMusicController.match(query, title, artist);
                if (score >= 60) {
                    Candidate candidate = new Candidate(title, artist, node, score);
                    found.putIfAbsent(SofiLanguageEngine.normalize(candidate.label()), candidate);
                }
            }
        }
        for (int i = 0; i < node.getChildCount() && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) scan(child, query, found, budget);
        }
    }

    private static AccessibilityNodeInfo findSearch(AccessibilityNodeInfo node, String query, int[] budget) {
        if (budget[0]-- <= 0 || !node.isVisibleToUser()) return null;
        if ("android.widget.EditText".contentEquals(node.getClassName()) && node.getText() != null &&
            query.equals(SofiLanguageEngine.normalize(node.getText().toString()))) return node;
        for (int i = 0; i < node.getChildCount() && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            AccessibilityNodeInfo field = findSearch(child, query, budget);
            if (field != null) return field;
        }
        return null;
    }

    private static boolean trackLabels(AccessibilityNodeInfo node, List<String> labels, int depth) {
        if (depth < 0 || node.getChildCount() > 10 || labels.size() > 3) return false;
        String description = SofiLanguageEngine.normalize(String.valueOf(node.getContentDescription()));
        boolean marked = description.matches("трек|track|song|песня|qo'shiq");
        if (node.getText() != null && node.getText().length() > 0 &&
            "android.widget.TextView".contentEquals(node.getClassName())) labels.add(node.getText().toString());
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) marked |= trackLabels(child, labels, depth - 1);
        }
        return marked;
    }

    boolean click(String pattern) {
        AccessibilityNodeInfo root = yandexRoot();
        if (root == null) return false;
        List<AccessibilityNodeInfo> matches = new ArrayList<>(2);
        collect(root, pattern, null, matches, new int[]{400});
        return matches.size() == 1 && matches.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    boolean shows(String pattern) {
        AccessibilityNodeInfo root = yandexRoot();
        if (root == null) return false;
        List<AccessibilityNodeInfo> matches = new ArrayList<>(2);
        collect(root, pattern, root, matches, new int[]{400});
        return !matches.isEmpty();
    }

    private static void collect(AccessibilityNodeInfo node, String pattern, AccessibilityNodeInfo parent,
                                List<AccessibilityNodeInfo> matches, int[] budget) {
        if (budget[0]-- <= 0 || !node.isVisibleToUser() || matches.size() > 1) return;
        AccessibilityNodeInfo click = node.isClickable() && node.isEnabled() ? node : parent;
        String text = SofiLanguageEngine.normalize(String.valueOf(node.getText()));
        String description = SofiLanguageEngine.normalize(String.valueOf(node.getContentDescription()));
        if (click != null && (text.matches(pattern) || description.matches(pattern)) && !matches.contains(click))
            matches.add(click);
        for (int i = 0; i < node.getChildCount() && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collect(child, pattern, click, matches, budget);
        }
    }
}
