package dev.jarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Sofi's tablet shell as a manga page: a navigation rail, Sofi's panel with state effects drawn behind her, and the
 * balloon her words sit in. State is told by balloon shape and lettering so it reads across the room without sound.
 */
public final class SofiDashboard extends LinearLayout implements SofiEvents.Listener {
    public interface Actions {
        void sendDashboardCommand(String command);
        void stopAssistant();
        void repeatAnswer();
        String[] readConversation();
        void clearConversation();
        void refreshDashboard();
    }

    private static final String TAG = "sofi.dashboard";
    private static final String[] NAV = {"Sofi", "Диалог", "Музыка", "Настройки"};
    private static final SofiInk.Glyph[] ICONS = {SofiInk.Glyph.SOFI, SofiInk.Glyph.DIALOG, SofiInk.Glyph.MUSIC, SofiInk.Glyph.SETTINGS};
    private static String lastQuestion = "";

    private final Activity page;
    private final Actions actions;
    private final SofiSkin skin;
    private final boolean wide;
    private final Button microphone, settings, send;
    private final EditText input;
    private final TextView status;
    private final ProgressBar progress;
    private final LinearLayout rail, scene, composer;
    private final ScrollView chat;
    private final View[] tabs = new View[NAV.length];
    private TextView clock, network;
    private TextView stateWord, balloon, question;
    private SofiStage.Effects effects;
    private SofiMascot mascot;
    private SofiMascot.State phase = SofiMascot.State.IDLE;
    private boolean acting, musicPlaying;
    private int tab;

    SofiDashboard(Activity page, Button settings, Button microphone, Button send, EditText input, TextView status,
                  ProgressBar progress, ScrollView chat) {
        super(page);
        this.page = page;
        this.actions = (Actions)page;
        this.skin = SofiSkin.current(page);
        this.wide = getResources().getConfiguration().screenWidthDp >= 820;
        this.settings = settings;
        this.microphone = microphone;
        this.send = send;
        this.input = input;
        this.status = status;
        this.progress = progress;
        this.chat = chat;
        setTag(TAG);
        setOrientation(wide ? HORIZONTAL : VERTICAL);
        setBackgroundColor(skin.bg);
        setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() |
                WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        page.getWindow().setStatusBarColor(skin.bg);
        page.getWindow().setNavigationBarColor(skin.bg);
        if (skin.light) page.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        rail = wide ? column(page) : row(page);
        rail.setGravity(wide ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
        rail.setPadding(dp(page, 8), dp(page, 18), dp(page, 8), dp(page, 14));
        for (int i = 0; i < NAV.length; i++) {
            final int index = i;
            View item = railItem(i);
            tabs[i] = item;
            item.setOnClickListener(view -> {
                if (index == 3) this.settings.performClick();
                else show(index);
            });
            LayoutParams params = wide ? new LayoutParams(dp(page, 88), dp(page, 76)) : new LayoutParams(0, dp(page, 68), 1);
            params.bottomMargin = wide ? dp(page, 6) : 0;
            rail.addView(item, params);
        }
        if (wide) {
            View spacer = new View(page);
            rail.addView(spacer, new LayoutParams(1, 0, 1));
            clock = text(page, "", 22, skin.ink, false);
            SofiInk.title(clock, page, 22);
            clock.setGravity(Gravity.CENTER);
            rail.addView(clock, new LayoutParams(-1, -2));
            network = text(page, "", 12, SofiInk.RED, true);
            network.setGravity(Gravity.CENTER);
            rail.addView(network, new LayoutParams(-1, -2));
        }
        scene = column(page);
        int gutter = dp(page, wide ? 20 : 12);
        scene.setPadding(wide ? 0 : gutter, gutter, gutter, gutter);
        if (wide) {
            addView(rail, new LayoutParams(dp(page, 104), -1));
            addView(scene, new LayoutParams(0, -1, 1));
        } else {
            addView(scene, new LayoutParams(-1, 0, 1));
            addView(rail, new LayoutParams(-1, -2));
        }

        composer = row(page);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(page, 14), dp(page, 4), dp(page, 6), dp(page, 4));
        composer.setBackground(SofiInk.panel(page, skin, false));
        input.setTextColor(skin.ink);
        input.setHintTextColor(skin.muted);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setTextSize(17);
        input.setHint("Написать Sofi…");
        composer.addView(input, new LayoutParams(0, -2, 1));
        send.setText("");
        send.setContentDescription("Отправить");
        SofiInk.button(send, skin, true);
        send.setPadding(0, 0, 0, 0);
        send.setForeground(centered(SofiInk.glyph(page, SofiInk.Glyph.SEND, skin.bg, 24)));
        composer.addView(send, new LayoutParams(dp(page, 56), dp(page, 56)));
        show(0);
    }

