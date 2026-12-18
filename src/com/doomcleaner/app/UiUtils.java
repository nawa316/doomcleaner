package com.doomcleaner.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;

public class UiUtils {

    public static final int COLOR_BG = 0xFF0B0E14;
    public static final int COLOR_SURFACE = 0xFF141923;
    public static final int COLOR_SURFACE_ELEVATED = 0xFF1C2333;
    public static final int COLOR_BORDER = 0xFF263042;
    public static final int COLOR_KEEP = 0xFF10B981;
    public static final int COLOR_KEEP_BG = 0x2910B981;
    public static final int COLOR_DELETE = 0xFFEF4444;
    public static final int COLOR_DELETE_BG = 0x29EF4444;
    public static final int COLOR_ACCENT = 0xFF38BDF8;
    public static final int COLOR_VIDEO = 0xFF8B5CF6;
    public static final int COLOR_TEXT_PRIMARY = 0xFFF8FAFC;
    public static final int COLOR_TEXT_SECONDARY = 0xFF94A3B8;
    public static final int COLOR_TEXT_MUTED = 0xFF64748B;

    public static int dp(Context context, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics()
        ));
    }

    public static GradientDrawable roundedRect(int fillColor, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable roundedRectBorder(int fillColor, int strokeColor, int strokeWidthPx, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setStroke(strokeWidthPx, strokeColor);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable ovalBorder(int fillColor, int strokeColor, int strokeWidthPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fillColor);
        if (strokeWidthPx > 0) {
            d.setStroke(strokeWidthPx, strokeColor);
        }
        return d;
    }

    public static GradientDrawable verticalGradient(int topColor, int bottomColor) {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{topColor, bottomColor}
        );
    }

    public static void clipRounded(View view, final float radiusPx) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        });
        view.setClipToOutline(true);
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(
                Math.max(0, Math.min(255, alpha)),
                Color.red(color),
                Color.green(color),
                Color.blue(color)
        );
    }

    public static void hapticTick(Context context, int durationMs) {
        try {
            Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(durationMs);
            }
        } catch (Exception ignored) {
        }
    }
}
