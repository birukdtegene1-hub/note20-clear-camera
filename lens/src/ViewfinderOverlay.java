package local.phoenix.clearcamera;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.hardware.camera2.params.Face;
import android.hardware.camera2.params.MeteringRectangle;
import android.view.View;
import java.util.*;

/**
 * Draws viewfinder rule-of-thirds gridlines, horizon & flat-lay spirit level,
 * face detection frames, animated AF/AE reticle + side EV slider + AF/AE lock badge,
 * countdown timer, burst counter, video HUD, live histogram, and Panorama guide strip.
 */
final class ViewfinderOverlay extends View {
    static final int YELLOW = 0xFFFFD60A;
    static final int CYAN = 0xFF4CD4F0;
    static final int AMBER = 0xFFFF9F0A;
    static final int GREEN = 0xFF34C759;
    static final int REC_RED = 0xFFFF3B30;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reticlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bracketPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint histBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint histBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint panoLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint levelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Rect previewBounds = new Rect();
    private boolean showGrid = true;
    private boolean videoMode = false;
    private boolean recording = false;
    private boolean paused = false;
    private boolean showHistogram = false;
    private boolean showLevel = true;
    private int batteryPct = -1;
    private long elapsedSec = 0;

    private float focusNx = 0.5f;
    private float focusNy = 0.5f;
    private float reticleScale = 1f;
    private boolean showReticle = true;
    private boolean reticleActive = false;
    private boolean aeAfLocked = false;
    private boolean showEvBar = false;
    private float evFraction = 0.5f; // [0..1] for -2..+2 EV
    private ValueAnimator reticleAnim;

    private int countdownSec = 0;
    private int burstCount = 0;
    private int[] histogram = null;
    private final List<RectF> faces = new ArrayList<>();

    // Horizon / overhead spirit level
    private float rollDeg = 0f;
    private float pitchDeg = 0f;
    private float tiltX = 0f, tiltY = 0f; // normalized flat-lay offset

    // Live Panorama HUD state
    private boolean panoMode = false;
    private boolean panoActive = false;
    private boolean panoTooFast = false;
    private int panoDir = 0;
    private int panoSlices = 0;
    private float panoProgressRatio = 0f;
    private float panoDyRatio = 0f;
    private Bitmap panoStrip = null;

    ViewfinderOverlay(Context context) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        gridPaint.setColor(0x48FFFFFF);
        gridPaint.setStrokeWidth(Math.max(1f, d * 0.9f));
        gridPaint.setStyle(Paint.Style.STROKE);

        reticlePaint.setColor(YELLOW);
        reticlePaint.setStrokeWidth(Math.max(2f, 1.8f * d));
        reticlePaint.setStyle(Paint.Style.STROKE);
        reticlePaint.setStrokeCap(Paint.Cap.SQUARE);

        facePaint.setColor(0xDDFFD60A);
        facePaint.setStrokeWidth(Math.max(1.5f, 1.4f * d));
        facePaint.setStyle(Paint.Style.STROKE);

        bracketPaint.setColor(0xCCFFFFFF);
        bracketPaint.setStrokeWidth(Math.max(2f, 1.5f * d));
        bracketPaint.setStyle(Paint.Style.STROKE);
        bracketPaint.setStrokeCap(Paint.Cap.SQUARE);

        badgePaint.setStyle(Paint.Style.FILL);

        textPaint.setColor(Color.WHITE);
        textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        textPaint.setTextSize(12.5f * d);

        histBgPaint.setColor(0x70000000);
        histBgPaint.setStyle(Paint.Style.FILL);
        histBarPaint.setColor(0xE6FFFFFF);
        histBarPaint.setStyle(Paint.Style.FILL);

        panoLinePaint.setStyle(Paint.Style.STROKE);
        panoLinePaint.setStrokeWidth(Math.max(1.5f, 1.4f * d));

