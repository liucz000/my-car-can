package com.cs55.monitor;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 车机 HUD 风格背景：深色渐变、细网格、右侧冷光与左侧暖光。
 */
public class CockpitBackgroundDrawable extends Drawable {
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private LinearGradient baseGradient;
    private RadialGradient cyanGlow;
    private RadialGradient amberGlow;
    private int lastWidth = -1;
    private int lastHeight = -1;

    public CockpitBackgroundDrawable(float density) {
        this.density = density;
    }

    private void ensureShaders(Rect bounds) {
        if (baseGradient != null && bounds.width() == lastWidth && bounds.height() == lastHeight) {
            return;
        }
        lastWidth = bounds.width();
        lastHeight = bounds.height();

        baseGradient = new LinearGradient(
                bounds.left, bounds.top, bounds.right, bounds.bottom,
                new int[]{0xFF06090D, 0xFF0A1117, 0xFF05080B},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP);

        float cx1 = bounds.left + bounds.width() * 0.86f;
        float cy1 = bounds.top + bounds.height() * 0.08f;
        cyanGlow = new RadialGradient(
                cx1, cy1,
                Math.max(dp(280), bounds.width() * 0.55f),
                0x334CE0E6, 0x004CE0E6, Shader.TileMode.CLAMP);

        float cx2 = bounds.left + bounds.width() * 0.04f;
        float cy2 = bounds.top + bounds.height() * 0.58f;
        amberGlow = new RadialGradient(
                cx2, cy2,
                Math.max(dp(260), bounds.width() * 0.50f),
                0x22FFB84D, 0x00FFB84D, Shader.TileMode.CLAMP);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) {
            return;
        }
        ensureShaders(b);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(baseGradient);
        canvas.drawRect(b, paint);

        paint.setShader(cyanGlow);
        canvas.drawRect(b, paint);

        paint.setShader(amberGlow);
        canvas.drawRect(b, paint);

        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density * 0.7f));
        paint.setColor(0x0DFFFFFF);
        float step = dp(32);
        for (float x = b.left; x < b.right; x += step) {
            canvas.drawLine(x, b.top, x, b.bottom, paint);
        }
        for (float y = b.top; y < b.bottom; y += step) {
            canvas.drawLine(b.left, y, b.right, y, paint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66FFB84D);
        canvas.drawRect(b.left, b.top, b.left + dp(2), b.bottom, paint);

        paint.setColor(0x224CE0E6);
        canvas.drawRect(b.left, b.top, b.right, b.top + Math.max(1f, density), paint);
    }

    private float dp(float value) {
        return value * density;
    }

    @Override
    public void setAlpha(int alpha) {
        // 背景保持固定不透明度
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // 背景不使用滤镜
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
