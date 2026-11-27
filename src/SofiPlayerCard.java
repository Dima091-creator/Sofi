package dev.jarvis;

import android.app.Activity;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;

final class SofiPlayerCard extends LinearLayout {
    private final Activity page;
    private final SofiSkin skin;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final boolean full;
    private final TextView header, title, sub, time, feedback;
    private final Button previous, play, next, like;
    private final SeekBar position;
    private final ImageView cover;
    private MediaController session;
    private MediaSessionManager manager;
    private boolean touching, subscribed;
    private final java.util.function.Consumer<Boolean> playback;
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = controllers -> connect();
    private final MediaController.Callback events = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { refresh(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { refresh(); }
        @Override public void onSessionDestroyed() { connect(); }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (session == null || !isShown() || getWindowVisibility() != VISIBLE) return;
            PlaybackState state = session.getPlaybackState();
            showPosition(state);
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) main.postDelayed(this, 1000);
        }
    };

    SofiPlayerCard(Activity page, SofiSkin skin, boolean full, java.util.function.Consumer<Boolean> playback) {
        super(page);
        this.page = page;
        this.skin = skin;
        this.full = full;
        this.playback = playback;
        setOrientation(VERTICAL);
        setBackground(SofiInk.panel(page, skin, false));
        int pad = SofiDashboard.dp(page, full ? 24 : 14);
        setPadding(pad, pad, pad, pad);

        header = SofiDashboard.text(page, "Яндекс Музыка", 0, skin.ink, false);
        SofiInk.title(header, page, full ? 20 : 15);
        addView(header);
        LinearLayout info = SofiDashboard.row(page);
        info.setGravity(android.view.Gravity.CENTER_VERTICAL);
        cover = new ImageView(page);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(SofiInk.panel(page, skin, true));
        cover.setClipToOutline(true);
        int size = SofiDashboard.dp(page, full ? 168 : 64);
        info.addView(cover, new LayoutParams(size, size));
        LinearLayout caption = SofiDashboard.column(page);
        LayoutParams prose = new LayoutParams(0, -2, 1);
        prose.leftMargin = SofiDashboard.dp(page, 12);
        info.addView(caption, prose);
        title = SofiDashboard.text(page, "", 0, skin.ink, false);
        SofiInk.title(title, page, full ? 26 : 16);
        title.setLineSpacing(0, 1.1f);
        title.setMaxLines(2);
        caption.addView(title);
        sub = SofiDashboard.text(page, "", full ? 16 : 13, skin.muted, false);
        caption.addView(sub);
        LayoutParams infoParams = new LayoutParams(-1, -2);
        infoParams.topMargin = SofiDashboard.dp(page, full ? 18 : 10);
        addView(info, infoParams);

        position = new SeekBar(page);
        position.setMax(1000);
        position.setThumbTintList(android.content.res.ColorStateList.valueOf(skin.accent));
        position.setProgressTintList(android.content.res.ColorStateList.valueOf(skin.accent));
        position.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(SofiInk.alpha(skin.ink, .3f)));
        position.setContentDescription("Позиция трека");
        addView(position, new LayoutParams(-1, SofiDashboard.dp(page, 34)));
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { touching = true; }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {
                touching = false;
                if (session != null) run(SofiLanguageEngine.Action.SEEK, "",
                    (int)(YandexMusicController.duration(session) * bar.getProgress() / 1000000L));
            }
        });
        time = SofiDashboard.text(page, "", 12, skin.muted, false);
        addView(time);
        LinearLayout transport = SofiDashboard.row(page);
        transport.setGravity(android.view.Gravity.CENTER);
        previous = icon(SofiInk.Glyph.PREVIOUS, "Предыдущий трек", () -> run(SofiLanguageEngine.Action.PREVIOUS, "", 0));
        play = icon(SofiInk.Glyph.PLAY, "Воспроизвести", () -> {
            PlaybackState state = session == null ? null : session.getPlaybackState();
            run(state != null && state.getState() == PlaybackState.STATE_PLAYING ?
                SofiLanguageEngine.Action.PAUSE : SofiLanguageEngine.Action.PLAY, "", 0);
        });
        next = icon(SofiInk.Glyph.NEXT, "Следующий трек", () -> run(SofiLanguageEngine.Action.NEXT, "", 0));
        like = icon(SofiInk.Glyph.HEART, "Лайк", () -> run(isLiked(session) ? SofiLanguageEngine.Action.UNLIKE : SofiLanguageEngine.Action.LIKE, "", 0));
        for (Button control : new Button[]{previous, play, next, like}) {
            LayoutParams params = new LayoutParams(0, SofiDashboard.dp(page, 56), 1);
            params.setMargins(SofiDashboard.dp(page, 4), SofiDashboard.dp(page, 6), SofiDashboard.dp(page, 4), 0);
            transport.addView(control, params);
        }
        addView(transport);
        feedback = SofiDashboard.text(page, "", 13, skin.muted, false);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setVisibility(GONE);
        addView(feedback);

        if (full) {
            EditText search = new EditText(page);
            search.setTextColor(skin.ink);
            search.setHintTextColor(skin.muted);
            search.setHint("Название и исполнитель");
            search.setSingleLine(true);
            search.setTextSize(17);
            search.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            LinearLayout find = SofiDashboard.row(page);
            find.setGravity(android.view.Gravity.CENTER_VERTICAL);
            find.setBackground(SofiInk.panel(page, skin, false));
            find.setPadding(SofiDashboard.dp(page, 14), SofiDashboard.dp(page, 4), SofiDashboard.dp(page, 6), SofiDashboard.dp(page, 4));
            find.addView(search, new LayoutParams(0, -2, 1));
            Button go = button("Найти и включить", "", () -> {
                String query = search.getText().toString().trim();
                if (query.length() > 0 && query.length() <= 160) run(SofiLanguageEngine.Action.TRACK, query, 0);
            });
            SofiInk.button(go, skin, true);
            find.addView(go, new LayoutParams(-2, SofiDashboard.dp(page, 56)));
            LayoutParams findParams = new LayoutParams(-1, -2);
            findParams.topMargin = SofiDashboard.dp(page, 22);
            addView(find, findParams);
            LinearLayout quick = SofiDashboard.row(page);
            for (Button item : new Button[]{button("Моя волна", "", () -> run(SofiLanguageEngine.Action.WAVE, "", 0)),
                button("Случайный трек", "", () -> run(SofiLanguageEngine.Action.RANDOM, "", 0))}) {
                LayoutParams params = new LayoutParams(0, SofiDashboard.dp(page, 56), 1);
                params.setMargins(0, SofiDashboard.dp(page, 12), SofiDashboard.dp(page, 10), 0);
                quick.addView(item, params);
            }
            addView(quick, new LayoutParams(-1, -2));
            AudioManager audio = page.getSystemService(AudioManager.class);
            if (audio != null && !audio.isVolumeFixed()) {
                addView(SofiDashboard.text(page, "Громкость", 14, skin.ink, false));
                SeekBar volume = new SeekBar(page);
                volume.setContentDescription("Громкость мультимедиа");
                volume.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
                volume.setProgressTintList(android.content.res.ColorStateList.valueOf(skin.accent));
                volume.setThumbTintList(android.content.res.ColorStateList.valueOf(skin.accent));
                volume.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(SofiInk.alpha(skin.ink, .3f)));
                volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onStartTrackingTouch(SeekBar bar) {}
                    @Override public void onStopTrackingTouch(SeekBar bar) {}
                    @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                        if (user) audio.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
                    }
                });
                addView(volume);
            }
        }
        refresh();
    }

    private Button icon(SofiInk.Glyph glyph, String description, Runnable click) {
        Button button = button("", description, click);
        glyph(button, glyph, glyph == SofiInk.Glyph.PLAY);
        return button;
    }

    /** Puts a drawn icon in the middle of a transport button; play/pause is the filled primary control. */
    private void glyph(Button button, SofiInk.Glyph glyph, boolean primary) {
        SofiInk.button(button, skin, primary);
        android.graphics.drawable.Drawable icon = SofiInk.glyph(page, glyph, primary ? skin.bg : skin.ink, 26);
        int size = SofiDashboard.dp(page, 26);
        icon.setBounds(0, 0, size, size);
        button.setCompoundDrawables(icon, null, null, null);
        button.setPadding(0, 0, 0, 0);
        button.setGravity(android.view.Gravity.CENTER);
        button.post(() -> {
            int side = Math.max(0, (button.getWidth() - size) / 2);
            button.setPadding(side, 0, 0, 0);
        });
    }

    private Button button(String label, String description, Runnable click) {
        Button button = SofiDashboard.button(page, skin, label, false);
        if (!description.isEmpty()) button.setContentDescription(description);
        button.setOnClickListener(view -> click.run());
        return button;
    }

    private void run(SofiLanguageEngine.Action action, String name, int number) {
        YandexMusicController.execute(page, new SofiLanguageEngine.Command(action, name, number, 1, ""),
            result -> {
                feedback.setText(result);
                feedback.setVisibility(VISIBLE);
                refresh();
            });
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getWindowVisibility() == VISIBLE) subscribe();
    }

    @Override protected void onDetachedFromWindow() { disconnect(); super.onDetachedFromWindow(); }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (main == null || !isAttachedToWindow()) return;
        if (visibility == VISIBLE) subscribe(); else disconnect();
    }

    private void subscribe() {
        if (subscribed) return;
        subscribed = true;
        manager = page.getSystemService(MediaSessionManager.class);
        if (manager != null) try {
            manager.addOnActiveSessionsChangedListener(sessions,
                new ComponentName(page, "dev.jarvis.MusicAccess"), main);
        } catch (SecurityException noAccess) {
            manager = null;
        }
        connect();
    }

    private void disconnect() {
        if (manager != null) manager.removeOnActiveSessionsChangedListener(sessions);
        manager = null;
        subscribed = false;
        if (session != null) session.unregisterCallback(events);
        session = null;
        main.removeCallbacks(tick);
        cover.setImageDrawable(null);
    }

    private void connect() {
        MediaController candidate = YandexMusicController.player(page);
        if (session != null && candidate != null && session.getSessionToken().equals(candidate.getSessionToken())) {
            refresh();
            return;
        }
        if (session != null) session.unregisterCallback(events);
        session = candidate;
        if (session != null) session.registerCallback(events, main);
        refresh();
    }

    private void refresh() {
        if (title == null || time == null) return;
        MediaMetadata metadata = session == null ? null : session.getMetadata();
        PlaybackState state = session == null ? null : session.getPlaybackState();
        title.setText(metadata == null || metadata.getString(MediaMetadata.METADATA_KEY_TITLE) == null ?
            "Нет активного трека" : metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
        sub.setText(metadata == null ? "Открой Яндекс Музыку или начни поиск" : metadata.getString(MediaMetadata.METADATA_KEY_ARTIST));
        Bitmap bitmap = metadata == null ? null : metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bitmap == null && metadata != null) bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
        cover.setImageBitmap(bitmap);
        cover.setContentDescription(bitmap == null ? null : "Обложка трека");
        long actions = state == null ? 0 : state.getActions();
        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        if (!full) header.setText(playing ? "Сейчас играет" : "Яндекс Музыка");
        glyph(play, playing ? SofiInk.Glyph.PAUSE : SofiInk.Glyph.PLAY, true);
        play.setContentDescription(playing ? "Пауза" : "Воспроизвести");
        previous.setEnabled((actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0);
        next.setEnabled((actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0);
        position.setEnabled((actions & PlaybackState.ACTION_SEEK_TO) != 0);
        like.setEnabled(state != null && state.getCustomActions().stream().anyMatch(item ->
            SofiLanguageEngine.normalize(item.getName().toString()).matches("(?:нравится|like) .*")));
        glyph(like, isLiked(session) ? SofiInk.Glyph.HEART_FULL : SofiInk.Glyph.HEART, false);
        playback.accept(playing);
        showPosition(state);
        main.removeCallbacks(tick);
        if (playing && isAttachedToWindow() && getWindowVisibility() == VISIBLE) main.postDelayed(tick, 1000);
    }

    private static boolean isLiked(MediaController session) {
        PlaybackState state = session == null ? null : session.getPlaybackState();
        return state != null && state.getCustomActions().stream().anyMatch(action ->
            SofiLanguageEngine.normalize(action.getName().toString()).matches("нравится выбран[оа]?|like selected"));
    }

    private void showPosition(PlaybackState state) {
        long duration = session == null ? 0 : YandexMusicController.duration(session);
        long progress = Math.min(duration, YandexMusicController.position(state));
        if (!touching) position.setProgress(duration > 0 ? (int)(progress * 1000 / duration) : 0);
        time.setText(duration > 0 ? format(progress) + "  /  " + format(duration) : "—");
    }

    private static String format(long ms) {
        long seconds = Math.max(0, ms) / 1000;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
