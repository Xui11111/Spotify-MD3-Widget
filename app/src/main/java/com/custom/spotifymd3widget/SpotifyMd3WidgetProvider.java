package com.custom.spotifymd3widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.util.SizeF;
import android.view.KeyEvent;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

public class SpotifyMd3WidgetProvider extends AppWidgetProvider {
    public static final String ACTION_PLAY_PAUSE = "com.custom.spotifymd3widget.ACTION_PLAY_PAUSE";
    public static final String ACTION_PREV = "com.custom.spotifymd3widget.ACTION_PREV";
    public static final String ACTION_NEXT = "com.custom.spotifymd3widget.ACTION_NEXT";
    public static final String ACTION_SHUFFLE = "com.custom.spotifymd3widget.ACTION_SHUFFLE";
    public static final String ACTION_LIKE = "com.custom.spotifymd3widget.ACTION_LIKE";
    public static final String ACTION_OPEN_SPOTIFY = "com.custom.spotifymd3widget.ACTION_OPEN_SPOTIFY";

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
                openSpotify(context);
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
        MediaController controller = SpotifyMediaListenerService.getSpotifyController(context);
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
            case PLAY_PAUSE:
                if (isPlaying) {
                    controller.getTransportControls().pause();
                } else {
                    controller.getTransportControls().play();
                }
                SpotifyStateStore.State current = SpotifyStateStore.load(context);
                SpotifyStateStore.save(
                        context,
                        current.title,
                        current.artist,
                        !isPlaying,
                        null,
                        null,
                        null
                );
                break;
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
                break;
            }
            case LIKE: {
                PlaybackState.CustomAction action = SpotifyMediaListenerService.findCustomAction(controller, false);
                if (action != null) {
                    controller.getTransportControls().sendCustomAction(action.getAction(), action.getExtras());
                }
                break;
            }
        }
    }

    private void sendMediaPlayFallback(Context context) {
        ComponentName receiver = new ComponentName(
                SpotifyMediaListenerService.SPOTIFY_PACKAGE,
                "com.spotify.mediasession.mediasession.receiver.MediaButtonReceiver"
        );
        Intent down = new Intent(Intent.ACTION_MEDIA_BUTTON);
        down.setComponent(receiver);
        down.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));

        Intent up = new Intent(Intent.ACTION_MEDIA_BUTTON);
        up.setComponent(receiver);
        up.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY));

        try {
            context.sendBroadcast(down);
            context.sendBroadcast(up);
        } catch (Throwable ignored) {
            openSpotify(context);
        }
    }

    private void openSpotify(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(
                SpotifyMediaListenerService.SPOTIFY_PACKAGE
        );
        if (launch == null) return;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
    }

    public static void updateWidget(Context context, AppWidgetManager manager, int id) {
        Bundle options = manager.getAppWidgetOptions(id);
        if (options != null) {
            ArrayList<SizeF> sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (sizes != null && !sizes.isEmpty()) {
                Map<SizeF, RemoteViews> map = new LinkedHashMap<>();
                for (SizeF s : sizes) {
                    if (s.getWidth() > 0f && s.getHeight() > 0f) {
                        map.put(s, WidgetRenderer.build(context, id, s.getWidth(), s.getHeight()));
                    }
                }
                if (!map.isEmpty()) {
                    manager.updateAppWidget(id, new RemoteViews(map));
                    return;
                }
            }
        }
        float[] size = WidgetRenderer.getWidgetSizeDp(manager, id);
        RemoteViews views = WidgetRenderer.build(context, id, size[0], size[1]);
        manager.updateAppWidget(id, views);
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
