package local.phoenix.clearcamera;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/**
 * Animated shutter button: smooth crossfade and circle-to-square morphing
 * between Photo, Video standby, and Recording states, with hold-release callback for burst shots.
 */
final class ShutterButton extends View {
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator argb = new ArgbEvaluator();

    private boolean movie;
    private boolean recording;
    private float movieMorph = 0f;
    private float recordMorph = 0f;
    private ValueAnimator movieAnim, recordAnim;
    private Runnable onRelease;

    ShutterButton(Context context) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(3.5f * d);
        ringPaint.setColor(0xFFE5E5EA);
        fillPaint.setStyle(Paint.Style.FILL);
        setClickable(true);
        setFocusable(true);
    }

    void setOnRelease(Runnable r) { this.onRelease = r; }

    void setMode(boolean movie, boolean recording) {
        if (this.movie != movie) {
            this.movie = movie;
            if (movieAnim != null) movieAnim.cancel();
            movieAnim = Anim.tween(movieMorph, movie ? 1f : 0f, 220, a -> {
                movieMorph = (float) a.getAnimatedValue();
                invalidate();
            });
        }
        if (this.recording != recording) {
            this.recording = recording;
            if (recordAnim != null) recordAnim.cancel();
            recordAnim = Anim.tween(recordMorph, recording ? 1f : 0f, 200, a -> {
                recordMorph = (float) a.getAnimatedValue();
                invalidate();
            });
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            animate().scaleX(0.90f).scaleY(0.90f).setDuration(90).setInterpolator(Anim.DECEL).start();
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(Anim.SPRING).start();
            if (onRelease != null) onRelease.run();
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float cx = getWidth() * 0.5f;
        float cy = getHeight() * 0.5f;
        float outerR = Math.min(cx, cy) - 3f * d;

        int ringColor = (Integer) argb.evaluate(movieMorph, 0xFFF2F2F7, 0xFFFF3B30);
        ringPaint.setColor(ringColor);
        canvas.drawCircle(cx, cy, outerR, ringPaint);

        int fillColor = (Integer) argb.evaluate(movieMorph, Color.WHITE, 0xFFFF3B30);
        fillPaint.setColor(fillColor);

        float maxHalf = outerR - 6f * d;
        float minHalf = outerR * 0.40f;
        float half = maxHalf + (minHalf - maxHalf) * recordMorph;
        float corner = half * (1f - 0.72f * recordMorph);
        canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, corner, corner, fillPaint);
    }
}
