package com.cs55.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import java.util.Locale;

/**
 * 四轮卡片 + 中央车辆俯视图，展示胎压、胎温与报警。
 */
public class TireDiagramView extends View {
    private static final String[] LABELS = {"左前 / FL", "右前 / FR", "左后 / RL", "右后 / RR"};
    private static final int[] PRESSURE_CODES = {
            Cs55Protocol.U_TIRE_PRESSURE_FL,
            Cs55Protocol.U_TIRE_PRESSURE_FR,
            Cs55Protocol.U_TIRE_PRESSURE_RL,
            Cs55Protocol.U_TIRE_PRESSURE_RR
    };
    private static final int[] TEMP_CODES = {
            Cs55Protocol.U_TIRE_TEMP_FL,
            Cs55Protocol.U_TIRE_TEMP_FR,
            Cs55Protocol.U_TIRE_TEMP_RL,
            Cs55Protocol.U_TIRE_TEMP_RR
    };
    private static final int[] ALARM_CODES = {
            Cs55Protocol.U_TIRE_ALARM_FL,
            Cs55Protocol.U_TIRE_ALARM_FR,
            Cs55Protocol.U_TIRE_ALARM_RL,
            Cs55Protocol.U_TIRE_ALARM_RR
    };

    private static final int COLOR_CYAN = 0xFF4CE0E6;
    private static final int COLOR_RED = 0xFFFF5D5D;
    private static final int COLOR_TEXT = 0xFFEAF4F7;
    private static final int COLOR_MUTED = 0xFF8096A3;
    private static final int COLOR_PANEL = 0xFF0B141A;
    private static final int COLOR_STROKE = 0xFF1D2E38;

    private final boolean[] pressureSeen = new boolean[4];
    private final boolean[] tempSeen = new boolean[4];
    private final boolean[] alarmSeen = new boolean[4];
    private final int[] pressure = new int[4];
    private final int[] temp = new int[4];
    private final int[] alarm = new int[4];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface labelType = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface numberType = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final RectF rect = new RectF();

    public TireDiagramView(Context context) {
        this(context, null);
    }

