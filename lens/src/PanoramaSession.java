package local.phoenix.clearcamera;

import android.graphics.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;

/**
 * Manages real-time continuous panning panorama capture and low-memory
 * center-seam feathered stitching into a high-resolution rectangular panorama.
 */
final class PanoramaSession {
    static final int CAPTURE_W = 1440, CAPTURE_H = 1920;
    static final int TRACK_W = 96, TRACK_H = 128;
    static final int REFINE_W = 180, REFINE_H = 240;
    static final int MAX_SLICES = 22;
    static final float STEP_RATIO = 0.16f; // ~16% step (~84% overlap) for clean cylindrical slit seams

    private final List<byte[]> jpegs = new ArrayList<>();
    private final List<int[]> luma180 = new ArrayList<>();
    private final List<Integer> stepDx180 = new ArrayList<>();
    private final List<Integer> stepDy180 = new ArrayList<>();

    private boolean active = false;
    private int direction = 0; // 0 = undecided, +1 = panning right, -1 = panning left
    private int[] lastTrackLuma = null;
    private float curTrackDx = 0f;
    private float curTrackDy = 0f;
    private float totalProgressRatio = 0f; // cumulative width ratio relative to single frame
    private long lastPollMs = 0L;
    private float angularSpeedDeg = 0f;

    private Bitmap stripPreview = null;
    private final Canvas stripCanvas = new Canvas();

    synchronized boolean isActive() { return active; }
    synchronized int sliceCount() { return jpegs.size(); }
    synchronized int direction() { return direction; }
    synchronized float currentDxRatio() { return curTrackDx / TRACK_W; }
    synchronized float currentDyRatio() { return curTrackDy / TRACK_H; }
    synchronized float totalRatio() { return totalProgressRatio; }
    synchronized boolean tooFast() { return angularSpeedDeg > 52f; }
    synchronized Bitmap previewStrip() { return stripPreview; }

    synchronized void reset() {
        active = false;
        direction = 0;
        jpegs.clear();
        luma180.clear();
        stepDx180.clear();
        stepDy180.clear();
        lastTrackLuma = null;
        curTrackDx = 0f;
        curTrackDy = 0f;
        totalProgressRatio = 0f;
        lastPollMs = 0L;
        angularSpeedDeg = 0f;
        if (stripPreview != null) {
            stripPreview.recycle();
            stripPreview = null;
        }
    }

    synchronized void start(Bitmap firstFrame) throws IOException {
        reset();
        active = true;
        stripPreview = Bitmap.createBitmap(720, 96, Bitmap.Config.ARGB_8888);
        stripCanvas.setBitmap(stripPreview);
        stripCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        addSlice(firstFrame, 0, 0);
        lastPollMs = System.currentTimeMillis();
    }

    synchronized void updateGyro(float yawRateRadPerSec) {
        angularSpeedDeg = Math.abs((float) Math.toDegrees(yawRateRadPerSec));
    }

    /**
     * Tracks a lightweight live preview frame (96x128) and returns true when
     * the user has panned far enough to capture the next high-res slice.
     */
    synchronized boolean trackPreview(Bitmap smallFrame) {
        if (!active || lastTrackLuma == null || jpegs.size() >= MAX_SLICES) return false;
        int[] cur = sampleLuma(smallFrame, TRACK_W, TRACK_H);
        int[] shift = Stitch.trackShift(lastTrackLuma, cur, TRACK_W, TRACK_H, direction);
        long now = System.currentTimeMillis();
        long dt = Math.max(16L, now - lastPollMs);
        lastPollMs = now;
        curTrackDx = shift[0];
        curTrackDy = shift[1];

        if (direction == 0 && Math.abs(shift[0]) >= Math.round(TRACK_W * 0.08f)) {
            direction = shift[0] > 0 ? 1 : -1;
        }
        float movedRatio = Math.abs(shift[0]) / (float) TRACK_W;
        return movedRatio >= STEP_RATIO && !tooFast() && dt >= 80L;
    }

    synchronized boolean addFrame(Bitmap fullFrame) throws IOException {
        if (!active || jpegs.size() >= MAX_SLICES) return false;
        int[] cur180 = sampleLuma(fullFrame, REFINE_W, REFINE_H);
        int[] prev180 = luma180.get(luma180.size() - 1);
        int guessDx = Math.round(curTrackDx * (REFINE_W / (float) TRACK_W));
        int guessDy = Math.round(curTrackDy * (REFINE_H / (float) TRACK_H));
        int[] refined = Stitch.refineOffset(prev180, cur180, REFINE_W, REFINE_H, guessDx, guessDy);

        if (direction == 0 && Math.abs(refined[0]) >= 10) {
            direction = refined[0] > 0 ? 1 : -1;
        }
        if (direction != 0 && refined[0] * direction <= 4) {
            return false;
        }
        addSlice(fullFrame, refined[0], refined[1]);
        return true;
    }

    private void addSlice(Bitmap fullFrame, int dx180, int dy180) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        if (!fullFrame.compress(Bitmap.CompressFormat.JPEG, 92, baos)) {
            throw new IOException("Slice encode failed");
        }
        jpegs.add(baos.toByteArray());
        luma180.add(sampleLuma(fullFrame, REFINE_W, REFINE_H));
        stepDx180.add(dx180);
        stepDy180.add(dy180);

        Bitmap trackBmp = Bitmap.createScaledBitmap(fullFrame, TRACK_W, TRACK_H, true);
        lastTrackLuma = sampleLuma(trackBmp, TRACK_W, TRACK_H);
        trackBmp.recycle();

