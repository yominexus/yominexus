// YN: rewritten, does not follow the upstream file
package android.util;

/** Screen metrics for JVM-backed WebViews. Chromium coordinates use CSS pixels (density 1). */
public class DisplayMetrics {
    public static final int DENSITY_LOW = 120;
    public static final int DENSITY_DEFAULT = 160;
    public static final int DENSITY_MEDIUM = 160;
    public static final int DENSITY_TV = 213;
    public static final int DENSITY_HIGH = 240;
    public static final int DENSITY_XHIGH = 320;
    public static final int DENSITY_XXHIGH = 480;
    public static final int DENSITY_XXXHIGH = 640;
    public static final int DENSITY_140 = 140;
    public static final int DENSITY_180 = 180;
    public static final int DENSITY_200 = 200;
    public static final int DENSITY_220 = 220;
    public static final int DENSITY_260 = 260;
    public static final int DENSITY_280 = 280;
    public static final int DENSITY_300 = 300;
    public static final int DENSITY_340 = 340;
    public static final int DENSITY_360 = 360;
    public static final int DENSITY_390 = 390;
    public static final int DENSITY_400 = 400;
    public static final int DENSITY_420 = 420;
    public static final int DENSITY_440 = 440;
    public static final int DENSITY_450 = 450;
    public static final int DENSITY_520 = 520;
    public static final int DENSITY_560 = 560;
    public static final int DENSITY_600 = 600;
    public static final float DENSITY_DEFAULT_SCALE = 1.0f / DENSITY_DEFAULT;
    public static final int DENSITY_DEVICE_STABLE = DENSITY_DEFAULT;

    public int widthPixels;
    public int heightPixels;
    public float density;
    public int densityDpi;
    public float scaledDensity;
    public float xdpi;
    public float ydpi;
    public int noncompatWidthPixels;
    public int noncompatHeightPixels;
    public float noncompatDensity;
    public int noncompatDensityDpi;
    public float noncompatScaledDensity;
    public float noncompatXdpi;
    public float noncompatYdpi;

    public DisplayMetrics() { setToDefaults(); }

    public void setTo(DisplayMetrics other) {
        if (this == other) return;
        widthPixels = other.widthPixels;
        heightPixels = other.heightPixels;
        density = other.density;
        densityDpi = other.densityDpi;
        scaledDensity = other.scaledDensity;
        xdpi = other.xdpi;
        ydpi = other.ydpi;
        noncompatWidthPixels = other.noncompatWidthPixels;
        noncompatHeightPixels = other.noncompatHeightPixels;
        noncompatDensity = other.noncompatDensity;
        noncompatDensityDpi = other.noncompatDensityDpi;
        noncompatScaledDensity = other.noncompatScaledDensity;
        noncompatXdpi = other.noncompatXdpi;
        noncompatYdpi = other.noncompatYdpi;
    }

    public void setToDefaults() {
        widthPixels = 1280;
        heightPixels = 720;
        density = scaledDensity = 1f;
        densityDpi = DENSITY_DEFAULT;
        xdpi = ydpi = DENSITY_DEFAULT;
        noncompatWidthPixels = widthPixels;
        noncompatHeightPixels = heightPixels;
        noncompatDensity = density;
        noncompatDensityDpi = densityDpi;
        noncompatScaledDensity = scaledDensity;
        noncompatXdpi = xdpi;
        noncompatYdpi = ydpi;
    }

    public boolean equals(DisplayMetrics other) {
        return equalsPhysical(other) && scaledDensity == other.scaledDensity
            && noncompatScaledDensity == other.noncompatScaledDensity;
    }

    public boolean equalsPhysical(DisplayMetrics other) {
        return other != null && widthPixels == other.widthPixels && heightPixels == other.heightPixels
            && density == other.density && densityDpi == other.densityDpi && xdpi == other.xdpi && ydpi == other.ydpi
            && noncompatWidthPixels == other.noncompatWidthPixels && noncompatHeightPixels == other.noncompatHeightPixels
            && noncompatDensity == other.noncompatDensity && noncompatDensityDpi == other.noncompatDensityDpi
            && noncompatXdpi == other.noncompatXdpi && noncompatYdpi == other.noncompatYdpi;
    }

    @Override public boolean equals(Object other) {
        return other instanceof DisplayMetrics && equals((DisplayMetrics) other);
    }

    @Override public int hashCode() {
        return java.util.Objects.hash(widthPixels, heightPixels, density, densityDpi, scaledDensity, xdpi, ydpi);
    }

    @Override public String toString() {
        return "DisplayMetrics{" + widthPixels + "x" + heightPixels + ", density=" + density + "}";
    }
}
