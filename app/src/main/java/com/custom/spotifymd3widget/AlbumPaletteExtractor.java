package com.custom.spotifymd3widget;

import android.graphics.Bitmap;
import android.graphics.Color;

public final class AlbumPaletteExtractor {
    public static final class Scheme {
        public final int surfaceContainer;
        public final int surfaceContainerHigh;
        public final int surfaceContainerHighest;
        public final int onSurface;
        public final int onSurfaceVariant;
        public final int primary;
        public final int onPrimary;
        public final int primaryContainer;
        public final int onPrimaryContainer;
        public final int secondaryContainer;
        public final int onSecondaryContainer;
        public final int tertiaryContainer;
        public final int onTertiaryContainer;
        public final int tertiary;
        public final int onTertiary;

        public Scheme(
                int surfaceContainer,
                int surfaceContainerHigh,
                int surfaceContainerHighest,
                int onSurface,
                int onSurfaceVariant,
                int primary,
                int onPrimary,
                int primaryContainer,
                int onPrimaryContainer,
                int secondaryContainer,
                int onSecondaryContainer,
                int tertiaryContainer,
                int onTertiaryContainer,
                int tertiary,
                int onTertiary
        ) {
            this.surfaceContainer = surfaceContainer;
            this.surfaceContainerHigh = surfaceContainerHigh;
            this.surfaceContainerHighest = surfaceContainerHighest;
            this.onSurface = onSurface;
            this.onSurfaceVariant = onSurfaceVariant;
            this.primary = primary;
            this.onPrimary = onPrimary;
            this.primaryContainer = primaryContainer;
            this.onPrimaryContainer = onPrimaryContainer;
            this.secondaryContainer = secondaryContainer;
            this.onSecondaryContainer = onSecondaryContainer;
            this.tertiaryContainer = tertiaryContainer;
            this.onTertiaryContainer = onTertiaryContainer;
            this.tertiary = tertiary;
            this.onTertiary = onTertiary;
        }
    }

    public static final class PalettePair {
        public final int seedColor;
        public final Scheme light;
        public final Scheme dark;

        public PalettePair(int seedColor, Scheme light, Scheme dark) {
            this.seedColor = seedColor;
            this.light = light;
            this.dark = dark;
        }
    }

    private static final int HUE_BINS = 360;
    private static final int MONOCHROME_MARKER = 0xFF808080;

    private static volatile PalettePair cachedPair;

    private AlbumPaletteExtractor() {}

