package com.cs55.monitor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * 2019 款长安 CS55 俯视车模，车门状态与四轮胎压直接标注在车模对应位置。
 * 所有坐标基于 560 x 631 的逻辑画布，按 View 实际尺寸等比缩放居中绘制。
 */
public class CarStatusView extends View {
    private static final float BASE_W = 560f;
    private static final float BASE_H = 631f;

    private static final float CAR_X = 124f;
    private static final float CAR_Y = 27f;
    private static final float CAR_W = 312f;
    private static final float CAR_H = 577f;

    // 车门状态：0 前舱盖, 1 左前门, 2 右前门, 3 左后门, 4 右后门, 5 后备箱
    private static final String[] DOOR_LABELS = {"前舱盖", "左前门", "右前门", "左后门", "右后门", "后备箱"};
    private static final int[] DOOR_CODES = {
            Cs55Protocol.U_DOOR_ENGINE,
            Cs55Protocol.U_DOOR_FL,
            Cs55Protocol.U_DOOR_FR,
            Cs55Protocol.U_DOOR_RL,
            Cs55Protocol.U_DOOR_RR,
            Cs55Protocol.U_DOOR_TRUNK
    };
    private static final float[][] DOOR_RECT = {
            // cx, cy, w, h
            {280f, 13f, 112f, 26f},
            {106f, 281f, 98f, 29f},
            {454f, 281f, 98f, 29f},
            {106f, 388f, 98f, 29f},
            {454f, 388f, 98f, 29f},
            {280f, 618f, 112f, 26f}
    };

    // 胎压：左前、右前、左后、右后
    private static final String[] TIRE_LABELS = {"左前", "右前", "左后", "右后"};
    private static final String[] TIRE_POS = {"FL", "FR", "RL", "RR"};
    private static final int[] TIRE_P_CODES = {
            Cs55Protocol.U_TIRE_PRESSURE_FL,
            Cs55Protocol.U_TIRE_PRESSURE_FR,
            Cs55Protocol.U_TIRE_PRESSURE_RL,
            Cs55Protocol.U_TIRE_PRESSURE_RR
    };
    private static final int[] TIRE_T_CODES = {
            Cs55Protocol.U_TIRE_TEMP_FL,
            Cs55Protocol.U_TIRE_TEMP_FR,
            Cs55Protocol.U_TIRE_TEMP_RL,
            Cs55Protocol.U_TIRE_TEMP_RR
    };
    private static final int[] TIRE_A_CODES = {
            Cs55Protocol.U_TIRE_ALARM_FL,
            Cs55Protocol.U_TIRE_ALARM_FR,
            Cs55Protocol.U_TIRE_ALARM_RL,
            Cs55Protocol.U_TIRE_ALARM_RR
    };
    private static final float[][] TIRE_RECT = {
            {0f, 119f, 120f, 70f},
            {440f, 119f, 120f, 70f},
            {0f, 408f, 120f, 70f},
            {440f, 408f, 120f, 70f}
    };

    private static final int COLOR_LINE = 0xFF2C424D;
    private static final int COLOR_TEXT = 0xFFEAF2F5;
    private static final int COLOR_SUB = 0xFF93A6AF;
    private static final int COLOR_MUTED = 0xFF6C808A;
    private static final int COLOR_GREEN = 0xFF6FE3B4;
    private static final int COLOR_RED = 0xFFFF7A70;
    private static final int COLOR_CYAN = 0xFF4EC9DF;
    private static final int COLOR_CARD_BG = 0xF2081014;
    private static final int COLOR_CARD_STROKE = 0xFF1B282F;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface mono = Typeface.create("monospace", Typeface.NORMAL);

    private Bitmap carBitmap;

    private final boolean[] doorSeen = new boolean[6];
    private final boolean[] doorOpen = new boolean[6];

    private final boolean[] tireOk = new boolean[4];
    private final boolean[] tireAlarm = new boolean[4];
    private final int[] tireKpa = new int[4];
    private final int[] tireTemp = new int[4];
    private final boolean[] tempOk = new boolean[4];

