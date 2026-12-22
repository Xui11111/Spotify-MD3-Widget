package com.custom.spotifymd3widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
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
        AlbumPaletteExtractor.PalettePair palette = null;
        if (SpotifyStateStore.isAlbumArtColorsEnabled(ctx)) {
            int seed = SpotifyStateStore.getArtSeedColor(ctx);
            if (seed != 0) {
                palette = AlbumPaletteExtractor.buildPalette(seed);
            }
        }

        RemoteViews views = new RemoteViews(ctx.getPackageName(), m.layoutRes);

        // 1. Hide arms >= armsVisible FIRST (never mix with width changes that trigger delayed disappearing)
        int armsVisible = (widgetId >= 0) ? PressAnimator.armsVisible : 0;
        for (int k = armsVisible; k < ARM_IDS.length; k++) {
            views.setViewVisibility(ARM_IDS[k], View.GONE);
        }

        // 2. Surface, texts, album art, player badge, capsule shapes & colors
        applyBgColor(
                views,
                R.id.widget_content,
                palette,
                palette != null ? palette.light.surfaceContainer : 0,
                palette != null ? palette.dark.surfaceContainer : 0,
                R.color.md3_surface_container
        );

        views.setTextViewText(R.id.track_title, state.title);
        views.setTextViewText(R.id.track_artist, state.artist);
        applyTextColor(
                views,
                R.id.track_title,
                palette,
                palette != null ? palette.light.onSurface : 0,
                palette != null ? palette.dark.onSurface : 0,
                R.color.md3_on_surface
        );
        applyTextColor(
                views,
                R.id.track_artist,
                palette,
                palette != null ? palette.light.onSurfaceVariant : 0,
                palette != null ? palette.dark.onSurfaceVariant : 0,
                R.color.md3_on_surface_variant
        );

        if (kind == LayoutKind.SMALL) {
            views.setViewVisibility(R.id.track_artist, hDp < 78f ? View.GONE : View.VISIBLE);
        } else {
            Uri uri = SpotifyStateStore.artUri(ctx);
            if (uri != null) {
                views.setInt(R.id.album_art, "setBackgroundResource", 0);
                views.setImageViewUri(R.id.album_art, uri);
            } else {
                views.setInt(R.id.album_art, "setBackgroundResource", R.drawable.album_art_placeholder_bg);
                views.setImageViewResource(R.id.album_art, R.drawable.ic_music_note);
            }
        }

        if (kind == LayoutKind.MEDIUM) {
            views.setViewLayoutWidth(R.id.album_art, m.artDp, TypedValue.COMPLEX_UNIT_DIP);
            views.setViewLayoutHeight(R.id.album_art, m.artDp, TypedValue.COMPLEX_UNIT_DIP);
            views.setViewVisibility(R.id.track_artist, hDp < 84f ? View.GONE : View.VISIBLE);
        }

        if (kind == LayoutKind.SQUARE || kind == LayoutKind.LARGE) {
            applyBgColor(
                    views,
                    R.id.cap_open_fill,
                    palette,
                    palette != null ? palette.light.surfaceContainerHigh : 0,
                    palette != null ? palette.dark.surfaceContainerHigh : 0,
                    R.color.md3_surface_container_high
            );
            views.setImageViewResource(R.id.cap_open_icon, MediaPlayerRegistry.getIconRes(state.activePackage));
            applyIconColor(
                    views,
                    R.id.cap_open_icon,
                    palette,
                    palette != null ? palette.light.onSurface : 0,
                    palette != null ? palette.dark.onSurface : 0,
                    R.color.md3_on_surface
            );
        }

        String pressed = (widgetId >= 0 && PressAnimator.pressedWidgetId == widgetId)
                ? PressAnimator.pressedCap
                : null;

        // Prev capsule
        views.setInt(
                R.id.cap_prev,
                "setBackgroundResource",
                "prev".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_pill
        );
        applyBgColor(
                views,
                R.id.cap_prev_fill,
                palette,
                palette != null ? palette.light.secondaryContainer : 0,
                palette != null ? palette.dark.secondaryContainer : 0,
                R.color.md3_secondary_container
        );
        applyIconColor(
                views,
                R.id.cap_prev_icon,
                palette,
                palette != null ? palette.light.onSecondaryContainer : 0,
                palette != null ? palette.dark.onSecondaryContainer : 0,
                R.color.md3_on_secondary_container
        );

        // Next capsule
        views.setInt(
                R.id.cap_next,
                "setBackgroundResource",
                "next".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_pill
        );
        applyBgColor(
                views,
                R.id.cap_next_fill,
                palette,
                palette != null ? palette.light.secondaryContainer : 0,
                palette != null ? palette.dark.secondaryContainer : 0,
                R.color.md3_secondary_container
        );
        applyIconColor(
                views,
                R.id.cap_next_icon,
                palette,
                palette != null ? palette.light.onSecondaryContainer : 0,
                palette != null ? palette.dark.onSecondaryContainer : 0,
                R.color.md3_on_secondary_container
        );

        // Play / Pause capsule
        int playShape;
        if (state.isPlaying) {
            playShape = "play".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_squircle;
        } else {
            playShape = "play".equals(pressed) ? R.drawable.cap_shape_pressed_9 : R.drawable.cap_shape_pill;
        }
        views.setInt(R.id.cap_play, "setBackgroundResource", playShape);
        applyBgColor(
                views,
                R.id.cap_play_fill,
                palette,
                palette != null ? palette.light.primary : 0,
                palette != null ? palette.dark.primary : 0,
                R.color.md3_primary
        );
        views.setImageViewResource(
                R.id.cap_play_icon,
                state.isPlaying ? R.drawable.ic_pause_on_primary : R.drawable.ic_play_on_primary
        );
        applyIconColor(
                views,
                R.id.cap_play_icon,
                palette,
                palette != null ? palette.light.onPrimary : 0,
                palette != null ? palette.dark.onPrimary : 0,
                R.color.md3_on_primary
        );

        if (kind == LayoutKind.LARGE) {
            // Shuffle capsule
            int shuffleShape;
            if (state.shuffled) {
                shuffleShape = "shuffle".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_squircle;
            } else {
                shuffleShape = "shuffle".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_pill;
            }
            views.setInt(R.id.cap_shuffle, "setBackgroundResource", shuffleShape);
            if (state.shuffled) {
                applyBgColor(
                        views,
                        R.id.cap_shuffle_fill,
                        palette,
                        palette != null ? palette.light.primaryContainer : 0,
                        palette != null ? palette.dark.primaryContainer : 0,
                        R.color.md3_primary_container
                );
                applyIconColor(
                        views,
                        R.id.cap_shuffle_icon,
                        palette,
                        palette != null ? palette.light.onPrimaryContainer : 0,
                        palette != null ? palette.dark.onPrimaryContainer : 0,
                        R.color.md3_on_primary_container
                );
            } else {
                applyBgColor(
                        views,
                        R.id.cap_shuffle_fill,
                        palette,
                        palette != null ? palette.light.surfaceContainerHighest : 0,
                        palette != null ? palette.dark.surfaceContainerHighest : 0,
                        R.color.md3_surface_container_highest
                );
                applyIconColor(
                        views,
                        R.id.cap_shuffle_icon,
                        palette,
                        palette != null ? palette.light.onSurfaceVariant : 0,
                        palette != null ? palette.dark.onSurfaceVariant : 0,
                        R.color.md3_on_surface_variant
                );
            }

            // Like capsule
            int likeShape;
            if (state.liked) {
                likeShape = "like".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_squircle;
            } else {
                likeShape = "like".equals(pressed) ? R.drawable.cap_shape_pressed_8 : R.drawable.cap_shape_pill;
            }
            views.setInt(R.id.cap_like, "setBackgroundResource", likeShape);
            float likeIconDp = "like".equals(pressed) ? 28f : 24f;
            views.setViewLayoutWidth(R.id.cap_like_icon, likeIconDp, TypedValue.COMPLEX_UNIT_DIP);
            views.setViewLayoutHeight(R.id.cap_like_icon, likeIconDp, TypedValue.COMPLEX_UNIT_DIP);
            views.setImageViewResource(
                    R.id.cap_like_icon,
                    state.liked ? R.drawable.ic_fav_on_tertiary_solid : R.drawable.ic_fav_border_on_tertiary
            );
            if (state.liked) {
                applyBgColor(
                        views,
                        R.id.cap_like_fill,
                        palette,
                        palette != null ? palette.light.tertiary : 0,
                        palette != null ? palette.dark.tertiary : 0,
                        R.color.md3_tertiary
                );
                applyIconColor(
                        views,
                        R.id.cap_like_icon,
                        palette,
                        palette != null ? palette.light.onTertiary : 0,
                        palette != null ? palette.dark.onTertiary : 0,
                        R.color.md3_on_tertiary
                );
            } else {
                applyBgColor(
                        views,
                        R.id.cap_like_fill,
                        palette,
                        palette != null ? palette.light.tertiaryContainer : 0,
                        palette != null ? palette.dark.tertiaryContainer : 0,
                        R.color.md3_tertiary_container
                );
                applyIconColor(
                        views,
                        R.id.cap_like_icon,
                        palette,
                        palette != null ? palette.light.onTertiaryContainer : 0,
                        palette != null ? palette.dark.onTertiaryContainer : 0,
                        R.color.md3_on_tertiary_container
                );
            }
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

                if (palette != null) {
                    views.setColorStateList(
                            R.id.progress_wave_avd,
                            "setIndeterminateTintList",
                            ColorStateList.valueOf(palette.light.primary),
                            ColorStateList.valueOf(palette.dark.primary)
                    );
                } else {
                    views.setColorStateList(
                            R.id.progress_wave_avd,
                            "setIndeterminateTintList",
                            R.color.md3_primary
                    );
                }
                applyIconColor(
                        views,
                        R.id.progress_flat_active,
                        palette,
                        palette != null ? palette.light.primary : 0,
                        palette != null ? palette.dark.primary : 0,
                        R.color.md3_primary
                );
                applyIconColor(
                        views,
                        R.id.progress_thumb,
                        palette,
                        palette != null ? palette.light.primary : 0,
                        palette != null ? palette.dark.primary : 0,
                        R.color.md3_primary
                );
                applyIconColor(
                        views,
                        R.id.progress_inactive_track,
                        palette,
                        palette != null ? palette.light.onSurfaceVariant : 0,
                        palette != null ? palette.dark.onSurfaceVariant : 0,
                        R.color.md3_on_surface_variant
                );

                if (kind == LayoutKind.LARGE) {
                    views.setViewVisibility(R.id.progress_row, View.VISIBLE);
                    applyTextColor(
                            views,
                            R.id.time_elapsed,
                            palette,
                            palette != null ? palette.light.onSurfaceVariant : 0,
                            palette != null ? palette.dark.onSurfaceVariant : 0,
                            R.color.md3_on_surface_variant
                    );
                    applyTextColor(
                            views,
                            R.id.time_duration,
                            palette,
                            palette != null ? palette.light.onSurfaceVariant : 0,
                            palette != null ? palette.dark.onSurfaceVariant : 0,
                            R.color.md3_on_surface_variant
                    );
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
                float minNeighbor = Math.max(MIN_NEIGHBOUR_DP, Math.min(rowH, 44f));
                boolean hasLeft = (p - 1 >= 0);
                boolean hasRight = (p + 1 < n);
                if (!hasLeft || !hasRight) {
                    int dir = hasLeft ? -1 : 1;
                    int n1 = p + dir;
                    int n2 = p + 2 * dir;
                    if (n1 >= 0 && n1 < n) {
                        float slack1 = Math.max(0f, widths[n1] - minNeighbor);
                        if (n2 >= 0 && n2 < n) {
                            float slack2 = Math.max(0f, widths[n2] - minNeighbor);
                            float target = Math.min(delta, slack1 + slack2);
                            float take1 = Math.min(target * 0.6f, slack1);
                            float take2 = Math.min(target - take1, slack2);
                            float rem = target - take1 - take2;
                            if (rem > 0f) {
                                float extra1 = Math.min(rem, slack1 - take1);
                                take1 += extra1;
                                rem -= extra1;
                            }
                            if (rem > 0f) {
                                take2 += Math.min(rem, slack2 - take2);
                            }
                            widths[n1] -= take1;
                            widths[n2] -= take2;
                            widths[p] += take1 + take2;
                        } else {
                            float take1 = Math.min(delta, slack1);
                            widths[n1] -= take1;
                            widths[p] += take1;
                        }
                    }
                } else {
                    float slackL = Math.max(0f, widths[p - 1] - minNeighbor);
                    float slackR = Math.max(0f, widths[p + 1] - minNeighbor);
                    float target = Math.min(delta, slackL + slackR);
                    float takeL = Math.min(target * 0.5f, slackL);
                    float takeR = Math.min(target * 0.5f, slackR);
                    float rem = target - takeL - takeR;
                    if (rem > 0f) {
                        float extraL = Math.min(rem, slackL - takeL);
                        takeL += extraL;
                        rem -= extraL;
                    }
                    if (rem > 0f) {
                        takeR += Math.min(rem, slackR - takeR);
                    }
                    widths[p - 1] -= takeL;
                    widths[p + 1] -= takeR;
                    widths[p] += takeL + takeR;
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

    private static void applyBgColor(
            RemoteViews views,
            int viewId,
            AlbumPaletteExtractor.PalettePair palette,
            int lightColor,
            int darkColor,
            int fallbackColorRes
    ) {
        if (palette != null) {
            views.setColorInt(viewId, "setBackgroundColor", lightColor, darkColor);
        } else {
            views.setColor(viewId, "setBackgroundColor", fallbackColorRes);
        }
    }

    private static void applyIconColor(
            RemoteViews views,
            int viewId,
            AlbumPaletteExtractor.PalettePair palette,
            int lightColor,
            int darkColor,
            int fallbackColorRes
    ) {
        if (palette != null) {
            views.setColorInt(viewId, "setColorFilter", lightColor, darkColor);
        } else {
            views.setColor(viewId, "setColorFilter", fallbackColorRes);
        }
    }

    private static void applyTextColor(
            RemoteViews views,
            int viewId,
            AlbumPaletteExtractor.PalettePair palette,
            int lightColor,
            int darkColor,
            int fallbackColorRes
    ) {
        if (palette != null) {
            views.setColorInt(viewId, "setTextColor", lightColor, darkColor);
        } else {
            views.setColor(viewId, "setTextColor", fallbackColorRes);
        }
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
