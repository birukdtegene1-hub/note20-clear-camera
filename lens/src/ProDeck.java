package local.phoenix.clearcamera;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * Live Pro control dock matching the reference screens:
 * - Bottom row of 7 circular parameter pills: Reset, ISO, Shutter, EV, Focus, WB, Metering
 * - Live telemetry readouts when in Auto mode (e.g. A 400, A 1/60s)
 * - Top expandable tick-mark ruler bar with active parameter badge
 */
final class ProDeck extends LinearLayout {
    interface Listener {
        void onProChanged();
    }

    private static final int PARAM_NONE = -1, PARAM_ISO = 0, PARAM_SHUTTER = 1, PARAM_EV = 2, PARAM_FOCUS = 3, PARAM_WB = 4;
    private static final int[] ISO_VALS = {50, 100, 200, 400, 800, 1600, 3200};
    private static final int[] SHUTTER_DENOMS = {4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2, 1};
    private static final int[] WB_MODES = {1, 2, 3, 5, 6, 8};
    private static final String[] WB_LABELS = {"Auto", "3200K", "4000K", "5500K", "6500K", "7500K"};

    private final Studio studio;
    private final Prefs prefs;
    private final Listener listener;
    private final TextView badge;
    private final TickRuler ruler;
    private final LinearLayout rulerWrap;
    private final FrameLayout[] circles = new FrameLayout[7];
    private final TextView[] values = new TextView[7];

    private int activeParam = PARAM_NONE;
    private boolean movieMode = false;
    private int liveIso = 0;
    private long liveExpNs = 0;

