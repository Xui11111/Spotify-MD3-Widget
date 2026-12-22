package com.custom.spotifymd3widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.widget.RemoteViews;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class SpotifyMd3WidgetProvider extends AppWidgetProvider {
    public static final String ACTION_PLAY_PAUSE = "com.custom.spotifymd3widget.ACTION_PLAY_PAUSE";
    public static final String ACTION_PREV = "com.custom.spotifymd3widget.ACTION_PREV";
    public static final String ACTION_NEXT = "com.custom.spotifymd3widget.ACTION_NEXT";
    public static final String ACTION_SHUFFLE = "com.custom.spotifymd3widget.ACTION_SHUFFLE";
    public static final String ACTION_LIKE = "com.custom.spotifymd3widget.ACTION_LIKE";
    public static final String ACTION_OPEN_SPOTIFY = "com.custom.spotifymd3widget.ACTION_OPEN_SPOTIFY";

    private static final Set<Integer> INITIALIZED_WIDGETS = ConcurrentHashMap.newKeySet();
    private static final Map<Integer, Float> LAST_SENT_WIDTH_DP = new ConcurrentHashMap<>();

    private enum PlaybackCommand { PLAY_PAUSE, PREV, NEXT, SHUFFLE, LIKE }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        SpotifyMediaListenerService.syncNow(context);
        ProgressTicker.sync(context);
        for (int id : appWidgetIds) {
            updateWidget(context, appWidgetManager, id);
        }
    }

    @Override
    public void onAppWidgetOptionsChanged(
            Context context,
            AppWidgetManager appWidgetManager,
            int appWidgetId,
            Bundle newOptions
    ) {
        ProgressTicker.sync(context);
        updateWidget(context, appWidgetManager, appWidgetId);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        if (appWidgetIds == null) return;
        for (int id : appWidgetIds) {
            INITIALIZED_WIDGETS.remove(id);
            LAST_SENT_WIDTH_DP.remove(id);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || intent.getAction() == null) return;
        int widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        switch (intent.getAction()) {
            case ACTION_PLAY_PAUSE:
                handleCapsuleAction(context, widgetId, PlaybackCommand.PLAY_PAUSE, "play");
                break;
            case ACTION_PREV:
                handleCapsuleAction(context, widgetId, PlaybackCommand.PREV, "prev");
                break;
            case ACTION_NEXT:
                handleCapsuleAction(context, widgetId, PlaybackCommand.NEXT, "next");
                break;
            case ACTION_SHUFFLE:
                handleCapsuleAction(context, widgetId, PlaybackCommand.SHUFFLE, "shuffle");
                break;
            case ACTION_LIKE:
                handleCapsuleAction(context, widgetId, PlaybackCommand.LIKE, "like");
                break;
            case ACTION_OPEN_SPOTIFY:
                openActivePlayer(context);
                break;
            default:
                break;
        }
    }

    private void handleCapsuleAction(
            Context context,
            int widgetId,
            PlaybackCommand command,
            String capName
    ) {
        PendingResult pr = goAsync();
        executeMediaCommand(context, command);
        ProgressTicker.sync(context);
        PressAnimator.press(context.getApplicationContext(), widgetId, capName, pr);
    }

    private void executeMediaCommand(Context context, PlaybackCommand command) {
        MediaController controller = SpotifyMediaListenerService.getActiveController(context);
        if (controller == null) {
            if (command == PlaybackCommand.PLAY_PAUSE) {
                sendMediaPlayFallback(context);
            }
            return;
        }

        PlaybackState ps = controller.getPlaybackState();
        int stateCode = (ps != null) ? ps.getState() : PlaybackState.STATE_NONE;
        boolean isPlaying = (stateCode == PlaybackState.STATE_PLAYING
                || stateCode == PlaybackState.STATE_BUFFERING);

        switch (command) {
            case PLAY_PAUSE: {
                if (isPlaying) {
                    controller.getTransportControls().pause();
                } else {
                    controller.getTransportControls().play();
                }
                SpotifyStateStore.State current = SpotifyStateStore.load(context);
                long livePos = SpotifyStateStore.computeLivePositionMs(current);
                SpotifyStateStore.save(
                        context,
                        current.title,
                        current.artist,
                        !isPlaying,
                        null,
                        null,
                        null,
                        null,
                        null,
                        livePos,
                        SystemClock.elapsedRealtime(),
                        null
                );
                break;
            }
            case PREV:
                controller.getTransportControls().skipToPrevious();
                break;
            case NEXT:
                controller.getTransportControls().skipToNext();
                break;
            case SHUFFLE: {
                PlaybackState.CustomAction action = SpotifyMediaListenerService.findCustomAction(controller, true);
                if (action != null) {
                    controller.getTransportControls().sendCustomAction(action.getAction(), action.getExtras());
                }
                SpotifyStateStore.State current = SpotifyStateStore.load(context);
                boolean nextShuffled = !current.shuffled;
                SpotifyStateStore.markOptimisticShuffle(
                        SpotifyStateStore.normalizeTrackKey(current.title, current.artist),
                        nextShuffled
                );
                SpotifyStateStore.save(
                        context,
                        current.title,
                        current.artist,
                        current.isPlaying,
                        null,
                        nextShuffled,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                );
                break;
            }
            case LIKE: {
                PlaybackState.CustomAction action = SpotifyMediaListenerService.findCustomAction(controller, false);
                if (action != null) {
                    controller.getTransportControls().sendCustomAction(action.getAction(), action.getExtras());
                }
                SpotifyStateStore.State current = SpotifyStateStore.load(context);
                boolean nextLiked = !current.liked;
                SpotifyStateStore.markOptimisticLike(
                        SpotifyStateStore.normalizeTrackKey(current.title, current.artist),
                        nextLiked
                );
                SpotifyStateStore.save(
                        context,
                        current.title,
                        current.artist,
                        current.isPlaying,
                        null,
                        null,
                        null,
                        nextLiked,
                        null,
                        null,
                        null,
                        null
                );
                break;
            }
        }
    }

    private void sendMediaPlayFallback(Context context) {
        SpotifyStateStore.State state = SpotifyStateStore.load(context);
        String targetPkg = MediaPlayerRegistry.resolveLaunchPackage(context, state.activePackage);

        Intent down = new Intent(Intent.ACTION_MEDIA_BUTTON);
        down.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));
        Intent up = new Intent(Intent.ACTION_MEDIA_BUTTON);
        up.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY));

        if (MediaPlayerRegistry.PKG_SPOTIFY.equals(targetPkg)) {
            ComponentName receiver = new ComponentName(
                    MediaPlayerRegistry.PKG_SPOTIFY,
                    "com.spotify.mediasession.mediasession.receiver.MediaButtonReceiver"
            );
            down.setComponent(receiver);
            up.setComponent(receiver);
        } else {
            down.setPackage(targetPkg);
            up.setPackage(targetPkg);
        }

        try {
            context.sendBroadcast(down);
            context.sendBroadcast(up);
        } catch (Throwable ignored) {
            openActivePlayer(context);
        }
    }

    private void openActivePlayer(Context context) {
        SpotifyStateStore.State state = SpotifyStateStore.load(context);
        String targetPkg = MediaPlayerRegistry.resolveLaunchPackage(context, state.activePackage);
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(targetPkg);
        if (launch == null) return;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
    }

    public static void updateWidget(Context context, AppWidgetManager manager, int id) {
        float[] size = WidgetRenderer.resolveWidgetSizeDp(context, manager, id);
        RemoteViews views = WidgetRenderer.build(context, id, size[0], size[1]);
        manager.updateAppWidget(id, views);
        INITIALIZED_WIDGETS.add(id);

        SpotifyStateStore.State state = SpotifyStateStore.load(context);
        long livePos = SpotifyStateStore.computeLivePositionMs(state);
        float activeWidthDp = WidgetRenderer.computeActiveWidthDp(size[0], size[1], state, livePos);
        if (activeWidthDp >= 0f) {
            LAST_SENT_WIDTH_DP.put(id, activeWidthDp);
        } else {
            LAST_SENT_WIDTH_DP.remove(id);
        }
    }

    public static void updateProgressOnly(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, SpotifyMd3WidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(component);
        if (ids == null || ids.length == 0) return;

        SpotifyStateStore.State state = SpotifyStateStore.load(context);
        long livePos = SpotifyStateStore.computeLivePositionMs(state);
        for (int id : ids) {
            if (!INITIALIZED_WIDGETS.contains(id)) {
                updateWidget(context, manager, id);
                continue;
            }
            float[] size = WidgetRenderer.resolveWidgetSizeDp(context, manager, id);
            float activeWidthDp = WidgetRenderer.computeActiveWidthDp(size[0], size[1], state, livePos);
            if (activeWidthDp < 0f) continue;

            Float prev = LAST_SENT_WIDTH_DP.get(id);
            if (prev != null && Math.abs(activeWidthDp - prev) < 0.25f) {
                continue;
            }
            RemoteViews partial = WidgetRenderer.buildProgressPartial(context, size[0], size[1], state, livePos);
            if (partial != null) {
                manager.partiallyUpdateAppWidget(id, partial);
                LAST_SENT_WIDTH_DP.put(id, activeWidthDp);
            }
        }
    }

    public static void updateAllWidgets(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, SpotifyMd3WidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(component);
        if (ids == null || ids.length == 0) return;
        for (int id : ids) {
            updateWidget(context, manager, id);
        }
    }
}