    public static int extractSeedColor(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return 0;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return 0;

        int stepX = Math.max(1, w / 48);
        int stepY = Math.max(1, h / 48);

        double[] hueWeights = new double[HUE_BINS];
        double[] binChromaSum = new double[HUE_BINS];
        double[] binLightSum = new double[HUE_BINS];
        double[] binCount = new double[HUE_BINS];

        int opaqueCount = 0;
        int chromaticCount = 0;
        double[] oklch = new double[3];

        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int argb = bitmap.getPixel(x, y);
                if (Color.alpha(argb) < 200) continue;
                opaqueCount++;

                rgbToOklch(Color.red(argb), Color.green(argb), Color.blue(argb), oklch);
                double l = oklch[0];
                double c = oklch[1];
                double hue = oklch[2];

                if (c < 0.045 || l < 0.12 || l > 0.94) continue;
                chromaticCount++;

                int bin = ((int) Math.floor(hue)) % HUE_BINS;
                if (bin < 0) bin += HUE_BINS;

                // Favor mid-lightness, saturated pixels (like Material Color Utilities Score)
                double lightnessBoost = 1.0 - Math.min(0.6, Math.abs(l - 0.58) * 1.1);
                double weight = (0.35 + c * 4.5) * lightnessBoost;
                hueWeights[bin] += weight;
                binChromaSum[bin] += c * weight;
                binLightSum[bin] += l * weight;
                binCount[bin] += weight;
            }
        }

        if (opaqueCount == 0) return 0;
        if (chromaticCount == 0 || (chromaticCount / (double) opaqueCount) < 0.04) {
            return MONOCHROME_MARKER;
        }

        double totalWeight = 0.0;
        for (int i = 0; i < HUE_BINS; i++) {
            totalWeight += hueWeights[i];
        }
        if (totalWeight <= 0.0) return MONOCHROME_MARKER;

        // Smooth hue scores over a +/- 15 degree window (31 deg neighborhood)
        int bestHue = 0;
        double bestScore = -1.0;
        double bestMeanChroma = 0.10;
        double bestMeanLight = 0.55;

        for (int hIdx = 0; hIdx < HUE_BINS; hIdx++) {
            double windowWeight = 0.0;
            double windowChroma = 0.0;
            double windowLight = 0.0;
            for (int d = -15; d <= 15; d++) {
                int idx = (hIdx + d + HUE_BINS) % HUE_BINS;
                double falloff = 1.0 - (Math.abs(d) / 18.0);
                double wVal = hueWeights[idx] * falloff;
                windowWeight += wVal;
                windowChroma += binChromaSum[idx] * falloff;
                windowLight += binLightSum[idx] * falloff;
            }
            if (windowWeight <= 0.0) continue;

            double proportion = windowWeight / totalWeight;
            double meanC = windowChroma / windowWeight;
            double score = proportion * 0.72 + Math.min(meanC / 0.22, 1.0) * 0.28;
            if (score > bestScore) {
                bestScore = score;
                bestHue = hIdx;
                bestMeanChroma = meanC;
                bestMeanLight = windowLight / windowWeight;
            }
        }

        double seedL = clamp(bestMeanLight, 0.42, 0.68);
        double seedC = clamp(bestMeanChroma, 0.06, 0.22);
        return oklchToArgb(seedL, seedC, bestHue);
    }

    public static PalettePair buildPalette(int seedColor) {
        if (seedColor == 0) return null;
        PalettePair existing = cachedPair;
        if (existing != null && existing.seedColor == seedColor) {
            return existing;
        }

        double[] oklch = new double[3];
        rgbToOklch(Color.red(seedColor), Color.green(seedColor), Color.blue(seedColor), oklch);
        boolean mono = (seedColor == MONOCHROME_MARKER) || (oklch[1] < 0.025);

        double seedC = mono ? 0.0 : clamp(oklch[1], 0.06, 0.20);
        double hPrimary = mono ? 0.0 : oklch[2];
        double hTertiary = mono ? 0.0 : ((hPrimary + 55.0) % 360.0);

        Scheme dark = buildDarkScheme(hPrimary, hTertiary, seedC, mono);
        Scheme light = buildLightScheme(hPrimary, hTertiary, seedC, mono);
        PalettePair pair = new PalettePair(seedColor, light, dark);
        cachedPair = pair;
        return pair;
    }

    private static Scheme buildDarkScheme(double hP, double hT, double seedC, boolean mono) {
        double surfC = mono ? 0.0 : Math.min(seedC * 0.18, 0.026);
        double surfHighC = mono ? 0.0 : Math.min(seedC * 0.22, 0.032);
        double surfHighestC = mono ? 0.0 : Math.min(seedC * 0.25, 0.036);
        double onSurfC = mono ? 0.0 : 0.012;
        double onSurfVarC = mono ? 0.0 : Math.min(seedC * 0.18, 0.026);

        double primC = mono ? 0.0 : clamp(seedC * 0.88, 0.085, 0.145);
        double onPrimC = mono ? 0.0 : clamp(seedC * 0.48, 0.04, 0.085);
        double primContC = mono ? 0.0 : clamp(seedC * 0.65, 0.06, 0.115);
        double onPrimContC = mono ? 0.0 : clamp(seedC * 0.35, 0.03, 0.065);

        double secContC = mono ? 0.0 : clamp(seedC * 0.42, 0.04, 0.072);
        double onSecContC = mono ? 0.0 : clamp(seedC * 0.25, 0.02, 0.045);

        double tertContC = mono ? 0.0 : clamp(seedC * 0.50, 0.05, 0.095);
        double onTertContC = mono ? 0.0 : clamp(seedC * 0.30, 0.025, 0.055);
        double tertC = mono ? 0.0 : clamp(seedC * 0.80, 0.075, 0.135);
        double onTertC = mono ? 0.0 : clamp(seedC * 0.45, 0.04, 0.08);

        return new Scheme(
                oklchToArgb(0.21, surfC, hP),
                oklchToArgb(0.27, surfHighC, hP),
                oklchToArgb(0.31, surfHighestC, hP),
                oklchToArgb(0.93, onSurfC, hP),
                oklchToArgb(0.78, onSurfVarC, hP),
                oklchToArgb(0.80, primC, hP),
                oklchToArgb(0.23, onPrimC, hP),
                oklchToArgb(0.35, primContC, hP),
                oklchToArgb(0.92, onPrimContC, hP),
                oklchToArgb(0.33, secContC, hP),
                oklchToArgb(0.91, onSecContC, hP),
                oklchToArgb(0.34, tertContC, hT),
                oklchToArgb(0.92, onTertContC, hT),
                oklchToArgb(0.81, tertC, hT),
                oklchToArgb(0.23, onTertC, hT)
        );
    }

    private static Scheme buildLightScheme(double hP, double hT, double seedC, boolean mono) {
        double surfC = mono ? 0.0 : Math.min(seedC * 0.15, 0.020);
        double surfHighC = mono ? 0.0 : Math.min(seedC * 0.20, 0.026);
        double surfHighestC = mono ? 0.0 : Math.min(seedC * 0.23, 0.030);
        double onSurfC = mono ? 0.0 : 0.016;
        double onSurfVarC = mono ? 0.0 : Math.min(seedC * 0.20, 0.028);

        double primC = mono ? 0.0 : clamp(seedC * 0.95, 0.09, 0.16);
        double onPrimC = mono ? 0.0 : 0.008;
        double primContC = mono ? 0.0 : clamp(seedC * 0.50, 0.045, 0.088);
        double onPrimContC = mono ? 0.0 : clamp(seedC * 0.55, 0.045, 0.095);

        double secContC = mono ? 0.0 : clamp(seedC * 0.35, 0.03, 0.06);
        double onSecContC = mono ? 0.0 : clamp(seedC * 0.40, 0.03, 0.068);

        double tertContC = mono ? 0.0 : clamp(seedC * 0.46, 0.04, 0.082);
        double onTertContC = mono ? 0.0 : clamp(seedC * 0.50, 0.04, 0.088);
        double tertC = mono ? 0.0 : clamp(seedC * 0.85, 0.08, 0.145);
        double onTertC = mono ? 0.0 : 0.008;

        return new Scheme(
                oklchToArgb(0.94, surfC, hP),
                oklchToArgb(0.90, surfHighC, hP),
                oklchToArgb(0.87, surfHighestC, hP),
                oklchToArgb(0.20, onSurfC, hP),
                oklchToArgb(0.40, onSurfVarC, hP),
                oklchToArgb(0.45, primC, hP),
                oklchToArgb(0.98, onPrimC, hP),
                oklchToArgb(0.88, primContC, hP),
                oklchToArgb(0.22, onPrimContC, hP),
                oklchToArgb(0.88, secContC, hP),
                oklchToArgb(0.24, onSecContC, hP),
                oklchToArgb(0.88, tertContC, hT),
                oklchToArgb(0.24, onTertContC, hT),
                oklchToArgb(0.47, tertC, hT),
                oklchToArgb(0.98, onTertC, hT)
        );
    }

    static void rgbToOklch(int r8, int g8, int b8, double[] out) {
        double r = srgbToLinear(r8 / 255.0);
        double g = srgbToLinear(g8 / 255.0);
        double b = srgbToLinear(b8 / 255.0);

        double l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b;
        double m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b;
        double s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b;

        double lCbrt = Math.cbrt(Math.max(0.0, l));
        double mCbrt = Math.cbrt(Math.max(0.0, m));
        double sCbrt = Math.cbrt(Math.max(0.0, s));

        double okL = 0.2104542553 * lCbrt + 0.7936177850 * mCbrt - 0.0040720468 * sCbrt;
        double okA = 1.9779984951 * lCbrt - 2.4285922050 * mCbrt + 0.4505937099 * sCbrt;
        double okB = 0.0259040371 * lCbrt + 0.7827717662 * mCbrt - 0.8086757660 * sCbrt;

        double c = Math.hypot(okA, okB);
        double h = Math.toDegrees(Math.atan2(okB, okA));
        if (h < 0.0) h += 360.0;

        out[0] = okL;
        out[1] = c;
        out[2] = h;
    }

    static int oklchToArgb(double okL, double targetC, double hueDeg) {
        double rad = Math.toRadians(hueDeg);
        double cosH = Math.cos(rad);
        double sinH = Math.sin(rad);

        double[] lin = new double[3];
        oklabToLinearSrgb(okL, targetC * cosH, targetC * sinH, lin);
        if (!inGamut(lin)) {
            double lo = 0.0;
            double hi = targetC;
            for (int i = 0; i < 12; i++) {
                double mid = (lo + hi) * 0.5;
                oklabToLinearSrgb(okL, mid * cosH, mid * sinH, lin);
                if (inGamut(lin)) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            oklabToLinearSrgb(okL, lo * cosH, lo * sinH, lin);
        }

        int r = clampByte(Math.round(linearToSrgb(clamp(lin[0], 0.0, 1.0)) * 255.0));
        int g = clampByte(Math.round(linearToSrgb(clamp(lin[1], 0.0, 1.0)) * 255.0));
        int b = clampByte(Math.round(linearToSrgb(clamp(lin[2], 0.0, 1.0)) * 255.0));
        return Color.rgb(r, g, b);
    }

    private static void oklabToLinearSrgb(double l, double a, double b, double[] out) {
        double lCbrt = l + 0.3963377774 * a + 0.2158037573 * b;
        double mCbrt = l - 0.1055613458 * a - 0.0638541728 * b;
        double sCbrt = l - 0.0894841775 * a - 1.2914855480 * b;

        double lLin = lCbrt * lCbrt * lCbrt;
        double mLin = mCbrt * mCbrt * mCbrt;
        double sLin = sCbrt * sCbrt * sCbrt;

        out[0] = +4.0767416621 * lLin - 3.3077115913 * mLin + 0.2309699292 * sLin;
        out[1] = -1.2684380046 * lLin + 2.6097574011 * mLin - 0.3413193965 * sLin;
        out[2] = -0.0041960863 * lLin - 0.7034186147 * mLin + 1.7076147010 * sLin;
    }

    private static boolean inGamut(double[] lin) {
        return lin[0] >= -0.0005 && lin[0] <= 1.0005
                && lin[1] >= -0.0005 && lin[1] <= 1.0005
                && lin[2] >= -0.0005 && lin[2] <= 1.0005;
    }

    private static double srgbToLinear(double v) {
        return (v <= 0.04045) ? (v / 12.92) : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static double linearToSrgb(double v) {
        return (v <= 0.0031308) ? (12.92 * v) : (1.055 * Math.pow(v, 1.0 / 2.4) - 0.055);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int clampByte(long v) {
        if (v < 0L) return 0;
        if (v > 255L) return 255;
        return (int) v;
    }
}
