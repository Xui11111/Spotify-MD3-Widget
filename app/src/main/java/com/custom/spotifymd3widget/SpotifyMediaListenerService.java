package com.custom.spotifymd3widget;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import java.util.List;
import java.util.Locale;

public class SpotifyMediaListenerService extends NotificationListenerService {
    private static final String TAG = "SpotifyMd3Listener";
    public static final String SPOTIFY_PACKAGE = "com.spotify.music";

    private MediaSessionManager mediaSessionManager;
    private MediaController spotifyController;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::attachSpotifyController;

    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            syncFromController(spotifyController, true);
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            syncFromController(spotifyController, false);
        }

        @Override
        public void onSessionDestroyed() {
            detachSpotifyController();
            SpotifyStateStore.State prev = SpotifyStateStore.load(SpotifyMediaListenerService.this);
            SpotifyStateStore.save(
                    SpotifyMediaListenerService.this,
                    prev.title,
                    prev.artist,
                    false,
                    false,
                    false,
                    false
            );
            SpotifyMd3WidgetProvider.updateAllWidgets(SpotifyMediaListenerService.this);
        }
    };

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Log.i(TAG, "Notification listener connected");
        registerSessionListener();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        Log.i(TAG, "Notification listener disconnected");
        unregisterSessionListener();
    }

    @Override
    public void onDestroy() {
        unregisterSessionListener();
        super.onDestroy();
    }

    private void registerSessionListener() {
        MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return;
        ComponentName component = new ComponentName(this, SpotifyMediaListenerService.class);
        mediaSessionManager = msm;
        try {
            msm.removeOnActiveSessionsChangedListener(sessionsListener);
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, mainHandler);
            attachSpotifyController(msm.getActiveSessions(component));
        } catch (Throwable err) {
            Log.e(TAG, "Failed to register session listener", err);
        }
    }

    private void unregisterSessionListener() {
        detachSpotifyController();
        try {
            if (mediaSessionManager != null) {
                mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Throwable ignored) {
        }
        mediaSessionManager = null;
    }

    private void attachSpotifyController(List<MediaController> controllers) {
        MediaController candidate = null;
        if (controllers != null) {
            for (MediaController c : controllers) {
                if (SPOTIFY_PACKAGE.equals(c.getPackageName())) {
                    candidate = c;
                    break;
                }
            }
        }
        Object candidateToken = (candidate != null) ? candidate.getSessionToken() : null;
        Object currentToken = (spotifyController != null) ? spotifyController.getSessionToken() : null;
        if (candidateToken == null ? currentToken != null : !candidateToken.equals(currentToken)) {
            detachSpotifyController();
            spotifyController = candidate;
            if (candidate != null) {
                candidate.registerCallback(controllerCallback, mainHandler);
            }
        }
        syncFromController(spotifyController, true);
    }

    private void detachSpotifyController() {
        try {
            if (spotifyController != null) {
                spotifyController.unregisterCallback(controllerCallback);
            }
        } catch (Throwable ignored) {
        }
        spotifyController = null;
    }

    private void syncFromController(MediaController controller, boolean forceArtUpdate) {
        if (controller == null) {
            SpotifyStateStore.State prev = SpotifyStateStore.load(this);
            SpotifyStateStore.save(this, prev.title, prev.artist, false, false, false, false);
            SpotifyMd3WidgetProvider.updateAllWidgets(this);
            return;
        }
        saveControllerState(this, controller, forceArtUpdate);
        SpotifyMd3WidgetProvider.updateAllWidgets(this);
    }

    private static boolean isShuffleAction(PlaybackState.CustomAction a) {
        String id = a.getAction() != null ? a.getAction().toLowerCase(Locale.ROOT) : "";
        String name = a.getName() != null ? a.getName().toString().toLowerCase(Locale.ROOT) : "";
        return id.contains("shuffle") || name.contains("перемешку") || name.contains("shuffle");
    }

    private static boolean isLikeAction(PlaybackState.CustomAction a) {
        String id = a.getAction() != null ? a.getAction().toLowerCase(Locale.ROOT) : "";
        String name = a.getName() != null ? a.getName().toString().toLowerCase(Locale.ROOT) : "";
        return id.contains("collection") || id.contains("like") || id.contains("heart") || id.contains("save")
                || name.contains("коллекц") || name.contains("collection") || name.contains("like")
                || name.contains("heart") || name.contains("save");
    }

    public static PlaybackState.CustomAction findCustomAction(MediaController controller, boolean shuffle) {
        if (controller == null) return null;
        PlaybackState ps = controller.getPlaybackState();
        if (ps == null || ps.getCustomActions() == null) return null;
        for (PlaybackState.CustomAction a : ps.getCustomActions()) {
            if (shuffle && isShuffleAction(a)) return a;
            if (!shuffle && isLikeAction(a)) return a;
        }
        return null;
    }

    private static void saveControllerState(Context context, MediaController controller, boolean forceArtUpdate) {
        MediaMetadata metadata = controller.getMetadata();
        String title = null;
        String artist = null;
        Bitmap art = null;
        String artUriStr = null;

        if (metadata != null) {
            title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (title == null && metadata.getDescription().getTitle() != null) {
                title = metadata.getDescription().getTitle().toString();
            }
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null) {
                artist = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            }
            if (artist == null && metadata.getDescription().getSubtitle() != null) {
                artist = metadata.getDescription().getSubtitle().toString();
            }

            art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) {
                art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (art == null) {
                art = metadata.getDescription().getIconBitmap();
            }

            artUriStr = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
            if (artUriStr == null) {
                artUriStr = metadata.getString(MediaMetadata.METADATA_KEY_ART_URI);
            }
            if (artUriStr == null) {
                artUriStr = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
            }
        }

        PlaybackState ps = controller.getPlaybackState();
        int stateCode = (ps != null) ? ps.getState() : PlaybackState.STATE_NONE;
        boolean isPlaying = (stateCode == PlaybackState.STATE_PLAYING
                || stateCode == PlaybackState.STATE_BUFFERING);

        boolean hasShuffle = false;
        boolean hasLike = false;
        boolean liked = false;
        if (ps != null && ps.getCustomActions() != null) {
            for (PlaybackState.CustomAction a : ps.getCustomActions()) {
                String idStr = a.getAction() != null ? a.getAction() : "";
                String nameStr = a.getName() != null ? a.getName().toString() : "";
                if (isShuffleAction(a)) {
                    hasShuffle = true;
                }
                if (isLikeAction(a)) {
                    hasLike = true;
                    String idLower = idStr.toLowerCase(Locale.ROOT);
                    if (idLower.contains("remove") || nameStr.contains("Удалить")) {
                        liked = true;
                    } else if (idLower.contains("add") || nameStr.contains("Добавить")) {
                        liked = false;
                    }
                }
            }
        }

        SpotifyStateStore.save(
                context,
                title,
                artist,
                isPlaying,
                hasShuffle,
                hasLike,
                liked
        );

        SpotifyStateStore.State saved = SpotifyStateStore.load(context);
        String trackKey = SpotifyStateStore.normalizeTrackKey(saved.title, saved.artist);
        boolean hasArtNow = SpotifyStateStore.hasArtForTrack(context, trackKey);

        if (forceArtUpdate || !hasArtNow) {
            if (metadata != null) {
                String mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                Log.i(TAG, "artCheck track=" + trackKey + " mediaId=" + mediaId
                        + " hasBitmap=" + (art != null) + " uri=" + artUriStr);
            }
            if (!hasArtNow) {
                SpotifyStateStore.tryRestoreCachedArt(context, trackKey);
            }
            final Context appCtx = context.getApplicationContext();
            if (art != null) {
                SpotifyStateStore.saveBitmapAsync(appCtx, trackKey, art,
                        () -> SpotifyMd3WidgetProvider.updateAllWidgets(appCtx));
            } else if (artUriStr != null && !SpotifyStateStore.hasArtForTrack(context, trackKey)) {
                SpotifyStateStore.fetchArtUriAsync(appCtx, trackKey, artUriStr,
                        () -> SpotifyMd3WidgetProvider.updateAllWidgets(appCtx));
            }
        }
    }

    public static boolean isListenerEnabled(Context context) {
        String flat = Settings.Secure.getString(
                context.getContentResolver(),
                "enabled_notification_listeners"
        );
        if (flat == null || flat.isEmpty()) return false;
        ComponentName target = new ComponentName(context, SpotifyMediaListenerService.class);
        for (String item : flat.split(":")) {
            ComponentName parsed = ComponentName.unflattenFromString(item);
            if (target.equals(parsed)) return true;
        }
        return false;
    }

    public static MediaController getSpotifyController(Context context) {
        if (!isListenerEnabled(context)) return null;
        MediaSessionManager msm = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return null;
        ComponentName component = new ComponentName(context, SpotifyMediaListenerService.class);
        try {
            List<MediaController> controllers = msm.getActiveSessions(component);
            for (MediaController c : controllers) {
                if (SPOTIFY_PACKAGE.equals(c.getPackageName())) {
                    return c;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static void syncNow(Context context) {
        MediaController controller = getSpotifyController(context);
        if (controller == null) return;
        saveControllerState(context, controller, true);
    }
}
