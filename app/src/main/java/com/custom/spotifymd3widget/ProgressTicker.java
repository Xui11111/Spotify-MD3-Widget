package com.custom.spotifymd3widget;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

public final class ProgressTicker {
    private static final long TICK_INTERVAL_MS = 200L;
    private static final int DRIFT_SYNC_EVERY_TICKS = 20;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private static Context appContext;
    private static boolean scheduled = false;
    private static int tickCount = 0;

    private static final Runnable TICK_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            scheduled = false;
            if (appContext == null) return;

            tickCount++;
            boolean fullNeeded = false;
            if (tickCount >= DRIFT_SYNC_EVERY_TICKS) {
                tickCount = 0;
                fullNeeded = SpotifyMediaListenerService.syncPlaybackPositionIfDrifted(appContext);
            }

            SpotifyStateStore.State state = SpotifyStateStore.load(appContext);
            if (!isScreenInteractive(appContext) || !state.isPlaying) {
                tickCount = 0;
                return;
            }

            if (!PressAnimator.isAnimating()) {
                if (fullNeeded) {
                    SpotifyMd3WidgetProvider.updateAllWidgets(appContext);
                } else if (state.durationMs > 0L) {
                    SpotifyMd3WidgetProvider.updateProgressOnly(appContext);
                }
            }

            scheduled = true;
            HANDLER.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    private ProgressTicker() {}

    public static void sync(Context context) {
        appContext = context.getApplicationContext();
        SpotifyStateStore.State state = SpotifyStateStore.load(appContext);
        boolean shouldRun = state.isPlaying && isScreenInteractive(appContext);
        if (shouldRun) {
            if (!scheduled) {
                tickCount = 0;
                scheduled = true;
                HANDLER.postDelayed(TICK_RUNNABLE, TICK_INTERVAL_MS);
            }
        } else {
            HANDLER.removeCallbacks(TICK_RUNNABLE);
            scheduled = false;
            tickCount = 0;
        }
    }

    private static boolean isScreenInteractive(Context context) {
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }
}
