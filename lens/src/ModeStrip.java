package local.phoenix.clearcamera;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * Smooth animated mode strip matching the mockup:
 * - Primary carousel: NIGHT | VIDEO | PHOTO | PORTRAIT | MORE with a sliding white pill
 * - Sub-mode badge: centered white [ MODE × ] pill (e.g. PRO ×) when a MORE mode is active
 */
final class ModeStrip extends FrameLayout {
    interface Listener {
        void onModeSelected(Mode m);
        void onMoreClicked();
        void onExitSubMode();
    }

    private static final Mode[] TABS = {Mode.NIGHT, Mode.VIDEO, Mode.PHOTO, Mode.PORTRAIT, null};
    private static final String[] LABELS = {"NIGHT", "VIDEO", "PHOTO", "PORTRAIT", "MORE"};

    private final ArgbEvaluator argb = new ArgbEvaluator();
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final HorizontalScrollView scroller;
    private final LinearLayout row;
    private final List<TextView> tabViews = new ArrayList<>();
    private final Button subPill;

    private int activeIdx = 2; // PHOTO
    private float pillLeft = 0f, pillWidth = 0f;
    private boolean initialized = false;
    private ValueAnimator slideAnim;
    private Listener listener;

    ModeStrip(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        float d = context.getResources().getDisplayMetrics().density;
        pillPaint.setColor(Color.WHITE);

        scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(OVER_SCROLL_NEVER);

        row = new LinearLayout(context) {
            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (pillWidth > 0f) {
                    float padY = 6f * d;
                    RectF rect = new RectF(pillLeft, padY, pillLeft + pillWidth, getHeight() - padY);
                    canvas.drawRoundRect(rect, 999f, 999f, pillPaint);
                }
                super.dispatchDraw(canvas);
            }
        };
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int sidePad = Math.round(16 * d);
        row.setPadding(sidePad, 0, sidePad, 0);

        for (int i = 0; i < LABELS.length; i++) {
            final int idx = i;
            TextView tv = new TextView(context);
            tv.setText(LABELS[i]);
            tv.setTextSize(12.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setLetterSpacing(0.08f);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setPadding(Math.round(16 * d), Math.round(6 * d), Math.round(16 * d), Math.round(6 * d));
            tv.setTextColor(idx == activeIdx ? 0xFF0C0C0E : 0xFFB8B8BE);
            tv.setClickable(true);
            tv.setFocusable(true);
            Anim.springPress(tv);
            tv.setOnClickListener(v -> {
                if (TABS[idx] == null) listener.onMoreClicked();
                else listener.onModeSelected(TABS[idx]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Math.round(42 * d));
            if (i > 0) lp.leftMargin = Math.round(4 * d);
            row.addView(tv, lp);
            tabViews.add(tv);
        }

        scroller.addView(row, new FrameLayout.LayoutParams(-2, -1));
        addView(scroller, new LayoutParams(-2, -1, Gravity.CENTER));

        subPill = new Button(context);
        subPill.setAllCaps(true);
        subPill.setTextSize(12.5f);
        subPill.setTypeface(Typeface.DEFAULT_BOLD);
        subPill.setLetterSpacing(0.08f);
        subPill.setTextColor(0xFF0C0C0E);
        subPill.setPadding(Math.round(18 * d), 0, Math.round(16 * d), 0);
        subPill.setMinHeight(0);
        subPill.setMinimumHeight(0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(999f);
        bg.setColor(Color.WHITE);
        subPill.setBackground(bg);
        Anim.springPress(subPill);
        subPill.setOnClickListener(v -> listener.onExitSubMode());
        subPill.setVisibility(GONE);
        addView(subPill, new LayoutParams(-2, Math.round(32 * d), Gravity.CENTER));

        row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!initialized && tabViews.get(activeIdx).getWidth() > 0) {
                initialized = true;
                snapTo(activeIdx);
            }
        });
    }

    void update(Mode mode, boolean moreOpen, boolean enabled) {
        for (TextView tv : tabViews) tv.setEnabled(enabled);
        subPill.setEnabled(enabled);

        int idx = -1;
        if (moreOpen) {
            idx = TABS.length - 1;
        } else {
            for (int i = 0; i < TABS.length - 1; i++) {
                if (TABS[i] == mode) {
                    idx = i;
                    break;
                }
            }
        }

        if (idx >= 0) {
            Anim.fadePanel(scroller, true, 180);
            Anim.fadePanel(subPill, false, 150);
            setActiveTab(idx);
        } else {
            subPill.setText(mode.title.toUpperCase(Locale.US) + "  ✕");
            Anim.fadePanel(scroller, false, 150);
            Anim.fadePanel(subPill, true, 180);
        }
    }

    private void setActiveTab(int newIdx) {
        if (newIdx == activeIdx && initialized) return;
        int prevIdx = activeIdx;
        activeIdx = newIdx;
        TextView target = tabViews.get(newIdx);
        if (target.getWidth() == 0) {
            post(() -> snapTo(newIdx));
            return;
        }
        if (!initialized) {
            initialized = true;
            snapTo(newIdx);
            return;
        }
        float startL = pillLeft, startW = pillWidth;
        float endL = target.getLeft(), endW = target.getWidth();
        if (slideAnim != null) slideAnim.cancel();
        slideAnim = Anim.tween(0f, 1f, 220, a -> {
            float f = (float) a.getAnimatedValue();
            pillLeft = startL + (endL - startL) * f;
            pillWidth = startW + (endW - startW) * f;
            for (int i = 0; i < tabViews.size(); i++) {
                TextView tv = tabViews.get(i);
                if (i == newIdx) {
                    tv.setTextColor((Integer) argb.evaluate(f, 0xFFB8B8BE, 0xFF0C0C0E));
                } else if (i == prevIdx) {
                    tv.setTextColor((Integer) argb.evaluate(f, 0xFF0C0C0E, 0xFFB8B8BE));
                } else {
                    tv.setTextColor(0xFFB8B8BE);
                }
            }
            row.invalidate();
        });
        int scrollX = target.getLeft() - (scroller.getWidth() - target.getWidth()) / 2;
        scroller.smoothScrollTo(Math.max(0, scrollX), 0);
    }

    private void snapTo(int idx) {
        TextView target = tabViews.get(idx);
        pillLeft = target.getLeft();
        pillWidth = target.getWidth();
        for (int i = 0; i < tabViews.size(); i++) {
            tabViews.get(i).setTextColor(i == idx ? 0xFF0C0C0E : 0xFFB8B8BE);
        }
        row.invalidate();
        int scrollX = target.getLeft() - (scroller.getWidth() - target.getWidth()) / 2;
        scroller.scrollTo(Math.max(0, scrollX), 0);
    }
}
