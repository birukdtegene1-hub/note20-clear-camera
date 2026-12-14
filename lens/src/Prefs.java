package local.phoenix.clearcamera;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent camera settings matching stock Camera options.
 */
final class Prefs {
    static final String[] RATIO_LABELS = {"3:4", "9:16", "1:1", "Full"};
    static final String[] METERING_LABELS = {"Matrix", "Center", "Spot"};
    static final String[] VOLUME_LABELS = {"Take picture / record", "Zoom", "System volume"};
    static final int[] TIMERS = {0, 2, 5, 10};

    private final SharedPreferences sp;

    int ratio;
    int timerIdx;
    boolean hdr;
    boolean uhd;
    boolean hevc;
    boolean stabilization;
    boolean grid;
    boolean level;
    boolean faceDetect;
    boolean mirrorSelfie;
    boolean watermark;
    boolean rawCopies;
    int metering;
    boolean shutterSound;
    boolean haptics;
    boolean floatingShutter;
    float floatX;
    float floatY;
    int volumeAction;
    boolean histogram;

    Prefs(Context ctx) {
        sp = ctx.getSharedPreferences("camera_prefs", Context.MODE_PRIVATE);
        load();
    }

    void load() {
        ratio = sp.getInt("ratio", 0);
        timerIdx = sp.getInt("timerIdx", 0);
        hdr = sp.getBoolean("hdr", true);
        uhd = sp.getBoolean("uhd", true);
        hevc = sp.getBoolean("hevc", false);
        stabilization = sp.getBoolean("stabilization", true);
        grid = sp.getBoolean("grid", true);
        level = sp.getBoolean("level", true);
        faceDetect = sp.getBoolean("faceDetect", true);
        mirrorSelfie = sp.getBoolean("mirrorSelfie", true);
        watermark = sp.getBoolean("watermark", false);
        rawCopies = sp.getBoolean("rawCopies", false);
        metering = sp.getInt("metering", 0);
        shutterSound = sp.getBoolean("shutterSound", true);
        haptics = sp.getBoolean("haptics", true);
        floatingShutter = sp.getBoolean("floatingShutter", false);
        floatX = sp.getFloat("floatX", -1f);
        floatY = sp.getFloat("floatY", -1f);
        volumeAction = sp.getInt("volumeAction", 0);
        histogram = sp.getBoolean("histogram", false);
    }

    void save() {
        sp.edit()
                .putInt("ratio", ratio)
                .putInt("timerIdx", timerIdx)
                .putBoolean("hdr", hdr)
                .putBoolean("uhd", uhd)
                .putBoolean("hevc", hevc)
                .putBoolean("stabilization", stabilization)
                .putBoolean("grid", grid)
                .putBoolean("level", level)
                .putBoolean("faceDetect", faceDetect)
                .putBoolean("mirrorSelfie", mirrorSelfie)
                .putBoolean("watermark", watermark)
                .putBoolean("rawCopies", rawCopies)
                .putInt("metering", metering)
                .putBoolean("shutterSound", shutterSound)
                .putBoolean("haptics", haptics)
                .putBoolean("floatingShutter", floatingShutter)
                .putFloat("floatX", floatX)
                .putFloat("floatY", floatY)
                .putInt("volumeAction", volumeAction)
                .putBoolean("histogram", histogram)
                .apply();
    }

    void resetAll() {
        sp.edit().clear().apply();
        load();
    }

    int timerSeconds() {
        return TIMERS[Math.max(0, Math.min(TIMERS.length - 1, timerIdx))];
    }

    double photoAspect() {
        return switch (ratio) {
            case 1 -> 16.0 / 9.0;
            case 2 -> 1.0;
            case 3 -> 19.3 / 9.0;
            default -> 4.0 / 3.0;
        };
    }
}
