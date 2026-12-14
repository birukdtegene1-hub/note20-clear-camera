package local.phoenix.clearcamera;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-viewfinder translucent frosted MORE mode grid matching the attached reference:
 * 3 columns of circular dark-glass buttons with crisp vector icons and uppercase labels.
 */
final class MoreOverlay extends FrameLayout {
    interface Listener {
        void onPickMode(Mode mode);
        void onOpenExpertRaw();
        void onDismiss();
    }

    private static final class TileItem {
        final Mode mode;
        final String label;
        final int iconRes;
        final boolean isRaw;
        final FrameLayout ring;
        TileItem(Mode m, String l, int ic, boolean raw, FrameLayout r) {
            mode = m; label = l; iconRes = ic; isRaw = raw; ring = r;
        }
    }

    private final List<TileItem> items = new ArrayList<>();
    private final int dp58;

    MoreOverlay(Context context, boolean hasExpertRaw, Listener listener) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        dp58 = Math.round(58 * d);
        setBackgroundColor(0xE0111318);
        setClickable(true);
        setFocusable(true);
        setVisibility(GONE);
        setOnClickListener(v -> listener.onDismiss());

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(24 * d);
        container.setPadding(pad, Math.round(36 * d), pad, Math.round(28 * d));

        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(3);

        List<Object[]> specs = new ArrayList<>();
        specs.add(new Object[]{Mode.PRO, "PRO", R.drawable.ic_mode_pro, false});
        specs.add(new Object[]{Mode.PANORAMA, "PANO", R.drawable.ic_mode_pano, false});
        specs.add(new Object[]{Mode.FOOD, "FOOD", R.drawable.ic_mode_food, false});
        specs.add(new Object[]{Mode.PRO_VIDEO, "MOVIE", R.drawable.ic_mode_video, false});
        specs.add(new Object[]{Mode.SLOW, "SLO-MO", R.drawable.ic_mode_slow, false});
        specs.add(new Object[]{Mode.LAPSE, "TIME-LAPSE", R.drawable.ic_mode_lapse, false});
        specs.add(new Object[]{Mode.NIGHT, "NIGHT", R.drawable.ic_mode_night, false});
        specs.add(new Object[]{Mode.SLOW8, "SLO-MO 8×", R.drawable.ic_mode_slow, false});
        specs.add(new Object[]{Mode.HIGHLIGHTS, "HIGHLIGHTS", R.drawable.ic_mode_highlights, false});
        specs.add(new Object[]{Mode.SPORTS, "SPORTS", R.drawable.ic_mode_sports, false});
        specs.add(new Object[]{Mode.MONO, "MONO", R.drawable.ic_mode_mono, false});
        if (hasExpertRaw) {
            specs.add(new Object[]{null, "EXPERT RAW", R.drawable.ic_mode_raw, true});
        }

        for (Object[] sp : specs) {
            Mode m = (Mode) sp[0];
            String label = (String) sp[1];
            int iconRes = (Integer) sp[2];
            boolean isRaw = (Boolean) sp[3];

            LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription(label);
            Anim.springPress(cell);

            FrameLayout circle = new FrameLayout(context);
            circle.setBackground(circleBg(false, d));
            ImageView iv = new ImageView(context);
            iv.setImageResource(iconRes);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            int iconSz = Math.round(26 * d);
            circle.addView(iv, new LayoutParams(iconSz, iconSz, Gravity.CENTER));
            cell.addView(circle, new LinearLayout.LayoutParams(dp58, dp58));

            TextView tv = new TextView(context);
            tv.setText(label.toUpperCase(Locale.US));
            tv.setTextSize(10.5f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setLetterSpacing(0.06f);
            tv.setTextColor(0xFFEAECEF);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, Math.round(9 * d), 0, 0);
            cell.addView(tv, new LinearLayout.LayoutParams(-2, -2));

            cell.setOnClickListener(v -> {
                if (isRaw) listener.onOpenExpertRaw();
                else listener.onPickMode(m);
            });

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(Math.round(6 * d), Math.round(14 * d), Math.round(6 * d), Math.round(14 * d));
            grid.addView(cell, glp);
            items.add(new TileItem(m, label, iconRes, isRaw, circle));
        }

        container.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(container, new LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, -1, Gravity.CENTER));
    }

    private GradientDrawable circleBg(boolean selected, float d) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(selected ? 0x55FFFFFF : 0x33FFFFFF);
        g.setStroke(Math.round((selected ? 2f : 1f) * d), selected ? 0xFFFFD60A : 0x38FFFFFF);
        return g;
    }

    void setOpen(boolean open, Mode activeMode) {
        float d = getResources().getDisplayMetrics().density;
        for (TileItem item : items) {
            boolean match = item.mode != null && item.mode == activeMode;
            item.ring.setBackground(circleBg(match, d));
        }
        Anim.fadePanel(this, open, 200);
    }
}
