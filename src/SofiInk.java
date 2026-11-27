package dev.jarvis;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;

/**
 * Design core of the manga page world: paper and ink tokens, the two typefaces, inked panels, screentone and the
 * drawn icon set. One world for every screen; night is the same page printed in reverse, never a different theme.
 */
final class SofiInk {
    private SofiInk() {}

    /** The only chromatic signal colour: stop, error, destructive. */
    static final int RED = 0xffd7262e;
    static final int PAPER = 0xfffaf7f0, INK = 0xff111111;

    private static Typeface display, lettering;

    /** Dela Gothic One: state words, titles, navigation. */
    static Typeface display(Context context) {
        if (display == null) display = load(context, "DelaGothicOne-Regular.ttf", Typeface.DEFAULT_BOLD);
        return display;
    }

    /** Pangolin: Sofi's spoken lines inside balloons. */
    static Typeface lettering(Context context) {
        if (lettering == null) lettering = load(context, "Pangolin-Regular.ttf", Typeface.DEFAULT);
        return lettering;
    }

    private static Typeface load(Context context, String name, Typeface fallback) {
        try { return Typeface.createFromAsset(context.getAssets(), "sofi-fonts/" + name); }
        catch (RuntimeException missing) { return fallback; }
    }

    /** True when the system asks for no animation or Sofi runs in economy mode. */
    static boolean still(Context context) {
        float scale = Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return scale == 0f || SofiAssistantSettings.eco(context) || SofiSkin.effects(context) < 0;
    }

