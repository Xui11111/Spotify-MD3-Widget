package com.custom.spotifymd3widget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final long PREVIEW_TICK_MS = 200L;

    private TextView statusListener;
    private TextView statusTrack;
    private FrameLayout previewSmall;
    private FrameLayout previewMedium;
    private FrameLayout previewSquare;
    private FrameLayout previewLarge;
    private Button btnPaletteSystem;
    private Button btnPaletteAlbum;
    private Button btnPlayerSpotify;
    private Button btnPlayerDotify;
    private Button btnPlayerYandex;
    private Button btnPlayerSoundCloud;
    private Button btnPlayerVk;
    private Button[] animButtons;
    private String demoPressCap = null;

    private final Handler previewHandler = new Handler(Looper.getMainLooper());
    private final Runnable previewTickRunnable = new Runnable() {
        @Override
        public void run() {
            updatePreviewProgressBars();
            previewHandler.postDelayed(this, PREVIEW_TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusListener = findViewById(R.id.status_listener);
        statusTrack = findViewById(R.id.status_track);
        previewSmall = findViewById(R.id.preview_small);
        previewMedium = findViewById(R.id.preview_medium);
        previewSquare = findViewById(R.id.preview_square);
        previewLarge = findViewById(R.id.preview_large);

        Button btnGrant = findViewById(R.id.btn_grant_access);
        btnGrant.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        );

        Button btnAdd = findViewById(R.id.btn_add_widget);
        btnAdd.setOnClickListener(v -> {
            AppWidgetManager manager = AppWidgetManager.getInstance(this);
            ComponentName provider = new ComponentName(this, SpotifyMd3WidgetProvider.class);
            if (manager.isRequestPinAppWidgetSupported()) {
                manager.requestPinAppWidget(provider, null, null);
            } else {
                Toast.makeText(this, "Добавьте виджет вручную с рабочего стола", Toast.LENGTH_SHORT).show();
            }
        });

        Button btnRefresh = findViewById(R.id.btn_refresh_widget);
        btnRefresh.setOnClickListener(v -> {
            SpotifyMediaListenerService.refreshSessions(this);
            SpotifyMediaListenerService.syncNow(this);
            SpotifyMd3WidgetProvider.updateAllWidgets(this);
            refreshStatus();
            renderGallery();
        });

        btnPaletteSystem = findViewById(R.id.btn_palette_system);
        btnPaletteAlbum = findViewById(R.id.btn_palette_album);
        btnPaletteSystem.setOnClickListener(v -> setAlbumArtPalette(false));
        btnPaletteAlbum.setOnClickListener(v -> setAlbumArtPalette(true));

        btnPlayerSpotify = findViewById(R.id.btn_player_spotify);
        btnPlayerDotify = findViewById(R.id.btn_player_dotify);
        btnPlayerYandex = findViewById(R.id.btn_player_yandex);
        btnPlayerSoundCloud = findViewById(R.id.btn_player_soundcloud);
        btnPlayerVk = findViewById(R.id.btn_player_vk);
        btnPlayerSpotify.setOnClickListener(v -> togglePlayer(MediaPlayerRegistry.Player.SPOTIFY));
        btnPlayerDotify.setOnClickListener(v -> togglePlayer(MediaPlayerRegistry.Player.DOTIFY));
        btnPlayerYandex.setOnClickListener(v -> togglePlayer(MediaPlayerRegistry.Player.YANDEX_MUSIC));
        btnPlayerSoundCloud.setOnClickListener(v -> togglePlayer(MediaPlayerRegistry.Player.SOUNDCLOUD));
        btnPlayerVk.setOnClickListener(v -> togglePlayer(MediaPlayerRegistry.Player.VK_MUSIC));

        animButtons = new Button[] {
                findViewById(R.id.btn_anim_off),
                findViewById(R.id.btn_anim_fast),
                findViewById(R.id.btn_anim_med),
                findViewById(R.id.btn_anim_slow)
        };
        for (int i = 0; i < animButtons.length; i++) {
            final int preset = i;
            animButtons[i].setOnClickListener(v -> {
                SpotifyStateStore.setAnimPreset(this, preset);
                refreshAnimButtons();
            });
        }

        refreshPaletteButtons();
        refreshPlayerButtons();
        refreshAnimButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (getIntent() != null) {
            if (getIntent().hasExtra("demo_album_palette")) {
                SpotifyStateStore.setAlbumArtColorsEnabled(
                        this,
                        getIntent().getBooleanExtra("demo_album_palette", false)
                );
            }
            if (getIntent().getBooleanExtra("demo_preview", false)) {
                seedDemoPreviewIfEmpty();
            }
            demoPressCap = getIntent().getStringExtra("demo_press_cap");
        } else {
            demoPressCap = null;
        }
        SpotifyMediaListenerService.syncNow(this);
        SpotifyMd3WidgetProvider.updateAllWidgets(this);
        refreshStatus();
        refreshPaletteButtons();
        refreshPlayerButtons();
        refreshAnimButtons();
        renderGallery();
        previewHandler.removeCallbacks(previewTickRunnable);
        previewHandler.postDelayed(previewTickRunnable, PREVIEW_TICK_MS);
    }

    @Override
    protected void onPause() {
        previewHandler.removeCallbacks(previewTickRunnable);
        super.onPause();
    }

    private void setAlbumArtPalette(boolean enabled) {
        SpotifyStateStore.setAlbumArtColorsEnabled(this, enabled);
        refreshPaletteButtons();
        SpotifyMd3WidgetProvider.updateAllWidgets(this);
        renderGallery();
    }

    private void togglePlayer(MediaPlayerRegistry.Player player) {
        boolean currentlyEnabled = SpotifyStateStore.isPlayerEnabled(this, player);
        if (currentlyEnabled && SpotifyStateStore.getEnabledPlayerCount(this) <= 1) {
            Toast.makeText(this, R.string.toast_keep_one_player, Toast.LENGTH_SHORT).show();
            return;
        }
        SpotifyStateStore.setPlayerEnabled(this, player, !currentlyEnabled);
        refreshPlayerButtons();
        SpotifyMediaListenerService.refreshSessions(this);
        SpotifyMediaListenerService.syncNow(this);
        SpotifyMd3WidgetProvider.updateAllWidgets(this);
        refreshStatus();
        renderGallery();
    }

    private void applyPillState(Button btn, boolean selected) {
        if (btn == null) return;
        int onPrimary = getColor(R.color.md3_on_primary);
        int onSurface = getColor(R.color.md3_on_surface);
        btn.setBackgroundResource(selected ? R.drawable.btn_filled : R.drawable.btn_surface_pill);
        btn.setTextColor(selected ? onPrimary : onSurface);
    }

    private void refreshPaletteButtons() {
        boolean albumColors = SpotifyStateStore.isAlbumArtColorsEnabled(this);
        applyPillState(btnPaletteSystem, !albumColors);
        applyPillState(btnPaletteAlbum, albumColors);
    }

    private void refreshPlayerButtons() {
        applyPillState(btnPlayerSpotify, SpotifyStateStore.isPlayerEnabled(this, MediaPlayerRegistry.Player.SPOTIFY));
        applyPillState(btnPlayerDotify, SpotifyStateStore.isPlayerEnabled(this, MediaPlayerRegistry.Player.DOTIFY));
        applyPillState(btnPlayerYandex, SpotifyStateStore.isPlayerEnabled(this, MediaPlayerRegistry.Player.YANDEX_MUSIC));
        applyPillState(btnPlayerSoundCloud, SpotifyStateStore.isPlayerEnabled(this, MediaPlayerRegistry.Player.SOUNDCLOUD));
        applyPillState(btnPlayerVk, SpotifyStateStore.isPlayerEnabled(this, MediaPlayerRegistry.Player.VK_MUSIC));
    }

    private void refreshAnimButtons() {
        if (animButtons == null) return;
        int active = SpotifyStateStore.getAnimPreset(this);
        for (int i = 0; i < animButtons.length; i++) {
            applyPillState(animButtons[i], i == active);
        }
    }

    private void seedDemoPreviewIfEmpty() {
        SpotifyStateStore.State state = SpotifyStateStore.load(this);
        if (state.durationMs > 0L) return;
        SpotifyStateStore.save(
                this,
                "love imitation",
                "дмитрий уткин, 00tachycardia",
                true,
                true,
                false,
                true,
                true,
                185000L,
                74000L,
                SystemClock.elapsedRealtime(),
                1.0f,
                MediaPlayerRegistry.PKG_SPOTIFY
        );
        Bitmap art = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(art);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(
                0f, 0f, 192f, 192f,
                Color.parseColor("#6B7FA6"),
                Color.parseColor("#2A3347"),
                Shader.TileMode.CLAMP
        ));
        canvas.drawRect(0f, 0f, 192f, 192f, p);
        String trackKey = SpotifyStateStore.normalizeTrackKey("love imitation", "дмитрий уткин, 00tachycardia");
        SpotifyStateStore.saveBitmapAsync(this, trackKey, art, this::renderGallery);
        art.recycle();
    }

    private void refreshStatus() {
        boolean enabled = SpotifyMediaListenerService.isListenerEnabled(this);
        statusListener.setText(enabled ? R.string.status_listener_ok : R.string.status_listener_missing);
        SpotifyStateStore.State state = SpotifyStateStore.load(this);
        String playLabel = state.isPlaying ? "Играет" : "Пауза";
        String playerName = MediaPlayerRegistry.getDisplayName(state.activePackage);
        statusTrack.setText(playerName + " · " + state.title + " — " + state.artist + " (" + playLabel + ")");
    }

    private void renderGallery() {
        renderPreview(previewSmall, 180f, 96f);
        renderPreview(previewMedium, 360f, 96f);
        renderPreview(previewSquare, 180f, 200f);
        renderPreview(previewLarge, 360f, 200f);
    }

    private void renderPreview(FrameLayout frame, float wDp, float hDp) {
        frame.removeAllViews();
        View applied;
        if (demoPressCap != null && !demoPressCap.isEmpty()) {
            int prevId = PressAnimator.pressedWidgetId;
            String prevCap = PressAnimator.pressedCap;
            try {
                PressAnimator.pressedWidgetId = 9999;
                PressAnimator.pressedCap = demoPressCap;
                applied = WidgetRenderer.build(this, 9999, wDp, hDp).apply(this, frame);
            } finally {
                PressAnimator.pressedWidgetId = prevId;
                PressAnimator.pressedCap = prevCap;
            }
        } else {
            applied = WidgetRenderer.build(this, -1, wDp, hDp).apply(this, frame);
        }
        frame.addView(applied);
    }

    private void updatePreviewProgressBars() {
        SpotifyStateStore.State state = SpotifyStateStore.load(this);
        if (!state.isPlaying || state.durationMs <= 0L) return;
        long livePos = SpotifyStateStore.computeLivePositionMs(state);
        float density = getResources().getDisplayMetrics().density;
        updateSinglePreviewBar(previewMedium, 360f, 96f, state, livePos, density);
        updateSinglePreviewBar(previewSquare, 180f, 200f, state, livePos, density);
        updateSinglePreviewBar(previewLarge, 360f, 200f, state, livePos, density);
    }

    private void updateSinglePreviewBar(
            FrameLayout container,
            float wDp,
            float hDp,
            SpotifyStateStore.State state,
            long livePos,
            float density
    ) {
        if (container == null) return;
        View clip = container.findViewById(R.id.progress_active_clip);
        if (clip == null) return;
        float activeWidthDp = WidgetRenderer.computeActiveWidthDp(wDp, hDp, state, livePos);
        if (activeWidthDp < 0f) return;
        ViewGroup.LayoutParams lp = clip.getLayoutParams();
        if (lp == null) return;
        int targetPx = Math.round(activeWidthDp * density);
        if (lp.width != targetPx) {
            lp.width = targetPx;
            clip.setLayoutParams(lp);
            clip.requestLayout();
        }
    }
}
