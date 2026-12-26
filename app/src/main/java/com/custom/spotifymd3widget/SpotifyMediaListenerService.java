package com.custom.spotifymd3widget;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.Rating;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class SpotifyMediaListenerService extends NotificationListenerService {
    private static final String TAG = "SpotifyMd3Listener";
    public static final String SPOTIFY_PACKAGE = MediaPlayerRegistry.PKG_SPOTIFY;
    private static final int[] QUEUE_PRELOAD_OFFSETS = {1, 2, -1, 3, -2};

    private static volatile SpotifyMediaListenerService activeInstance;

    private static final class TrackedController {
        final MediaController controller;
        final MediaController.Callback callback;

        TrackedController(MediaController controller, MediaController.Callback callback) {
            this.controller = controller;
            this.callback = callback;
        }
    }

    private MediaSessionManager mediaSessionManager;
    private final Map<MediaSession.Token, TrackedController> trackedControllers = new HashMap<>();
    private MediaController activeController;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean screenReceiverRegistered = false;

    private final BroadcastReceiver screenStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            ProgressTicker.sync(context);
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::attachTrackedControllers;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        activeInstance = this;
        Log.i(TAG, "Notification listener connected");
        registerScreenReceiver();
        registerSessionListener();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        if (activeInstance == this) {
            activeInstance = null;
        }
        Log.i(TAG, "Notification listener disconnected");
        unregisterSessionListener();
        unregisterScreenReceiver();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn != null && MediaPlayerRegistry.isPackageEnabled(this, sbn.getPackageName())) {
            if (activeController == null
                    || !sbn.getPackageName().equals(activeController.getPackageName())) {
                registerSessionListener();
            }
            ProgressTicker.sync(this);
        }
    }

    @Override
    public void onDestroy() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        unregisterSessionListener();
        unregisterScreenReceiver();
        super.onDestroy();
    }

    public static void refreshSessions(Context context) {
        SpotifyMediaListenerService inst = activeInstance;
        if (inst != null) {
            inst.mainHandler.post(inst::registerSessionListener);
        } else if (context != null) {
            syncNow(context);
        }
    }

    private void registerScreenReceiver() {
        if (screenReceiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenStateReceiver, filter);
            screenReceiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return;
        try {
            unregisterReceiver(screenStateReceiver);
        } catch (Throwable ignored) {
        }
        screenReceiverRegistered = false;
    }

    private void registerSessionListener() {
        MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return;
        ComponentName component = new ComponentName(this, SpotifyMediaListenerService.class);
        mediaSessionManager = msm;
        try {
            msm.removeOnActiveSessionsChangedListener(sessionsListener);
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, mainHandler);
            attachTrackedControllers(msm.getActiveSessions(component));
        } catch (Throwable err) {
            Log.e(TAG, "Failed to register session listener", err);
        }
    }

    private void unregisterSessionListener() {
        detachAllControllers();
        try {
            if (mediaSessionManager != null) {
                mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Throwable ignored) {
        }
        mediaSessionManager = null;
    }

    private void attachTrackedControllers(List<MediaController> controllers) {
        Set<MediaSession.Token> keepTokens = new HashSet<>();
        if (controllers != null) {
            for (MediaController c : controllers) {
                if (c == null || !MediaPlayerRegistry.isPackageEnabled(this, c.getPackageName())) {
                    continue;
                }
                MediaSession.Token token = c.getSessionToken();
                keepTokens.add(token);
                if (!trackedControllers.containsKey(token)) {
                    MediaController.Callback cb = createControllerCallback(c);
                    try {
                        c.registerCallback(cb, mainHandler);
                        trackedControllers.put(token, new TrackedController(c, cb));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        // Remove stale or disabled controllers
        Set<MediaSession.Token> existingTokens = new HashSet<>(trackedControllers.keySet());
        for (MediaSession.Token token : existingTokens) {
            if (!keepTokens.contains(token)) {
                TrackedController tc = trackedControllers.remove(token);
                if (tc != null) {
                    try {
                        tc.controller.unregisterCallback(tc.callback);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        MediaController best = selectBestController(this, controllers, activeController);
        boolean switched = isDifferentSession(best, activeController);
        activeController = best;
        syncFromController(activeController, switched);
    }

    private MediaController.Callback createControllerCallback(final MediaController controller) {
        return new MediaController.Callback() {
            @Override
            public void onMetadataChanged(MediaMetadata metadata) {
                if (!MediaPlayerRegistry.isPackageEnabled(SpotifyMediaListenerService.this, controller.getPackageName())) {
                    return;
                }
                if (activeController == null || !isDifferentSession(controller, activeController)) {
                    activeController = controller;
                    syncFromController(controller, true);
                } else if (isControllerPlaying(controller)) {
                    activeController = controller;
                    syncFromController(controller, true);
                }
            }

            @Override
            public void onPlaybackStateChanged(PlaybackState state) {
                if (!MediaPlayerRegistry.isPackageEnabled(SpotifyMediaListenerService.this, controller.getPackageName())) {
                    return;
                }
                boolean nowPlaying = isStatePlaying(state);
                if (nowPlaying && isDifferentSession(controller, activeController)) {
                    activeController = controller;
                    syncFromController(controller, true);
                    return;
                }
                if (activeController == null) {
                    activeController = controller;
                    syncFromController(controller, true);
                    return;
                }
                if (!isDifferentSession(controller, activeController)) {
                    syncFromController(controller, false);
                }
            }

            @Override
            public void onQueueChanged(List<MediaSession.QueueItem> queue) {
                if (activeController != null && !isDifferentSession(controller, activeController)) {
                    preloadQueueArt(SpotifyMediaListenerService.this, controller);
                }
            }

            @Override
            public void onSessionDestroyed() {
                MediaSession.Token token = controller.getSessionToken();
                TrackedController removed = trackedControllers.remove(token);
                if (removed != null) {
                    try {
                        removed.controller.unregisterCallback(removed.callback);
                    } catch (Throwable ignored) {
                    }
                }
                if (activeController != null && !isDifferentSession(controller, activeController)) {
                    MediaController fallback = findBestTrackedFallback();
                    activeController = fallback;
                    if (fallback != null) {
                        syncFromController(fallback, true);
                    } else {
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
                        ProgressTicker.sync(SpotifyMediaListenerService.this);
                        SpotifyMd3WidgetProvider.updateAllWidgets(SpotifyMediaListenerService.this);
                    }
                }
            }
        };
    }

    private MediaController findBestTrackedFallback() {
        MediaController firstEnabled = null;
        for (TrackedController tc : trackedControllers.values()) {
            MediaController c = tc.controller;
            if (!MediaPlayerRegistry.isPackageEnabled(this, c.getPackageName())) continue;
            if (isControllerPlaying(c)) return c;
            if (firstEnabled == null) firstEnabled = c;
        }
        return firstEnabled;
    }

    private void detachAllControllers() {
        for (TrackedController tc : trackedControllers.values()) {
            try {
                tc.controller.unregisterCallback(tc.callback);
            } catch (Throwable ignored) {
            }
        }
        trackedControllers.clear();
        activeController = null;
    }

    private static boolean isDifferentSession(MediaController a, MediaController b) {
        Object ta = (a != null) ? a.getSessionToken() : null;
        Object tb = (b != null) ? b.getSessionToken() : null;
        return ta == null ? tb != null : !ta.equals(tb);
    }

    private static boolean isStatePlaying(PlaybackState ps) {
        if (ps == null) return false;
        int code = ps.getState();
        return code == PlaybackState.STATE_PLAYING || code == PlaybackState.STATE_BUFFERING;
    }

    private static boolean isControllerPlaying(MediaController controller) {
        return controller != null && isStatePlaying(controller.getPlaybackState());
    }

    private static MediaController selectBestController(
            Context context,
            List<MediaController> controllers,
            MediaController current
    ) {
        if (controllers == null || controllers.isEmpty()) return null;

        // 1. Prefer an enabled player that is currently playing/buffering
        for (MediaController c : controllers) {
            if (c != null && MediaPlayerRegistry.isPackageEnabled(context, c.getPackageName())
                    && isControllerPlaying(c)) {
                return c;
            }
        }

        // 2. Keep current active session if still present and enabled
        if (current != null && MediaPlayerRegistry.isPackageEnabled(context, current.getPackageName())) {
            MediaSession.Token curToken = current.getSessionToken();
            for (MediaController c : controllers) {
                if (c != null && curToken.equals(c.getSessionToken())) {
                    return c;
                }
            }
        }

        // 3. Match stored active package if present and enabled
        SpotifyStateStore.State stored = SpotifyStateStore.load(context);
        if (stored.activePackage != null && MediaPlayerRegistry.isPackageEnabled(context, stored.activePackage)) {
            for (MediaController c : controllers) {
                if (c != null && stored.activePackage.equals(c.getPackageName())) {
                    return c;
                }
            }
        }

        // 4. First enabled controller (Android orders active sessions by recency)
        for (MediaController c : controllers) {
            if (c != null && MediaPlayerRegistry.isPackageEnabled(context, c.getPackageName())) {
                return c;
            }
        }
        return null;
    }

    private void syncFromController(MediaController controller, boolean forceArtUpdate) {
        if (controller == null) {
            SpotifyStateStore.State prev = SpotifyStateStore.load(this);
            SpotifyStateStore.save(this, prev.title, prev.artist, false, false, false, false, false, null, null, null, null);
            ProgressTicker.sync(this);
            SpotifyMd3WidgetProvider.updateAllWidgets(this);
            return;
        }
        SpotifyStateStore.State before = SpotifyStateStore.load(this);
        long beforeLive = SpotifyStateStore.computeLivePositionMs(before);

        saveControllerState(this, controller, forceArtUpdate);

        SpotifyStateStore.State after = SpotifyStateStore.load(this);
        long afterLive = SpotifyStateStore.computeLivePositionMs(after);
        boolean trackChanged = forceArtUpdate
                || !before.title.equals(after.title)
                || !before.artist.equals(after.artist)
                || !before.activePackage.equals(after.activePackage);
        boolean visualChanged = trackChanged
                || before.isPlaying != after.isPlaying
                || before.hasShuffle != after.hasShuffle
                || before.shuffled != after.shuffled
                || before.hasLike != after.hasLike
                || before.liked != after.liked
                || before.durationMs != after.durationMs
                || Math.abs(afterLive - beforeLive) > 1200L;

        ProgressTicker.sync(this);
        if (visualChanged && (forceArtUpdate || !PressAnimator.isAnimating())) {
            SpotifyMd3WidgetProvider.updateAllWidgets(this);
        }
        if (forceArtUpdate) {
            preloadQueueArt(this, controller);
        }
    }

    private static void preloadQueueArt(Context context, MediaController controller) {
        if (controller == null) return;
        List<MediaSession.QueueItem> queue;
        try {
            queue = controller.getQueue();
        } catch (Throwable t) {
            return;
        }
        if (queue == null || queue.isEmpty()) return;

        PlaybackState ps = controller.getPlaybackState();
        long activeQueueId = (ps != null) ? ps.getActiveQueueItemId() : MediaSession.QueueItem.UNKNOWN_ID;
        SpotifyStateStore.State current = SpotifyStateStore.load(context);
        String currentKey = SpotifyStateStore.normalizeTrackKey(current.title, current.artist);

        int activeIdx = -1;
        if (activeQueueId != MediaSession.QueueItem.UNKNOWN_ID) {
            for (int i = 0; i < queue.size(); i++) {
                if (queue.get(i).getQueueId() == activeQueueId) {
                    activeIdx = i;
                    break;
                }
            }
        }
        if (activeIdx < 0) {
            for (int i = 0; i < queue.size(); i++) {
                MediaDescription d = queue.get(i).getDescription();
                String t = d.getTitle() != null ? d.getTitle().toString() : "";
                String a = d.getSubtitle() != null ? d.getSubtitle().toString() : "";
                if (currentKey.equals(SpotifyStateStore.normalizeTrackKey(t, a))) {
                    activeIdx = i;
                    break;
                }
            }
        }
        if (activeIdx < 0) activeIdx = 0;

        final Context appCtx = context.getApplicationContext();
        for (int offset : QUEUE_PRELOAD_OFFSETS) {
            int idx = activeIdx + offset;
            if (idx < 0 || idx >= queue.size()) continue;
            MediaDescription desc = queue.get(idx).getDescription();
            if (desc == null) continue;
            String qTitle = desc.getTitle() != null ? desc.getTitle().toString() : "";
            String qArtist = desc.getSubtitle() != null ? desc.getSubtitle().toString() : "";
            if (qTitle.trim().isEmpty()) continue;

            String qTrackKey = SpotifyStateStore.normalizeTrackKey(qTitle, qArtist);
            if (SpotifyStateStore.hasCachedArt(appCtx, qTrackKey)) continue;

            Bitmap iconBmp = desc.getIconBitmap();
            String iconUri = desc.getIconUri() != null ? desc.getIconUri().toString() : null;
            Log.i(TAG, "preloadQueue track=" + qTrackKey + " hasBmp=" + (iconBmp != null) + " uri=" + iconUri);

            if (iconBmp != null) {
                SpotifyStateStore.cacheBitmapOnlyAsync(appCtx, qTrackKey, iconBmp,
                        () -> SpotifyMd3WidgetProvider.updateAllWidgets(appCtx));
            } else if (iconUri != null) {
                SpotifyStateStore.preloadArtUriAsync(appCtx, qTrackKey, iconUri,
                        () -> SpotifyMd3WidgetProvider.updateAllWidgets(appCtx));
            }
        }
    }

    private static boolean isShuffleAction(PlaybackState.CustomAction a) {
        String id = a.getAction() != null ? a.getAction().toLowerCase(Locale.ROOT) : "";
        String name = a.getName() != null ? a.getName().toString().toLowerCase(Locale.ROOT) : "";
        return id.contains("shuffle") || name.contains("перемеш") || name.contains("shuffle");
    }

    private static boolean isLikeAction(PlaybackState.CustomAction a) {
        String id = a.getAction() != null ? a.getAction().toLowerCase(Locale.ROOT) : "";
        String name = a.getName() != null ? a.getName().toString().toLowerCase(Locale.ROOT) : "";
        // Exclude dislike actions (e.g. Yandex Music exposes both Like and Dislike)
        if (id.contains("dislike") || id.contains("thumb_down") || id.contains("thumbs_down")
                || name.contains("не нравится") || name.contains("дизлайк") || name.contains("dislike")) {
            return false;
        }
        return id.contains("collection") || id.contains("like") || id.contains("heart")
                || id.contains("save") || id.contains("fav") || id.contains("love")
                || id.contains("add_audio") || id.contains("delete_audio") || id.contains("audio_add")
                || name.contains("коллекц") || name.contains("collection") || name.contains("like")
                || name.contains("heart") || name.contains("save") || name.contains("нравится")
                || name.contains("избранн") || name.contains("лайк") || name.contains("мои аудио")
                || name.contains("мою музыку") || name.contains("моей музыки");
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
        Long durationMs = null;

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
            long rawDuration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (rawDuration > 0L) {
                durationMs = rawDuration;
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
        boolean isPlaying = isStatePlaying(ps);

        Long positionMs = null;
        Long posUpdateTimeMs = null;
        Float playbackSpeed = null;
        if (ps != null) {
            positionMs = Math.max(0L, ps.getPosition());
            long lastUpdate = ps.getLastPositionUpdateTime();
            posUpdateTimeMs = (lastUpdate > 0L) ? lastUpdate : SystemClock.elapsedRealtime();
            playbackSpeed = (ps.getPlaybackSpeed() > 0f) ? ps.getPlaybackSpeed() : 1f;
        }

        boolean hasShuffle = false;
        boolean shuffled = false;
        boolean hasLike = false;
        boolean liked = false;
        boolean likedDetermined = false;
        if (ps != null && ps.getCustomActions() != null) {
            for (PlaybackState.CustomAction a : ps.getCustomActions()) {
                String idStr = a.getAction() != null ? a.getAction() : "";
                String nameStr = a.getName() != null ? a.getName().toString() : "";
                if (isShuffleAction(a)) {
                    hasShuffle = true;
                    String idLower = idStr.toLowerCase(Locale.ROOT);
                    String nameLower = nameStr.toLowerCase(Locale.ROOT);
                    if (idLower.contains("off") || idLower.contains("disable") || idLower.contains("unshuffle")
                            || nameLower.contains("выкл") || nameLower.contains("turn off")) {
                        shuffled = true;
                    }
                }
                if (isLikeAction(a)) {
                    hasLike = true;
                    String idLower = idStr.toLowerCase(Locale.ROOT);
                    String nameLower = nameStr.toLowerCase(Locale.ROOT);
                    if (idLower.contains("remove") || idLower.contains("unlike") || idLower.contains("unfav")
                            || idLower.contains("unsave") || idLower.contains("filled") || idLower.contains("liked")
                            || idLower.contains("delete") || nameLower.contains("удал") || nameLower.contains("убр")) {
                        liked = true;
                        likedDetermined = true;
                    } else if (idLower.contains("add") || nameLower.contains("добавить")) {
                        liked = false;
                        likedDetermined = true;
                    }
                }
            }
        }

        if (hasLike && !likedDetermined && metadata != null) {
            try {
                Rating rating = metadata.getRating(MediaMetadata.METADATA_KEY_USER_RATING);
                if (rating != null && rating.isRated()) {
                    liked = rating.hasHeart() || rating.isThumbUp();
                    likedDetermined = true;
                }
            } catch (Throwable ignored) {
            }
        }

        SpotifyStateStore.State prevStored = SpotifyStateStore.load(context);
        String resolvedTitle = (title != null && !title.trim().isEmpty()) ? title : prevStored.title;
        String resolvedArtist = (artist != null && !artist.trim().isEmpty()) ? artist : prevStored.artist;
        String resolvedTrackKey = SpotifyStateStore.normalizeTrackKey(resolvedTitle, resolvedArtist);
        liked = SpotifyStateStore.resolveLiked(resolvedTrackKey, liked, likedDetermined);
        shuffled = SpotifyStateStore.resolveShuffled(resolvedTrackKey, shuffled);

        SpotifyStateStore.save(
                context,
                title,
                artist,
                isPlaying,
                hasShuffle,
                shuffled,
                hasLike,
                liked,
                durationMs,
                positionMs,
                posUpdateTimeMs,
                playbackSpeed,
                controller.getPackageName()
        );

        SpotifyStateStore.State saved = SpotifyStateStore.load(context);
        String trackKey = SpotifyStateStore.normalizeTrackKey(saved.title, saved.artist);
        boolean hasArtNow = SpotifyStateStore.hasArtForTrack(context, trackKey);

        if (forceArtUpdate || !hasArtNow) {
            if (metadata != null) {
                String mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                Log.i(TAG, "artCheck pkg=" + controller.getPackageName() + " track=" + trackKey
                        + " mediaId=" + mediaId + " hasBitmap=" + (art != null) + " uri=" + artUriStr);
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

    public static MediaController getActiveController(Context context) {
        if (!isListenerEnabled(context)) return null;
        MediaSessionManager msm = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return null;
        ComponentName component = new ComponentName(context, SpotifyMediaListenerService.class);
        try {
            List<MediaController> controllers = msm.getActiveSessions(component);
            SpotifyMediaListenerService inst = activeInstance;
            MediaController current = (inst != null) ? inst.activeController : null;
            return selectBestController(context, controllers, current);
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static MediaController getSpotifyController(Context context) {
        return getActiveController(context);
    }

    public static boolean syncPlaybackPositionIfDrifted(Context context) {
        MediaController controller = getActiveController(context);
        if (controller == null) return false;
        PlaybackState ps = controller.getPlaybackState();
        if (ps == null) return false;

        boolean isPlaying = isStatePlaying(ps);
        long pos = Math.max(0L, ps.getPosition());
        long lastUpdate = ps.getLastPositionUpdateTime();
        long posTime = (lastUpdate > 0L) ? lastUpdate : SystemClock.elapsedRealtime();
        float speed = (ps.getPlaybackSpeed() > 0f) ? ps.getPlaybackSpeed() : 1f;

        MediaMetadata metadata = controller.getMetadata();
        long durationMs = 0L;
        if (metadata != null) {
            long d = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (d > 0L) durationMs = d;
        }

        SpotifyStateStore.State stored = SpotifyStateStore.load(context);
        long effectiveDuration = (durationMs > 0L) ? durationMs : stored.durationMs;
        SpotifyStateStore.State controllerSample = new SpotifyStateStore.State(
                stored.title,
                stored.artist,
                isPlaying,
                stored.hasShuffle,
                stored.shuffled,
                stored.hasLike,
                stored.liked,
                effectiveDuration,
                pos,
                posTime,
                speed,
                controller.getPackageName()
        );
        long controllerLivePos = SpotifyStateStore.computeLivePositionMs(controllerSample);
        long storedLivePos = SpotifyStateStore.computeLivePositionMs(stored);

        if (isPlaying == stored.isPlaying
                && controller.getPackageName().equals(stored.activePackage)
                && (durationMs <= 0L || durationMs == stored.durationMs)
                && Math.abs(controllerLivePos - storedLivePos) <= 1200L) {
            return false;
        }

        SpotifyStateStore.save(
                context,
                null,
                null,
                isPlaying,
                null,
                null,
                null,
                null,
                durationMs > 0L ? durationMs : null,
                pos,
                posTime,
                speed,
                controller.getPackageName()
        );
        return true;
    }

    public static void syncNow(Context context) {
        MediaController controller = getActiveController(context);
        if (controller == null) return;
        saveControllerState(context, controller, true);
        ProgressTicker.sync(context);
        preloadQueueArt(context, controller);
    }
}
