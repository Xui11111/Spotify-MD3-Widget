package com.custom.spotifymd3widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.List;

public final class WidgetRenderer {
    private static final float GAP_DP = 6f;
    private static final float MIN_NEIGHBOUR_DP = 30f;

    private static final int[] ARM_IDS = {
            R.id.arm0, R.id.arm1, R.id.arm2, R.id.arm3
    };

    private static final class CapSpec {
        final int viewId;
        final String name;
        final float baseWeight;

        CapSpec(int viewId, String name, float baseWeight) {
            this.viewId = viewId;
            this.name = name;
            this.baseWeight = baseWeight;
        }
    }

    private enum LayoutKind { SMALL, MEDIUM, SQUARE, LARGE }

    private static final class LayoutMetrics {
        final LayoutKind kind;
        final int layoutRes;
        final float controlsWidth;
        final float artDp;
        final float barWidthDp;
        final boolean compactProgress;

        LayoutMetrics(LayoutKind kind, int layoutRes, float controlsWidth, float artDp,
                      float barWidthDp, boolean compactProgress) {
            this.kind = kind;
            this.layoutRes = layoutRes;
            this.controlsWidth = controlsWidth;
            this.artDp = artDp;
            this.barWidthDp = barWidthDp;
            this.compactProgress = compactProgress;
        }
    }

    private WidgetRenderer() {}