    ProDeck(Context context, Studio studio, Prefs prefs, Listener listener) {
        super(context);
        this.studio = studio;
        this.prefs = prefs;
        this.listener = listener;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        float d = context.getResources().getDisplayMetrics().density;

        rulerWrap = new LinearLayout(context);
        rulerWrap.setOrientation(VERTICAL);
        rulerWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        rulerWrap.setVisibility(GONE);

        badge = new TextView(context);
        badge.setTextSize(11f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(0xFF0C0C0E);
        badge.setPadding(Math.round(12 * d), Math.round(4 * d), Math.round(12 * d), Math.round(4 * d));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(Math.round(6 * d));
        badgeBg.setColor(0xFF4CD4F0);
        badge.setBackground(badgeBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.bottomMargin = Math.round(6 * d);
        rulerWrap.addView(badge, blp);

        ruler = new TickRuler(context);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.round(46 * d));
        rlp.bottomMargin = Math.round(6 * d);
        rulerWrap.addView(ruler, rlp);
        addView(rulerWrap, new LayoutParams(-1, -2));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setBackgroundColor(0x66000000);
        row.setPadding(Math.round(4 * d), Math.round(8 * d), Math.round(4 * d), Math.round(6 * d));

        String[] names = {"Reset", "ISO", "1/s", "EV", "AF", "WB", "AE"};
        int[] icons = {R.drawable.ic_reset, 0, 0, 0, R.drawable.ic_focus_box, 0, 0};

        for (int i = 0; i < 7; i++) {
            final int slot = i;
            LinearLayout col = new LinearLayout(context);
            col.setOrientation(VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setClickable(true);
            col.setFocusable(true);
            Anim.springPress(col);

            FrameLayout circle = new FrameLayout(context);
            circle.setBackground(circleBg(false, d));
            if (icons[i] != 0) {
                ImageView iv = new ImageView(context);
                iv.setImageResource(icons[i]);
                iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                circle.addView(iv, new FrameLayout.LayoutParams(Math.round(18 * d), Math.round(18 * d), Gravity.CENTER));
            } else {
                TextView cap = new TextView(context);
                cap.setText(names[i]);
                cap.setTextSize(10f);
                cap.setTypeface(Typeface.DEFAULT_BOLD);
                cap.setTextColor(Color.WHITE);
                cap.setGravity(Gravity.CENTER);
                circle.addView(cap, new FrameLayout.LayoutParams(-1, -1));
            }
            col.addView(circle, new LinearLayout.LayoutParams(Math.round(36 * d), Math.round(36 * d)));

            TextView val = new TextView(context);
            val.setTextSize(9.5f);
            val.setTextColor(0xFFDADAE0);
            val.setGravity(Gravity.CENTER);
            val.setSingleLine(true);
            val.setPadding(0, Math.round(4 * d), 0, 0);
            col.addView(val, new LinearLayout.LayoutParams(-2, -2));

            col.setOnClickListener(v -> onSlotTap(slot));
            circles[i] = circle;
            values[i] = val;
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        addView(row, new LayoutParams(-1, -2));
        refresh(false);
    }

    private GradientDrawable circleBg(boolean selected, float d) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(selected ? 0x444CD4F0 : 0x38FFFFFF);
        g.setStroke(Math.round((selected ? 1.8f : 1f) * d), selected ? 0xFF4CD4F0 : 0x44FFFFFF);
        return g;
    }

    private void onSlotTap(int slot) {
        if (slot == 0) {
            studio.reset();
            activeParam = PARAM_NONE;
            Anim.slideOverlay(rulerWrap, false, getResources().getDisplayMetrics().density * 12f, 160);
            refresh(movieMode);
            listener.onProChanged();
            return;
        }
        if (slot == 6) {
            prefs.metering = (prefs.metering + 1) % Prefs.METERING_LABELS.length;
            prefs.save();
            refresh(movieMode);
            listener.onProChanged();
            return;
        }
        int param = slot - 1;
        if (activeParam == param) {
            activeParam = PARAM_NONE;
            Anim.slideOverlay(rulerWrap, false, getResources().getDisplayMetrics().density * 12f, 160);
        } else {
            activeParam = param;
            Anim.slideOverlay(rulerWrap, true, getResources().getDisplayMetrics().density * 12f, 180);
        }
        refresh(movieMode);
    }

    void updateTelemetry(int iso, long expNs) {
        if (iso <= 0 && expNs <= 0) return;
        this.liveIso = iso;
        this.liveExpNs = expNs;
        if (!studio.manual) {
            values[1].setText(iso > 0 ? ("A " + iso) : "Auto");
            values[2].setText(expNs > 0 ? ("A " + formatExp(expNs)) : "Auto");
        }
    }

    private static String formatExp(long ns) {
        if (ns >= 500_000_000L) return String.format(Locale.US, "%.1fs", ns / 1e9);
        int denom = Math.max(1, (int) Math.round(1_000_000_000.0 / ns));
        return "1/" + denom + "s";
    }

    void refresh(boolean movie) {
        this.movieMode = movie;
        float d = getResources().getDisplayMetrics().density;
        values[0].setText("Reset");
        values[1].setText(studio.manual ? String.valueOf(studio.iso) : (liveIso > 0 ? ("A " + liveIso) : "Auto"));
        values[2].setText(studio.manual ? ("1/" + studio.shutter + "s") : (liveExpNs > 0 ? ("A " + formatExp(liveExpNs)) : "Auto"));
        values[3].setText(String.format(Locale.US, "%+.1f", studio.ev / 10f));
        values[4].setText(studio.focus < 0 ? "Auto" : (studio.focus == 0 ? "∞" : String.format(Locale.US, "%.2f", studio.focus)));
        int wbIdx = 0;
        for (int i = 0; i < WB_MODES.length; i++) if (WB_MODES[i] == studio.wb) wbIdx = i;
        values[5].setText(WB_LABELS[wbIdx]);
        values[6].setText(Prefs.METERING_LABELS[prefs.metering]);

        for (int i = 0; i < 7; i++) {
            boolean active = (i >= 1 && i <= 5) && (i - 1) == activeParam;
            circles[i].setBackground(circleBg(active, d));
            values[i].setTextColor(active ? 0xFF4CD4F0 : 0xFFDADAE0);
        }

        if (activeParam >= 0) {
            badge.setText(badgeLabel());
            ruler.invalidate();
        }
    }

    private String badgeLabel() {
        return switch (activeParam) {
            case PARAM_ISO -> "ISO: " + (studio.manual ? studio.iso : "AUTO");
            case PARAM_SHUTTER -> "SHUTTER: " + (studio.manual ? ("1/" + studio.shutter + " s") : "AUTO");
            case PARAM_EV -> String.format(Locale.US, "EV: %+.1f", studio.ev / 10f);
            case PARAM_FOCUS -> studio.focus < 0 ? "FOCUS: AUTO" : String.format(Locale.US, "FOCUS: %.2f", studio.focus);
            case PARAM_WB -> "WB: " + values[5].getText();
            default -> "";
        };
    }

    private float currentFraction() {
        switch (activeParam) {
            case PARAM_ISO: {
                if (!studio.manual) return 0f;
                int idx = 0;
                for (int i = 0; i < ISO_VALS.length; i++) if (ISO_VALS[i] == studio.iso) idx = i;
                return (idx + 1) / (float) ISO_VALS.length;
            }
            case PARAM_SHUTTER: {
                if (!studio.manual) return 0f;
                int maxIdx = movieMode ? 7 : SHUTTER_DENOMS.length - 1;
                int idx = 0;
                for (int i = 0; i <= maxIdx; i++) if (SHUTTER_DENOMS[i] == studio.shutter) idx = i;
                return (idx + 1) / (float) (maxIdx + 1);
            }
            case PARAM_EV:
                return (studio.ev + 20) / 40f;
            case PARAM_FOCUS:
                return studio.focus < 0 ? 0f : 0.05f + 0.95f * studio.focus;
            case PARAM_WB: {
                int idx = 0;
                for (int i = 0; i < WB_MODES.length; i++) if (WB_MODES[i] == studio.wb) idx = i;
                return idx / (float) (WB_MODES.length - 1);
            }
            default:
                return 0.5f;
        }
    }

    private void applyFraction(float f) {
        f = Math.max(0f, Math.min(1f, f));
        switch (activeParam) {
            case PARAM_ISO:
                if (f < 0.08f) studio.manual = false;
                else {
                    studio.manual = true;
                    int idx = Math.min(ISO_VALS.length - 1, Math.round(((f - 0.08f) / 0.92f) * (ISO_VALS.length - 1)));
                    studio.iso = ISO_VALS[idx];
                }
                break;
            case PARAM_SHUTTER: {
                int maxIdx = movieMode ? 7 : SHUTTER_DENOMS.length - 1;
                if (f < 0.08f) studio.manual = false;
                else {
                    studio.manual = true;
                    int idx = Math.min(maxIdx, Math.round(((f - 0.08f) / 0.92f) * maxIdx));
                    studio.shutter = SHUTTER_DENOMS[idx];
                }
                break;
            }
            case PARAM_EV:
                studio.manual = false;
                studio.ev = Math.round(f * 40) - 20;
                break;
            case PARAM_FOCUS:
                if (f < 0.05f) studio.focus = -1f;
                else studio.focus = Math.max(0f, Math.min(1f, (f - 0.05f) / 0.95f));
                break;
            case PARAM_WB: {
                int idx = Math.min(WB_MODES.length - 1, Math.round(f * (WB_MODES.length - 1)));
                studio.wb = WB_MODES[idx];
                break;
            }
        }
        refresh(movieMode);
        listener.onProChanged();
    }

    private final class TickRuler extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint symbolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        TickRuler(Context context) {
            super(context);
            float d = context.getResources().getDisplayMetrics().density;
            bgPaint.setColor(0x990D0E12);
            tickPaint.setColor(0x99FFFFFF);
            tickPaint.setStrokeWidth(Math.max(1.2f, 1.2f * d));
            cursorPaint.setColor(0xFF4CD4F0);
            cursorPaint.setStrokeWidth(Math.max(2.4f, 2.4f * d));
            symbolPaint.setColor(0xDDFFFFFF);
            symbolPaint.setTextSize(15f * d);
            symbolPaint.setTypeface(Typeface.DEFAULT_BOLD);
            symbolPaint.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                float d = getResources().getDisplayMetrics().density;
                float pad = 28f * d;
                float f = (e.getX() - pad) / Math.max(1f, getWidth() - 2 * pad);
                applyFraction(f);
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float d = getResources().getDisplayMetrics().density;
            canvas.drawRect(0, 0, getWidth(), getHeight(), bgPaint);
            float cy = getHeight() * 0.5f;
            canvas.drawText("−", 14f * d, cy + 5f * d, symbolPaint);
            canvas.drawText("+", getWidth() - 14f * d, cy + 5f * d, symbolPaint);

            float pad = 28f * d;
            float usable = Math.max(1f, getWidth() - 2 * pad);
            int ticks = 32;
            for (int i = 0; i <= ticks; i++) {
                float tx = pad + usable * (i / (float) ticks);
                boolean tall = (i % 8 == 0);
                float half = tall ? 11f * d : 6f * d;
                tickPaint.setAlpha(tall ? 230 : 120);
                canvas.drawLine(tx, cy - half, tx, cy + half, tickPaint);
            }
            float cx = pad + usable * currentFraction();
            canvas.drawLine(cx, cy - 15f * d, cx, cy + 15f * d, cursorPaint);
        }
    }
}
