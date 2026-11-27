package dev.jarvis;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class SofiUi {
    private static final int BACKGROUND = 0xff101d20;
    private static final int PANEL = 0xff1c2c30;
    private static final int STROKE = 0xff32494d;
    private static final int TEXT = 0xffeff7f5;
    private static final int MUTED = 0xffa6bdbb;
    private static final int ACCENT = 0xff8de5d3;
    private static final int DARK_TEXT = 0xff102522;

    private SofiUi() {}

    public static void home(Activity page, LinearLayout root, Button settings, Button microphone,
                            Button send, EditText input, TextView question, TextView answer,
                            TextView status, ProgressBar progress) {
        SofiSkin skin = SofiSkin.current(page);
        detach(root);
        root.removeAllViews();
        root.setPadding(dp(page, 18), dp(page, 14), dp(page, 18), dp(page, 14));
        root.setBackgroundColor(skin.panel);
        ScrollView chat = new ScrollView(page);
        chat.setFillViewport(true);
        chat.setClipToPadding(false);
        chat.addView(root);
        question.setTextColor(skin.ink);
        question.setTextSize(17);
        question.setTextIsSelectable(true);
        int[] caption = SofiStage.padding(page, SofiStage.Shape.CAPTION);
        question.setPadding(caption[0], caption[1], caption[2], caption[3]);
        question.setBackground(new SofiStage.Balloon(page, skin, SofiStage.Shape.CAPTION));
        LinearLayout.LayoutParams bubble = new LinearLayout.LayoutParams(-2, -2);
        bubble.gravity = Gravity.END;
        bubble.leftMargin = dp(page, 35);
        bubble.bottomMargin = dp(page, 9);
        root.addView(question, bubble);
        answer.setTextColor(skin.ink);
        answer.setTextSize(17);
        answer.setTextIsSelectable(true);
        root.addView(answer, new LinearLayout.LayoutParams(-1, -2));
        answer.setTag(new AnswerHost(page, root));
        // The home balloon follows every change of the answer and question views, whichever code path sets them.
        answer.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                if (isEmpty(s)) return;
                SofiIdentity.rememberAnswer(s.toString());
                SofiDashboard.conversation(answer, null);
            }
        });
        question.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { SofiDashboard.conversation(question, isEmpty(s) ? "" : s.toString()); }
        });
        if (page instanceof SofiWakeService.Foreground) {
            SofiWakeService.Foreground wake = (SofiWakeService.Foreground)page;
            input.addTextChangedListener(new TextWatcher() {
                private boolean composing;
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (composing == (s.length() > 0)) return;
                    composing = s.length() > 0;
                    wake.refreshWake();
                }
                public void afterTextChanged(Editable s) {}
            });
        }
        observeStatus(status);
        SofiDashboard screen = new SofiDashboard(page, settings, microphone, send, input, status, progress, chat);
        page.setContentView(screen);
        screen.requestApplyInsets();
        updateQuestion(question, question.getText());
        updateAnswer(answer, answer.getText());
    }

    private static final class AnswerHost {
        final Activity page;
        final LinearLayout root;
        AnswerView web;
        boolean unavailable;
        AnswerHost(Activity page, LinearLayout root) { this.page = page; this.root = root; }
        AnswerView ensure(TextView source) {
            if (web == null && !unavailable) try {
                web = new AnswerView(page, source);
                root.addView(web, new LinearLayout.LayoutParams(-1, -2));
            } catch (RuntimeException | LinkageError error) { unavailable = true; }
            return web;
        }
    }

    public static void releaseAnswer(TextView answer) {
        if (answer == null || !(answer.getTag() instanceof AnswerHost)) return;
        AnswerHost host = (AnswerHost)answer.getTag();
        if (host.web != null) {
            detach(host.web);
            host.web.destroy();
            host.web = null;
        }
        answer.setTag(null);
    }

    public static void updateQuestion(TextView view, CharSequence value) {
        view.setText(value);
        view.setVisibility(isEmpty(value) ? View.GONE : View.VISIBLE);
        SofiDashboard.conversation(view, isEmpty(value) ? "" : value.toString());
    }

    public static boolean composing(EditText input) { return input != null && input.isShown() && input.length() > 0; }

    public static void updateAnswer(TextView view, CharSequence value) {
        AnswerHost host = view.getTag() instanceof AnswerHost ? (AnswerHost)view.getTag() : null;
        if (isEmpty(value)) {
            view.setVisibility(View.GONE);
            if (host != null && host.web != null) host.web.hideAnswer();
            return;
        }
        SofiIdentity.rememberAnswer(value.toString());
        view.setText(value);
        SofiDashboard.conversation(view, null);
        AnswerView web = host == null ? null : host.ensure(view);
        if (web == null) view.setVisibility(View.VISIBLE);
        else web.showAnswer(value.toString());
    }

    private static boolean isEmpty(CharSequence value) {
        return value == null || value.length() == 0 || "—".contentEquals(value);
    }

    public static void settings(Activity page, LinearLayout root) {
        SofiSkin theme = SofiSkin.current(page);
        SofiSkin.addSettings(page, root, () -> SofiDashboard.skinDialog(page));
        LinearLayout screen = column(page);
        screen.setBackgroundColor(theme.bg);
        applyInsets(screen, true);
        List<View> controls = new ArrayList<>();
        for (int i = 0; i < root.getChildCount(); ++i) controls.add(root.getChildAt(i));
        root.removeAllViews();
        detach(root);
        root.setPadding(dp(page, 16), dp(page, 10), dp(page, 16), dp(page, 22));
        LinearLayout header = row(page);
        Button back = null;
        for (View view : controls) {
            if (view instanceof Button && "Вернуться к ассистенту".contentEquals(((Button)view).getText())) {
                back = (Button) view;
                break;
            }
        }
        if (back != null) {
            back.setText("");
            back.setContentDescription("Вернуться к ассистенту");
            styleButton(back, false);
            android.graphics.drawable.Drawable arrow = SofiInk.glyph(page, SofiInk.Glyph.BACK, theme.ink, 26);
            arrow.setBounds(0, 0, dp(page, 26), dp(page, 26));
            back.setCompoundDrawables(arrow, null, null, null);
            back.setPadding(dp(page, 15), 0, 0, 0);
            LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(page, 56), dp(page, 56));
            backParams.rightMargin = dp(page, 16);
            header.addView(back, backParams);
            controls.remove(back);
        }
        TextView title = text(page, "Настройки", 34, theme.ink);
        SofiInk.title(title, page, 34);
        header.addView(title, new LinearLayout.LayoutParams(-1, -2));
        header.setPadding(dp(page, 20), dp(page, 6), dp(page, 20), 0);
        screen.addView(header, new LinearLayout.LayoutParams(-1, dp(page, 76)));
        ScrollView scroll = new ScrollView(page);
        scroll.setFillViewport(true);
        scroll.addView(root);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        String[] titles = {"Распознавание речи", "Озвучивание", "Облачный ИИ", "Яндекс Музыка", "Диалог", "Устройство", "Внешний вид"};
        List<LinearLayout> sections = new ArrayList<>();
        for (String sectionTitle : titles) {
            TextView sectionName = text(page, sectionTitle, 20, theme.ink);
            SofiInk.title(sectionName, page, 20);
            sectionName.setPadding(dp(page, 2), dp(page, 26), 0, dp(page, 10));
            root.addView(sectionName, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout panel = column(page);
            panel.setPadding(dp(page, 18), dp(page, 8), dp(page, 18), dp(page, 10));
            panel.setBackground(SofiInk.panel(page, theme, false));
            root.addView(panel, new LinearLayout.LayoutParams(-1, -2));
            sections.add(panel);
        }
        int section = 2;
        for (View view : controls) {
            String label = view instanceof TextView && !(view instanceof EditText) ? ((TextView) view).getText().toString() : "";
            if ("Настройки".equals(label) || "Автовыбор модели · до трёх попыток".equals(label)) continue;
            if ("Речь".equals(label)) {
                section = 0;
                continue;
            }
            if (label.startsWith("Голос ·")) section = 1;
            int target = section;
            if (label.startsWith("Микрофон") || label.startsWith("Откликаться") || label.startsWith("Системное окно") ||
                label.startsWith("После ответа") || label.equals("Экономная диктовка") ||
                label.equals("Чувствительность имени Софи") || label.equals("Персональный словарь")) target = 0;
            if (label.startsWith("Установить данные голоса") || label.startsWith("Озвучивать")) target = 1;
            if (label.startsWith("Доступ к плееру") || label.equals("Выбор трека в Яндекс Музыке") ||
                label.equals("Ночная громкость")) target = 3;
            if (label.startsWith("Уведомление") || label.equals("Фоновый режим колонки") || label.equals("Диагностика")) target = 5;
            if (label.startsWith("Очистить диалог")) target = 4;
            if (label.equals("Характер и ответы Софи")) target = 4;
            if (label.equals("Диктовка Gemini Audio")) target = 0;
            if (label.equals("Резерв Gemini и Groq")) target = 2;
            if (label.startsWith("Страница") || label.startsWith("Анимации состояний") || label.startsWith("Моргание") ||
                label.startsWith("Движение рта")) target = 6;
            if (view instanceof Switch) {
                ((Switch)view).setTextColor(theme.ink);
                ((Switch)view).setTextSize(16);
                ((Switch)view).setMinHeight(dp(page, 56));
                ((Switch)view).setThumbTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{theme.ink, theme.light ? 0xffffffff : theme.muted}));
                ((Switch)view).setTrackTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{SofiInk.alpha(theme.ink, .55f), SofiInk.alpha(theme.ink, .28f)}));
            } else if (view instanceof android.widget.SeekBar) {
                ((android.widget.SeekBar)view).setProgressTintList(android.content.res.ColorStateList.valueOf(theme.ink));
                ((android.widget.SeekBar)view).setThumbTintList(android.content.res.ColorStateList.valueOf(theme.ink));
                ((android.widget.SeekBar)view).setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(SofiInk.alpha(theme.ink, .3f)));
            } else if (view instanceof Button) {
                styleButton((Button)view, false);
                ((Button)view).setAllCaps(false);
            } else if (view instanceof EditText) {
                ((EditText)view).setTextColor(theme.ink);
                ((EditText)view).setHintTextColor(theme.muted);
            } else if (view instanceof TextView) {
                ((TextView)view).setTextColor(theme.muted);
            }
            ViewGroup.LayoutParams kept = view.getLayoutParams();
            sections.get(target).addView(view, kept instanceof LinearLayout.LayoutParams ? kept : new LinearLayout.LayoutParams(-1, -2));
        }
        page.setContentView(screen);
        screen.requestApplyInsets();
    }

    private static void observeStatus(TextView status) {
        status.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                status.setVisibility(s.length() == 0 || "Ожидание".contentEquals(s) ? View.GONE : View.VISIBLE);
            }
            public void afterTextChanged(Editable s) {}
        });
    }

    private static void applyInsets(View screen, boolean keyboard) {
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
            if (keyboard) types |= WindowInsets.Type.ime();
            Insets edges = insets.getInsets(types);
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return insets;
        });
    }

    private static void detach(View view) {
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
    }

    private static LinearLayout column(Context context) {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private static LinearLayout row(Context context) {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(LinearLayout.HORIZONTAL);
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }

    private static TextView text(Context context, String value, int sp, int color) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(sp);
        label.setTextColor(color);
        return label;
    }

    private static void styleButton(Button button, boolean primary) {
        SofiInk.button(button, SofiSkin.current(button.getContext()), primary);
        LinearLayout.LayoutParams spaced = new LinearLayout.LayoutParams(-1, -2);
        spaced.setMargins(0, dp(button.getContext(), 6), 0, dp(button.getContext(), 6));
        button.setLayoutParams(spaced);
    }

    private static GradientDrawable surface(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        if (color == PANEL) shape.setStroke(dp(context, 1), STROKE);
        return shape;
    }

    private static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    private static final class AnswerView extends WebView {
        private static final String HOST = "sofi.invalid";
        private final TextView plain;
        private String content = "";
        private boolean loaded;

        AnswerView(Activity page, TextView plain) {
            super(page);
            this.plain = plain;
            setBackgroundColor(Color.TRANSPARENT);
            setVisibility(GONE);
            setVerticalScrollBarEnabled(false);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
            getSettings().setJavaScriptEnabled(true);
            getSettings().setAllowFileAccess(false);
            getSettings().setAllowContentAccess(false);
            getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
            getSettings().setTextZoom(Math.round(100 * page.getResources().getConfiguration().fontScale));
            setWebViewClient(new WebViewClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    Uri url = request.getUrl();
                    String path = url.getPath();
                    if ("https".equals(url.getScheme()) && HOST.equals(url.getHost()) && path != null &&
                        path.matches("/(?:page\\.html|answer\\.js|answer\\.css|markdown-it\\.min\\.js|katex\\.min\\.(?:js|css)|fonts/[A-Za-z0-9_-]+\\.woff2?)")) {
                        String mime = path.endsWith(".html") ? "text/html" : path.endsWith(".js") ? "application/javascript"
                            : path.endsWith(".css") ? "text/css" : "font/woff2";
                        try {
                            return new WebResourceResponse(mime, path.startsWith("/fonts/") ? null : "UTF-8",
                                page.getAssets().open("sofi-answer" + path));
                        } catch (IOException ignored) {
                        }
                    }
                    return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                        java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    Uri url = request.getUrl();
                    if (request.hasGesture() && request.isForMainFrame() &&
                        ("https".equals(url.getScheme()) || "http".equals(url.getScheme())) && !HOST.equals(url.getHost())) {
                        try {
                            page.startActivity(new Intent(Intent.ACTION_VIEW, url));
                        } catch (ActivityNotFoundException ignored) {
                        }
                    }
                    return !HOST.equals(url.getHost()) || !"/page.html".equals(url.getPath());
                }
                @Override public void onPageFinished(WebView view, String url) {
                    SofiSkin theme = SofiSkin.current(page);
                    String css = "html {color:" + SofiSkin.css(theme.ink) + ";color-scheme:" + (theme.light ? "light" : "dark") + "} " +
                        "strong,pre code,.katex {color:" + SofiSkin.css(theme.ink) + "} a {color:" + SofiSkin.css(theme.accent) + "} " +
                        "pre,code,th {background:" + SofiSkin.css(theme.bg) + ";color:" + SofiSkin.css(theme.ink) + "}";
                    evaluateJavascript("document.head.appendChild(document.createElement('style')).textContent=" + org.json.JSONObject.quote(css), null);
                    loaded = true;
                    render();
                }
            });
            loadUrl("https://" + HOST + "/page.html");
        }

        void hideAnswer() {
            content = "";
            setVisibility(GONE);
        }

        void showAnswer(String value) {
            if (value.equals(content)) return;
            content = value;
            plain.setVisibility(VISIBLE);
            if (loaded) render();
        }

        private void render() {
            if (content.isEmpty()) return;
            String shown = content;
            String data = Base64.encodeToString(shown.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            setVisibility(VISIBLE);
            evaluateJavascript("window.sofiRender && window.sofiRender('" + data + "')", verified -> {
                if (!shown.equals(content)) return;
                if (!"true".equals(verified)) {
                    setVisibility(GONE);
                    return;
                }
                plain.setVisibility(GONE);
                adjustHeight(shown, 0);
                postDelayed(() -> adjustHeight(shown, 0), 350);
            });
        }

        private void adjustHeight(String shown, int attempt) {
            if (!shown.equals(content)) return;
            if (getWidth() == 0 && attempt < 6) {
                postDelayed(() -> adjustHeight(shown, attempt + 1), 60);
                return;
            }
            evaluateJavascript("window.sofiHeight && window.sofiHeight()", computed -> {
                if (!shown.equals(content)) return;
                try {
                    int height = dp(getContext(), (int)Math.ceil(Double.parseDouble(computed))) + dp(getContext(), 3);
                    if (height > 0 && getLayoutParams().height != height) {
                        ViewGroup.LayoutParams layout = getLayoutParams();
                        layout.height = height;
                        setLayoutParams(layout);
                    }
                } catch (NumberFormatException ignored) {
                }
            });
        }
    }
}
