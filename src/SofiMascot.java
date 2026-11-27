package dev.jarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;

final class SofiMascot extends View {
    enum State { STARTUP, IDLE, LISTENING, PROCESSING, THINKING, SPEAKING, SUCCESS, CONFUSED, SURPRISED, MUSIC, ERROR, OFFLINE, SLEEP }

    private final SofiSkin skin;
    private final SharedPreferences preferences;
    private final int effects;
    private final Handler schedule = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path eyelid = new Path();
    private final RectF art = new RectF();
    private final android.graphics.ColorFilter themeTint;
    private Bitmap picture;
    private boolean openEyes = true;
    private int mouth;
    private int gaze;
    private State state = State.STARTUP;

    private final Runnable blink = new Runnable() {
        @Override public void run() {
            if (!visible() || !animatedIdle()) return;
            openEyes = false;
            gaze = random.nextInt(3) - 1;
            invalidate(eyesBounds());
            schedule.postDelayed(unblink, 135);
        }
    };
    private final Runnable unblink = () -> {
        openEyes = true;
        invalidate(eyesBounds());
        armBlink();
    };
    private final Runnable lip = new Runnable() {
        @Override public void run() {
            if (!visible() || state != State.SPEAKING || !preferences.getBoolean("mascotMouth", true)) return;
            mouth = mouth == 2 ? 0 : mouth + 1;
            invalidate(mouthBounds());
            schedule.postDelayed(this, effects == 0 ? 235 : 145 + random.nextInt(80));
        }
    };

    SofiMascot(Context context, SofiSkin skin) {
        super(context);
        this.skin = skin;
        preferences = SofiAssistantSettings.prefs(context);
        effects = SofiSkin.effects(context);
        themeTint = null; // the art is never recoloured; night only dims it
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void state(State next) {
        if (state == next) return;
        state = next;
        restartEffects();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (picture == null) picture = load(getContext(), "sofi.webp");
        restartEffects();
    }

    @Override protected void onDetachedFromWindow() {
        schedule.removeCallbacksAndMessages(null);
        picture = null;
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (schedule != null) restartEffects();
    }

    private boolean visible() { return isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown(); }

    private boolean animatedIdle() {
        return effects > 0 && preferences.getBoolean("mascotBlink", true) &&
            (state == State.IDLE || state == State.MUSIC || state == State.LISTENING || state == State.THINKING);
    }

    private void restartEffects() {
        schedule.removeCallbacksAndMessages(null);
        openEyes = true;
        mouth = 0;
        if (!visible() || effects < 0) return;
        if (state == State.SPEAKING && preferences.getBoolean("mascotMouth", true)) schedule.post(lip);
        else armBlink();
    }

    private void armBlink() {
        if (visible() && animatedIdle()) schedule.postDelayed(blink, 3000 + random.nextInt(5001));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (picture == null) return;
        // Fill the panel like a manga figure: cover the frame, keep the head inside, crop the jacket if needed.
        float scale = Math.max((float)getWidth() / picture.getWidth(), (float)getHeight() / picture.getHeight()) * 0.94f;
        float width = scale * picture.getWidth();
        float height = scale * picture.getHeight();
        float top = Math.max(getHeight() - height, Math.min(0, getHeight() * .04f));
        if (height > getHeight()) top = getHeight() * .04f;
        art.set((getWidth() - width) / 2, top, (getWidth() + width) / 2, top + height);
        paint.setAlpha(state == State.SLEEP ? 170 : skin.light ? 255 : 214);
        paint.setColorFilter(themeTint);
        canvas.drawBitmap(picture, null, art, paint);
        paint.setColorFilter(null);
        paint.setAlpha(255);
        if (!openEyes && state != State.SLEEP) { // asleep she is only dimmed: painted eyelids at this scale look wrong
            drawEyelid(canvas, 0.411f, 0.311f, -12);
            drawEyelid(canvas, 0.585f, 0.280f, -14);
        } else if (effects > 1 && gaze != 0 && state == State.IDLE) {
            paint.setColor(0x65faf0ff);
            canvas.drawCircle(x(0.414f + gaze * .003f), y(0.307f), width * .0038f, paint);
            canvas.drawCircle(x(0.587f + gaze * .003f), y(0.277f), width * .0038f, paint);
        }
        if (mouth > 0 && state == State.SPEAKING) {
            paint.setColor(0xff613645);
            canvas.save();
            canvas.rotate(-11, x(.526f), y(.385f));
            canvas.drawOval(x(.503f), y(.383f), x(.549f), y(.388f + mouth * .0035f), paint);
            if (mouth == 2) {
                paint.setColor(0xffe58ca2);
                canvas.drawOval(x(.516f), y(.388f), x(.538f), y(.394f), paint);
            }
            canvas.restore();
        }
    }

    private void drawEyelid(Canvas canvas, float cx, float cy, int degrees) {
        canvas.save();
        canvas.rotate(degrees, x(cx), y(cy));
        paint.setColor(0xffd99aad);
        canvas.drawOval(x(cx - .047f), y(cy - .019f), x(cx + .047f), y(cy + .014f), paint);
        paint.setColor(0xff3e253c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(1, art.width() * .005f));
        eyelid.reset();
        eyelid.moveTo(x(cx - .048f), y(cy - .002f));
        eyelid.quadTo(x(cx), y(cy + .018f), x(cx + .050f), y(cy - .004f));
        canvas.drawPath(eyelid, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    private float x(float fraction) { return art.left + art.width() * fraction; }
    private float y(float fraction) { return art.top + art.height() * fraction; }
    private android.graphics.Rect eyesBounds() {
        return new android.graphics.Rect((int)x(.34f), (int)y(.24f), (int)x(.66f), (int)y(.36f));
    }
    private android.graphics.Rect mouthBounds() {
        return new android.graphics.Rect((int)x(.47f), (int)y(.36f), (int)x(.58f), (int)y(.42f));
    }

    static Bitmap load(Context context, String name) {
        try (InputStream image = context.getAssets().open("sofi-mascot/" + name)) {
            return BitmapFactory.decodeStream(image);
        } catch (IOException unavailable) {
            return null;
        }
    }
}
