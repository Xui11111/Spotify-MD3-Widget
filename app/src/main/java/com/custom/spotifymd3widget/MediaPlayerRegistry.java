package com.custom.spotifymd3widget;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.util.Locale;

public final class MediaPlayerRegistry {
    public static final String PKG_SPOTIFY = "com.spotify.music";
    public static final String PKG_SPOTIFY_LITE = "com.spotify.lite";
    public static final String PKG_DOTIFY = "com.dotify.app";
    public static final String PKG_YANDEX_MUSIC = "ru.yandex.music";
    public static final String PKG_SOUNDCLOUD = "com.soundcloud.android";
    public static final String PKG_VK_MUSIC = "com.uma.musicvk";
    public static final String PKG_VK_APP = "com.vkontakte.android";

    public enum Player {
        SPOTIFY("spotify", PKG_SPOTIFY, "Spotify"),
        DOTIFY("dotify", PKG_DOTIFY, "Dotify"),
        YANDEX_MUSIC("yandex", PKG_YANDEX_MUSIC, "Яндекс Музыка"),
        SOUNDCLOUD("soundcloud", PKG_SOUNDCLOUD, "SoundCloud"),
        VK_MUSIC("vk", PKG_VK_MUSIC, "VK Музыка");

        public final String id;
        public final String primaryPackage;
        public final String displayName;

        Player(String id, String primaryPackage, String displayName) {
            this.id = id;
            this.primaryPackage = primaryPackage;
            this.displayName = displayName;
        }
    }

    private MediaPlayerRegistry() {}

    public static Player fromPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        String pkg = packageName.toLowerCase(Locale.ROOT);
        if (PKG_SPOTIFY.equals(pkg) || PKG_SPOTIFY_LITE.equals(pkg)) {
            return Player.SPOTIFY;
        }
        if (PKG_DOTIFY.equals(pkg) || pkg.startsWith("com.dotify.") || pkg.startsWith("fun.dotify.")) {
            return Player.DOTIFY;
        }
        if (PKG_YANDEX_MUSIC.equals(pkg)) {
            return Player.YANDEX_MUSIC;
        }
        if (PKG_SOUNDCLOUD.equals(pkg)) {
            return Player.SOUNDCLOUD;
        }
        if (PKG_VK_MUSIC.equals(pkg) || PKG_VK_APP.equals(pkg)) {
            return Player.VK_MUSIC;
        }
        return null;
    }

    public static boolean isSupportedPackage(String packageName) {
        return fromPackage(packageName) != null;
    }

    public static boolean isPackageEnabled(Context context, String packageName) {
        Player player = fromPackage(packageName);
        if (player == null) return false;
        return SpotifyStateStore.isPlayerEnabled(context, player);
    }

    public static int getIconRes(String packageName) {
        Player player = fromPackage(packageName);
        if (player == Player.DOTIFY) {
            return R.drawable.ic_dotify_mark;
        }
        if (player == Player.YANDEX_MUSIC) {
            return R.drawable.ic_yandex_music_mark;
        }
        if (player == Player.SOUNDCLOUD) {
            return R.drawable.ic_soundcloud_mark;
        }
        if (player == Player.VK_MUSIC) {
            return R.drawable.ic_vk_music_mark;
        }
        return R.drawable.ic_spotify_mark;
    }

    public static String getDisplayName(String packageName) {
        Player player = fromPackage(packageName);
        return (player != null) ? player.displayName : Player.SPOTIFY.displayName;
    }

    public static String resolveLaunchPackage(Context context, String preferredPackage) {
        PackageManager pm = context.getPackageManager();
        if (preferredPackage != null && !preferredPackage.isEmpty() && isPackageEnabled(context, preferredPackage)) {
            if (pm.getLaunchIntentForPackage(preferredPackage) != null) {
                return preferredPackage;
            }
        }
        for (Player player : Player.values()) {
            if (!SpotifyStateStore.isPlayerEnabled(context, player)) continue;
            if (pm.getLaunchIntentForPackage(player.primaryPackage) != null) {
                return player.primaryPackage;
            }
            if (player == Player.SPOTIFY && pm.getLaunchIntentForPackage(PKG_SPOTIFY_LITE) != null) {
                return PKG_SPOTIFY_LITE;
            }
            if (player == Player.VK_MUSIC && pm.getLaunchIntentForPackage(PKG_VK_APP) != null) {
                return PKG_VK_APP;
            }
        }
        if (preferredPackage != null && !preferredPackage.isEmpty()) {
            Intent launch = pm.getLaunchIntentForPackage(preferredPackage);
            if (launch != null) return preferredPackage;
        }
        return PKG_SPOTIFY;
    }
}