        levelPaint.setStyle(Paint.Style.STROKE);
        levelPaint.setStrokeWidth(Math.max(1.6f, 1.5f * d));
        levelPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    Rect getPreviewBounds() { return previewBounds; }

    void setPreviewBounds(int left, int top, int right, int bottom) {
        if (previewBounds.left != left || previewBounds.top != top
                || previewBounds.right != right || previewBounds.bottom != bottom) {
            previewBounds.set(left, top, right, bottom);
            invalidate();
        }
    }

    void setState(boolean showGrid, boolean showLevel, boolean videoMode, boolean recording, boolean paused,
                  boolean showHistogram, boolean panoMode, int batteryPct, long elapsedSec) {
        this.showGrid = showGrid;
        this.showLevel = showLevel;
        this.videoMode = videoMode;
        this.recording = recording;
        this.paused = paused;
        this.showHistogram = showHistogram;
        this.panoMode = panoMode;
        this.batteryPct = batteryPct;
        this.elapsedSec = elapsedSec;
        if (!showHistogram) histogram = null;
        if (!panoMode) {
            panoActive = false;
            panoStrip = null;
        }
        invalidate();
    }

    void setPanoramaState(boolean active, int dir, int slices, float progressRatio, float dyRatio,
                          boolean tooFast, Bitmap strip) {
        this.panoActive = active;
        this.panoDir = dir;
        this.panoSlices = slices;
        this.panoProgressRatio = progressRatio;
        this.panoDyRatio = dyRatio;
        this.panoTooFast = tooFast;
        this.panoStrip = strip;
        invalidate();
    }

    void setTimer(long elapsedSec) {
        this.elapsedSec = elapsedSec;
        invalidate();
    }

    void setCountdown(int sec) {
        this.countdownSec = sec;
        invalidate();
    }

    void setBurstCount(int count) {
        this.burstCount = count;
        invalidate();
    }

    void setHistogram(int[] bins) {
        this.histogram = bins;
        if (showHistogram) invalidate();
    }

    void setLevel(float rollDeg, float pitchDeg, float tiltX, float tiltY) {
        this.rollDeg = rollDeg;
        this.pitchDeg = pitchDeg;
        this.tiltX = tiltX;
        this.tiltY = tiltY;
        if (showLevel) invalidate();
    }

    void setFaces(List<RectF> normalizedFaces) {
        faces.clear();
        if (normalizedFaces != null) faces.addAll(normalizedFaces);
        invalidate();
    }

    void showFocus(float nx, float ny, boolean active, boolean locked, float evFrac) {
        this.focusNx = Math.max(0.08f, Math.min(0.92f, nx));
        this.focusNy = Math.max(0.08f, Math.min(0.92f, ny));
        this.showReticle = true;
        this.reticleActive = active;
        this.aeAfLocked = locked;
        this.showEvBar = active || locked;
        this.evFraction = Math.max(0f, Math.min(1f, evFrac));
        if (active) {
            if (reticleAnim != null) reticleAnim.cancel();
            reticleAnim = Anim.tween(1.38f, 1.0f, 220, a -> {
                reticleScale = (float) a.getAnimatedValue();
                invalidate();
            });
        } else {
            reticleScale = 1f;
            invalidate();
        }
    }

    void updateEvBar(float evFrac) {
        this.evFraction = Math.max(0f, Math.min(1f, evFrac));
        this.showEvBar = true;
        invalidate();
    }

    boolean isNearEvBar(float viewX, float viewY) {
        if (!showEvBar || previewBounds.width() <= 0) return false;
        float d = getResources().getDisplayMetrics().density;
        float cx = previewBounds.left + previewBounds.width() * focusNx;
        float cy = previewBounds.top + previewBounds.height() * focusNy;
        float barX = cx + (focusNx > 0.78f ? -44f : 44f) * d;
        return Math.abs(viewX - barX) < 28f * d && Math.abs(viewY - cy) < 56f * d;
    }

