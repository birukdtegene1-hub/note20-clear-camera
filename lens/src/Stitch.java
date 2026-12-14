package local.phoenix.clearcamera;

// Align overlapping camera frames using image gradients to resist exposure drift.
final class Stitch {
    static int[] offset(int[] left, int[] right, int w, int h) {
        return searchRange(left, right, w, h, w / 2, w * 4 / 5, -h / 9, h / 9, 1, 2, 3, 2 * w / 3);
    }

    /**
     * Tracks bidirectional pan displacement (dx, dy) between consecutive downsampled frames.
     * dir: 0 = either direction, +1 = rightward pan (dx >= 0), -1 = leftward pan (dx <= 0).
     */
    static int[] trackShift(int[] prev, int[] curr, int w, int h, int dir) {
        int maxDx = (w * 2) / 5;
        int minDx = dir > 0 ? 0 : -maxDx;
        int limDx = dir < 0 ? 0 : maxDx;
        int maxDy = h / 10;
        return searchRange(prev, curr, w, h, minDx, limDx, -maxDy, maxDy, 1, 2, 3, 0);
    }

    /**
     * Refines a frame-to-frame offset around a coarse prediction on higher-resolution luma.
     */
    static int[] refineOffset(int[] prev, int[] curr, int w, int h, int guessDx, int guessDy) {
        int limDx = (w * 3) / 4;
        int maxDy = h / 8;
        int minDx = Math.max(-limDx, guessDx - 18);
        int maxDx = Math.min(limDx, guessDx + 18);
        int minDy = Math.max(-maxDy, guessDy - 12);
        int maxDyW = Math.min(maxDy, guessDy + 12);
        return searchRange(prev, curr, w, h, minDx, maxDx, minDy, maxDyW, 1, 1, 3, guessDx);
    }

    private static int[] searchRange(
            int[] prev, int[] curr, int w, int h,
            int minDx, int maxDx, int minDy, int maxDy,
            int stepX, int xStride, int yStride, int biasDx) {
        int px = biasDx, py = 0;
        double best = Double.MAX_VALUE;
        int yStart = h / 6, yEnd = (h * 5) / 6;
        for (int dy = minDy; dy <= maxDy; dy++) {
            int ys = Math.max(2, Math.max(yStart, 2 - dy));
            int ye = Math.min(h - 2, Math.min(yEnd, h - 2 - dy));
            for (int dx = minDx; dx <= maxDx; dx += stepX) {
                int xs = Math.max(2, 2 - dx);
                int xe = Math.min(w - 2, w - 2 - dx);
                if (xe - xs < 8) continue;
                long cost = 0;
                int n = 0;
                for (int y = ys; y < ye; y += yStride) {
                    int rowPrev = (y + dy) * w + dx;
                    int rowCurr = y * w;
                    for (int x = xs; x < xe; x += xStride) {
                        int i = rowPrev + x, j = rowCurr + x;
                        int gx = (prev[i + 1] & 255) - (prev[i - 1] & 255) - (curr[j + 1] & 255) + (curr[j - 1] & 255);
                        int gy = (prev[i + w] & 255) - (prev[i - w] & 255) - (curr[j + w] & 255) + (curr[j - w] & 255);
                        cost += Math.min(90, Math.abs(gx) + Math.abs(gy));
                        n++;
                    }
                }
                double score = cost / (double) Math.max(n, 1) + 0.017 * Math.abs(dy) + 0.006 * Math.abs(dx - biasDx);
                if (score < best) {
                    best = score;
                    px = dx;
                    py = dy;
                }
            }
        }
        return new int[]{px, py};
    }
}
