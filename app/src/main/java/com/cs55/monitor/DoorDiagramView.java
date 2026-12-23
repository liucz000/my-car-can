package com.cs55.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

/**
 * 车身俯视图 + 六区域车门状态块。
 */
public class DoorDiagramView extends View {
    private static final String[] LABELS = {"前盖", "左前门", "左后门", "右前门", "右后门", "后备箱"};
    private static final int[] CODES = {
            Cs55Protocol.U_DOOR_ENGINE,
            Cs55Protocol.U_DOOR_FL,
            Cs55Protocol.U_DOOR_RL,
            Cs55Protocol.U_DOOR_FR,
            Cs55Protocol.U_DOOR_RR,
            Cs55Protocol.U_DOOR_TRUNK
    };

    private static final int COLOR_OPEN = 0xFFFF5D5D;
    private static final int COLOR_CLOSED = 0xFF5BE49B;
    private static final int COLOR_UNKNOWN = 0xFF546773;
    private static final int COLOR_PANEL = 0xFF0B1218;
    private static final int COLOR_PANEL_STROKE = 0xFF1A2A33;
    private static final int COLOR_TEXT = 0xFFEAF4F7;
    private static final int COLOR_MUTED = 0xFF8096A3;

    private final boolean[] seen = new boolean[6];
    private final boolean[] open = new boolean[6];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface labelType = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface valueType = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    public DoorDiagramView(Context context) {
        this(context, null);
    }

    public DoorDiagramView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setSnapshot(Cs55Protocol.Snapshot snapshot) {
        for (int i = 0; i < 6; i++) {
            seen[i] = snapshot.seen(CODES[i]);
            open[i] = seen[i] && snapshot.value(CODES[i]) != 0;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        float gap = dp(8);
        float side = w * 0.29f;
        float rowHeight = (h - gap * 2) / 3f;

        // 左列：前盖 / 左前 / 左后
        drawBlock(canvas, new RectF(0, 0, side, rowHeight), 0);
        drawBlock(canvas, new RectF(0, rowHeight + gap, side, rowHeight * 2 + gap), 1);
        drawBlock(canvas, new RectF(0, (rowHeight + gap) * 2, side, h), 2);

        // 右列：右前 / 右后 / 后备箱
        float rightLeft = w - side;
        drawBlock(canvas, new RectF(rightLeft, 0, w, rowHeight), 3);
        drawBlock(canvas, new RectF(rightLeft, rowHeight + gap, w, rowHeight * 2 + gap), 4);
        drawBlock(canvas, new RectF(rightLeft, (rowHeight + gap) * 2, w, h), 5);

        // 中间车辆俯视图
        float centerLeft = side + gap;
        float centerRight = rightLeft - gap;
        float centerWidth = centerRight - centerLeft;
        if (centerWidth > dp(40)) {
            drawCar(canvas, new RectF(centerLeft, 0, centerRight, h));
        }
    }

    private void drawBlock(Canvas canvas, RectF bounds, int index) {
        boolean isSeen = seen[index];
        boolean isOpen = open[index];
        int stateColor = !isSeen ? COLOR_UNKNOWN : (isOpen ? COLOR_OPEN : COLOR_CLOSED);
        String stateText = !isSeen ? "--" : (isOpen ? "开" : "关");

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_PANEL);
        rect.set(bounds);
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(isOpen && isSeen ? 0x66FF5D5D : COLOR_PANEL_STROKE);
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);

        // 左侧状态条
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(stateColor);
        rect.set(bounds.left + dp(1), bounds.top + dp(10),
                bounds.left + dp(4), bounds.bottom - dp(10));
        canvas.drawRoundRect(rect, dp(2), dp(2), paint);

        float textLeft = bounds.left + dp(12);
        paint.setTypeface(labelType);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(sp(11));
        paint.setColor(COLOR_MUTED);
        canvas.drawText(LABELS[index], textLeft, bounds.top + sp(17), paint);