        curTrackDx = 0f;
        curTrackDy = 0f;
        totalProgressRatio += Math.abs(dx180) / (float) REFINE_W;
        drawStripThumb(fullFrame);
    }

    private void drawStripThumb(Bitmap fullFrame) {
        if (stripPreview == null) return;
        int sw = stripPreview.getWidth(), sh = stripPreview.getHeight();
        int thumbW = Math.round(sh * (CAPTURE_W / (float) CAPTURE_H)); // 72px wide per full frame
        float absRatio = 0f;
        for (int dx : stepDx180) absRatio += dx / (float) REFINE_W;

        float x;
        if (direction < 0) {
            x = Math.max(0f, sw - thumbW + absRatio * thumbW);
        } else {
            x = Math.min(sw - thumbW, absRatio * thumbW);
        }
        Rect src = new Rect(0, 0, fullFrame.getWidth(), fullFrame.getHeight());
        RectF dst = new RectF(x, 0, x + thumbW, sh);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        stripCanvas.drawBitmap(fullFrame, src, dst, p);
    }

    /**
     * Decodes captured slices one by one, computes global coordinates & rectangular crop bounds,
     * and blends them with optical-center feathered seams into a single JPEG.
     */
    byte[] stitchAndEncode() throws IOException {
        final List<byte[]> sliceBytes;
        final List<Integer> dxList, dyList;
        synchronized (this) {
            if (jpegs.size() < 2) throw new IOException("Need at least 2 slices");
            sliceBytes = new ArrayList<>(jpegs);
            dxList = new ArrayList<>(stepDx180);
            dyList = new ArrayList<>(stepDy180);
            active = false;
        }

        int n = sliceBytes.size();
        int w = CAPTURE_W, h = CAPTURE_H;
        int[] absX = new int[n];
        int[] absY = new int[n];
        int minX = 0, maxX = 0, maxTopY = 0, minBotY = h;

        for (int i = 1; i < n; i++) {
            int dx = Math.round(dxList.get(i) * (w / (float) REFINE_W));
            int dy = Math.round(dyList.get(i) * (h / (float) REFINE_H));
            absX[i] = absX[i - 1] + dx;
            absY[i] = absY[i - 1] + dy;
            minX = Math.min(minX, absX[i]);
            maxX = Math.max(maxX, absX[i]);
            maxTopY = Math.max(maxTopY, absY[i]);
            minBotY = Math.min(minBotY, absY[i] + h);
        }

        int rawW = (maxX - minX) + w;
        int topCrop = Math.min(maxTopY, h / 4);
        int botCrop = Math.max(minBotY, (h * 3) / 4);
        int rawH = Math.max(h / 2, botCrop - topCrop);

        float scale = rawW > 8192 ? (8192f / rawW) : 1f;
        int outW = Math.max(1, Math.round(rawW * scale));
        int outH = Math.max(1, Math.round(rawH * scale));

        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparingInt(idx -> absX[idx]));

        Bitmap result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);

        for (int k = 0; k < n; k++) {
            int idx = order[k];
            byte[] data = sliceBytes.get(idx);
            Bitmap frame = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (frame == null) continue;

            float xPos = (absX[idx] - minX) * scale;
            float yPos = (absY[idx] - topCrop) * scale;
            float fw = frame.getWidth() * scale;
            float fh = frame.getHeight() * scale;

            canvas.save();
            canvas.translate(xPos, yPos);

            if (k == 0) {
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(frame, new Rect(0, 0, frame.getWidth(), frame.getHeight()),
                        new RectF(0, 0, fw, fh), p);
            } else {
                int prevIdx = order[k - 1];
                float prevX = (absX[prevIdx] - minX) * scale;
                float prevRight = prevX + fw;
                float overlap = Math.max(0f, prevRight - xPos);
                if (overlap > 12f) {
                    float mid = overlap * 0.5f;
                    float step = Math.max(48f, xPos - prevX);
                    float feather = Math.min(step * 0.75f, Math.min(fw * 0.25f, overlap * 0.5f));
                    float fStart = Math.max(0f, mid - feather * 0.5f);
                    float fEnd = Math.min(fw, mid + feather * 0.5f);

                    Bitmap scaledFrame = scale == 1f ? frame
                            : Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(fw)), Math.max(1, Math.round(fh)), true);
                    BitmapShader shader = new BitmapShader(scaledFrame, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    LinearGradient mask = new LinearGradient(
                            fStart, 0, Math.max(fStart + 1f, fEnd), 0,
                            Color.TRANSPARENT, Color.WHITE, Shader.TileMode.CLAMP);
                    Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                    p.setShader(new ComposeShader(shader, mask, PorterDuff.Mode.DST_IN));
                    canvas.drawRect(fStart, 0, fw, fh, p);
                    if (scaledFrame != frame) scaledFrame.recycle();
                } else {
                    Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                    canvas.drawBitmap(frame, new Rect(0, 0, frame.getWidth(), frame.getHeight()),
                            new RectF(0, 0, fw, fh), p);
                }
            }
            canvas.restore();
            frame.recycle();
        }

        byte[] out = Effects.jpeg(result);
        result.recycle();
        reset();
        return out;
    }

    static int[] sampleLuma(Bitmap frame, int w, int h) {
        Bitmap mini = (frame.getWidth() == w && frame.getHeight() == h)
                ? frame : Bitmap.createScaledBitmap(frame, w, h, true);
        int[] pixels = new int[w * h];
        mini.getPixels(pixels, 0, w, 0, 0, w, h);
        if (mini != frame) mini.recycle();
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            pixels[i] = (((p >> 16) & 255) + 2 * ((p >> 8) & 255) + (p & 255)) >> 2;
        }
        return pixels;
    }
}
