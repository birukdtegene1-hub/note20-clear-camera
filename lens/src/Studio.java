package local.phoenix.clearcamera;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.hardware.camera2.*;
import android.util.Range;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;
import static local.phoenix.clearcamera.CameraActivity.*;

final class Studio {
    static final String[] FILTER_NAMES = {"Normal", "Vivid", "Mono", "Sepia"};
    final CameraActivity c;
    int iso = 200, shutter = 60, wb = CaptureRequest.CONTROL_AWB_MODE_AUTO;
    float focus = -1;
    int ev, filter;
    boolean manual;

    Studio(CameraActivity camera) { c = camera; }

    void reset() {
        manual = false;
        focus = -1;
        wb = CaptureRequest.CONTROL_AWB_MODE_AUTO;
        ev = 0;
        iso = 200;
        shutter = 60;
    }

    static boolean supports(int[] options, int v) {
        if (options != null) for (int n : options) if (v == n) return true;
        return false;
    }

    void apply(CaptureRequest.Builder b) {
        Mode m = c.mode;
        CameraCharacteristics info = c.info;
        if (m.slow()) return;
        int scene = m == Mode.NIGHT ? CaptureRequest.CONTROL_SCENE_MODE_NIGHT
                : m == Mode.SPORTS ? CaptureRequest.CONTROL_SCENE_MODE_SPORTS
                : (c.hdr && !m.pro() && !c.movie) ? CaptureRequest.CONTROL_SCENE_MODE_HDR : -1;
        if (scene > 0 && supports(info.get(CONTROL_AVAILABLE_SCENE_MODES), scene)) {
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
            b.set(CaptureRequest.CONTROL_SCENE_MODE, scene);
        }
        int effect = (m == Mode.MONO || filter == 2) ? CaptureRequest.CONTROL_EFFECT_MODE_MONO
                : filter == 3 ? CaptureRequest.CONTROL_EFFECT_MODE_SEPIA
                : CaptureRequest.CONTROL_EFFECT_MODE_OFF;
        if (supports(info.get(CONTROL_AVAILABLE_EFFECTS), effect))
            b.set(CaptureRequest.CONTROL_EFFECT_MODE, effect);
        if (m == Mode.NIGHT && supports(info.get(NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES),
                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY))
            b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
        if (m == Mode.NIGHT || m.pro()) {
            Range<Integer> range = info.get(CONTROL_AE_COMPENSATION_RANGE);
            if (range != null) b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, range.clamp(m == Mode.NIGHT ? 5 : ev));
        }
        if (!m.pro()) return;
        b.set(CaptureRequest.CONTROL_AE_MODE, manual ? CaptureRequest.CONTROL_AE_MODE_OFF : CaptureRequest.CONTROL_AE_MODE_ON);
        if (manual) {
            Range<Integer> sr = info.get(SENSOR_INFO_SENSITIVITY_RANGE);
            Range<Long> er = info.get(SENSOR_INFO_EXPOSURE_TIME_RANGE);
            if (sr != null) b.set(CaptureRequest.SENSOR_SENSITIVITY, sr.clamp(iso));
            if (er != null) {
                long t = er.clamp(1000000000L / shutter);
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, t);
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(t, 33333333L));
            }
        }
        if (supports(info.get(CONTROL_AWB_AVAILABLE_MODES), wb)) b.set(CaptureRequest.CONTROL_AWB_MODE, wb);
        if (focus >= 0) {
            Float max = info.get(LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            if (max != null && max > 0) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
                b.set(CaptureRequest.LENS_FOCUS_DISTANCE, max * focus);
            }
        }
    }

    private LinearLayout sheet(String name, Dialog d) {
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView sv = new ScrollView(c);
        sv.setBackgroundColor(0xff121216);
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = c.dp(16);
        body.setPadding(p, p, p, p);
        sv.addView(body);
        d.setContentView(sv);
        LinearLayout heading = c.row();
        TextView title = c.label(name, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.addView(title, new LinearLayout.LayoutParams(0, c.dp(46), 1));
        Button done = c.key(heading, "Done", 68, d::dismiss);
        done.setTextColor(ACCENT);
        body.addView(heading, -1, -2);
        return body;
    }

    private void show(Dialog d) {
        Window w = d.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        d.show();
        if (w != null) {
            w.setLayout(-1, Math.min(c.dp(520), (int) (c.getResources().getDisplayMetrics().heightPixels * 0.72)));
        }
    }

    private void section(LinearLayout body, String s) {
        TextView cap = c.label(s, 11);
        cap.setTextColor(ACCENT);
        cap.setTypeface(Typeface.DEFAULT_BOLD);
        cap.setLetterSpacing(0.14f);
        cap.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        body.addView(cap, -1, c.dp(34));
    }

    private void tile(LinearLayout body, String name, String subtitle, Runnable go) {
        LinearLayout strip = new LinearLayout(c);
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setBackground(c.pill(0xff1e1f24));
        int p = c.dp(18);
        strip.setPadding(p, c.dp(11), p, c.dp(11));
        TextView title = c.label(name, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.START);
        TextView summary = c.label(subtitle, 12);
        summary.setGravity(Gravity.START);
        summary.setTextColor(0xff9e9ea6);
        strip.addView(title);
        strip.addView(summary);
        Anim.springPress(strip);
        strip.setOnClickListener(v -> go.run());
        strip.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = c.dp(7);
        body.addView(strip, params);
    }

    void filtersSheet() {
        if (c.busy || c.recording) return;
        Dialog d = new Dialog(c);
        LinearLayout body = sheet("Filters & Tools", d);

        section(body, "COLOR FILTER");
        LinearLayout chips = c.row();
        for (int i = 0; i < FILTER_NAMES.length; i++) {
            final int idx = i;
            Button chip = c.key(null, FILTER_NAMES[i], 76, () -> {
                filter = idx;
                c.apply();
                c.refresh();
                d.dismiss();
            });
            c.style(chip, filter == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, c.dp(40), 1);
            if (i > 0) lp.leftMargin = c.dp(6);
            chips.addView(chip, lp);
        }
        body.addView(chips, -1, c.dp(46));

        section(body, "OVERLAYS & AUDIO");
        Switch grid = new Switch(c);
        grid.setText("3×3 composition grid");
        grid.setChecked(c.showGrid);
        grid.setTextColor(WHITE);
        grid.setOnCheckedChangeListener((v, on) -> { c.showGrid = on; c.refresh(); });
        body.addView(grid, -1, c.dp(46));

        Switch hist = new Switch(c);
        hist.setText("Live luminance histogram");
        hist.setChecked(c.showHistogram);
        hist.setTextColor(WHITE);
        hist.setOnCheckedChangeListener((v, on) -> { c.showHistogram = on; c.refresh(); });
        body.addView(hist, -1, c.dp(46));

        if (c.mode.sound()) {
            Switch micSw = new Switch(c);
            micSw.setText("Record audio (Microphone)");
            micSw.setChecked(c.mic);
            micSw.setTextColor(WHITE);
            micSw.setOnCheckedChangeListener((v, on) -> { d.dismiss(); c.toggleAudio(); });
            body.addView(micSw, -1, c.dp(46));
        }

        section(body, "MORE");
        tile(body, "Open mode grid", "Pro, Panorama, Night, Food, Slow Motion, Expert RAW", () -> {
            d.dismiss();
            c.toggleMore(true);
        });
        show(d);
    }

    boolean hasExpertRaw() {
        return c.getPackageManager().getLaunchIntentForPackage("com.samsung.android.app.galaxyraw") != null;
    }

    void launchExpertRaw() {
        Intent raw = c.getPackageManager().getLaunchIntentForPackage("com.samsung.android.app.galaxyraw");
        if (raw != null) {
            try { c.startActivity(raw); }
            catch (Exception e) { c.note("Expert RAW unavailable", false); }
        }
    }
}
