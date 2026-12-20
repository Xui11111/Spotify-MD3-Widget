package com.custom.spotifymd3widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

public final class PressAnimator {
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static final long RESET_DELAY_MS = 310L;

    public static int armsVisible = 0;
    public static int pressedWidgetId = -1;
    public static String pressedCap = null;

    private static final List<BroadcastReceiver.PendingResult> PENDING = new ArrayList<>();
    private static Context appContext;

    private static final Runnable COLLAPSE_RUNNABLE = () -> {
        if (appContext == null) return;
        if (armsVisible >= 4) {
            reset(appContext);
            return;
        }
        pressedCap = null;
        armsVisible++;
        push(appContext);
        HANDLER.postDelayed(PressAnimator::finishReset, RESET_DELAY_MS);
    };

    private PressAnimator() {}

    public static boolean isAnimating() {
        return pressedCap != null || armsVisible > 0;
    }

    public static void press(Context context, int widgetId, String cap, BroadcastReceiver.PendingResult pr) {
        appContext = context.getApplicationContext();
        HANDLER.removeCallbacksAndMessages(null);
        if (pr != null) {
            PENDING.add(pr);
        }
        long holdMs = SpotifyStateStore.getAnimHoldMs(appContext);
        if (holdMs <= 0L) {
            armsVisible = 0;
            pressedCap = null;
            push(appContext);
            finishAllPending();
            return;
        }
        if (armsVisible >= 4) {
            armsVisible = 0;
            pressedCap = null;
            push(appContext);
        }
        pressedWidgetId = widgetId;
        pressedCap = cap;
        armsVisible++;
        push(appContext);
        HANDLER.postDelayed(COLLAPSE_RUNNABLE, holdMs);
    }

    private static void finishReset() {
        if (appContext != null) {
            reset(appContext);
        } else {
            finishAllPending();
        }
    }

    private static void reset(Context ctx) {
        armsVisible = 0;
        pressedCap = null;
        push(ctx);
        finishAllPending();
    }

    private static void push(Context ctx) {
        SpotifyMd3WidgetProvider.updateAllWidgets(ctx);
    }

    private static void finishAllPending() {
        for (BroadcastReceiver.PendingResult pr : PENDING) {
            try {
                pr.finish();
            } catch (Throwable ignored) {
            }
        }
        PENDING.clear();
    }
}