        paint.setTypeface(valueType);
        paint.setTextSize(sp(20));
        paint.setColor(stateColor);
        canvas.drawText(stateText, textLeft, bounds.bottom - sp(10), paint);
    }

    private void drawCar(Canvas canvas, RectF area) {
        float cx = area.centerX();
        float carWidth = Math.min(area.width() * 0.62f, dp(96));
        if (carWidth < dp(34)) {
            carWidth = area.width() * 0.72f;
        }
        float carLeft = cx - carWidth / 2f;
        float carRight = cx + carWidth / 2f;
        float carTop = area.top + dp(8);
        float carBottom = area.bottom - dp(8);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF0C161D);
        rect.set(carLeft, carTop, carRight, carBottom);
        canvas.drawRoundRect(rect, carWidth * 0.32f, carWidth * 0.32f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(0xFF2B4350);
        canvas.drawRoundRect(rect, carWidth * 0.32f, carWidth * 0.32f, paint);

        // 车头 / 车尾 / 四门色块
        float zoneTop = carTop + (carBottom - carTop) * 0.04f;
        float zoneBottom = carBottom - (carBottom - carTop) * 0.04f;
        drawZone(canvas, new RectF(carLeft + carWidth * 0.16f, zoneTop,
                carRight - carWidth * 0.16f, carTop + (carBottom - carTop) * 0.18f), 0);
        drawZone(canvas, new RectF(carLeft + carWidth * 0.16f, carBottom - (carBottom - carTop) * 0.18f,
                carRight - carWidth * 0.16f, zoneBottom), 5);

        float doorTop = carTop + (carBottom - carTop) * 0.25f;
        float doorMid = carTop + (carBottom - carTop) * 0.50f;
        float doorBottom = carTop + (carBottom - carTop) * 0.74f;
        drawZone(canvas, new RectF(carLeft, doorTop, carLeft + carWidth * 0.10f, doorMid - dp(2)), 1);
        drawZone(canvas, new RectF(carLeft, doorMid + dp(2), carLeft + carWidth * 0.10f, doorBottom), 2);
        drawZone(canvas, new RectF(carRight - carWidth * 0.10f, doorTop, carRight, doorMid - dp(2)), 3);
        drawZone(canvas, new RectF(carRight - carWidth * 0.10f, doorMid + dp(2), carRight, doorBottom), 4);

        // 挡风玻璃 / 车顶
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF13222B);
        path.reset();
        path.moveTo(carLeft + carWidth * 0.18f, carTop + (carBottom - carTop) * 0.19f);
        path.lineTo(carRight - carWidth * 0.18f, carTop + (carBottom - carTop) * 0.19f);
        path.lineTo(carRight - carWidth * 0.28f, carTop + (carBottom - carTop) * 0.32f);
        path.lineTo(carLeft + carWidth * 0.28f, carTop + (carBottom - carTop) * 0.32f);
        path.close();
        canvas.drawPath(path, paint);

        rect.set(carLeft + carWidth * 0.16f, carTop + (carBottom - carTop) * 0.34f,
                carRight - carWidth * 0.16f, carTop + (carBottom - carTop) * 0.68f);
        canvas.drawRoundRect(rect, dp(8), dp(8), paint);

        // 车轮
        paint.setColor(0xFF1A2A33);
        float wheelW = carWidth * 0.10f;
        float wheelH = (carBottom - carTop) * 0.14f;
        rect.set(carLeft - wheelW * 0.4f, carTop + (carBottom - carTop) * 0.18f,
                carLeft + wheelW * 0.6f, carTop + (carBottom - carTop) * 0.18f + wheelH);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        rect.set(carRight - wheelW * 0.6f, carTop + (carBottom - carTop) * 0.18f,
                carRight + wheelW * 0.4f, carTop + (carBottom - carTop) * 0.18f + wheelH);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        rect.set(carLeft - wheelW * 0.4f, carBottom - (carBottom - carTop) * 0.18f - wheelH,
                carLeft + wheelW * 0.6f, carBottom - (carBottom - carTop) * 0.18f);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        rect.set(carRight - wheelW * 0.6f, carBottom - (carBottom - carTop) * 0.18f - wheelH,
                carRight + wheelW * 0.4f, carBottom - (carBottom - carTop) * 0.18f);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);

        paint.setTypeface(valueType);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(sp(11));
        paint.setColor(0xCC8096A3);
        canvas.drawText("CS55", cx, area.centerY() + sp(4), paint);
    }

    private void drawZone(Canvas canvas, RectF zone, int index) {
        paint.setStyle(Paint.Style.FILL);
        if (!seen[index]) {
            paint.setColor(0xFF16242C);
        } else if (open[index]) {
            paint.setColor(0xCCFF5D5D);
        } else {
            paint.setColor(0xFF315A66);
        }
        canvas.drawRoundRect(zone, dp(3), dp(3), paint);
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