    public static float[] resolveWidgetSizeDp(Context ctx, AppWidgetManager manager, int widgetId) {
        Bundle options = manager.getAppWidgetOptions(widgetId);
        if (options != null) {
            ArrayList<SizeF> sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (sizes != null && !sizes.isEmpty()) {
                if (sizes.size() == 1) {
                    SizeF s = sizes.get(0);
                    if (s.getWidth() > 0f && s.getHeight() > 0f) {
                        return new float[]{s.getWidth(), s.getHeight()};
                    }
                } else {
                    boolean landscape = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                    SizeF best = null;
                    for (SizeF s : sizes) {
                        if (s.getWidth() <= 0f || s.getHeight() <= 0f) continue;
                        if (best == null) {
                            best = s;
                        } else if (landscape ? (s.getWidth() > best.getWidth()) : (s.getWidth() < best.getWidth())) {
                            best = s;
                        }
                    }
                    if (best != null) {
                        return new float[]{best.getWidth(), best.getHeight()};
                    }
                }
            }
            int w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 373);
            int h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 96);
            return new float[]{w > 0 ? w : 373f, h > 0 ? h : 96f};
        }
        return new float[]{373f, 96f};
    }

    private static LayoutMetrics computeMetrics(float wDp, float hDp) {
        LayoutKind kind;
        int layoutRes;
        float controlsWidth;
        float artDp = 72f;
        float barWidthDp;
        boolean compactProgress;

        if (hDp >= 135f) {
            if (wDp >= 275f) {
                kind = LayoutKind.LARGE;
                layoutRes = R.layout.widget_large;
                controlsWidth = Math.max(96f, wDp - 28f);
                barWidthDp = Math.max(60f, controlsWidth - 88f);
                compactProgress = false;
            } else {
                kind = LayoutKind.SQUARE;
                layoutRes = R.layout.widget_square;
                controlsWidth = Math.max(96f, wDp - 24f);
                barWidthDp = controlsWidth;
                compactProgress = false;
            }
        } else {
            if (wDp >= 240f) {
                kind = LayoutKind.MEDIUM;
                layoutRes = R.layout.widget_medium;
                artDp = clamp(hDp - 16f, 44f, 68f);
                controlsWidth = Math.max(96f, wDp - 24f - artDp - 10f);
                barWidthDp = controlsWidth;
                compactProgress = true;
            } else {
                kind = LayoutKind.SMALL;
                layoutRes = R.layout.widget_small;
                controlsWidth = Math.max(96f, wDp - 24f);
                barWidthDp = 0f;
                compactProgress = true;
            }
        }
        return new LayoutMetrics(kind, layoutRes, controlsWidth, artDp, barWidthDp, compactProgress);
    }

    public static float computeActiveWidthDp(float wDp, float hDp, SpotifyStateStore.State state, long livePos) {
        if (state == null || state.durationMs <= 0L) return -1f;
        LayoutMetrics m = computeMetrics(wDp, hDp);
        if (m.kind == LayoutKind.SMALL) return -1f;

        float fraction = clamp(livePos / (float) state.durationMs, 0f, 1f);
        float minActiveDp = 1.5f;
        float footprintDp = m.compactProgress ? 4.0f : 5.0f;
        float maxActiveDp = Math.max(minActiveDp, m.barWidthDp - footprintDp);
        return minActiveDp + fraction * (maxActiveDp - minActiveDp);
    }

    public static RemoteViews buildProgressPartial(
            Context ctx,
            float wDp,
            float hDp,
            SpotifyStateStore.State state,
            long livePos
    ) {
        if (state == null || state.durationMs <= 0L) return null;
        LayoutMetrics m = computeMetrics(wDp, hDp);
        if (m.kind == LayoutKind.SMALL) return null;

        float activeWidthDp = computeActiveWidthDp(wDp, hDp, state, livePos);
        if (activeWidthDp < 0f) return null;

        RemoteViews partial = new RemoteViews(ctx.getPackageName(), m.layoutRes);
        partial.setViewLayoutWidth(R.id.progress_active_clip, activeWidthDp, TypedValue.COMPLEX_UNIT_DIP);
        return partial;
    }

    public static RemoteViews build(Context ctx, int widgetId, float wDp, float hDp) {
        LayoutMetrics m = computeMetrics(wDp, hDp);
        LayoutKind kind = m.kind;
        float controlsWidth = m.controlsWidth;

        SpotifyStateStore.State state = SpotifyStateStore.load(ctx);
        RemoteViews views = new RemoteViews(ctx.getPackageName(), m.layoutRes);

        // 1. Hide arms >= armsVisible FIRST (never mix with width changes that trigger delayed disappearing)
        int armsVisible = (widgetId >= 0) ? PressAnimator.armsVisible : 0;
        for (int k = armsVisible; k < ARM_IDS.length; k++) {
            views.setViewVisibility(ARM_IDS[k], View.GONE);
        }

        // 2. Texts, art, backgrounds
        views.setTextViewText(R.id.track_title, state.title);
        views.setTextViewText(R.id.track_artist, state.artist);
        if (kind == LayoutKind.SMALL) {
            views.setViewVisibility(R.id.track_artist, hDp < 78f ? View.GONE : View.VISIBLE);
        } else {
            Uri uri = SpotifyStateStore.artUri(ctx);
            if (uri != null) {
                views.setImageViewUri(R.id.album_art, uri);
            } else {
                views.setImageViewResource(R.id.album_art, R.drawable.ic_music_note);
            }
        }

        if (kind == LayoutKind.MEDIUM) {
            views.setViewLayoutWidth(R.id.album_art, m.artDp, TypedValue.COMPLEX_UNIT_DIP);
            views.setViewLayoutHeight(R.id.album_art, m.artDp, TypedValue.COMPLEX_UNIT_DIP);
            views.setViewVisibility(R.id.track_artist, hDp < 84f ? View.GONE : View.VISIBLE);
        }

        String pressed = (widgetId >= 0 && PressAnimator.pressedWidgetId == widgetId)
                ? PressAnimator.pressedCap
                : null;

        views.setInt(
                R.id.cap_prev,
                "setBackgroundResource",
                "prev".equals(pressed) ? R.drawable.cap_prev_pressed : R.drawable.cap_prev
        );
        views.setInt(
                R.id.cap_next,
                "setBackgroundResource",
                "next".equals(pressed) ? R.drawable.cap_next_pressed : R.drawable.cap_next
        );
        int playBg;
        if (state.isPlaying) {
            playBg = "play".equals(pressed) ? R.drawable.cap_play_playing_pressed : R.drawable.cap_play_playing;
        } else {
            playBg = "play".equals(pressed) ? R.drawable.cap_play_paused_pressed : R.drawable.cap_play_paused;
        }
        views.setInt(R.id.cap_play, "setBackgroundResource", playBg);

        if (kind == LayoutKind.LARGE) {
            int shuffleBg;
            if (state.shuffled) {
                shuffleBg = "shuffle".equals(pressed) ? R.drawable.cap_shuffle_on_pressed : R.drawable.cap_shuffle_on;
            } else {
                shuffleBg = "shuffle".equals(pressed) ? R.drawable.cap_shuffle_pressed : R.drawable.cap_shuffle;
            }
            views.setInt(R.id.cap_shuffle, "setBackgroundResource", shuffleBg);

            int likeBg;
            if (state.liked) {
                likeBg = "like".equals(pressed) ? R.drawable.cap_like_on_pressed : R.drawable.cap_like_on;
            } else {
                likeBg = "like".equals(pressed) ? R.drawable.cap_like_off_pressed : R.drawable.cap_like_off;
            }
            views.setInt(R.id.cap_like, "setBackgroundResource", likeBg);
        }

        boolean hasDuration = state.durationMs > 0L;
        if (kind != LayoutKind.SMALL) {
            long livePos = SpotifyStateStore.computeLivePositionMs(state);
            if (hasDuration) {
                float activeWidthDp = computeActiveWidthDp(wDp, hDp, state, livePos);

                views.setViewVisibility(R.id.progress_track_box, View.VISIBLE);
                views.setViewLayoutWidth(R.id.progress_active_clip, activeWidthDp, TypedValue.COMPLEX_UNIT_DIP);
                views.setViewVisibility(R.id.progress_wave_avd, state.isPlaying ? View.VISIBLE : View.GONE);
                views.setViewVisibility(R.id.progress_flat_active, state.isPlaying ? View.GONE : View.VISIBLE);

                if (kind == LayoutKind.LARGE) {
                    views.setViewVisibility(R.id.progress_row, View.VISIBLE);
                    long base = SystemClock.elapsedRealtime() - livePos;
                    if (state.isPlaying) {
                        views.setChronometer(R.id.time_elapsed, base, null, true);
                    } else {
                        views.setChronometer(R.id.time_elapsed, base, null, false);
                        views.setTextViewText(R.id.time_elapsed, SquigglyProgressRenderer.formatTime(livePos));
                    }
                    views.setTextViewText(R.id.time_duration, SquigglyProgressRenderer.formatTime(state.durationMs));
                }
            } else {
                views.setViewVisibility(R.id.progress_track_box, View.GONE);
                if (kind == LayoutKind.LARGE) {
                    views.setViewVisibility(R.id.progress_row, View.GONE);
                }
            }
        }

        // Dynamic capsule row height guard so capsules never clip at bottom on tight grids
        float rowH;
        if (kind == LayoutKind.SMALL) {
            rowH = (hDp < 78f) ? clamp(hDp - 36f, 24f, 38f) : clamp(hDp - 48f, 24f, 38f);
        } else if (kind == LayoutKind.MEDIUM) {
            float textH = (hDp < 84f) ? 18f : 31f;
            float progH = hasDuration ? 15f : 3f;
            rowH = clamp(hDp - 16f - textH - progH - 2f, 24f, 32f);
        } else if (kind == LayoutKind.SQUARE) {
            rowH = clamp(hDp - 148f, 30f, 40f);
        } else {
            rowH = clamp(hDp - 134f, 34f, 46f);
        }
        views.setViewLayoutHeight(R.id.controls_row, rowH, TypedValue.COMPLEX_UNIT_DIP);

        // 3. Visible capsules and width math
        List<CapSpec> caps = new ArrayList<>(5);
        if (kind == LayoutKind.LARGE) {
            if (state.hasShuffle) {
                caps.add(new CapSpec(R.id.cap_shuffle, "shuffle", 1f));
                views.setViewVisibility(R.id.cap_shuffle, View.VISIBLE);
            } else {
                views.setViewVisibility(R.id.cap_shuffle, View.GONE);
            }
            caps.add(new CapSpec(R.id.cap_prev, "prev", 1.15f));
            caps.add(new CapSpec(R.id.cap_play, "play", 1.7f));
            caps.add(new CapSpec(R.id.cap_next, "next", 1.15f));
            if (state.hasLike) {
                caps.add(new CapSpec(R.id.cap_like, "like", 1f));
                views.setViewVisibility(R.id.cap_like, View.VISIBLE);
            } else {
                views.setViewVisibility(R.id.cap_like, View.GONE);
            }
        } else if (kind == LayoutKind.SQUARE) {
            caps.add(new CapSpec(R.id.cap_prev, "prev", 1f));
            caps.add(new CapSpec(R.id.cap_play, "play", 1.5f));
            caps.add(new CapSpec(R.id.cap_next, "next", 1f));
        } else {
            caps.add(new CapSpec(R.id.cap_prev, "prev", 1f));
            caps.add(new CapSpec(R.id.cap_play, "play", 1.45f));
            caps.add(new CapSpec(R.id.cap_next, "next", 1f));
        }

        int n = caps.size();
        float total = controlsWidth - GAP_DP * (n - 1) - 2f;
        float sumW = 0f;
        for (CapSpec c : caps) sumW += c.baseWeight;

        float[] widths = new float[n];
        for (int i = 0; i < n; i++) {
            widths[i] = total * caps.get(i).baseWeight / sumW;
        }

        if (widgetId >= 0 && PressAnimator.pressedWidgetId == widgetId && PressAnimator.pressedCap != null) {
            int p = -1;
            for (int i = 0; i < n; i++) {
                if (caps.get(i).name.equals(PressAnimator.pressedCap)) {
                    p = i;
                    break;
                }
            }
            if (p >= 0) {
                float delta = clamp(0.32f * widths[p], 12f, 28f);
                boolean hasLeft = (p - 1 >= 0);
                boolean hasRight = (p + 1 < n);
                int adjCount = (hasLeft ? 1 : 0) + (hasRight ? 1 : 0);
                if (adjCount > 0) {
                    if (hasLeft) {
                        float maxTake = Math.max(0f, widths[p - 1] - MIN_NEIGHBOUR_DP);
                        delta = Math.min(delta, maxTake * adjCount);
                    }
                    if (hasRight) {
                        float maxTake = Math.max(0f, widths[p + 1] - MIN_NEIGHBOUR_DP);
                        delta = Math.min(delta, maxTake * adjCount);
                    }
                    float takeEach = delta / adjCount;
                    if (hasLeft) widths[p - 1] -= takeEach;
                    if (hasRight) widths[p + 1] -= takeEach;
                    widths[p] += delta;
                }
            }
        }

        for (int i = 0; i < n; i++) {
            CapSpec c = caps.get(i);
            views.setViewLayoutMargin(
                    c.viewId,
                    RemoteViews.MARGIN_START,
                    i == 0 ? 0f : GAP_DP,
                    TypedValue.COMPLEX_UNIT_DIP
            );
            views.setViewLayoutWidth(c.viewId, widths[i], TypedValue.COMPLEX_UNIT_DIP);
        }

        // Wire PendingIntents
        if (widgetId >= 0) {
            views.setOnClickPendingIntent(R.id.cap_prev, actionIntent(ctx, widgetId, SpotifyMd3WidgetProvider.ACTION_PREV, 1));
            views.setOnClickPendingIntent(R.id.cap_play, actionIntent(ctx, widgetId, SpotifyMd3WidgetProvider.ACTION_PLAY_PAUSE, 2));
            views.setOnClickPendingIntent(R.id.cap_next, actionIntent(ctx, widgetId, SpotifyMd3WidgetProvider.ACTION_NEXT, 3));
            PendingIntent openIntent = actionIntent(ctx, widgetId, SpotifyMd3WidgetProvider.ACTION_OPEN_SPOTIFY, 4);
            views.setOnClickPendingIntent(R.id.track_info_container, openIntent);
            if (kind != LayoutKind.SMALL) {
                views.setOnClickPendingIntent(R.id.album_art, openIntent);
            }
            if (kind == LayoutKind.SQUARE || kind == LayoutKind.LARGE) {
                views.setOnClickPendingIntent(R.id.cap_open, openIntent);
            }
            if (kind == LayoutKind.LARGE) {
                views.setOnClickPendingIntent(R.id.cap_shuffle, actionIntent(ctx, widgetId, SpotifyMd3WidgetProvider.ACTION_SHUFFLE, 5));
                views.setOnClickPendingIntent(R.id.cap_like, actionIntent(ctx, widgetId, SpotifyMd3WidgetProvider.ACTION_LIKE, 6));
            }
        }

        // 4. LAST: show arms < armsVisible to trigger CHANGE_APPEARING LayoutTransition immediately
        for (int k = 0; k < armsVisible && k < ARM_IDS.length; k++) {
            views.setViewVisibility(ARM_IDS[k], View.VISIBLE);
        }

        return views;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static PendingIntent actionIntent(Context ctx, int widgetId, String action, int actionIndex) {
        Intent intent = new Intent(ctx, SpotifyMd3WidgetProvider.class);
        intent.setAction(action);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        int requestCode = (widgetId & 0xFFFF) * 16 + actionIndex;
        return PendingIntent.getBroadcast(
                ctx,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }
}
