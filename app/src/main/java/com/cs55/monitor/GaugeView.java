package com.cs55.monitor;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Locale;

/**
 * 自适应仪表盘：支持正常数值动画，也支持“协议未提供”的幽灵仪表状态。
 */
public class GaugeView extends View {
    private static final int COLOR_PANEL = 0xFF0B1218;
    private static final int COLOR_STROKE = 0xFF1A2A33;
    private static final int COLOR_TRACK = 0xFF1B2A33;
    private static final int COLOR_TICK = 0xFF2B3F4A;
    private static final int COLOR_TEXT = 0xFFEAF4F7;
    private static final int COLOR_MUTED = 0xFF8096A3;

    private String title = "";
    private String unit = "";
    private float maxValue = 100f;
    private int accentColor = 0xFFFFB84D;

    private boolean codeDefined;
    private boolean hasData;
    private float targetValue = Float.NaN;
    private float currentValue = Float.NaN;
    private ValueAnimator animator;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface labelType = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface numberType = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final RectF rect = new RectF();

    public GaugeView(Context context) {
        this(context, null);
    }

    public GaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setConfig(String title, String unit, float maxValue, int accentColor) {
        this.title = title;
        this.unit = unit;
        this.maxValue = maxValue > 0f ? maxValue : 100f;
        this.accentColor = accentColor;
        invalidate();
    }

    /**
     * @param value       数值；无数据时传 Float.NaN
     * @param hasData     是否已收到该 updateCode
     * @param codeDefined 0439 协议是否定义了该数据码
     */
    public void setReading(float value, boolean hasData, boolean codeDefined) {
        boolean live = codeDefined && hasData && !Float.isNaN(value);
        boolean wasLive = this.codeDefined && this.hasData && !Float.isNaN(targetValue);

        this.codeDefined = codeDefined;
        this.hasData = hasData;

        if (!live) {
            cancelAnimator();
            targetValue = Float.NaN;
            currentValue = Float.NaN;
            invalidate();
            return;
        }

        float clamped = Math.max(0f, Math.min(maxValue, value));
        if (live && wasLive && !Float.isNaN(targetValue)
                && Math.abs(clamped - targetValue) < 0.001f) {
            return;
        }
        targetValue = clamped;
        if (!wasLive || Float.isNaN(currentValue)) {
            currentValue = 0f;
        }
        if (!isAttachedToWindow()) {
            currentValue = clamped;
            invalidate();
            return;
        }

        cancelAnimator();
        animator = ValueAnimator.ofFloat(currentValue, clamped);
        animator.setDuration(460L);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                currentValue = (float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnimator();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        // 面板
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_PANEL);
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, dp(14), dp(14), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(codeDefined && hasData ? 0x556B97A1 : COLOR_STROKE);
        canvas.drawRoundRect(rect, dp(14), dp(14), paint);

        // 顶部短线 + 右上状态点
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(accentColor);
        canvas.drawRect(dp(14), dp(14), dp(30), dp(15.5f), paint);
        paint.setColor(codeDefined && hasData ? accentColor : 0xFF3B4D57);
        canvas.drawCircle(w - dp(16), dp(16), dp(2.6f), paint);

        // 标题
        paint.setTypeface(labelType);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(sp(11));
        paint.setColor(COLOR_TEXT);
        canvas.save();
        canvas.clipRect(0, 0, w, h);
        canvas.drawText(title, dp(14), dp(29), paint);
        canvas.restore();

        float cx = w / 2f;
        float cy = h * 0.57f;
        float radius = Math.min(w * 0.31f, h * 0.31f);
        radius = Math.max(radius, dp(26));
        float stroke = Math.max(dp(5), radius * 0.11f);
        float startAngle = 140f;
        float sweep = 260f;

        rect.set(cx - radius, cy - radius, cx + radius, cy + radius);

        // 刻度
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(COLOR_TICK);
        for (int i = 0; i <= 8; i++) {
            double angle = Math.toRadians(startAngle + sweep * i / 8f);
            float inner = radius + stroke * 0.5f + dp(4);
            float outer = inner + dp(4.5f);
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            canvas.drawLine(cx + cos * inner, cy + sin * inner,
                    cx + cos * outer, cy + sin * outer, paint);
        }

        // 轨道
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(stroke);
        paint.setColor(COLOR_TRACK);
        canvas.drawArc(rect, startAngle, sweep, false, paint);

        boolean live = codeDefined && hasData && !Float.isNaN(targetValue);
        if (!codeDefined) {
            // 幽灵仪表：虚线弧
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(dp(2), stroke * 0.55f));
            paint.setColor(0xFF2C3E48);
            paint.setPathEffect(new DashPathEffect(new float[]{dp(3), dp(5)}, 0f));
            canvas.drawArc(rect, startAngle, sweep, false, paint);
            paint.setPathEffect(null);
        } else if (live) {
            float shown = Float.isNaN(currentValue) ? targetValue : currentValue;
            float fraction = Math.max(0f, Math.min(1f, shown / maxValue));
            float liveSweep = sweep * fraction;

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(stroke * 1.8f);
            paint.setColor(accentColor);
            paint.setAlpha(36);
            canvas.drawArc(rect, startAngle, liveSweep, false, paint);

            paint.setAlpha(255);
            paint.setStrokeWidth(stroke);
            canvas.drawArc(rect, startAngle, liveSweep, false, paint);
        }

        // 中心数值
        String valueText;
        boolean haveNumber = live && !Float.isNaN(currentValue);
        if (haveNumber) {
            valueText = formatValue(currentValue);
        } else {
            valueText = "--";
        }
        float valueSize = Math.min(sp(34), radius * 0.86f);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(numberType);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(valueSize);
        paint.setColor(haveNumber ? accentColor : COLOR_MUTED);
        canvas.drawText(valueText, cx, cy + valueSize * 0.34f, paint);

        // 单位
        paint.setTypeface(labelType);
        paint.setTextSize(sp(10));
        paint.setColor(COLOR_MUTED);
        canvas.drawText(unit, cx, cy + radius * 0.60f + sp(7), paint);

        // 底部状态
        String status;
        int statusColor;
        if (!codeDefined) {
            status = "0439 协议未提供";
            statusColor = 0xFF607784;
        } else if (!hasData) {
            status = "等待数据";
            statusColor = 0xFF8096A3;
        } else {
            status = "LIVE";
            statusColor = accentColor;
        }
        paint.setTypeface(labelType);
        paint.setTextSize(sp(9.5f));
        paint.setColor(statusColor);
        canvas.drawText(status, cx, h - dp(12), paint);
    }

    private String formatValue(float value) {
        if (maxValue >= 1000f) {
            return String.format(Locale.US, "%.0f", value);
        }
        if (Math.abs(value - Math.round(value)) < 0.05f) {
            return String.format(Locale.US, "%.0f", value);
        }
        return String.format(Locale.US, "%.1f", value);
    }

    private float dp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }

    private float sp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value,
                getResources().getDisplayMetrics());
    }
}
