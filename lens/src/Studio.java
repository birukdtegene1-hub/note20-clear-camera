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
        Prefs p = c.prefs;
        if (m.slow()) return;
        int scene = m == Mode.NIGHT ? CaptureRequest.CONTROL_SCENE_MODE_NIGHT
                : m == Mode.SPORTS ? CaptureRequest.CONTROL_SCENE_MODE_SPORTS
                : (p.hdr && !m.pro() && !c.movie) ? CaptureRequest.CONTROL_SCENE_MODE_HDR : -1;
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
        Range<Integer> range = info.get(CONTROL_AE_COMPENSATION_RANGE);
        if (range != null) {
            int targetEv = m == Mode.NIGHT ? 5 : ev;
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, range.clamp(targetEv));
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
            w.setLayout(-1, Math.min(c.dp(620), (int) (c.getResources().getDisplayMetrics().heightPixels * 0.80)));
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

    private void toggle(LinearLayout body, String title, String subtitle, boolean checked, java.util.function.Consumer<Boolean> onChange) {
        LinearLayout row = c.row();
        row.setPadding(c.dp(4), c.dp(6), c.dp(4), c.dp(6));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = c.label(title, 15);
        t.setGravity(Gravity.START);
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = c.label(subtitle, 12);
            sub.setGravity(Gravity.START);
            sub.setTextColor(0xff9e9ea6);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(c);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((v, isChecked) -> {
            onChange.accept(isChecked);
            c.prefs.save();
            c.apply();
            c.refresh();
        });
        row.addView(sw);
        body.addView(row, -1, -2);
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
        LinearLayout body = sheet("Filters & Quick Tools", d);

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

        section(body, "CAPTURE");
        toggle(body, "HDR (Rich tone)", "Optimize contrast in bright & backlit scenes", c.prefs.hdr, on -> c.prefs.hdr = on);
        toggle(body, "3×3 grid lines", "Rule-of-thirds viewfinder lines", c.prefs.grid, on -> c.prefs.grid = on);
        toggle(body, "Live histogram", "Luminance distribution overlay", c.prefs.histogram, on -> c.prefs.histogram = on);
        toggle(body, "Floating Shutter button", "Extra movable shutter button on screen", c.prefs.floatingShutter, on -> c.prefs.floatingShutter = on);
        if (c.mode.sound()) {
            toggle(body, "Record audio (Microphone)", "Capture sound in video modes", c.mic, on -> {
                d.dismiss();
                c.toggleAudio();
            });
        }

        section(body, "MORE");
        tile(body, "Camera settings", "Watermark, RAW copies, stabilization, volume keys, selfies", () -> {
            d.dismiss();
            settingsSheet();
        });
        tile(body, "Open mode grid", "Pro, Panorama, Night, Food, Slow Motion, Expert RAW", () -> {
            d.dismiss();
            c.toggleMore(true);
        });
        show(d);
    }

    void settingsSheet() {
        if (c.busy || c.recording) return;
        Dialog d = new Dialog(c);
        LinearLayout body = sheet("Camera settings", d);

        section(body, "PICTURES");
        toggle(body, "Save selfies as previewed", "Save front camera photos without flipping", c.prefs.mirrorSelfie, on -> c.prefs.mirrorSelfie = on);
        toggle(body, "Watermark", "Add Galaxy Note20 Ultra & timestamp to photos", c.prefs.watermark, on -> c.prefs.watermark = on);
        toggle(body, "RAW copies (DNG)", "Save JPEG and DNG RAW in Pro mode (rear lenses)", c.prefs.rawCopies, on -> {
            c.prefs.rawCopies = on;
            if (c.mode == Mode.PRO) {
                d.dismiss();
                c.reopen();
            }
        });
        toggle(body, "Auto HDR", "Expand highlight and shadow detail automatically", c.prefs.hdr, on -> c.prefs.hdr = on);

        section(body, "VIDEOS");
        toggle(body, "Video stabilization", "Use optical (OIS) and electronic stabilization", c.prefs.stabilization, on -> c.prefs.stabilization = on);
        toggle(body, "High efficiency videos (HEVC)", "Save smaller 4K and FHD videos using H.265", c.prefs.hevc, on -> c.prefs.hevc = on);

        section(body, "COMPOSITION & FEEDBACK");
        toggle(body, "Face detection", "Show focus frames on faces and improve portraits", c.prefs.faceDetect, on -> c.prefs.faceDetect = on);
        toggle(body, "Grid lines", "Show 3×3 composition grid", c.prefs.grid, on -> c.prefs.grid = on);
        toggle(body, "Stability level indicator", "Show horizon & flat-lay alignment guide", c.prefs.level, on -> c.prefs.level = on);
        toggle(body, "Live histogram", "Show brightness histogram in viewfinder", c.prefs.histogram, on -> c.prefs.histogram = on);
        toggle(body, "Shutter sound", "Play click and video start/stop cues", c.prefs.shutterSound, on -> c.prefs.shutterSound = on);
        toggle(body, "Vibration feedback", "Tactile pulse on shutter, level snap, and zoom", c.prefs.haptics, on -> c.prefs.haptics = on);

        section(body, "SHOOTING METHODS");
        toggle(body, "Floating Shutter button", "Drag an extra shutter anywhere on screen", c.prefs.floatingShutter, on -> c.prefs.floatingShutter = on);
        tile(body, "Press Volume keys to: " + Prefs.VOLUME_LABELS[c.prefs.volumeAction], "Tap to cycle Take picture / Zoom / System volume", () -> {
            c.prefs.volumeAction = (c.prefs.volumeAction + 1) % Prefs.VOLUME_LABELS.length;
            c.prefs.save();
            d.dismiss();
            settingsSheet();
        });

        section(body, "RESET");
        tile(body, "Reset settings", "Restore default Camera preferences", () -> {
            c.prefs.resetAll();
            filter = 0;
            reset();
            d.dismiss();
            c.reopen();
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
