package local.phoenix.clearcamera;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/**
 * Floating lens switcher + expandable smooth zoom-in ruler.
 * Preserves SM-N986N safety: 0.5x maps to ULTRA (ID 2) and 1x-8x map to MAIN digital crop (ID 0).
 */
final class ZoomBar extends LinearLayout {
    interface Listener {
        void onSelectLens(String lensId, float zoom);
        void onScrubZoom(float zoom);
    }

    private final Listener listener;
    private final LinearLayout pillRow;
    private final Button ultraBtn, mainBtn, twoBtn, fiveBtn, toggleSliderBtn;
    private final ZoomRuler ruler;

    private boolean expanded = false;
    private ValueAnimator zoomAnim;
    private float currentZoom = 1f;
    private float maxZoom = 8f;
    private String currentLens = CameraActivity.MAIN;

    ZoomBar(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        float d = context.getResources().getDisplayMetrics().density;

        ruler = new ZoomRuler(context);
        ruler.setVisibility(GONE);
        LinearLayout.LayoutParams rulerLp = new LinearLayout.LayoutParams(Math.round(310 * d), Math.round(54 * d));
        rulerLp.bottomMargin = Math.round(8 * d);
        addView(ruler, rulerLp);

        pillRow = new LinearLayout(context);
        pillRow.setOrientation(HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(999f);
        bg.setColor(0x88141518);
        bg.setStroke(Math.max(1, Math.round(d)), 0x33FFFFFF);
        pillRow.setBackground(bg);
        pillRow.setPadding(Math.round(5 * d), Math.round(4 * d), Math.round(5 * d), Math.round(4 * d));

        ultraBtn = makePill("0.5×", d, () -> pickPreset(CameraActivity.ULTRA, 1f));
        mainBtn = makePill("1×", d, () -> pickPreset(CameraActivity.MAIN, 1f));
        twoBtn = makePill("2×", d, () -> pickPreset(CameraActivity.MAIN, 2f));
        twoBtn.setContentDescription("Two times digital zoom on main lens");
        fiveBtn = makePill("5×", d, () -> pickPreset(CameraActivity.MAIN, 5f));
        fiveBtn.setContentDescription("Five times digital zoom on main lens");
        toggleSliderBtn = makePill("⊕", d, this::toggleRuler);
        toggleSliderBtn.setContentDescription("Toggle zoom ruler");

        pillRow.addView(ultraBtn, pillLp(d));
        pillRow.addView(mainBtn, pillLp(d));
        pillRow.addView(twoBtn, pillLp(d));
        pillRow.addView(fiveBtn, pillLp(d));
        pillRow.addView(toggleSliderBtn, pillLp(d));
        addView(pillRow, new LayoutParams(-2, -2));
    }

    private LayoutParams pillLp(float d) {
        LayoutParams lp = new LayoutParams(Math.round(44 * d), Math.round(32 * d));
        lp.leftMargin = Math.round(2 * d);
        lp.rightMargin = Math.round(2 * d);
        return lp;
    }

    private Button makePill(String text, float d, Runnable action) {
        Button b = new Button(getContext());
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(11.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setSingleLine(true);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setBackground(null);
        b.setTextColor(Color.WHITE);
        Anim.springPress(b);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void toggleRuler() {
        expanded = !expanded;
        Anim.slideOverlay(ruler, expanded, getResources().getDisplayMetrics().density * 14f, 180);
        stylePill(toggleSliderBtn, expanded);
    }

    private void pickPreset(String targetLens, float targetZoom) {
        float clamped = Math.min(maxZoom, Math.max(1f, targetZoom));
        if (!targetLens.equals(currentLens)) {
            if (zoomAnim != null) zoomAnim.cancel();
            listener.onSelectLens(targetLens, clamped);
            return;
        }
        if (Math.abs(currentZoom - clamped) < 0.03f) {
            toggleRuler();
            return;
        }
        animateZoomTo(clamped);
    }

    void animateZoomTo(float targetZoom) {
        float clamped = Math.min(maxZoom, Math.max(1f, targetZoom));
        if (zoomAnim != null) zoomAnim.cancel();
        zoomAnim = Anim.tween(currentZoom, clamped, 190, a -> {
            float z = (float) a.getAnimatedValue();
            currentZoom = z;
            ruler.invalidate();
            listener.onScrubZoom(z);
        });
    }

    void update(String lens, float zoom, float maxZ, boolean mainOnly, boolean allowZoom, boolean enabled) {
        currentLens = lens;
        currentZoom = zoom;
        maxZoom = Math.max(1f, maxZ);

        ultraBtn.setVisibility(mainOnly ? GONE : VISIBLE);
        twoBtn.setVisibility(allowZoom ? VISIBLE : GONE);
        fiveBtn.setVisibility(allowZoom && maxZoom >= 4.5f ? VISIBLE : GONE);
        toggleSliderBtn.setVisibility(allowZoom ? VISIBLE : GONE);

        if (!allowZoom && expanded) {
            expanded = false;
            ruler.setVisibility(GONE);
        }

        for (Button b : new Button[]{ultraBtn, mainBtn, twoBtn, fiveBtn, toggleSliderBtn}) {
            b.setEnabled(enabled);
        }
        boolean isUltra = CameraActivity.ULTRA.equals(lens);
        boolean isMain = CameraActivity.MAIN.equals(lens);

        stylePill(ultraBtn, isUltra);
        stylePill(mainBtn, isMain && zoom < 1.65f);
        stylePill(twoBtn, isMain && zoom >= 1.65f && zoom < 3.6f);
        stylePill(fiveBtn, isMain && zoom >= 3.6f);
        stylePill(toggleSliderBtn, expanded);

        if (isMain && zoom > 1.05f && zoom < 1.65f) mainBtn.setText(String.format(Locale.US, "%.1f×", zoom));
        else mainBtn.setText("1×");
        if (isMain && zoom >= 1.65f && zoom < 3.6f) twoBtn.setText(String.format(Locale.US, "%.1f×", zoom));
        else twoBtn.setText("2×");
        if (isMain && zoom >= 3.6f) fiveBtn.setText(String.format(Locale.US, "%.1f×", zoom));
        else fiveBtn.setText("5×");

        ruler.invalidate();
    }

    private void stylePill(Button b, boolean active) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(active ? 0xFFFFFFFF : 0x00000000);
        b.setBackground(d);
        b.setTextColor(active ? 0xFF0C0C0E : 0xFFEAECEF);
    }

    private final class ZoomRuler extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ZoomRuler(Context context) {
            super(context);
            float d = context.getResources().getDisplayMetrics().density;
            bgPaint.setColor(0x99121316);
            tickPaint.setColor(0x78FFFFFF);
            tickPaint.setStrokeWidth(Math.max(1.2f, 1.2f * d));
            accentPaint.setColor(0xFFFFD60A);
            accentPaint.setStrokeWidth(Math.max(2.2f, 2.2f * d));
            textPaint.setColor(Color.WHITE);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(11f * d);
            textPaint.setTextAlign(Paint.Align.CENTER);
        }

        private float toFrac(float zoomVal) {
            if (CameraActivity.ULTRA.equals(currentLens)) return 0f;
            float norm = (float) (Math.log(Math.max(1f, zoomVal)) / Math.log(Math.max(1.5f, maxZoom)));
            return 0.14f + 0.86f * Math.max(0f, Math.min(1f, norm));
        }

        private void applyTouch(float x) {
            float d = getResources().getDisplayMetrics().density;
            float pad = 18f * d;
            float usable = Math.max(1f, getWidth() - 2 * pad);
            float f = Math.max(0f, Math.min(1f, (x - pad) / usable));
            if (f < 0.09f && ultraBtn.getVisibility() == VISIBLE) {
                if (!CameraActivity.ULTRA.equals(currentLens)) {
                    listener.onSelectLens(CameraActivity.ULTRA, 1f);
                }
                return;
            }
            float norm = Math.max(0f, Math.min(1f, (f - 0.14f) / 0.86f));
            float targetZoom = (float) Math.pow(Math.max(1.5f, maxZoom), norm);
            if (CameraActivity.ULTRA.equals(currentLens)) {
                listener.onSelectLens(CameraActivity.MAIN, targetZoom);
            } else {
                currentZoom = targetZoom;
                listener.onScrubZoom(targetZoom);
                invalidate();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                if (zoomAnim != null) zoomAnim.cancel();
                applyTouch(e.getX());
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float d = getResources().getDisplayMetrics().density;
            float pad = 18f * d;
            float usable = getWidth() - 2 * pad;
            canvas.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), 16f * d, 16f * d, bgPaint);

            String label = CameraActivity.ULTRA.equals(currentLens)
                    ? "0.5× WIDE"
                    : String.format(Locale.US, "%.1f×", currentZoom);
            textPaint.setColor(0xFFFFD60A);
            canvas.drawText(label, getWidth() * 0.5f, 16f * d, textPaint);

            int ticks = 28;
            float topY = 26f * d;
            float botY = 44f * d;
            for (int i = 0; i <= ticks; i++) {
                float tx = pad + usable * (i / (float) ticks);
                boolean major = (i % 7 == 0);
                tickPaint.setAlpha(major ? 220 : 110);
                float hTop = major ? topY - 3f * d : topY + 2f * d;
                canvas.drawLine(tx, hTop, tx, botY, tickPaint);
            }

            float curX = pad + usable * toFrac(currentZoom);
            canvas.drawLine(curX, topY - 5f * d, curX, botY + 3f * d, accentPaint);
        }
    }
}