    static List<RectF> mapFaces(Face[] rawFaces, Rect activeArray, int sensorOrientation, boolean mirror) {
        if (rawFaces == null || rawFaces.length == 0 || activeArray == null) return Collections.emptyList();
        List<RectF> out = new ArrayList<>(rawFaces.length);
        int rot = ((sensorOrientation % 360) + 360) % 360;
        float aw = Math.max(1, activeArray.width());
        float ah = Math.max(1, activeArray.height());
        for (Face f : rawFaces) {
            Rect b = f.getBounds();
            if (b == null) continue;
            float sx1 = (b.left - activeArray.left) / aw;
            float sy1 = (b.top - activeArray.top) / ah;
            float sx2 = (b.right - activeArray.left) / aw;
            float sy2 = (b.bottom - activeArray.top) / ah;
            PointF p1 = sensorToView(sx1, sy1, rot, mirror);
            PointF p2 = sensorToView(sx2, sy2, rot, mirror);
            out.add(new RectF(
                    Math.max(0f, Math.min(p1.x, p2.x)),
                    Math.max(0f, Math.min(p1.y, p2.y)),
                    Math.min(1f, Math.max(p1.x, p2.x)),
                    Math.min(1f, Math.max(p1.y, p2.y))));
        }
        return out;
    }

    private static PointF sensorToView(float sx, float sy, int rot, boolean mirror) {
        float vx, vy;
        if (rot == 90) {
            vx = mirror ? sy : (1f - sy);
            vy = sx;
        } else if (rot == 270) {
            vx = mirror ? (1f - sy) : sy;
            vy = 1f - sx;
        } else if (rot == 180) {
            vx = mirror ? sx : (1f - sx);
            vy = 1f - sy;
        } else {
            vx = mirror ? (1f - sx) : sx;
            vy = sy;
        }
        return new PointF(vx, vy);
    }

    static MeteringRectangle focusRegion(
            float nx, float ny, Rect cropOrActive, Rect activeArray, int sensorOrientation, boolean mirror, int halfFraction) {
        float x = Math.max(0f, Math.min(1f, nx));
        float y = Math.max(0f, Math.min(1f, ny));
        float sx, sy;
        int rot = ((sensorOrientation % 360) + 360) % 360;
        if (rot == 90) {
            sx = y;
            sy = mirror ? x : (1f - x);
        } else if (rot == 270) {
            sx = 1f - y;
            sy = mirror ? (1f - x) : x;
        } else if (rot == 180) {
            sx = mirror ? x : (1f - x);
            sy = 1f - y;
        } else {
            sx = mirror ? (1f - x) : x;
            sy = y;
        }
        Rect base = cropOrActive != null ? cropOrActive : activeArray;
        int cx = base.left + Math.round(sx * base.width());
        int cy = base.top + Math.round(sy * base.height());
        int denom = Math.max(4, halfFraction);
        int halfW = Math.max(32, base.width() / denom);
        int halfH = Math.max(32, base.height() / denom);
        int l = Math.max(activeArray.left, cx - halfW);
        int t = Math.max(activeArray.top, cy - halfH);
        int r = Math.min(activeArray.right, cx + halfW);
        int b = Math.min(activeArray.bottom, cy + halfH);
        return new MeteringRectangle(l, t, Math.max(1, r - l), Math.max(1, b - t),
                MeteringRectangle.METERING_WEIGHT_MAX - 100);
    }