    /** Native Material dialog printed in the page's light or dark scheme. */
    static android.app.AlertDialog.Builder dialog(Context context) {
        return new android.app.AlertDialog.Builder(context, SofiSkin.current(context).light
            ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert : android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    static int dp(Context context, float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }

    static int alpha(int color, float alpha) { return (Math.round(alpha * 255) << 24) | (color & 0xffffff); }

    /** An inked panel: flat page fill, a hard ink frame, square corners like a manga frame. */
    static Drawable panel(Context context, SofiSkin page, boolean tone) {
        return new Panel(context, page, tone, 3);
    }

    /** A control frame: thinner line, slightly rounded, with the platform ripple for touch feedback. */
    static Drawable control(Context context, SofiSkin page, boolean filled) {
        Drawable shape = new Panel(context, page, false, 2) {{ fill = filled ? page.ink : page.panel; radius = dp(context, 6); }};
        return new RippleDrawable(ColorStateList.valueOf(alpha(filled ? page.bg : page.ink, .22f)), shape, null);
    }

    static void title(TextView view, Context context, float sp) {
        view.setTypeface(display(context));
        view.setTextSize(sp);
        view.setLetterSpacing(0f);
        view.setIncludeFontPadding(false);
    }

    /** Standard Android button dressed in the page: ink frame, display face label, 56 dp tall. */
    static void button(Button button, SofiSkin page, boolean primary) {
        Context context = button.getContext();
        button.setAllCaps(false);
        button.setBackgroundTintList(null);
        button.setBackground(control(context, page, primary));
        button.setTextColor(primary ? page.bg : page.ink);
        button.setTypeface(display(context));
        button.setTextSize(15);
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setMinHeight(dp(context, 56));
        button.setMinimumHeight(dp(context, 56));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(context, 16), 0, dp(context, 16), 0);
    }

    static class Panel extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final SofiSkin page;
        final boolean tone;
        final float line;
        int fill;
        float radius;

        Panel(Context context, SofiSkin page, boolean tone, float line) {
            this.page = page;
            this.tone = tone;
            this.line = dp(context, line);
            this.fill = page.panel;
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            RectF box = new RectF(b.left + line / 2, b.top + line / 2, b.right - line / 2, b.bottom - line / 2);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawRoundRect(box, radius, radius, paint);
            if (tone) screentone(canvas, box, page, paint, line * 2.2f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(line);
            paint.setColor(page.stroke);
            canvas.drawRoundRect(box, radius, radius, paint);
        }

        @Override public void getOutline(android.graphics.Outline outline) {
            outline.setRoundRect(getBounds(), radius);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Halftone dots on a 45° grid, the manga screentone; light enough to keep text on it legible. */
    static void screentone(Canvas canvas, RectF area, SofiSkin page, Paint paint, float step) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(page.ink, page.light ? .13f : .16f));
        float radius = step * .18f;
        canvas.save();
        canvas.clipRect(area);
        int row = 0;
        for (float y = area.top; y < area.bottom + step; y += step * .5f, row++) {
            for (float x = area.left + (row % 2 == 0 ? 0 : step * .5f); x < area.right + step; x += step) canvas.drawCircle(x, y, radius, paint);
        }
        canvas.restore();
    }

    // ---- drawn icons: one 24-unit grid, 2-unit round stroke ----

    enum Glyph { MIC, STOP, PLAY, PAUSE, PREVIOUS, NEXT, HEART, HEART_FULL, SOFI, DIALOG, MUSIC, SETTINGS, SEND, BACK, HISTORY, NEW }

    static Drawable glyph(Context context, Glyph glyph, int color, int sizeDp) {
        return new Icon(glyph, color, dp(context, sizeDp));
    }

    static final class Icon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Glyph glyph;
        private final int size;

        Icon(Glyph glyph, int color, int size) {
            this.glyph = glyph;
            this.size = size;
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            canvas.save();
            canvas.translate(b.centerX() - 12 * s, b.centerY() - 12 * s);
            canvas.scale(s, s);
            paint.setStrokeWidth(2.2f);
            paint.setStyle(Paint.Style.STROKE);
            Path p = new Path();
            switch (glyph) {
                case MIC:
                    canvas.drawRoundRect(new RectF(9, 3, 15, 14), 3, 3, paint);
                    p.moveTo(5.5f, 11); p.cubicTo(5.5f, 15, 8.5f, 17.5f, 12, 17.5f); p.cubicTo(15.5f, 17.5f, 18.5f, 15, 18.5f, 11);
                    p.moveTo(12, 17.5f); p.lineTo(12, 21); p.moveTo(8.5f, 21); p.lineTo(15.5f, 21);
                    break;
                case STOP:
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRoundRect(new RectF(6, 6, 18, 18), 2, 2, paint);
                    break;
                case PLAY:
                    paint.setStyle(Paint.Style.FILL);
                    p.moveTo(8, 5); p.lineTo(19, 12); p.lineTo(8, 19); p.close();
                    break;
                case PAUSE:
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRect(7, 5, 10.5f, 19, paint); canvas.drawRect(13.5f, 5, 17, 19, paint);
                    break;
                case PREVIOUS:
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRect(5, 6, 7.5f, 18, paint);
                    p.moveTo(19, 6); p.lineTo(9, 12); p.lineTo(19, 18); p.close();
                    break;
                case NEXT:
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRect(16.5f, 6, 19, 18, paint);
                    p.moveTo(5, 6); p.lineTo(15, 12); p.lineTo(5, 18); p.close();
                    break;
                case HEART_FULL:
                    paint.setStyle(Paint.Style.FILL_AND_STROKE);
                case HEART:
                    p.moveTo(12, 20); p.cubicTo(5, 15, 3, 11.5f, 3, 8.5f); p.cubicTo(3, 5.5f, 5.3f, 4, 7.5f, 4);
                    p.cubicTo(9.5f, 4, 11, 5.2f, 12, 7); p.cubicTo(13, 5.2f, 14.5f, 4, 16.5f, 4);
                    p.cubicTo(18.7f, 4, 21, 5.5f, 21, 8.5f); p.cubicTo(21, 11.5f, 19, 15, 12, 20); p.close();
                    break;
                case SOFI: // a speech balloon with a dot: "talk to Sofi"
                    p.moveTo(4, 5); p.lineTo(20, 5); p.lineTo(20, 16); p.lineTo(11, 16); p.lineTo(6, 20); p.lineTo(7, 16);
                    p.lineTo(4, 16); p.close();
                    canvas.drawCircle(12, 10.5f, .9f, paint);
                    break;
                case DIALOG: // stacked lines of a script
                    p.moveTo(5, 6); p.lineTo(19, 6); p.moveTo(5, 10.5f); p.lineTo(15, 10.5f); p.moveTo(5, 15); p.lineTo(19, 15);
                    p.moveTo(5, 19.5f); p.lineTo(12, 19.5f);
                    break;
                case MUSIC:
                    p.moveTo(9, 17.5f); p.lineTo(9, 5); p.lineTo(19, 3.5f); p.lineTo(19, 15.5f);
                    canvas.drawCircle(6.5f, 17.5f, 2.6f, paint); canvas.drawCircle(16.5f, 15.5f, 2.6f, paint);
                    break;
                case SETTINGS: // three sliders
                    p.moveTo(4, 6); p.lineTo(20, 6); p.moveTo(4, 12); p.lineTo(20, 12); p.moveTo(4, 18); p.lineTo(20, 18);
                    canvas.drawCircle(9, 6, 2.2f, fill(paint)); canvas.drawCircle(15, 12, 2.2f, paint); canvas.drawCircle(7, 18, 2.2f, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case SEND:
                    p.moveTo(12, 19); p.lineTo(12, 5); p.moveTo(6, 11); p.lineTo(12, 5); p.lineTo(18, 11);
                    break;
                case BACK:
                    p.moveTo(15, 5); p.lineTo(8, 12); p.lineTo(15, 19);
                    break;
                case HISTORY:
                    canvas.drawArc(new RectF(4, 4, 20, 20), 120, 300, false, paint);
                    p.moveTo(12, 8); p.lineTo(12, 12); p.lineTo(15, 14); p.moveTo(4, 9); p.lineTo(4.3f, 13.2f); p.lineTo(8, 11.6f);
                    break;
                case NEW:
                    p.moveTo(12, 5); p.lineTo(12, 19); p.moveTo(5, 12); p.lineTo(19, 12);
                    break;
            }
            canvas.drawPath(p, paint);
            canvas.restore();
        }

        private static Paint fill(Paint paint) { paint.setStyle(Paint.Style.FILL); return paint; }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