    // ---- navigation rail ----

    private View railItem(int index) {
        LinearLayout item = column(page);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(NAV[index]);
        item.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(SofiInk.alpha(skin.ink, .15f)), null,
            new GradientDrawable() {{ setColor(Color.BLACK); setCornerRadius(dp(page, 12)); }}));
        ImageView icon = new ImageView(page);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        item.addView(icon, new LayoutParams(dp(page, 60), dp(page, 34)));
        TextView label = text(page, NAV[index], 12, skin.ink, false);
        label.setTypeface(SofiInk.display(page));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        LayoutParams labelParams = new LayoutParams(-1, dp(page, 18));
        labelParams.topMargin = dp(page, 5);
        item.addView(label, labelParams);
        return item;
    }

    private void markRail() {
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == tab;
            LinearLayout item = (LinearLayout)tabs[i];
            ImageView icon = (ImageView)item.getChildAt(0);
            icon.setImageDrawable(SofiInk.glyph(page, ICONS[i], active ? skin.bg : skin.ink, 24));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(page, 17));
            pill.setColor(active ? skin.ink : Color.TRANSPARENT);
            icon.setBackground(pill);
            item.setSelected(active);
        }
    }

    // ---- screens ----

    private void show(int next) {
        tab = next;
        markRail();
        scene.removeAllViews();
        detach(composer);
        detach(chat);
        detach(microphone);
        detach(status);
        detach(progress);
        mascot = null;
        effects = null;
        stateWord = balloon = question = null;
        if (next == 2) { showMusic(); return; }
        if (next == 1) { showDialog(); return; }
        showHome();
    }

    private void showHome() {
        LinearLayout spread = wide ? row(page) : column(page);
        scene.addView(spread, new LayoutParams(-1, 0, 1));
        spread.addView(figure(), wide ? new LayoutParams(0, -1, 1.22f) : new LayoutParams(-1, 0, 1.1f));

        LinearLayout words = column(page);
        LayoutParams wordsParams = wide ? new LayoutParams(0, -1, 1f) : new LayoutParams(-1, 0, 1f);
        if (wide) wordsParams.leftMargin = dp(page, 20); else wordsParams.topMargin = dp(page, 12);
        spread.addView(words, wordsParams);

        stateWord = text(page, "", 0, skin.ink, false);
        SofiInk.title(stateWord, page, wide ? 74 : 44);
        stateWord.setMaxLines(1);
        stateWord.setAutoSizeTextTypeUniformWithConfiguration(28, wide ? 74 : 44, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
        stateWord.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        words.addView(stateWord, new LayoutParams(-1, -2));

        question = text(page, "", 15, skin.ink, false);
        question.setMaxLines(2);
        question.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int[] cap = SofiStage.padding(page, SofiStage.Shape.CAPTION);
        question.setPadding(cap[0], dp(page, 8), cap[2], dp(page, 8));
        question.setBackground(new SofiStage.Balloon(page, skin, SofiStage.Shape.CAPTION));
        LayoutParams questionParams = new LayoutParams(-2, -2);
        questionParams.topMargin = dp(page, 12);
        questionParams.leftMargin = dp(page, 30);
        words.addView(question, questionParams);

        balloon = text(page, "", 26, skin.ink, false);
        balloon.setTypeface(SofiInk.lettering(page));
        balloon.setGravity(Gravity.CENTER_VERTICAL);
        balloon.setLineSpacing(0, 1.08f);
        balloon.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LayoutParams balloonParams = new LayoutParams(-1, 0, 1);
        balloonParams.topMargin = dp(page, 10);
        balloonParams.leftMargin = wide ? -dp(page, 14) : 0;
        words.addView(balloon, balloonParams);

        status.setTextSize(14);
        status.setTextColor(skin.muted);
        status.setMaxLines(2);
        LayoutParams statusParams = new LayoutParams(-1, -2);
        statusParams.topMargin = dp(page, 6);
        words.addView(status, statusParams);
        progress.setIndeterminateTintList(ColorStateList.valueOf(skin.ink));
        progress.setProgressTintList(ColorStateList.valueOf(skin.ink));
        words.addView(progress, new LayoutParams(-1, dp(page, 3)));

        if (wide) {
            SofiPlayerCard player = new SofiPlayerCard(page, skin, false, this::music);
            LayoutParams playerParams = new LayoutParams(-1, -2);
            playerParams.topMargin = dp(page, 12);
            words.addView(player, playerParams);
        }
        LayoutParams composerParams = new LayoutParams(-1, -2);
        composerParams.topMargin = dp(page, 12);
        words.addView(composer, composerParams);
        update();
    }

    /** Sofi's panel: inked frame, state effects behind her, the round speak/stop button in its corner. */
    private FrameLayout figure() {
        FrameLayout panel = new FrameLayout(page);
        panel.setBackground(SofiInk.panel(page, skin, false));
        int line = dp(page, 3);
        panel.setPadding(line, line, line, line);
        FrameLayout inside = new FrameLayout(page);
        inside.setClipChildren(true);
        inside.setClipToOutline(true);
        panel.addView(inside, new FrameLayout.LayoutParams(-1, -1));
        effects = new SofiStage.Effects(page, skin);
        inside.addView(effects, new FrameLayout.LayoutParams(-1, -1));
        mascot = new SofiMascot(page, skin);
        inside.addView(mascot, new FrameLayout.LayoutParams(-1, -1));
        int size = dp(page, wide ? 112 : 88);
        FrameLayout.LayoutParams fab = new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END);
        fab.setMargins(0, 0, dp(page, 18), dp(page, 18));
        configureMic(true);
        panel.addView(microphone, fab);
        return panel;
    }

    private void showDialog() {
        LinearLayout heading = row(page);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(page, "Диалог", 0, skin.ink, false);
        SofiInk.title(title, page, 40);
        heading.addView(title, new LayoutParams(0, -2, 1));
        heading.addView(action("История", SofiInk.Glyph.HISTORY, this::history));
        LayoutParams second = new LayoutParams(-2, dp(page, 56));
        second.leftMargin = dp(page, 10);
        heading.addView(action("Новый диалог", SofiInk.Glyph.NEW, this::newChat), second);
        scene.addView(heading, new LayoutParams(-1, dp(page, 64)));
        status.setTextSize(14);
        status.setTextColor(skin.muted);
        scene.addView(status, new LayoutParams(-1, -2));
        scene.addView(progress, new LayoutParams(-1, dp(page, 3)));
        chat.setBackground(SofiInk.panel(page, skin, false));
        chat.setPadding(dp(page, 6), dp(page, 6), dp(page, 6), dp(page, 6));
        LayoutParams chatParams = new LayoutParams(-1, 0, 1);
        chatParams.topMargin = dp(page, 10);
        if (lastQuestion.isEmpty() && SofiIdentity.lastAnswer().isEmpty()) {
            TextView empty = text(page, "Здесь появятся ваш вопрос и ответ Sofi.\nВсе прошлые реплики — в «Истории».", 22, skin.ink, false);
            empty.setTypeface(SofiInk.lettering(page));
            empty.setGravity(Gravity.CENTER);
            empty.setBackground(SofiInk.panel(page, skin, true));
            scene.addView(empty, chatParams);
        } else scene.addView(chat, chatParams);
        configureMic(false);
        composer.addView(microphone, 0, new LayoutParams(-2, dp(page, 56)));
        LayoutParams composerParams = new LayoutParams(-1, -2);
        composerParams.topMargin = dp(page, 12);
        scene.addView(composer, composerParams);
    }

    private void showMusic() {
        TextView title = text(page, "Музыка", 0, skin.ink, false);
        SofiInk.title(title, page, 40);
        scene.addView(title, new LayoutParams(-1, dp(page, 64)));
        ScrollView scroll = new ScrollView(page);
        scroll.setFillViewport(true);
        LinearLayout holder = column(page);
        holder.setGravity(Gravity.CENTER_HORIZONTAL);
        scroll.addView(holder);
        holder.addView(new SofiPlayerCard(page, skin, true, this::music),
            new LayoutParams(wide ? dp(page, 720) : -1, -2));
        scene.addView(scroll, new LayoutParams(-1, 0, 1));
    }

    private Button action(String label, SofiInk.Glyph glyph, Runnable callback) {
        Button button = new Button(page);
        button.setText(label);
        SofiInk.button(button, skin, false);
        Drawable icon = SofiInk.glyph(page, glyph, skin.ink, 22);
        icon.setBounds(0, 0, dp(page, 22), dp(page, 22));
        button.setCompoundDrawables(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(page, 8));
        button.setOnClickListener(view -> callback.run());
        return button;
    }

    private void configureMic(boolean round) {
        boolean stop = phase == SofiMascot.State.SPEAKING || phase == SofiMascot.State.LISTENING;
        boolean red = phase == SofiMascot.State.SPEAKING;
        microphone.setAllCaps(false);
        microphone.setBackgroundTintList(null);
        microphone.setStateListAnimator(null);
        microphone.setElevation(0);
        SofiInk.Panel shape = new SofiInk.Panel(page, skin, false, 3);
        shape.fill = red ? SofiInk.RED : skin.ink;
        shape.radius = round ? dp(page, 60) : dp(page, 6);
        microphone.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(SofiInk.alpha(skin.bg, .25f)), shape, null));
        int onFill = red ? Color.WHITE : skin.bg;
        microphone.setTextColor(onFill);
        microphone.setTypeface(SofiInk.display(page));
        microphone.setTextSize(round ? 13 : 15);
        microphone.setMinWidth(0); microphone.setMinimumWidth(0);
        microphone.setMinHeight(0); microphone.setMinimumHeight(0);
        Drawable icon = SofiInk.glyph(page, stop ? SofiInk.Glyph.STOP : SofiInk.Glyph.MIC, onFill, round ? 38 : 24);
        int iconSize = dp(page, round ? 38 : 24);
        icon.setBounds(0, 0, iconSize, iconSize);
        microphone.setMaxLines(1);
        if (round) {
            microphone.setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            microphone.setCompoundDrawables(null, icon, null, null);
            microphone.setPadding(0, dp(page, 18), 0, dp(page, 12));
            microphone.setCompoundDrawablePadding(dp(page, 2));
        } else {
            microphone.setAutoSizeTextTypeWithDefaults(android.widget.TextView.AUTO_SIZE_TEXT_TYPE_NONE);
            microphone.setTextSize(15);
            microphone.setCompoundDrawables(icon, null, null, null);
            microphone.setPadding(dp(page, 16), 0, dp(page, 18), 0);
            microphone.setCompoundDrawablePadding(dp(page, 8));
        }
        microphone.setContentDescription(red ? "Остановить ответ" : phase == SofiMascot.State.LISTENING ? "Остановить запись" : "Микрофон");
    }

    // ---- state ----

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); SofiEvents.listen(this); }
    @Override protected void onDetachedFromWindow() { SofiEvents.stopListening(this); super.onDetachedFromWindow(); }

    @Override public void onSofiEvent(SofiEvents.Event event) {
        boolean now = event.state == SofiEvents.State.ACTING;
        if (now != acting) { acting = now; update(); }
    }

    private void music(boolean playing) { musicPlaying = playing; update(); }

    private void update() {
        boolean online = online(page);
        if (clock != null) clock.setText(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        if (network != null) network.setText(online ? "" : "без сети");
        SofiMascot.State active = phase;
        if (active == SofiMascot.State.IDLE) {
            if (!online) active = SofiMascot.State.OFFLINE;
            else if (musicPlaying) active = SofiMascot.State.MUSIC;
            else {
                int hour = LocalTime.now().getHour();
                if (!skin.light && (hour >= 23 || hour < 7)) active = SofiMascot.State.SLEEP;
            }
        }
        if (mascot != null) mascot.state(active);
        SofiStage.Look look = SofiStage.look(active, acting);
        if (effects != null) effects.look(look);
        if (stateWord == null) return;
        stateWord.setText(SofiStage.word(look));
        stateWord.setTextColor(look == SofiStage.Look.ERROR ? SofiInk.RED : skin.ink);
        SofiStage.Shape shape = SofiStage.shape(look);
        String line = line(look);
        if (shape == SofiStage.Shape.CAPTION && !SofiIdentity.lastAnswer().isEmpty()) shape = SofiStage.Shape.SPEECH;
        int[] pad = SofiStage.padding(page, shape);
        balloon.setPadding(pad[0], pad[1], pad[2], pad[3]);
        balloon.setBackground(new SofiStage.Balloon(page, skin, shape));
        balloon.setTextSize(line.length() > 150 ? 20 : line.length() > 80 ? 23 : 27);
        balloon.setText(line);
        question.setText(lastQuestion.isEmpty() ? "" : "Вы: " + lastQuestion);
        question.setVisibility(lastQuestion.isEmpty() ? GONE : VISIBLE);
    }

    private String line(SofiStage.Look look) {
        String answer = SofiIdentity.lastAnswer().trim();
        switch (look) {
            case LISTEN: return "Говорите, я слушаю.";
            case THINK: return "Хм… секунду, подумаю.";
            case ACT: return "Сейчас сделаю и проверю.";
            case ERROR: return status.getText().length() > 0 && !"Ожидание".contentEquals(status.getText())
                ? status.getText().toString() : "Не получилось. Попробуем ещё раз?";
            case OFFLINE: return "Интернета нет. Таймеры, будильники, громкость и команды работают без него.";
            case SLEEP: return answer.isEmpty() ? "Я рядом. Скажите «Софи», если что-то нужно." : shorten(answer);
            case MUSIC: return "Слушаем вместе. Скажите «Софи, следующий трек» или «пауза».";
            case SPEAK: case DONE: return answer.isEmpty() ? "Готово." : shorten(answer);
            default: return answer.isEmpty() ? "Чем займёмся? Скажите «Софи» или нажмите на микрофон." : shorten(answer);
        }
    }

    private static String shorten(String text) {
        String plain = text.replaceAll("[*_#`>|]+", "").replaceAll("\\s+", " ").trim();
        if (plain.length() <= 240) return plain;
        int cut = plain.lastIndexOf(' ', 236);
        return plain.substring(0, cut > 150 ? cut : 236) + "…";
    }

    public static void phase(Activity activity, String value) {
        SofiDashboard dashboard = activity.getWindow().getDecorView().findViewWithTag(TAG);
        if (dashboard == null) return;
        if ("PROCESSING".equals(value) && dashboard.phase == SofiMascot.State.THINKING) return;
        SofiMascot.State previous = dashboard.phase;
        try { dashboard.phase = SofiMascot.State.valueOf(value); }
        catch (IllegalArgumentException unknown) { dashboard.phase = SofiMascot.State.IDLE; }
        if (previous != dashboard.phase && SofiDiagnostics.enabled()) {
            SofiDiagnostics.entry("Состояние · маскот " + dashboard.phase + " · TTS " +
                (dashboard.phase == SofiMascot.State.SPEAKING) + " · музыка " + dashboard.musicPlaying +
                " · сеть " + online(activity));
        }
        if (dashboard.microphone.getParent() != null) dashboard.configureMic(dashboard.tab == 0);
        dashboard.update();
    }

    /** Called by SofiUi when the activity shows a new question or answer text. */
    static void conversation(View anyView, String questionText) {
        if (questionText != null) lastQuestion = questionText.trim();
        SofiDashboard dashboard = anyView.getRootView().findViewWithTag(TAG);
        if (dashboard != null) dashboard.update();
    }

    // ---- dialogs ----

    /** The page printing: day paper, night ink, or automatic by the clock and Android dark mode. */
    static void skinDialog(Activity page) {
        String[] modes = {"auto", "paper", "night"};
        String[] labels = {"Авто: ночью тёмная страница", "День: тушь на бумаге", "Ночь: бумага на туши"};
        String mode = SofiSkin.mode(page);
        int chosen = mode.equals("paper") ? 1 : mode.equals("night") ? 2 : 0;
        SofiInk.dialog(page).setTitle("Страница").setSingleChoiceItems(labels, chosen, (dialog, which) -> {
            SofiAssistantSettings.prefs(page).edit().putString(SofiSkin.MODE, modes[which]).apply();
            dialog.dismiss();
            if (page instanceof Actions) ((Actions)page).refreshDashboard();
        }).setNegativeButton("Закрыть", null).show();
    }

    private void history() {
        String[] entries = actions.readConversation();
        if (entries.length == 0) entries = new String[]{"Диалог пока пуст."};
        String[] records = entries;
        SofiInk.dialog(page).setTitle("История диалога").setItems(records, (dialog, index) -> {
            android.content.ClipboardManager clipboard = page.getSystemService(android.content.ClipboardManager.class);
            if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Sofi", records[index]));
        }).setNeutralButton("Повторить ответ", (dialog, key) -> actions.repeatAnswer())
            .setNegativeButton("Закрыть", null).show();
    }

    private void newChat() {
        SofiInk.dialog(page).setTitle("Начать новый диалог?")
            .setMessage("Текущая история диалога будет очищена.")
            .setPositiveButton("Начать", (dialog, key) -> actions.clearConversation()).setNegativeButton("Отмена", null).show();
    }

    // ---- shared helpers (also used by SofiUi and SofiPlayerCard) ----

    static boolean online(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(manager.getActiveNetwork());
        return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    static Button button(Activity page, SofiSkin skin, String value, boolean primary) {
        Button button = new Button(page);
        button.setText(value);
        SofiInk.button(button, skin, primary);
        return button;
    }

    private Drawable centered(Drawable icon) {
        return new android.graphics.drawable.InsetDrawable(icon, 0) {
            @Override protected void onBoundsChange(android.graphics.Rect bounds) {
                int size = dp(page, 24);
                icon.setBounds(bounds.centerX() - size / 2, bounds.centerY() - size / 2, bounds.centerX() + size / 2, bounds.centerY() + size / 2);
            }
            @Override public void draw(android.graphics.Canvas canvas) { icon.draw(canvas); }
        };
    }

    static void detach(View view) { if (view.getParent() instanceof ViewGroup) ((ViewGroup)view.getParent()).removeView(view); }
    static LinearLayout column(Context context) { LinearLayout view = new LinearLayout(context); view.setOrientation(VERTICAL); return view; }
    static LinearLayout row(Context context) { LinearLayout view = new LinearLayout(context); view.setOrientation(HORIZONTAL); return view; }

    static TextView text(Context context, String value, int size, int color, boolean strong) {
        TextView text = new TextView(context);
        text.setText(value);
        if (size > 0) text.setTextSize(size);
        text.setTextColor(color);
        if (strong) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    /** Legacy surface helper: now an inked frame with near-square corners, whatever radius callers ask for. */
    static GradientDrawable surface(Context context, int fill, int border, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, Math.min(radius, 6)));
        drawable.setStroke(dp(context, 2), border);
        return drawable;
    }

    static int blend(int first, int second, float fraction) {
        return Color.rgb((int)(Color.red(first) * (1 - fraction) + Color.red(second) * fraction),
            (int)(Color.green(first) * (1 - fraction) + Color.green(second) * fraction),
            (int)(Color.blue(first) * (1 - fraction) + Color.blue(second) * fraction));
    }

    static int dp(Context context, int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
}
