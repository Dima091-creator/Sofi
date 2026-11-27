package dev.jarvis;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * How the manga page tells Sofi's state: effects drawn in her panel (focus lines, tone, speed lines) and the balloon
 * her words sit in (speech, thought cloud, burst, whisper, caption). Geometry only, no pictures.
 */
final class SofiStage {
    private SofiStage() {}

    enum Look { CALM, LISTEN, THINK, ACT, SPEAK, DONE, ERROR, OFFLINE, MUSIC, SLEEP }

    static Look look(SofiMascot.State state, boolean acting) {
        if (acting && (state == SofiMascot.State.THINKING || state == SofiMascot.State.PROCESSING || state == SofiMascot.State.IDLE))
            return Look.ACT;
        switch (state) {
            case LISTENING: return Look.LISTEN;
            case PROCESSING: case THINKING: return Look.THINK;
            case SPEAKING: return Look.SPEAK;
            case SUCCESS: return Look.DONE;
            case ERROR: case CONFUSED: return Look.ERROR;
            case OFFLINE: return Look.OFFLINE;
            case MUSIC: return Look.MUSIC;
            case SLEEP: return Look.SLEEP;
            default: return Look.CALM;
        }
    }

    /** The word lettered across the page, readable from across the room. */
    static String word(Look look) {
        switch (look) {
            case LISTEN: return "Слушаю";
            case THINK: return "Думаю";
            case ACT: return "Делаю";
            case SPEAK: return "Говорю";
            case DONE: return "Готово";
            case ERROR: return "Ой";
            case OFFLINE: return "Без сети";
            case MUSIC: return "Играет";
            case SLEEP: return "Тихо";
            default: return "Я здесь";
        }
    }

    enum Shape { SPEECH, THOUGHT, BURST, WHISPER, CAPTION }

    static Shape shape(Look look) {
        switch (look) {
            case THINK: case ACT: return Shape.THOUGHT;
            case ERROR: return Shape.BURST;
            case OFFLINE: case SLEEP: return Shape.WHISPER;
            case SPEAK: case DONE: case LISTEN: case MUSIC: return Shape.SPEECH;
            default: return Shape.CAPTION;
        }
    }

    // ---- effects behind Sofi ----

    static final class Effects extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final SofiSkin page;
        private Look look = Look.CALM;
        private ValueAnimator clock;
        private float phase;

