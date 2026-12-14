package local.phoenix.clearcamera;

import android.graphics.*;
import android.media.ExifInterface;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Effects {
    static byte[] jpeg(Bitmap bmp) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (!bmp.compress(Bitmap.CompressFormat.JPEG, 95, bytes)) throw new IOException("JPEG encoder");
        return bytes.toByteArray();
    }

    static byte[] process(byte[] data, Mode mode) throws IOException {
        return process(data, mode, 0, false, false, 0.5f, 0.5f);
    }

    static byte[] process(byte[] data, Mode mode, int filter) throws IOException {
        return process(data, mode, filter, false, false, 0.5f, 0.5f);
    }

    static byte[] process(
            byte[] data, Mode mode, int filter, boolean mirror, boolean watermark,
            float focusX, float focusY) throws IOException {
        boolean vivid = mode == Mode.FOOD || filter == 1;
        if (!vivid && mode != Mode.PORTRAIT && !mirror && !watermark) return data;

        int rotation = new ExifInterface(new ByteArrayInputStream(data))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        Bitmap source = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (source == null) throw new IOException("JPEG decoder");

        int sw = source.getWidth(), sh = source.getHeight();
        boolean swap = rotation == ExifInterface.ORIENTATION_ROTATE_90
                || rotation == ExifInterface.ORIENTATION_ROTATE_270;
        int tw = swap ? sh : sw;
        int th = swap ? sw : sh;

        Bitmap upright = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas c0 = new Canvas(upright);
        c0.translate(tw * 0.5f, th * 0.5f);
        if (mirror) c0.scale(-1f, 1f);
        int deg = rotation == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                : rotation == ExifInterface.ORIENTATION_ROTATE_270 ? -90
                : rotation == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : 0;
        c0.rotate(deg);
        c0.translate(-sw * 0.5f, -sh * 0.5f);
        Paint basePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        c0.drawBitmap(source, 0, 0, basePaint);
        source.recycle();

        Bitmap target = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

        if (mode == Mode.PORTRAIT) {
            Bitmap tiny = Bitmap.createScaledBitmap(upright, Math.max(1, tw / 32), Math.max(1, th / 32), true);
            canvas.drawBitmap(tiny, null, new Rect(0, 0, tw, th), p);
            tiny.recycle();

            float cx = Math.max(0.15f, Math.min(0.85f, focusX)) * tw;
            float cy = Math.max(0.15f, Math.min(0.85f, focusY)) * th;
            BitmapShader original = new BitmapShader(upright, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            RadialGradient mask = new RadialGradient(
                    cx, cy, Math.min(tw, th) * 0.52f,
                    new int[]{Color.WHITE, Color.WHITE, Color.TRANSPARENT},
                    new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP);
            p.setShader(new ComposeShader(original, mask, PorterDuff.Mode.DST_IN));
            if (vivid) {
                ColorMatrix tone = new ColorMatrix();
                tone.setSaturation(1.18f);
                p.setColorFilter(new ColorMatrixColorFilter(tone));
            }
            canvas.drawRect(0, 0, tw, th, p);
        } else {
            if (vivid) {
                ColorMatrix tone = new ColorMatrix();
                tone.setSaturation(1.23f);
                tone.postConcat(new ColorMatrix(new float[]{
                        1.04f, 0, 0, 0, 3,
                        0, 1.01f, 0, 0, 1,
                        0, 0, 0.94f, 0, 0,
                        0, 0, 0, 1, 0}));
                p.setColorFilter(new ColorMatrixColorFilter(tone));
            }
            canvas.drawBitmap(upright, 0, 0, p);
        }
        upright.recycle();

        if (watermark) {
            drawWatermark(canvas, tw, th);
        }

        byte[] output = jpeg(target);
        target.recycle();
        return output;
    }

    private static void drawWatermark(Canvas canvas, int w, int h) {
        float unit = Math.min(w, h) * 0.022f;
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(0xF0FFFFFF);
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        text.setTextSize(unit * 1.15f);
        text.setShadowLayer(unit * 0.25f, 0f, unit * 0.1f, 0xBB000000);

        float marginX = unit * 1.6f;
        float marginY = h - unit * 2.2f;
        canvas.drawText("Galaxy Note20 Ultra", marginX, marginY, text);

        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        text.setTextSize(unit * 0.85f);
        text.setColor(0xD8FFFFFF);
        String stamp = new SimpleDateFormat("yyyy.MM.dd  HH:mm", Locale.US).format(new Date());
        canvas.drawText(stamp, marginX, marginY + unit * 1.15f, text);
    }
}
