package com.custom.spotifymd3widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SpotifyStateStore {
    private static final String PREFS_NAME = "spotify_md3_widget_prefs";
    private static final String KEY_TITLE = "track_title";
    private static final String KEY_ARTIST = "track_artist";
    private static final String KEY_IS_PLAYING = "is_playing";
    private static final String KEY_ART_VERSION = "art_version";
    private static final String KEY_ART_KEY = "art_key";
    private static final String KEY_HAS_SHUFFLE = "has_shuffle";
    private static final String KEY_SHUFFLED = "shuffled";
    private static final String KEY_HAS_LIKE = "has_like";
    private static final String KEY_LIKED = "liked";
    private static final String KEY_DURATION_MS = "duration_ms";
    private static final String KEY_POSITION_MS = "position_ms";
    private static final String KEY_POS_UPDATE_TIME = "pos_update_time_ms";
    private static final String KEY_PLAYBACK_SPEED = "playback_speed";
    private static final String KEY_ANIM_PRESET = "anim_preset";
    private static final String KEY_ALBUM_ART_COLORS = "album_art_colors";
    private static final String KEY_ART_SEED_COLOR = "art_seed_color";
    private static final String KEY_ART_SEED_KEY = "art_seed_key";
    private static final String KEY_ACTIVE_PACKAGE = "active_package";
    private static final String KEY_PLAYER_PREFIX = "player_enabled_";

    public static final int ANIM_OFF = 0;
    public static final int ANIM_FAST = 1;
    public static final int ANIM_MEDIUM = 2;
    public static final int ANIM_SLOW = 3;

    public static final String ART_FILE_NAME = "album_art.webp";
    private static final String ART_TMP_NAME = "album_art.tmp";
    private static final String ART_CACHE_DIR = "art_cache";
    private static final int MAX_CACHE_FILES = 48;
    private static final int ART_SIZE_PX = 192;
    private static final float ART_CORNER_RADIUS_PX = 48f;
    private static final int WEBP_QUALITY = 88;

    private static final ExecutorService ART_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService PRELOAD_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Set<String> PRELOADING_KEYS = ConcurrentHashMap.newKeySet();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final long OPTIMISTIC_TOGGLE_MS = 1800L;

    private static volatile String optimisticLikeTrackKey;
    private static volatile boolean optimisticLiked;
    private static volatile long optimisticLikeTimeMs;

    private static volatile String optimisticShuffleTrackKey;
    private static volatile boolean optimisticShuffled;
    private static volatile long optimisticShuffleTimeMs;

    public static void markOptimisticLike(String trackKey, boolean liked) {
        optimisticLikeTrackKey = trackKey;
        optimisticLiked = liked;
        optimisticLikeTimeMs = SystemClock.elapsedRealtime();
    }

    public static boolean resolveLiked(String trackKey, boolean reportedLiked, boolean determined) {
        String lockKey = optimisticLikeTrackKey;
        if (lockKey != null && lockKey.equals(trackKey)
                && (SystemClock.elapsedRealtime() - optimisticLikeTimeMs) < OPTIMISTIC_TOGGLE_MS) {
            if (determined && reportedLiked == optimisticLiked) {
                optimisticLikeTrackKey = null;
                return reportedLiked;
            }
            return optimisticLiked;
        }
        optimisticLikeTrackKey = null;
        return reportedLiked;
    }

    public static void markOptimisticShuffle(String trackKey, boolean shuffled) {
        optimisticShuffleTrackKey = trackKey;
        optimisticShuffled = shuffled;
        optimisticShuffleTimeMs = SystemClock.elapsedRealtime();
    }

    public static boolean resolveShuffled(String trackKey, boolean reportedShuffled) {
        String lockKey = optimisticShuffleTrackKey;
        if (lockKey != null && lockKey.equals(trackKey)
                && (SystemClock.elapsedRealtime() - optimisticShuffleTimeMs) < OPTIMISTIC_TOGGLE_MS) {
            if (reportedShuffled == optimisticShuffled) {
                optimisticShuffleTrackKey = null;
                return reportedShuffled;
            }
            return optimisticShuffled;
        }
        optimisticShuffleTrackKey = null;
        return reportedShuffled;
    }

    public static final class State {
        public final String title;
        public final String artist;
        public final boolean isPlaying;
        public final boolean hasShuffle;
        public final boolean shuffled;
        public final boolean hasLike;
        public final boolean liked;
        public final long durationMs;
        public final long positionMs;
        public final long positionUpdateTimeMs;
        public final float playbackSpeed;
        public final String activePackage;

        public State(String title, String artist, boolean isPlaying,
                     boolean hasShuffle, boolean shuffled, boolean hasLike, boolean liked,
                     long durationMs, long positionMs, long positionUpdateTimeMs, float playbackSpeed) {
            this(title, artist, isPlaying, hasShuffle, shuffled, hasLike, liked,
                    durationMs, positionMs, positionUpdateTimeMs, playbackSpeed,
                    MediaPlayerRegistry.PKG_SPOTIFY);
        }

        public State(String title, String artist, boolean isPlaying,
                     boolean hasShuffle, boolean shuffled, boolean hasLike, boolean liked,
                     long durationMs, long positionMs, long positionUpdateTimeMs, float playbackSpeed,
                     String activePackage) {
            this.title = title;
            this.artist = artist;
            this.isPlaying = isPlaying;
            this.hasShuffle = hasShuffle;
            this.shuffled = shuffled;
            this.hasLike = hasLike;
            this.liked = liked;
            this.durationMs = durationMs;
            this.positionMs = positionMs;
            this.positionUpdateTimeMs = positionUpdateTimeMs;
            this.playbackSpeed = playbackSpeed;
            this.activePackage = (activePackage != null && !activePackage.isEmpty())
                    ? activePackage
                    : MediaPlayerRegistry.PKG_SPOTIFY;
        }
    }

    private SpotifyStateStore() {}

    public static String normalizeTrackKey(String title, String artist) {
        String t = (title != null) ? title.trim().toLowerCase(Locale.ROOT) : "";
        String a = (artist != null) ? artist.trim().toLowerCase(Locale.ROOT) : "";
        return t + "|" + a;
    }

    public static void save(
            Context context,
            String title,
            String artist,
            boolean isPlaying,
            Boolean hasShuffle,
            Boolean hasLike,
            Boolean liked
    ) {
        save(context, title, artist, isPlaying, hasShuffle, null, hasLike, liked, null, null, null, null, null);
    }

    public static void save(
            Context context,
            String title,
            String artist,
            boolean isPlaying,
            Boolean hasShuffle,
            Boolean hasLike,
            Boolean liked,
            Long durationMs,
            Long positionMs,
            Long positionUpdateTimeMs,
            Float playbackSpeed
    ) {
        save(context, title, artist, isPlaying, hasShuffle, null, hasLike, liked,
                durationMs, positionMs, positionUpdateTimeMs, playbackSpeed, null);
    }

    public static void save(
            Context context,
            String title,
            String artist,
            boolean isPlaying,
            Boolean hasShuffle,
            Boolean shuffled,
            Boolean hasLike,
            Boolean liked,
            Long durationMs,
            Long positionMs,
            Long positionUpdateTimeMs,
            Float playbackSpeed
    ) {
        save(context, title, artist, isPlaying, hasShuffle, shuffled, hasLike, liked,
                durationMs, positionMs, positionUpdateTimeMs, playbackSpeed, null);
    }

    public static void save(
            Context context,
            String title,
            String artist,
            boolean isPlaying,
            Boolean hasShuffle,
            Boolean shuffled,
            Boolean hasLike,
            Boolean liked,
            Long durationMs,
            Long positionMs,
            Long positionUpdateTimeMs,
            Float playbackSpeed,
            String activePackage
    ) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String safeTitle = (title != null && !title.trim().isEmpty())
                ? title
                : prefs.getString(KEY_TITLE, null);
        if (safeTitle == null) {
            safeTitle = context.getString(R.string.default_title);
        }

        String safeArtist = (artist != null && !artist.trim().isEmpty())
                ? artist
                : prefs.getString(KEY_ARTIST, null);
        if (safeArtist == null) {
            safeArtist = context.getString(R.string.default_artist);
        }

        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_TITLE, safeTitle)
                .putString(KEY_ARTIST, safeArtist)
                .putBoolean(KEY_IS_PLAYING, isPlaying);

        if (hasShuffle != null) editor.putBoolean(KEY_HAS_SHUFFLE, hasShuffle);
        if (shuffled != null) editor.putBoolean(KEY_SHUFFLED, shuffled);
        if (hasLike != null) editor.putBoolean(KEY_HAS_LIKE, hasLike);
        if (liked != null) editor.putBoolean(KEY_LIKED, liked);
        if (durationMs != null) editor.putLong(KEY_DURATION_MS, Math.max(0L, durationMs));
        if (positionMs != null) editor.putLong(KEY_POSITION_MS, Math.max(0L, positionMs));
        if (positionUpdateTimeMs != null) editor.putLong(KEY_POS_UPDATE_TIME, positionUpdateTimeMs);
        if (playbackSpeed != null) editor.putFloat(KEY_PLAYBACK_SPEED, playbackSpeed > 0f ? playbackSpeed : 1f);
        if (activePackage != null && !activePackage.isEmpty()) editor.putString(KEY_ACTIVE_PACKAGE, activePackage);

        editor.apply();
    }

    public static State load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String title = prefs.getString(KEY_TITLE, null);
        if (title == null) title = context.getString(R.string.default_title);
        String artist = prefs.getString(KEY_ARTIST, null);
        if (artist == null) artist = context.getString(R.string.default_artist);
        boolean isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false);
        boolean hasShuffle = prefs.getBoolean(KEY_HAS_SHUFFLE, false);
        boolean shuffled = prefs.getBoolean(KEY_SHUFFLED, false);
        boolean hasLike = prefs.getBoolean(KEY_HAS_LIKE, false);
        boolean liked = prefs.getBoolean(KEY_LIKED, false);
        long durationMs = prefs.getLong(KEY_DURATION_MS, 0L);
        long positionMs = prefs.getLong(KEY_POSITION_MS, 0L);
        long posUpdateTimeMs = prefs.getLong(KEY_POS_UPDATE_TIME, 0L);
        float playbackSpeed = prefs.getFloat(KEY_PLAYBACK_SPEED, 1f);
        String activePackage = prefs.getString(KEY_ACTIVE_PACKAGE, MediaPlayerRegistry.PKG_SPOTIFY);
        return new State(
                title, artist, isPlaying, hasShuffle, shuffled, hasLike, liked,
                durationMs, positionMs, posUpdateTimeMs, playbackSpeed, activePackage
        );
    }

    public static boolean isAlbumArtColorsEnabled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_ALBUM_ART_COLORS, false);
    }

    public static void setAlbumArtColorsEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ALBUM_ART_COLORS, enabled)
                .apply();
    }

    public static boolean isPlayerEnabled(Context context, MediaPlayerRegistry.Player player) {
        if (player == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_PLAYER_PREFIX + player.id, true);
    }

    public static void setPlayerEnabled(Context context, MediaPlayerRegistry.Player player, boolean enabled) {
        if (player == null) return;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PLAYER_PREFIX + player.id, enabled)
                .apply();
    }

    public static int getEnabledPlayerCount(Context context) {
        int count = 0;
        for (MediaPlayerRegistry.Player player : MediaPlayerRegistry.Player.values()) {
            if (isPlayerEnabled(context, player)) count++;
        }
        return count;
    }

    public static int getArtSeedColor(Context context) {
        File active = new File(context.getCacheDir(), ART_FILE_NAME);
        if (!active.exists()) return 0;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String artKey = prefs.getString(KEY_ART_KEY, "");
        String seedKey = prefs.getString(KEY_ART_SEED_KEY, "");
        int cachedSeed = prefs.getInt(KEY_ART_SEED_COLOR, 0);
        if (cachedSeed != 0 && !artKey.isEmpty() && artKey.equals(seedKey)) {
            return cachedSeed;
        }
        Bitmap bmp = loadAlbumArt(context);
        if (bmp == null) return cachedSeed;
        try {
            int extracted = AlbumPaletteExtractor.extractSeedColor(bmp);
            if (extracted != 0) {
                prefs.edit()
                        .putInt(KEY_ART_SEED_COLOR, extracted)
                        .putString(KEY_ART_SEED_KEY, artKey)
                        .apply();
            }
            return extracted;
        } finally {
            bmp.recycle();
        }
    }

    public static int getAnimPreset(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int preset = prefs.getInt(KEY_ANIM_PRESET, ANIM_FAST);
        return (preset < ANIM_OFF || preset > ANIM_SLOW) ? ANIM_FAST : preset;
    }

    public static void setAnimPreset(Context context, int preset) {
        int safe = (preset < ANIM_OFF || preset > ANIM_SLOW) ? ANIM_FAST : preset;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_ANIM_PRESET, safe)
                .apply();
    }

    public static long getAnimHoldMs(Context context) {
        switch (getAnimPreset(context)) {
            case ANIM_OFF:
                return 0L;
            case ANIM_MEDIUM:
                return 150L;
            case ANIM_SLOW:
                return 220L;
            case ANIM_FAST:
            default:
                return 90L;
        }
    }

    public static long computeLivePositionMs(State s) {
        if (s == null || s.durationMs <= 0L) return 0L;
        if (!s.isPlaying || s.positionUpdateTimeMs <= 0L) {
            return Math.max(0L, Math.min(s.positionMs, s.durationMs));
        }
        long now = SystemClock.elapsedRealtime();
        if (now < s.positionUpdateTimeMs) {
            return Math.max(0L, Math.min(s.positionMs, s.durationMs));
        }
        long elapsed = now - s.positionUpdateTimeMs;
        long pos = s.positionMs + (long) (elapsed * s.playbackSpeed);
        return Math.max(0L, Math.min(pos, s.durationMs));
    }

    public static boolean hasArtForTrack(Context context, String trackKey) {
        if (trackKey == null || trackKey.isEmpty()) return false;
        File active = new File(context.getCacheDir(), ART_FILE_NAME);
        if (!active.exists()) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String currentKey = prefs.getString(KEY_ART_KEY, "");
        return currentKey.startsWith(trackKey + "|");
    }

    public static boolean hasCachedArt(Context context, String trackKey) {
        if (trackKey == null || trackKey.isEmpty()) return false;
        File cached = cacheFileForTrack(context, trackKey);
        return cached.exists() && cached.length() > 0L;
    }

    public static boolean tryRestoreCachedArt(Context context, String trackKey) {
        if (trackKey == null || trackKey.isEmpty()) return false;
        File cached = cacheFileForTrack(context, trackKey);
        if (!cached.exists() || cached.length() == 0L) return false;

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String targetKey = trackKey + "|cached";
        String currentKey = prefs.getString(KEY_ART_KEY, "");
        File active = new File(context.getCacheDir(), ART_FILE_NAME);
        if (currentKey.startsWith(trackKey + "|") && active.exists()) {
            return false;
        }

        if (copyAtomically(context, cached, active)) {
            cached.setLastModified(System.currentTimeMillis());
            int seedColor = 0;
            Bitmap decoded = null;
            try {
                decoded = BitmapFactory.decodeFile(active.getAbsolutePath());
                if (decoded != null) {
                    seedColor = AlbumPaletteExtractor.extractSeedColor(decoded);
                }
            } catch (Throwable ignored) {
            } finally {
                if (decoded != null) decoded.recycle();
            }
            SharedPreferences.Editor editor = prefs.edit()
                    .putString(KEY_ART_KEY, targetKey)
                    .putLong(KEY_ART_VERSION, System.currentTimeMillis());
            if (seedColor != 0) {
                editor.putInt(KEY_ART_SEED_COLOR, seedColor)
                        .putString(KEY_ART_SEED_KEY, targetKey);
            }
            editor.apply();
            return true;
        }
        return false;
    }

    public static void saveBitmapAsync(
            Context context,
            String trackKey,
            Bitmap rawBitmap,
            Runnable onUpdated
    ) {
        if (rawBitmap == null || rawBitmap.isRecycled()) return;
        final Context appCtx = context.getApplicationContext();
        final String fingerprint = computeFingerprint(rawBitmap);
        final String artKey = trackKey + "|bmp:" + fingerprint;

        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        File active = new File(appCtx.getCacheDir(), ART_FILE_NAME);
        if (artKey.equals(prefs.getString(KEY_ART_KEY, "")) && active.exists()) {
            return;
        }

        final Bitmap copy;
        try {
            Bitmap.Config cfg = rawBitmap.getConfig();
            copy = rawBitmap.copy(cfg != null ? cfg : Bitmap.Config.ARGB_8888, false);
        } catch (Throwable t) {
            return;
        }
        if (copy == null) return;

        ART_EXECUTOR.execute(() -> {
            try {
                boolean updated = writeRoundedWebp(appCtx, trackKey, artKey, copy);
                if (updated && onUpdated != null) {
                    MAIN_HANDLER.post(onUpdated);
                }
            } finally {
                copy.recycle();
            }
        });
    }

    public static void fetchArtUriAsync(
            Context context,
            String trackKey,
            String uriString,
            Runnable onUpdated
    ) {
        if (uriString == null || uriString.trim().isEmpty()) return;
        final Context appCtx = context.getApplicationContext();
        final String artKey = trackKey + "|uri:" + uriString;

        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        File active = new File(appCtx.getCacheDir(), ART_FILE_NAME);
        if (artKey.equals(prefs.getString(KEY_ART_KEY, "")) && active.exists()) {
            return;
        }

        ART_EXECUTOR.execute(() -> {
            Bitmap decoded = decodeFromUri(appCtx, uriString);
            if (decoded == null) return;
            try {
                boolean updated = writeRoundedWebp(appCtx, trackKey, artKey, decoded);
                if (updated && onUpdated != null) {
                    MAIN_HANDLER.post(onUpdated);
                }
            } finally {
                decoded.recycle();
            }
        });
    }

    public static void cacheBitmapOnlyAsync(
            Context context,
            String trackKey,
            Bitmap rawBitmap,
            Runnable onPromoted
    ) {
        if (trackKey == null || trackKey.isEmpty() || rawBitmap == null || rawBitmap.isRecycled()) return;
        final Context appCtx = context.getApplicationContext();
        if (hasCachedArt(appCtx, trackKey) || !PRELOADING_KEYS.add(trackKey)) return;

        final Bitmap copy;
        try {
            Bitmap.Config cfg = rawBitmap.getConfig();
            copy = rawBitmap.copy(cfg != null ? cfg : Bitmap.Config.ARGB_8888, false);
        } catch (Throwable t) {
            PRELOADING_KEYS.remove(trackKey);
            return;
        }
        if (copy == null) {
            PRELOADING_KEYS.remove(trackKey);
            return;
        }

        PRELOAD_EXECUTOR.execute(() -> {
            try {
                if (writeCacheOnly(appCtx, trackKey, copy)) {
                    promoteIfCurrentTrack(appCtx, trackKey, onPromoted);
                }
            } finally {
                copy.recycle();
                PRELOADING_KEYS.remove(trackKey);
            }
        });
    }

    public static void preloadArtUriAsync(
            Context context,
            String trackKey,
            String uriString,
            Runnable onPromoted
    ) {
        if (trackKey == null || trackKey.isEmpty() || uriString == null || uriString.trim().isEmpty()) return;
        final Context appCtx = context.getApplicationContext();
        if (hasCachedArt(appCtx, trackKey) || !PRELOADING_KEYS.add(trackKey)) return;

        PRELOAD_EXECUTOR.execute(() -> {
            try {
                Bitmap decoded = decodeFromUri(appCtx, uriString);
                if (decoded == null) return;
                try {
                    if (writeCacheOnly(appCtx, trackKey, decoded)) {
                        promoteIfCurrentTrack(appCtx, trackKey, onPromoted);
                    }
                } finally {
                    decoded.recycle();
                }
            } finally {
                PRELOADING_KEYS.remove(trackKey);
            }
        });
    }

    private static void promoteIfCurrentTrack(Context appCtx, String trackKey, Runnable onPromoted) {
        State current = load(appCtx);
        String currentTrackKey = normalizeTrackKey(current.title, current.artist);
        if (trackKey.equals(currentTrackKey) && !hasArtForTrack(appCtx, trackKey)) {
            if (tryRestoreCachedArt(appCtx, trackKey) && onPromoted != null) {
                MAIN_HANDLER.post(onPromoted);
            }
        }
    }

    public static Uri artUri(Context context) {
        File file = new File(context.getCacheDir(), ART_FILE_NAME);
        if (!file.exists()) return null;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long version = prefs.getLong(KEY_ART_VERSION, 0L);
        if (version <= 0L) {
            version = file.lastModified();
        }
        return Uri.parse("content://" + ArtProvider.AUTHORITY + "/" + ART_FILE_NAME + "?v=" + version);
    }

    public static Bitmap loadAlbumArt(Context context) {
        File file = new File(context.getCacheDir(), ART_FILE_NAME);
        if (!file.exists()) return null;
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        }
    }

    private static synchronized boolean writeCacheOnly(
            Context context,
            String trackKey,
            Bitmap source
    ) {
        File cached = cacheFileForTrack(context, trackKey);
        if (cached.exists() && cached.length() > 0L) return true;

        Bitmap rounded = createRoundedSquareBitmap(source, ART_SIZE_PX, ART_CORNER_RADIUS_PX);
        try {
            File tmp = new File(context.getCacheDir(), "preload_" + System.nanoTime() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                rounded.compress(Bitmap.CompressFormat.WEBP_LOSSY, WEBP_QUALITY, out);
            }
            if (!tmp.renameTo(cached)) {
                if (!copyAtomically(context, tmp, cached)) {
                    tmp.delete();
                    return false;
                }
                tmp.delete();
            }
            trimCache(context);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            rounded.recycle();
        }
    }

    private static synchronized boolean writeRoundedWebp(
            Context context,
            String trackKey,
            String artKey,
            Bitmap source
    ) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        File active = new File(context.getCacheDir(), ART_FILE_NAME);
        if (artKey.equals(prefs.getString(KEY_ART_KEY, "")) && active.exists()) {
            return false;
        }

        Bitmap rounded = createRoundedSquareBitmap(source, ART_SIZE_PX, ART_CORNER_RADIUS_PX);
        try {
            File tmp = new File(context.getCacheDir(), ART_TMP_NAME);
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                rounded.compress(Bitmap.CompressFormat.WEBP_LOSSY, WEBP_QUALITY, out);
            }
            if (!tmp.renameTo(active)) {
                if (!copyAtomically(context, tmp, active)) {
                    tmp.delete();
                    return false;
                }
                tmp.delete();
            }

            File cached = cacheFileForTrack(context, trackKey);
            copyAtomically(context, active, cached);
            trimCache(context);

            int seedColor = AlbumPaletteExtractor.extractSeedColor(rounded);
            SharedPreferences.Editor editor = prefs.edit()
                    .putString(KEY_ART_KEY, artKey)
                    .putLong(KEY_ART_VERSION, System.currentTimeMillis());
            if (seedColor != 0) {
                editor.putInt(KEY_ART_SEED_COLOR, seedColor)
                        .putString(KEY_ART_SEED_KEY, artKey);
            }
            editor.apply();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            rounded.recycle();
        }
    }

    private static Bitmap decodeFromUri(Context context, String uriString) {
        try {
            byte[] bytes;
            if (uriString.startsWith("content://")) {
                try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(uriString))) {
                    if (in == null) return null;
                    bytes = readAllBytes(in);
                }
            } else if (uriString.startsWith("http://") || uriString.startsWith("https://")) {
                HttpURLConnection conn = (HttpURLConnection) new URL(uriString).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setInstanceFollowRedirects(true);
                try {
                    if (conn.getResponseCode() >= 400) return null;
                    try (InputStream in = conn.getInputStream()) {
                        bytes = readAllBytes(in);
                    }
                } finally {
                    conn.disconnect();
                }
            } else {
                return null;
            }
            if (bytes == null || bytes.length == 0) return null;

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            int minDim = Math.min(bounds.outWidth, bounds.outHeight);
            while (minDim / (sample * 2) >= ART_SIZE_PX) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] readAllBytes(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static String computeFingerprint(Bitmap b) {
        int w = b.getWidth();
        int h = b.getHeight();
        int p0 = (w > 0 && h > 0) ? b.getPixel(w / 2, h / 2) : 0;
        int p1 = (w > 2 && h > 2) ? b.getPixel(w / 4, h / 4) : 0;
        int p2 = (w > 2 && h > 2) ? b.getPixel((3 * w) / 4, (3 * h) / 4) : 0;
        return w + "x" + h + ":" + p0 + ":" + p1 + ":" + p2;
    }

    private static File cacheFileForTrack(Context context, String trackKey) {
        File dir = new File(context.getCacheDir(), ART_CACHE_DIR);
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, sha256Hex(trackKey) + ".webp");
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static boolean copyAtomically(Context context, File src, File dst) {
        File tmp = new File(context.getCacheDir(), "copy_" + System.nanoTime() + ".tmp");
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        } catch (Throwable t) {
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(dst)) {
            return true;
        }
        tmp.delete();
        return false;
    }

    private static void trimCache(Context context) {
        File dir = new File(context.getCacheDir(), ART_CACHE_DIR);
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_CACHE_FILES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        int toDelete = files.length - MAX_CACHE_FILES;
        for (int i = 0; i < toDelete; i++) {
            files[i].delete();
        }
    }

    private static Bitmap createRoundedSquareBitmap(Bitmap source, int size, float radius) {
        Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        float srcWidth = (float) source.getWidth();
        float srcHeight = (float) source.getHeight();
        float scale = Math.max(size / srcWidth, size / srcHeight);
        float dx = (size - srcWidth * scale) * 0.5f;
        float dy = (size - srcHeight * scale) * 0.5f;

        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(dx, dy);

        BitmapShader shader = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(matrix);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);

        canvas.drawRoundRect(new RectF(0f, 0f, (float) size, (float) size), radius, radius, paint);
        return output;
    }
}
