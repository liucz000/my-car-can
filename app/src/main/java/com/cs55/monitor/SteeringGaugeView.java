package com.cs55.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * 转向卡片主体：大号角度值 + 会随角度转动的方向盘图标 + 滑轨 + 原始值脚注。
 * 逻辑画布 300 x 150，按 View 实际尺寸等比缩放居中。
 */
public class SteeringGaugeView extends View {
    private static final float BASE_W = 300f;
    private static final float BASE_H = 150f;

    private static final int COLOR_TEXT = 0xFFEAF2F5;
    private static final int COLOR_SUB = 0xFF93A6AF;
    private static final int COLOR_MUTED = 0xFF5E727C;
    private static final int COLOR_CYAN = 0xFF5AD7EC;
    private static final int COLOR_TRACK = 0x24FFFFFF;
    private static final int COLOR_RIM = 0xFF2A3D46;
    private static final int COLOR_SPOKE = 0xFF16262E;
    private static final int COLOR_SPOKE_STROKE = 0xFF314855;
    private static final int COLOR_HUB = 0xFF122028;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface mono = Typeface.create("monospace", Typeface.NORMAL);

    private boolean seen;
    private float degrees;
    private int raw;
    private boolean rawSeen;

    public SteeringGaugeView(Context context) {
        this(context, null);
    }

    public SteeringGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setState(boolean seen, float degrees, int raw, boolean rawSeen) {
        this.seen = seen;
        this.degrees = degrees;
        this.raw = raw;
        this.rawSeen = rawSeen;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float scale = Math.min(w / BASE_W, h / BASE_H);
        float ox = (w - BASE_W * scale) / 2f;
        float oy = (h - BASE_H * scale) / 2f;
        canvas.save();
        canvas.translate(ox, oy);
        canvas.scale(scale, scale);

        // 标题
        text.setTypeface(medium);
        text.setTextSize(10.5f);
        text.setColor(COLOR_MUTED);
        text.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("方向盘角度 / ANGLE", 0f, 11f, text);

        // 大号角度
        String val = seen ? String.format(Locale.US, "%+.1f", degrees) : "--";
        text.setTypeface(bold);
        text.setTextSize(54f);
        text.setColor(COLOR_TEXT);
        canvas.drawText(val, 0f, 64f, text);
        float valW = text.measureText(val);
        text.setTypeface(medium);
        text.setTextSize(19f);
        text.setColor(COLOR_SUB);
        canvas.drawText("°", valW + 2f, 64f, text);

        // 方向盘
        drawWheel(canvas, 247f, 54f, 33f);

        // 滑轨
        float ty = 96f;
        rect.set(0f, ty, BASE_W, ty + 3.5f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_TRACK);
        canvas.drawRoundRect(rect, 1.75f, 1.75f, paint);

        float ratio = Math.max(-1f, Math.min(1f, degrees / 40f));
        float kx = BASE_W / 2f + ratio * 0.42f * BASE_W;
        paint.setColor(0x285AD7EC);
        canvas.drawCircle(kx, ty + 1.75f, 15f, paint);
        paint.setColor(COLOR_CYAN);
        canvas.drawCircle(kx, ty + 1.75f, 9.5f, paint);

        text.setTypeface(medium);
        text.setTextSize(8.5f);
        text.setColor(COLOR_MUTED);
        text.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("L · 左", 0f, 116f, text);
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("右 · R", BASE_W, 116f, text);

        // 脚注
        text.setTypeface(mono);
        text.setTextSize(8f);
        text.setColor(COLOR_MUTED);
        text.setTextAlign(Paint.Align.LEFT);
        String foot;
        if (rawSeen) {
            int max = Cs55Protocol.trackAngleMax();
            foot = String.format(Locale.US, "RAW %d · 中心 %d · 上限 ±%d°", raw, max * 2, max);
        } else {
            foot = "等待 MAIN module code 41（直行 RAW≈80）";
        }
        canvas.drawText(foot, 0f, 136f, text);

        canvas.restore();
    }

    private void drawWheel(Canvas canvas, float cx, float cy, float r) {
        canvas.save();
        canvas.rotate(seen ? degrees : 0f, cx, cy);

        // 外圈
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(8f);
        paint.setColor(COLOR_RIM);
        canvas.drawCircle(cx, cy, r, paint);
        // 顶部高亮弧
        paint.setColor(COLOR_CYAN);
        paint.setStrokeCap(Paint.Cap.ROUND);
        rect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(rect, -123f, 66f, false, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);

        // 三根辐条
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_SPOKE);
        paint.setStrokeWidth(1.2f);
        // 上
        rect.set(cx - 5.5f, cy - r + 2f, cx + 5.5f, cy - 7f);
        canvas.drawRoundRect(rect, 4f, 4f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(COLOR_SPOKE_STROKE);
        canvas.drawRoundRect(rect, 4f, 4f, paint);
        // 左
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_SPOKE);
        rect.set(cx - r + 2f, cy - 4.5f, cx - 7f, cy + 4.5f);
        canvas.drawRoundRect(rect, 4f, 4f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(COLOR_SPOKE_STROKE);
        canvas.drawRoundRect(rect, 4f, 4f, paint);
        // 右
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_SPOKE);
        rect.set(cx + 7f, cy - 4.5f, cx + r - 2f, cy + 4.5f);
        canvas.drawRoundRect(rect, 4f, 4f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(COLOR_SPOKE_STROKE);
        canvas.drawRoundRect(rect, 4f, 4f, paint);

        // 轮毂
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_HUB);
        canvas.drawCircle(cx, cy, 12.5f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f);
        paint.setColor(COLOR_SPOKE_STROKE);
        canvas.drawCircle(cx, cy, 12.5f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_CYAN);
        canvas.drawCircle(cx, cy, 2.2f, paint);

        canvas.restore();
    }
}