        Effects(Context context, SofiSkin page) {
            super(context);
            this.page = page;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void look(Look next) {
            if (next == look) return;
            look = next;
            animateIfNeeded();
            invalidate();
        }

        private void animateIfNeeded() {
            boolean moving = look == Look.LISTEN || look == Look.ACT || look == Look.MUSIC || look == Look.THINK;
            if (!moving || !isAttachedToWindow() || SofiInk.still(getContext())) { stop(); return; }
            if (clock != null) return;
            clock = ValueAnimator.ofFloat(0f, 1f);
            clock.setDuration(look == Look.LISTEN ? 1300 : 2600);
            clock.setRepeatCount(ValueAnimator.INFINITE);
            clock.setInterpolator(new LinearInterpolator());
            clock.addUpdateListener(animation -> { phase = (float)animation.getAnimatedValue(); invalidate(); });
            clock.start();
        }

        private void stop() {
            if (clock != null) { clock.cancel(); clock = null; }
            phase = 0;
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); animateIfNeeded(); }
        @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) animateIfNeeded(); else stop();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w * .5f, cy = h * .31f;
            paint.setPathEffect(null);
            switch (look) {
                case LISTEN: focusLines(canvas, w, h, cx, cy, 1f + .05f * (float)Math.sin(phase * Math.PI * 2)); break;
                case THINK: case SLEEP: case OFFLINE:
                    SofiInk.screentone(canvas, new RectF(0, 0, w, look == Look.OFFLINE ? h * .45f : h), page, paint,
                        SofiInk.dp(getContext(), look == Look.SLEEP ? 6 : 9));
                    break;
                case ACT: speedLines(canvas, w, h); break;
                case MUSIC: soundLines(canvas, w, h); break;
                case ERROR: stressMarks(canvas, cx, cy, Math.min(w, h)); break;
                default: break;
            }
        }

        /** Concentration lines converging on her face, leaving a clear ring: she is focused on you. */
        private void focusLines(Canvas canvas, float w, float h, float cx, float cy, float breath) {
            float outer = (float)Math.hypot(w, h);
            float inner = Math.min(w, h) * .40f * breath;
            float base = SofiInk.dp(getContext(), 7);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(SofiInk.alpha(page.ink, page.light ? .9f : .7f));
            int rays = 84;
            for (int i = 0; i < rays; i++) {
                double angle = Math.PI * 2 * i / rays + (i % 3) * .011;
                float reach = inner * (1f + ((i * 37) % 11) / 22f);
                float width = base * (.35f + ((i * 13) % 7) / 7f);
                float cos = (float)Math.cos(angle), sin = (float)Math.sin(angle);
                path.reset();
                path.moveTo(cx + cos * reach, cy + sin * reach);
                path.lineTo(cx + cos * outer - sin * width, cy + sin * outer + cos * width);
                path.lineTo(cx + cos * outer + sin * width, cy + sin * outer - cos * width);
                path.close();
                canvas.drawPath(path, paint);
            }
        }

        /** Horizontal speed lines: she is doing something right now. */
        private void speedLines(Canvas canvas, float w, float h) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(SofiInk.alpha(page.ink, .55f));
            for (int i = 0; i < 34; i++) {
                float y = h * (.06f + .88f * ((i * 29) % 34) / 34f);
                float length = w * (.18f + ((i * 17) % 9) / 18f);
                float x = ((i * 53) % 100) / 100f * w - phase * w * .5f;
                x = ((x % (w + length)) + w + length) % (w + length) - length;
                paint.setStrokeWidth(SofiInk.dp(getContext(), 1 + (i % 3)));
                canvas.drawLine(x, y, x + length, y, paint);
            }
        }

        /** Three slow sound waves crossing the panel while music plays. */
        private void soundLines(Canvas canvas, float w, float h) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(SofiInk.dp(getContext(), 2.5f));
            paint.setColor(SofiInk.alpha(page.ink, .5f));
            for (int line = 0; line < 3; line++) {
                path.reset();
                float base = h * (.62f + line * .1f);
                for (int x = 0; x <= w; x += 8) {
                    float y = base + (float)Math.sin(x / (w * .12f) + phase * Math.PI * 2 + line) * h * .022f;
                    if (x == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                canvas.drawPath(path, paint);
            }
        }

        /** Short red stress marks beside her head: something went wrong. */
        private void stressMarks(Canvas canvas, float cx, float cy, float size) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(SofiInk.dp(getContext(), 4));
            paint.setColor(SofiInk.RED);
            float r1 = size * .30f, r2 = size * .40f;
            for (int i = 0; i < 4; i++) {
                double angle = Math.toRadians(-140 + i * 18);
                canvas.drawLine(cx + (float)Math.cos(angle) * r1, cy + (float)Math.sin(angle) * r1,
                    cx + (float)Math.cos(angle) * r2, cy + (float)Math.sin(angle) * r2, paint);
            }
        }
    }

    // ---- balloons ----

    /** Inner padding a TextView needs so its text sits inside the balloon shape (tail on the left). */
    static int[] padding(Context context, Shape shape) {
        int tail = shape == Shape.CAPTION ? 0 : SofiInk.dp(context, 30);
        int side = SofiInk.dp(context, shape == Shape.CAPTION ? 18 : shape == Shape.BURST ? 44 : 32);
        int vertical = SofiInk.dp(context, shape == Shape.CAPTION ? 14 : shape == Shape.BURST ? 34 : 24);
        return new int[]{tail + side, vertical, side, vertical};
    }

    static final class Balloon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final SofiSkin page;
        private final Shape shape;
        private final float line, tail;

        Balloon(Context context, SofiSkin page, Shape shape) {
            this.page = page;
            this.shape = shape;
            this.line = SofiInk.dp(context, 3);
            this.tail = shape == Shape.CAPTION ? 0 : SofiInk.dp(context, 30);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            RectF body = new RectF(b.left + tail + line, b.top + line, b.right - line, b.bottom - line);
            Path outline = new Path();
            switch (shape) {
                case CAPTION:
                    outline.addRect(body, Path.Direction.CW);
                    break;
                case THOUGHT:
                    outline = cloud(body);
                    float r = Math.min(body.height() * .09f, tail * .42f);
                    float x = body.left - r * .6f, y = body.bottom - r * 1.4f;
                    for (int i = 0; i < 3; i++) {
                        Path dot = new Path();
                        dot.addCircle(x, y, r, Path.Direction.CW);
                        outline.op(dot, Path.Op.UNION);
                        x -= r * 1.9f; y += r * .5f; r *= .62f;
                    }
                    break;
                case BURST:
                    outline = burst(body);
                    break;
                default:
                    float radius = Math.min(body.height() * .5f, body.width() * .2f);
                    outline.addRoundRect(body, radius, radius, Path.Direction.CW);
                    Path pointer = new Path();
                    float joint = body.top + body.height() * .62f;
                    pointer.moveTo(body.left + radius * .5f, joint - body.height() * .12f);
                    pointer.lineTo(b.left + line, joint + body.height() * .16f);
                    pointer.lineTo(body.left + radius * .7f, joint + body.height() * .08f);
                    pointer.close();
                    outline.op(pointer, Path.Op.UNION);
            }
            paint.setPathEffect(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(page.panel);
            canvas.drawPath(outline, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(line);
            paint.setColor(shape == Shape.BURST ? SofiInk.RED : page.stroke);
            if (shape == Shape.WHISPER) paint.setPathEffect(new DashPathEffect(new float[]{line * 3, line * 2.2f}, 0));
            canvas.drawPath(outline, paint);
        }

        /** Scalloped thought cloud around the body rectangle. */
        private static Path cloud(RectF body) {
            Path cloud = new Path();
            RectF core = new RectF(body);
            float bump = Math.min(body.height(), body.width()) * .16f;
            core.inset(bump * .7f, bump * .7f);
            cloud.addRoundRect(core, bump, bump, Path.Direction.CW);
            int across = Math.max(3, Math.round(core.width() / (bump * 1.5f)));
            int down = Math.max(2, Math.round(core.height() / (bump * 1.5f)));
            for (int i = 0; i <= across; i++) {
                float x = core.left + core.width() * i / across;
                addBump(cloud, x, core.top, bump);
                addBump(cloud, x, core.bottom, bump);
            }
            for (int i = 1; i < down; i++) {
                float y = core.top + core.height() * i / down;
                addBump(cloud, core.left, y, bump);
                addBump(cloud, core.right, y, bump);
            }
            return cloud;
        }

        private static void addBump(Path into, float x, float y, float r) {
            Path circle = new Path();
            circle.addCircle(x, y, r, Path.Direction.CW);
            into.op(circle, Path.Op.UNION);
        }

        /** Jagged burst for errors: an exclamation shape in manga lettering. */
        private static Path burst(RectF body) {
            Path burst = new Path();
            int spikes = 22;
            float cx = body.centerX(), cy = body.centerY();
            float rx = body.width() / 2, ry = body.height() / 2;
            for (int i = 0; i < spikes * 2; i++) {
                double angle = Math.PI * 2 * i / (spikes * 2);
                float k = i % 2 == 0 ? 1f : .84f - (i % 4 == 1 ? .04f : 0);
                float x = cx + (float)Math.cos(angle) * rx * k, y = cy + (float)Math.sin(angle) * ry * k;
                if (i == 0) burst.moveTo(x, y); else burst.lineTo(x, y);
            }
            burst.close();
            return burst;
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
