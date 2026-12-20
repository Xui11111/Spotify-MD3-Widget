package com.custom.spotifymd3widget;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

public final class ProgressTicker {
    private static final long TICK_INTERVAL_MS = 1000L;
    private static final float PHASE_STEP_RAD = 0.95f;
    private static final float TWO_PI = (float) (2.0 * Math.PI);
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    public static float wavePhase = 0f;
    private static Context appContext;
    private static boolean scheduled = false;

    private static final Runnable TICK_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            scheduled = false;
            if (appContext == null) return;
            SpotifyStateStore.State state = SpotifyStateStore.load(appContext);
            if (!isScreenInteractive(appContext) || !state.isPlaying || state.durationMs <= 0L) {
                return;
            }
            if (!PressAnimator.isAnimating()) {
                wavePhase = (wavePhase + PHASE_STEP_RAD) % TWO_PI;
                SpotifyMd3WidgetProvider.updateAllWidgets(appContext);
            }
            scheduled = true;
            HANDLER.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    private ProgressTicker() {}

    public static void sync(Context context) {
        appContext = context.getApplicationContext();
        SpotifyStateStore.State state = SpotifyStateStore.load(appContext);
        boolean shouldRun = state.isPlaying && state.durationMs > 0L && isScreenInteractive(appContext);
        if (shouldRun) {
            if (!scheduled) {
                scheduled = true;
                HANDLER.postDelayed(TICK_RUNNABLE, TICK_INTERVAL_MS);
            }
        } else {
            HANDLER.removeCallbacks(TICK_RUNNABLE);
            scheduled = false;
        }
    }

    private static boolean isScreenInteractive(Context context) {
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }
}
