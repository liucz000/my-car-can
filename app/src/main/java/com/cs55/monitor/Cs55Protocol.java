package com.cs55.monitor;

import java.util.Locale;

/**
 * 长安 18 款 CS55 / RZ-ChAn04 / RZC 439 与 452_H 协议定义。
 *
 * 数据来源：com.syu.canbus 中 Callback_0439_RZC_Changan_CX70。
 * 该 Callback 注册 0..213，update() 直接把 ints[0] 放入数据数组。
 */
public final class Cs55Protocol {
    private Cs55Protocol() {
    }

    public static final int U_CANBUS_ID = 1000;
    public static final int MAX_CODE = 214;

    public static final int CANBUS_ID_RZC_439 = 7406007;   // CAR_439_RZC_ChangAn_18CS55
    public static final int CANBUS_ID_RZC_452_H = 3932612; // CAR_452_RZC_ChangAn_18CS55_H

    // 车门：0=发动机盖，1=左前，2=右前，3=左后，4=右后，5=后备箱
    public static final int U_DOOR_ENGINE = 0;
    public static final int U_DOOR_FL = 1;
    public static final int U_DOOR_FR = 2;
    public static final int U_DOOR_RL = 3;
    public static final int U_DOOR_RR = 4;
    public static final int U_DOOR_TRUNK = 5;

    // 油耗 / 里程
    public static final int U_OPTIMAL_OIL_EXPEND = 98;
    public static final int U_CUR_OIL_EXPEND = 99;
    public static final int U_DRIVING_MILEAGE = 100;
    public static final int U_CUR_TRIP_OIL_EXPEND = 101;

    // 胎压 / 胎温 / 报警
    public static final int U_TIRE_PRESSURE_FL = 102;
    public static final int U_TIRE_PRESSURE_FR = 103;
    public static final int U_TIRE_PRESSURE_RL = 104;
    public static final int U_TIRE_PRESSURE_RR = 105;
    public static final int U_TIRE_TEMP_FL = 106;
    public static final int U_TIRE_TEMP_FR = 107;
    public static final int U_TIRE_TEMP_RL = 108;
    public static final int U_TIRE_TEMP_RR = 109;
    public static final int U_TIRE_ALARM_FL = 110;
    public static final int U_TIRE_ALARM_FR = 111;
    public static final int U_TIRE_ALARM_RL = 112;
    public static final int U_TIRE_ALARM_RR = 113;

    /*
     * 以下三项在 Callback_0439_RZC_Changan_CX70 中没有定义，原车机 UI 也没有读取入口：
     *   - 转速
     *   - 水温
     *   - 涡轮压力
     * 先以 -1 表示“协议未提供”。如果后续通过原车 CAN/OBD 或新协议确认了 updateCode，
     * 直接把对应值改成真实 code，并在 REGISTER_CODES 中加入该 code，UI 会自动显示。
     */
    public static final int U_RPM = -1;
    public static final int U_WATER_TEMP = -1;
    public static final int U_TURBO_PRESSURE = -1;

    // 0439 协议的原 UI 未展示 99/101 的油耗换算，这里暂按 0.1 L/100km 估算。
    // 实车与仪表对比后：若原始值已是 L/100km，把系数改为 1.0f。
    public static final float OIL_SCALE_L_PER_100KM = 0.1f;

    public static boolean isSupportedCanbusId(int canbusId) {
        return canbusId == CANBUS_ID_RZC_439 || canbusId == CANBUS_ID_RZC_452_H;
    }

    public static boolean pressureValid(int raw) {
        return raw > 0 && raw != 255;
    }

    public static int pressureKpa(int raw) {
        return Math.max(0, (int) (raw * 1.428f - 10.0f));
    }

    public static boolean tempValid(int raw) {
        return raw != 255;
    }

    public static int tempCelsius(int raw) {
        return raw - 40;
    }

    public static String doorText(boolean seen, int value) {
        if (!seen) {
            return "--";
        }
        return value != 0 ? "开" : "关";
    }

    public static String tireAlarmText(int system) {
        if (system == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if ((system & 8) == 8) {
            sb.append("胎温过高 ");
        }
        if ((system & 128) != 0) {
            sb.append("传感器故障 ");
        } else if ((system & 64) != 0) {
            sb.append("传感器电量低 ");
        } else if ((system & 32) != 0) {
            sb.append("传感器丢失 ");
        }
        if ((system & 16) != 0) {
            sb.append("快速漏气 ");
        }
        int pressureAlarm = system & 7;
        if (pressureAlarm == 4) {
            sb.append("压力报警(4) ");
        } else if (pressureAlarm == 2) {
            sb.append("压力报警(2) ");
        } else if (pressureAlarm == 1) {
            sb.append("压力报警(1) ");
        }
        return sb.toString().trim();
    }

    public static String formatTire(Snapshot s, String label, int pressureCode, int tempCode, int alarmCode) {
        String pressure;
        if (!s.seen(pressureCode) || !pressureValid(s.value(pressureCode))) {
            pressure = "胎压 --";
        } else {
            int kpa = pressureKpa(s.value(pressureCode));
            pressure = String.format(Locale.US, "%.2f bar / %d kPa", kpa / 100.0f, kpa);
        }

        String temp;
        if (!s.seen(tempCode) || !tempValid(s.value(tempCode))) {
            temp = "胎温 --";
        } else {
            temp = String.format(Locale.US, "%d℃", tempCelsius(s.value(tempCode)));
        }

        String alarm = "";
        if (s.seen(alarmCode)) {
            String text = tireAlarmText(s.value(alarmCode));
            if (!text.isEmpty()) {
                alarm = "  [" + text + "]";
            }
        }
        return label + ": " + pressure + "   " + temp + alarm;
    }

    public static String formatOil(boolean seen, int raw) {
        if (!seen) {
            return "--";
        }
        float value = raw * OIL_SCALE_L_PER_100KM;
        return String.format(Locale.US, "%.1f L/100km（原始值 %d，待实车校准）", value, raw);
    }

    public static String oilValueText(boolean seen, int raw) {
        if (!seen) {
            return "--";
        }
        return String.format(Locale.US, "%.1f", raw * OIL_SCALE_L_PER_100KM);
    }

    public static String oilRawText(boolean seen, int raw) {
        if (!seen) {
            return "等待数据";
        }
        return String.format(Locale.US, "RAW %d · 待实车校准", raw);
    }

    public static String formatMileage(boolean seen, int raw) {
        if (!seen) {
            return "--";
        }
        return raw + " km";
    }

    public static String mileageValueText(boolean seen, int raw) {
        if (!seen) {
            return "--";
        }
        return String.valueOf(raw);
    }

    public static String formatUnsupported(Snapshot s, int code, String unit) {
        if (code < 0) {
            return "—（0439 协议未提供此数据码）";
        }
        if (!s.seen(code)) {
            return "--";
        }
        return s.value(code) + " " + unit;
    }

    public static final class Snapshot {
        public final int canbusId;
        public final int[] values;
        public final boolean[] seen;
        public final int lastCode;
        public final long lastUpdateMs;

        public Snapshot(int canbusId, int[] values, boolean[] seen, int lastCode, long lastUpdateMs) {
            this.canbusId = canbusId;
            this.values = values;
            this.seen = seen;
            this.lastCode = lastCode;
            this.lastUpdateMs = lastUpdateMs;
        }

        public int value(int code) {
            return code >= 0 && code < values.length ? values[code] : 0;
        }

        public boolean seen(int code) {
            return code >= 0 && code < seen.length && seen[code];
        }
    }
}