    public CarStatusView(Context context) {
        this(context, null);
    }

    public CarStatusView(Context context, AttributeSet attrs) {
        super(context, attrs);
        carBitmap = BitmapFactory.decodeResource(getResources(), R.drawable.car_cs55);
    }

    public void setSnapshot(Cs55Protocol.Snapshot s) {
        for (int i = 0; i < 6; i++) {
            doorSeen[i] = s.seen(DOOR_CODES[i]);
            doorOpen[i] = doorSeen[i] && s.value(DOOR_CODES[i]) != 0;
        }
        for (int i = 0; i < 4; i++) {
            boolean pSeen = s.seen(TIRE_P_CODES[i]) && Cs55Protocol.pressureValid(s.value(TIRE_P_CODES[i]));
            tireOk[i] = pSeen;
            tireKpa[i] = pSeen ? Cs55Protocol.pressureKpa(s.value(TIRE_P_CODES[i])) : 0;
            tempOk[i] = s.seen(TIRE_T_CODES[i]) && Cs55Protocol.tempValid(s.value(TIRE_T_CODES[i]));
            tireTemp[i] = tempOk[i] ? Cs55Protocol.tempCelsius(s.value(TIRE_T_CODES[i])) : 0;
            String alarm = s.seen(TIRE_A_CODES[i]) ? Cs55Protocol.tireAlarmText(s.value(TIRE_A_CODES[i])) : "";
            tireAlarm[i] = !alarm.isEmpty();
        }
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

        if (carBitmap != null) {
            rect.set(CAR_X, CAR_Y, CAR_X + CAR_W, CAR_Y + CAR_H);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(carBitmap, null, rect, paint);
            paint.setFilterBitmap(false);
        }
        drawConnectors(canvas);
        drawTires(canvas);
        drawDoors(canvas);

        canvas.restore();
    }

    private void drawConnectors(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f);
        paint.setColor(COLOR_LINE);
        paint.setStrokeCap(Paint.Cap.BUTT);
        path.reset();
        path.moveTo(124f, 155f);
        path.lineTo(138f, 155f);
        path.lineTo(155f, 217f);
        canvas.drawPath(path, paint);

        path.reset();
        path.moveTo(436f, 155f);
        path.lineTo(422f, 155f);
        path.lineTo(405f, 217f);
        canvas.drawPath(path, paint);

        path.reset();
        path.moveTo(124f, 443f);
        path.lineTo(138f, 443f);
        path.lineTo(155f, 477f);
        canvas.drawPath(path, paint);

