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
            float widthDp,
            float heightDp,
            boolean compact
    ) {
        float d = Math.min(3.0f, ctx.getResources().getDisplayMetrics().density);
        int w = Math.max(48, Math.round(widthDp * d));
        int h = Math.max(16, Math.round(heightDp * d));
        float f = Math.max(0f, Math.min(1f, fraction));

        int primary = ctx.getColor(R.color.md3_primary);
        int variant = ctx.getColor(R.color.md3_on_surface_variant);
        int inactiveColor = Color.argb(85, Color.red(variant), Color.green(variant), Color.blue(variant));

        float stroke = 2.2f * d;
        float inactiveStroke = 2.0f * d;
        float thumbW = 3.2f * d;
        float thumbH = (compact ? 10.5f : 14.0f) * d;
        float amp = (compact ? 2.2f : 2.6f) * d;
        float waveLength = 20.0f * d;
        float freq = (float) (2.0 * Math.PI / waveLength);
        float pad = Math.max(thumbW * 0.5f + 1.0f * d, stroke);
        float cy = h * 0.5f;

        float usableW = Math.max(1f, w - 2f * pad);
        float thumbX = pad + f * usableW;

        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        Paint inactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        inactivePaint.setStyle(Paint.Style.STROKE);
        inactivePaint.setStrokeCap(Paint.Cap.ROUND);
        inactivePaint.setStrokeWidth(inactiveStroke);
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

        // Inactive track (right of thumb)
        float inactiveEnd = w - pad;
        if (inactiveEnd > thumbX) {
            canvas.drawLine(thumbX, cy, inactiveEnd, cy, inactivePaint);
        }

        // Active segment (left of thumb)
        if (thumbX > pad) {
            if (isPlaying) {
                float startRamp = 6.0f * d;
                float endRamp = 10.0f * d;
                Path path = new Path();
                boolean started = false;
                for (float x = pad; x < thumbX; x += 1.5f) {
                    float taperStart = smoothstep(0f, startRamp, x - pad);
                    float taperEnd = smoothstep(0f, endRamp, thumbX - x);
                    float y = cy + amp * taperStart * taperEnd * (float) Math.sin(x * freq + phaseRad);
                    if (!started) {
                        path.moveTo(x, y);
                        started = true;
                    } else {
                        path.lineTo(x, y);
                    }
                }
                if (!started) {
                    path.moveTo(pad, cy);
                }
                path.lineTo(thumbX, cy);
                canvas.drawPath(path, activePaint);
            } else {
                canvas.drawLine(pad, cy, thumbX, cy, activePaint);
            }
        }

        // Crisp vertical pill thumb
        float rx = thumbW * 0.5f;
        float halfH = thumbH * 0.5f;
        RectF thumbRect = new RectF(thumbX - rx, cy - halfH, thumbX + rx, cy + halfH);
        canvas.drawRoundRect(thumbRect, rx, rx, fillPaint);

        return bmp;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) return 1f;
        float t = Math.max(0f, Math.min(1f, (x - edge0) / (edge1 - edge0)));
        return t * t * (3f - 2f * t);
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
