package local.phoenix.clearcamera;

import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * Lightweight UI animation helpers for smooth button presses,
 * crossfades, and panel transitions at high refresh rates.
 */
final class Anim {
    static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.8f);
    static final OvershootInterpolator SPRING = new OvershootInterpolator(1.6f);

    static void springPress(View v) {
        v.setOnTouchListener((view, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.90f).scaleY(0.90f).setDuration(90).setInterpolator(DECEL).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(SPRING).start();
            }
            return false;
        });
    }

    static void fadePanel(View v, boolean show, int ms) {
        v.animate().cancel();
        if (show) {
            if (v.getVisibility() != View.VISIBLE) {
                v.setAlpha(0f);
                v.setScaleX(1.03f);
                v.setScaleY(1.03f);
                v.setVisibility(View.VISIBLE);
            }
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ms).setInterpolator(DECEL).withEndAction(null).start();
        } else if (v.getVisibility() == View.VISIBLE) {
            v.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(ms).setInterpolator(DECEL)
                    .withEndAction(() -> v.setVisibility(View.GONE)).start();
        }
    }

    static void slideOverlay(View v, boolean show, float dyPx, int ms) {
        v.animate().cancel();
        if (show) {
            if (v.getVisibility() != View.VISIBLE) {
                v.setAlpha(0f);
                v.setTranslationY(dyPx);
                v.setVisibility(View.VISIBLE);
            }
            v.animate().alpha(1f).translationY(0f).setDuration(ms).setInterpolator(DECEL).withEndAction(null).start();
        } else if (v.getVisibility() == View.VISIBLE) {
            v.animate().alpha(0f).translationY(dyPx).setDuration(ms).setInterpolator(DECEL)
                    .withEndAction(() -> v.setVisibility(View.GONE)).start();
        }
    }

    static ValueAnimator tween(float from, float to, int ms, ValueAnimator.AnimatorUpdateListener onUpdate) {
        ValueAnimator va = ValueAnimator.ofFloat(from, to);
        va.setDuration(ms);
        va.setInterpolator(DECEL);
        va.addUpdateListener(onUpdate);
        va.start();
        return va;
    }
}