    public TireDiagramView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setSnapshot(Cs55Protocol.Snapshot snapshot) {
        for (int i = 0; i < 4; i++) {
            pressureSeen[i] = snapshot.seen(PRESSURE_CODES[i]);
            tempSeen[i] = snapshot.seen(TEMP_CODES[i]);
            alarmSeen[i] = snapshot.seen(ALARM_CODES[i]);
            pressure[i] = snapshot.value(PRESSURE_CODES[i]);
            temp[i] = snapshot.value(TEMP_CODES[i]);
            alarm[i] = snapshot.value(ALARM_CODES[i]);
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
        float cardWidth = w * 0.325f;
        float cardHeight = (h - gap) / 2f;
        float rightLeft = w - cardWidth;

        drawCard(canvas, new RectF(0, 0, cardWidth, cardHeight), 0);
        drawCard(canvas, new RectF(rightLeft, 0, w, cardHeight), 1);
        drawCard(canvas, new RectF(0, cardHeight + gap, cardWidth, h), 2);
        drawCard(canvas, new RectF(rightLeft, cardHeight + gap, w, h), 3);

        float centerLeft = cardWidth + gap;
        float centerRight = rightLeft - gap;
        if (centerRight - centerLeft > dp(30)) {
            drawCar(canvas, new RectF(centerLeft, 0, centerRight, h));
        }
    }

    private void drawCard(Canvas canvas, RectF bounds, int index) {
        boolean hasPressure = pressureSeen[index] && Cs55Protocol.pressureValid(pressure[index]);
        boolean hasTemp = tempSeen[index] && Cs55Protocol.tempValid(temp[index]);
        boolean hasAlarm = alarmSeen[index] && alarm[index] != 0;
        String alarmText = hasAlarm ? Cs55Protocol.tireAlarmText(alarm[index]) : "";

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(COLOR_PANEL);
        rect.set(bounds);
        canvas.drawRoundRect(rect, dp(12), dp(12), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(hasAlarm ? 0xAAFF5D5D : COLOR_STROKE);
        canvas.drawRoundRect(rect, dp(12), dp(12), paint);

        canvas.save();
        canvas.clipRect(bounds);

        float left = bounds.left + dp(12);
        float right = bounds.right - dp(12);

        paint.setTypeface(labelType);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(sp(10.5f));
        paint.setColor(COLOR_MUTED);
        canvas.drawText(LABELS[index], left, bounds.top + sp(19), paint);

        String pressureText = hasPressure
                ? String.format(Locale.US, "%.2f", Cs55Protocol.pressureKpa(pressure[index]) / 100.0f)
                : "--";
        paint.setTypeface(numberType);
        paint.setTextSize(sp(27));
        paint.setColor(hasPressure ? COLOR_TEXT : COLOR_MUTED);
        float pressureBaseline = bounds.top + cardHeight(bounds) * 0.60f;
        canvas.drawText(pressureText, left, pressureBaseline, paint);

        float pressureWidth = paint.measureText(pressureText);
        paint.setTypeface(labelType);
        paint.setTextSize(sp(10.5f));
        paint.setColor(COLOR_CYAN);
        canvas.drawText("bar", left + pressureWidth + dp(5), pressureBaseline, paint);

        String subline;
        if (hasPressure && hasTemp) {
            subline = String.format(Locale.US, "%d kPa · %d℃",
                    Cs55Protocol.pressureKpa(pressure[index]),
                    Cs55Protocol.tempCelsius(temp[index]));
        } else if (hasPressure) {
            subline = String.format(Locale.US, "%d kPa · 胎温 --",
                    Cs55Protocol.pressureKpa(pressure[index]));
        } else if (hasTemp) {
            subline = String.format(Locale.US, "胎压 -- · %d℃",
                    Cs55Protocol.tempCelsius(temp[index]));
        } else {
            subline = "无数据";
        }
        paint.setTypeface(labelType);
        paint.setTextSize(sp(10.5f));
        paint.setColor(COLOR_MUTED);
        canvas.drawText(subline, left, bounds.top + cardHeight(bounds) * 0.81f, paint);

        if (!alarmText.isEmpty()) {
            paint.setColor(COLOR_RED);
            paint.setTextSize(sp(9.5f));
            canvas.drawText(alarmText, left, bounds.bottom - sp(9), paint);
        } else if (hasPressure) {
            paint.setColor(0xFF4E6875);
            paint.setTextSize(sp(9.5f));
            canvas.drawText("TPMS OK", left, bounds.bottom - sp(9), paint);
        }

        canvas.restore();
    }

    private float cardHeight(RectF bounds) {
        return bounds.height();
    }

    private void drawCar(Canvas canvas, RectF area) {
        float cx = area.centerX();
        float carWidth = Math.min(area.width() * 0.62f, dp(82));
        if (carWidth < dp(26)) {
            carWidth = area.width() * 0.72f;
        }
        float carLeft = cx - carWidth / 2f;
        float carRight = cx + carWidth / 2f;
        float carTop = area.top + dp(34);
        float carBottom = area.bottom - dp(34);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF0C161D);
        rect.set(carLeft, carTop, carRight, carBottom);
        canvas.drawRoundRect(rect, carWidth * 0.3f, carWidth * 0.3f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(0xFF2B4350);
        canvas.drawRoundRect(rect, carWidth * 0.3f, carWidth * 0.3f, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF15262F);
        rect.set(carLeft + carWidth * 0.18f, carTop + (carBottom - carTop) * 0.18f,
                carRight - carWidth * 0.18f, carTop + (carBottom - carTop) * 0.34f);
        canvas.drawRoundRect(rect, dp(4), dp(4), paint);

        rect.set(carLeft + carWidth * 0.16f, carTop + (carBottom - carTop) * 0.38f,
                carRight - carWidth * 0.16f, carTop + (carBottom - carTop) * 0.70f);
        canvas.drawRoundRect(rect, dp(8), dp(8), paint);

        paint.setColor(0xFF22343E);
        float wheelW = carWidth * 0.10f;
        float wheelH = (carBottom - carTop) * 0.14f;
        rect.set(carLeft - wheelW * 0.3f, carTop + (carBottom - carTop) * 0.20f,
                carLeft + wheelW * 0.7f, carTop + (carBottom - carTop) * 0.20f + wheelH);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        rect.set(carRight - wheelW * 0.7f, carTop + (carBottom - carTop) * 0.20f,
                carRight + wheelW * 0.3f, carTop + (carBottom - carTop) * 0.20f + wheelH);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        rect.set(carLeft - wheelW * 0.3f, carBottom - (carBottom - carTop) * 0.20f - wheelH,
                carLeft + wheelW * 0.7f, carBottom - (carBottom - carTop) * 0.20f);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
        rect.set(carRight - wheelW * 0.7f, carBottom - (carBottom - carTop) * 0.20f - wheelH,
                carRight + wheelW * 0.3f, carBottom - (carBottom - carTop) * 0.20f);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);

        paint.setTypeface(numberType);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(sp(10));
        paint.setColor(0xCC8096A3);
        canvas.drawText("CS55", cx, area.centerY() + sp(4), paint);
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