    static MeteringRectangle focusRegion(
            float nx, float ny, Rect cropOrActive, Rect activeArray, int sensorOrientation, boolean mirror) {
        return focusRegion(nx, ny, cropOrActive, activeArray, sensorOrientation, mirror, 10);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (previewBounds.width() <= 0 || previewBounds.height() <= 0) return;

        float d = getResources().getDisplayMetrics().density;
        float left = previewBounds.left;
        float top = previewBounds.top;
        float right = previewBounds.right;
        float bottom = previewBounds.bottom;
        float w = previewBounds.width();
        float h = previewBounds.height();

        if (showGrid && !panoMode) {
            for (int i = 1; i <= 2; i++) {
                float x = left + w * (i / 3f);
                float y = top + h * (i / 3f);
                canvas.drawLine(x, top, x, bottom, gridPaint);
                canvas.drawLine(left, y, right, y, gridPaint);
            }
        }

        if (!panoMode) {
            for (RectF f : faces) {
                float fl = left + f.left * w;
                float ft = top + f.top * h;
                float fr = left + f.right * w;
                float fb = top + f.bottom * h;
                canvas.drawRoundRect(new RectF(fl, ft, fr, fb), 8f * d, 8f * d, facePaint);
            }
        }

        if (showLevel && !panoMode) {
            drawSpiritLevel(canvas, left + w * 0.5f, top + h * 0.5f, d);
        }

        if (videoMode) {
            float inset = 14f * d;
            float arm = 22f * d;
            drawCornerBrackets(canvas, left + inset, top + inset, right - inset, bottom - inset, arm, bracketPaint);

            float badgeY = top + 28f * d;
            float dotX = left + 26f * d;
            badgePaint.setColor(recording ? (paused ? AMBER : REC_RED) : 0x99FF3B30);
            canvas.drawCircle(dotX, badgeY - 4f * d, 4.5f * d, badgePaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
            textPaint.setColor(recording ? Color.WHITE : 0xBBFFFFFF);
            canvas.drawText(recording ? (paused ? "PAUSED" : "REC") : "STBY", dotX + 9f * d, badgeY, textPaint);

            if (batteryPct >= 0) {
                drawBattery(canvas, right - 44f * d, badgeY - 10f * d, d);
            }

            long hrs = elapsedSec / 3600;
            long mins = (elapsedSec % 3600) / 60;
            long secs = elapsedSec % 60;
            String timer = String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(recording ? Color.WHITE : 0xCCFFFFFF);
            canvas.drawText(timer, left + w * 0.5f, bottom - 70f * d, textPaint);
        }

        if (panoMode) {
            drawPanoramaGuide(canvas, left, top, w, h, d);
        }

        if (showHistogram && histogram != null && histogram.length > 0) {
            float hw = 86f * d, hh = 34f * d;
            float hx = left + 14f * d;
            float hy = bottom - 158f * d;
            canvas.drawRoundRect(new RectF(hx, hy, hx + hw, hy + hh), 6f * d, 6f * d, histBgPaint);
            int max = 1;
            for (int v : histogram) if (v > max) max = v;
            float pad = 4f * d;
            float bw = (hw - 2 * pad) / histogram.length;
            for (int i = 0; i < histogram.length; i++) {
                float bh = (hh - 2 * pad) * (histogram[i] / (float) max);
                float bx = hx + pad + i * bw;
                canvas.drawRect(bx, hy + hh - pad - bh, bx + Math.max(1f, bw - 0.8f * d), hy + hh - pad, histBarPaint);
            }
        }

        if (showReticle && !panoMode) {
            float cx = left + w * focusNx;
            float cy = top + h * focusNy;
            float half = (reticleActive || aeAfLocked ? 30f : 26f) * d * reticleScale;
            float arm = 12f * d;
            int color = aeAfLocked ? AMBER : (reticleActive ? CYAN : YELLOW);
            reticlePaint.setColor(color);
            reticlePaint.setAlpha((reticleActive || aeAfLocked) ? 255 : 155);
            drawCornerBrackets(canvas, cx - half, cy - half, cx + half, cy + half, arm, reticlePaint);
            float cross = 5f * d;
            canvas.drawLine(cx - cross, cy, cx + cross, cy, reticlePaint);
            canvas.drawLine(cx, cy - cross, cx, cy + cross, reticlePaint);

            if (aeAfLocked) {
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setColor(AMBER);
                canvas.drawText("AE/AF LOCK", cx, cy - half - 8f * d, textPaint);
            }

            if (showEvBar) {
                float barX = cx + (focusNx > 0.78f ? -44f : 44f) * d;
                float barTop = cy - 42f * d;
                float barBot = cy + 42f * d;
                levelPaint.setColor(0x99FFFFFF);
                canvas.drawLine(barX, barTop, barX, barBot, levelPaint);
                float knobY = barBot - (barBot - barTop) * evFraction;
                badgePaint.setColor(color);
                canvas.drawCircle(barX, knobY, 6f * d, badgePaint);
            }
        }

        if (countdownSec > 0) {
            float cx = left + w * 0.5f;
            float cy = top + h * 0.48f;
            histBgPaint.setColor(0x88000000);
            canvas.drawCircle(cx, cy, 48f * d, histBgPaint);
            Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
            num.setColor(Color.WHITE);
            num.setTextSize(46f * d);
            num.setTypeface(Typeface.DEFAULT_BOLD);
            num.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(String.valueOf(countdownSec), cx, cy + 16f * d, num);
        }

        if (burstCount > 0) {
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(YELLOW);
            canvas.drawText("BURST  " + burstCount, left + w * 0.5f, bottom - 76f * d, textPaint);
        }
    }

    private void drawSpiritLevel(Canvas canvas, float cx, float cy, float d) {
        if (Math.abs(pitchDeg) >= 70f) {
            // Flat-lay overhead dual-circle target
            float dist = (float) Math.hypot(tiltX, tiltY);
            boolean flat = dist < 0.045f;
            levelPaint.setColor(flat ? GREEN : 0xAAFFFFFF);
            canvas.drawCircle(cx, cy, 18f * d, levelPaint);
            float bx = cx + Math.max(-24f * d, Math.min(24f * d, tiltX * 140f * d));
            float by = cy + Math.max(-24f * d, Math.min(24f * d, tiltY * 140f * d));
            canvas.drawLine(bx - 7f * d, by, bx + 7f * d, by, levelPaint);
            canvas.drawLine(bx, by - 7f * d, bx, by + 7f * d, levelPaint);
        } else {
            float off = Math.abs(rollDeg % 90f);
            float err = Math.min(off, 90f - off);
            if (err > 28f) return;
            boolean level = err <= 1.5f;
            levelPaint.setColor(level ? GREEN : 0x88FFFFFF);
            canvas.drawLine(cx - 28f * d, cy, cx - 10f * d, cy, levelPaint);
            canvas.drawLine(cx + 10f * d, cy, cx + 28f * d, cy, levelPaint);
            canvas.save();
            canvas.rotate(-rollDeg, cx, cy);
            levelPaint.setColor(level ? GREEN : YELLOW);
            canvas.drawLine(cx - 9f * d, cy, cx + 9f * d, cy, levelPaint);
            canvas.restore();
        }
    }

    private void drawPanoramaGuide(Canvas canvas, float left, float top, float w, float h, float d) {
        float trackW = w * 0.88f;
        float trackH = 62f * d;
        float tx = left + (w - trackW) * 0.5f;
        float ty = top + h * 0.48f - trackH * 0.5f;
        RectF track = new RectF(tx, ty, tx + trackW, ty + trackH);

        histBgPaint.setColor(0x990D0E12);
        canvas.drawRoundRect(track, 8f * d, 8f * d, histBgPaint);
        panoLinePaint.setColor(0x55FFFFFF);
        canvas.drawRoundRect(track, 8f * d, 8f * d, panoLinePaint);

        if (panoActive && panoStrip != null && !panoStrip.isRecycled()) {
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(track, 8f * d, 8f * d, Path.Direction.CW);
            canvas.clipPath(clip);
            canvas.drawBitmap(panoStrip, new Rect(0, 0, panoStrip.getWidth(), panoStrip.getHeight()), track, null);
            canvas.restore();
        }

        float midY = ty + trackH * 0.5f;
        boolean offLevel = panoActive && Math.abs(panoDyRatio) > 0.045f;
        panoLinePaint.setColor(offLevel ? AMBER : YELLOW);
        canvas.drawLine(tx + 8f * d, midY, tx + trackW - 8f * d, midY, panoLinePaint);

        float boxW = trackW * 0.10f;
        float boxH = trackH - 6f * d;
        float normPan = Math.min(0.88f, panoProgressRatio * 0.22f);
        float boxX;
        if (!panoActive || panoDir == 0) {
            boxX = tx + (trackW - boxW) * 0.5f;
        } else if (panoDir > 0) {
            boxX = tx + 6f * d + (trackW - boxW - 12f * d) * normPan;
        } else {
            boxX = tx + trackW - 6f * d - boxW - (trackW - boxW - 12f * d) * normPan;
        }
        float boxY = ty + 3f * d - (panoActive ? Math.max(-18f * d, Math.min(18f * d, panoDyRatio * 180f * d)) : 0f);
        panoLinePaint.setColor(panoTooFast ? REC_RED : (offLevel ? AMBER : Color.WHITE));
        canvas.drawRoundRect(new RectF(boxX, boxY, boxX + boxW, boxY + boxH), 4f * d, 4f * d, panoLinePaint);

        textPaint.setTextAlign(Paint.Align.CENTER);
        if (!panoActive) {
            textPaint.setColor(0xDDFFFFFF);
            canvas.drawText("◄", tx + 18f * d, midY + 4.5f * d, textPaint);
            canvas.drawText("►", tx + trackW - 18f * d, midY + 4.5f * d, textPaint);
        } else {
            int deg = Math.min(220, Math.round(panoProgressRatio * 56f));
            String msg = panoTooFast ? "SLOW DOWN"
                    : offLevel ? (panoDyRatio > 0 ? "MOVE DOWN ↓" : "MOVE UP ↑")
                    : String.format(Locale.US, "%d° · %d FRAMES · TAP ■ TO FINISH", deg, panoSlices);
            textPaint.setColor(panoTooFast ? REC_RED : (offLevel ? AMBER : YELLOW));
            canvas.drawText(msg, left + w * 0.5f, ty - 10f * d, textPaint);
        }
    }

    private static void drawCornerBrackets(
            Canvas canvas, float l, float t, float r, float b, float arm, Paint p) {
        canvas.drawLine(l, t, l + arm, t, p);
        canvas.drawLine(l, t, l, t + arm, p);
        canvas.drawLine(r - arm, t, r, t, p);
        canvas.drawLine(r, t, r, t + arm, p);
        canvas.drawLine(l, b - arm, l, b, p);
        canvas.drawLine(l, b, l + arm, b, p);
        canvas.drawLine(r - arm, b, r, b, p);
        canvas.drawLine(r, b - arm, r, b, p);
    }

    private void drawBattery(Canvas canvas, float x, float y, float d) {
        float bw = 24f * d;
        float bh = 12f * d;
        bracketPaint.setAlpha(210);
        canvas.drawRoundRect(new RectF(x, y, x + bw, y + bh), 2f * d, 2f * d, bracketPaint);
        badgePaint.setColor(0xDDFFFFFF);
        canvas.drawRect(x + bw, y + 3f * d, x + bw + 2.2f * d, y + bh - 3f * d, badgePaint);
        float pad = 2f * d;
        float fillW = Math.max(0f, (bw - 2 * pad) * (Math.min(100, batteryPct) / 100f));
        badgePaint.setColor(batteryPct <= 15 ? REC_RED : 0xDDFFFFFF);
        canvas.drawRect(x + pad, y + pad, x + pad + fillW, y + bh - pad, badgePaint);
    }
}