        path.reset();
        path.moveTo(436f, 443f);
        path.lineTo(422f, 443f);
        path.lineTo(405f, 477f);
        canvas.drawPath(path, paint);
    }

    private void drawDoors(Canvas canvas) {
        for (int i = 0; i < 6; i++) {
            float cx = DOOR_RECT[i][0];
            float cy = DOOR_RECT[i][1];
            float pw = DOOR_RECT[i][2];
            float ph = DOOR_RECT[i][3];

            boolean seen = doorSeen[i];
            boolean open = doorOpen[i];

            int fill;
            int stroke;
            int labelColor;
            int stateColor;
            String state;
            if (!seen) {
                fill = 0xFF0F1A1F;
                stroke = 0xFF22323A;
                labelColor = COLOR_MUTED;
                stateColor = COLOR_MUTED;
                state = "--";
            } else if (open) {
                fill = 0x26FF7A70;
                stroke = 0x80FF7A70;
                labelColor = 0xFFFFD2CD;
                stateColor = COLOR_RED;
                state = "开";
            } else {
                fill = 0x1A6FE3B4;
                stroke = 0x4A6FE3B4;
                labelColor = 0xFFA7BBC4;
                stateColor = COLOR_GREEN;
                state = "关";
            }

            rect.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawRoundRect(rect, ph / 2f, ph / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(stroke);
            canvas.drawRoundRect(rect, ph / 2f, ph / 2f, paint);

            float labelSize = 11.5f;
            float stateSize = 11.5f;
            text.setTypeface(medium);
            text.setTextSize(labelSize);
            float labelW = text.measureText(DOOR_LABELS[i]);
            text.setTypeface(bold);
            text.setTextSize(stateSize);
            float stateW = text.measureText(state);
            float dotW = 5f;
            float gap1 = 6f;
            float gap2 = 5f;
            float total = labelW + gap1 + dotW + gap2 + stateW;
            float start = cx - total / 2f;

            Paint.FontMetrics fm = text.getFontMetrics();
            float baseline = cy - (fm.ascent + fm.descent) / 2f;

            text.setTypeface(medium);
            text.setTextSize(labelSize);
            text.setColor(labelColor);
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(DOOR_LABELS[i], start, baseline, text);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(stateColor);
            canvas.drawCircle(start + labelW + gap1 + dotW / 2f, cy, 2.7f, paint);

            text.setTypeface(bold);
            text.setTextSize(stateSize);
            text.setColor(stateColor);
            canvas.drawText(state, start + labelW + gap1 + dotW + gap2, baseline, text);
        }
    }

    private void drawTires(Canvas canvas) {
        for (int i = 0; i < 4; i++) {
            float x = TIRE_RECT[i][0];
            float y = TIRE_RECT[i][1];
            float tw = TIRE_RECT[i][2];
            float th = TIRE_RECT[i][3];
            boolean ok = tireOk[i];
            boolean alarm = tireAlarm[i];
            int accent = alarm ? COLOR_RED : COLOR_CYAN;

            rect.set(x, y, x + tw, y + th);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLOR_CARD_BG);
            canvas.drawRoundRect(rect, 13f, 13f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(alarm ? 0x66FF7A70 : COLOR_CARD_STROKE);
            canvas.drawRoundRect(rect, 13f, 13f, paint);

            float left = x + 11f;
            float right = x + tw - 11f;

            // 第一行：位置名 + 英文缩写
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(medium);
            text.setTextSize(10f);
            text.setColor(COLOR_SUB);
            canvas.drawText(TIRE_LABELS[i], left, y + 17f, text);

            text.setTypeface(mono);
            text.setTextSize(9f);
            text.setColor(COLOR_MUTED);
            text.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(TIRE_POS[i], right, y + 17f, text);

            // 第二行：胎压数值 + bar + 温度
            text.setTypeface(bold);
            text.setTextSize(22f);
            Paint.FontMetrics fm = text.getFontMetrics();
            float rowCy = y + 36f;
            float baseline = rowCy - (fm.ascent + fm.descent) / 2f;

            String numStr = ok ? String.format(Locale.US, "%.2f", tireKpa[i] / 100f) : "--";
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(alarm ? COLOR_RED : COLOR_TEXT);
            canvas.drawText(numStr, left, baseline, text);
            float numW = text.measureText(numStr);

            text.setTypeface(medium);
            text.setTextSize(9.5f);
            text.setColor(COLOR_SUB);
            canvas.drawText("bar", left + numW + 4f, baseline, text);

            text.setTypeface(medium);
            text.setTextSize(10.5f);
            text.setColor(COLOR_SUB);
            text.setTextAlign(Paint.Align.RIGHT);
            String tempStr = tempOk[i] ? (tireTemp[i] + "℃") : "--";
            canvas.drawText(tempStr, right, baseline, text);

            // 胎压条
            float barLeft = left;
            float barRight = right;
            float barTop = y + 54f;
            rect.set(barLeft, barTop, barRight, barTop + 3f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x14FFFFFF);
            canvas.drawRoundRect(rect, 1.5f, 1.5f, paint);
            if (ok) {
                float bar = tireKpa[i] / 100f;
                float frac = (bar - 1.8f) / 0.9f * 0.85f + 0.12f;
                frac = Math.max(0.08f, Math.min(1f, frac));
                rect.set(barLeft, barTop, barLeft + (barRight - barLeft) * frac, barTop + 3f);
                paint.setColor(accent);
                canvas.drawRoundRect(rect, 1.5f, 1.5f, paint);
            }
        }
    }
}
