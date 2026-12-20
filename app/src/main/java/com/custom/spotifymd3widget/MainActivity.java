package com.custom.spotifymd3widget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private TextView statusListener;
    private TextView statusTrack;
    private FrameLayout previewSmall;
    private FrameLayout previewMedium;
    private FrameLayout previewSquare;
    private FrameLayout previewLarge;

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
            SpotifyMediaListenerService.syncNow(this);
            SpotifyMd3WidgetProvider.updateAllWidgets(this);
            refreshStatus();
            renderGallery();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        SpotifyMediaListenerService.syncNow(this);
        SpotifyMd3WidgetProvider.updateAllWidgets(this);
        refreshStatus();
        renderGallery();
    }

    private void refreshStatus() {
        boolean enabled = SpotifyMediaListenerService.isListenerEnabled(this);
        statusListener.setText(enabled ? R.string.status_listener_ok : R.string.status_listener_missing);
        SpotifyStateStore.State state = SpotifyStateStore.load(this);
        String playLabel = state.isPlaying ? "Играет" : "Пауза";
        statusTrack.setText(state.title + " — " + state.artist + " (" + playLabel + ")");
    }

    private void renderGallery() {
        renderPreview(previewSmall, 180f, 96f);
        renderPreview(previewMedium, 360f, 96f);
        renderPreview(previewSquare, 180f, 200f);
        renderPreview(previewLarge, 360f, 200f);
    }

    private void renderPreview(FrameLayout frame, float wDp, float hDp) {
        frame.removeAllViews();
        View applied = WidgetRenderer.build(this, -1, wDp, hDp).apply(this, frame);
        frame.addView(applied);
    }
}
