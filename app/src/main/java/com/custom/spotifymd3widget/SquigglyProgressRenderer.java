package com.custom.spotifymd3widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.Locale;

public final class SquigglyProgressRenderer {
    private SquigglyProgressRenderer() {}

    public static Bitmap render(
            Context ctx,
            float fraction,
            boolean isPlaying,
            float phaseRad,
            int widthPx,
            int heightPx,
            boolean compact
    ) {
        int w = Math.max(32, widthPx);
        int h = Math.max(10, heightPx);
        float f = Math.max(0f, Math.min(1f, fraction));

        int primary = ctx.getColor(R.color.md3_primary);
        int variant = ctx.getColor(R.color.md3_on_surface_variant);
        int inactiveColor = Color.argb(72, Color.red(variant), Color.green(variant), Color.blue(variant));

        float pad = compact ? 5f : 7f;
        float cy = h * 0.5f;
        float stroke = compact ? 3.4f : 5.2f;
        float thumbW = compact ? 4.4f : 6.4f;
        float thumbH = compact ? 13f : 20f;
        float gap = compact ? 4.5f : 6.5f;

        float usableW = Math.max(1f, w - 2f * pad);
        float thumbX = pad + f * usableW;

        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        Paint inactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        inactivePaint.setStyle(Paint.Style.STROKE);
        inactivePaint.setStrokeCap(Paint.Cap.ROUND);
        inactivePaint.setStrokeWidth(stroke);
        inactivePaint.setColor(inactiveColor);

        Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        activePaint.setStyle(Paint.Style.STROKE);
        activePaint.setStrokeCap(Paint.Cap.ROUND);
        activePaint.setStrokeJoin(Paint.Join.ROUND);
        activePaint.setStrokeWidth(stroke);
        activePaint.setColor(primary);

        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(primary);

        // Inactive segment (right of thumb)
        float inactiveStart = thumbX + gap;
        float inactiveEnd = w - pad;
        if (inactiveEnd > inactiveStart) {
            canvas.drawLine(inactiveStart, cy, inactiveEnd, cy, inactivePaint);
        }
        if (f < 0.98f) {
            canvas.drawCircle(inactiveEnd, cy, stroke * 0.55f, fillPaint);
        }

        // Active segment (left of thumb)
        float activeEnd = thumbX - gap;
        if (activeEnd > pad) {
            if (isPlaying) {
                float len = activeEnd - pad;
                float amp = compact ? 3.0f : 4.8f;
                float freq = (float) (2.0 * Math.PI / (compact ? 28f : 38f));
                Path path = new Path();
                boolean started = false;
                for (float x = pad; x <= activeEnd; x += 2f) {
                    float dStart = x - pad;
                    float dEnd = activeEnd - x;
                    float taperStart = Math.min(1f, dStart / 10f);
                    float taperEnd = Math.min(1f, dEnd / 14f);
                    float taper = Math.min(taperStart, taperEnd);
                    float y = cy + amp * taper * (float) Math.sin(x * freq + phaseRad);
                    if (!started) {
                        path.moveTo(x, y);
                        started = true;
                    } else {
                        path.lineTo(x, y);
                    }
                }
                path.lineTo(activeEnd, cy);
                canvas.drawPath(path, activePaint);
            } else {
                canvas.drawLine(pad, cy, activeEnd, cy, activePaint);
            }
        }

        // Vertical pill thumb
        float rx = thumbW * 0.5f;
        float halfH = thumbH * 0.5f;
        RectF thumbRect = new RectF(thumbX - rx, cy - halfH, thumbX + rx, cy + halfH);
        canvas.drawRoundRect(thumbRect, rx, rx, fillPaint);

        return bmp;
    }

    public static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.ROOT, "%d:%02d", mins, secs);
    }
}
