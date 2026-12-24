package com.cs55.monitor;

import java.lang.reflect.Method;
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

    // MainServer module 0 的 updateCode：方向盘原始角度（DataMain.sSteerAngle）
    public static final int MAIN_CODE_STEERING = 41;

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
    // 油量：0439 回调与日志都没有油量/剩余油量数据码，先保留可配置槽位。
    // 后续通过 OBD PID 2F 或原始 CAN 拿到数据后，把这里改成对应 code 即可点亮。
    public static final int U_FUEL_LEVEL = -1;

    // 0439 协议的原 UI 未展示 99/101 的油耗换算，这里暂按 0.1 L/100km 估算。
    // 实车与仪表对比后：若原始值已是 L/100km，把系数改为 1.0f。
    public static final float OIL_SCALE_L_PER_100KM = 0.1f;

    public static boolean isSupportedCanbusId(int canbusId) {
        return canbusId == CANBUS_ID_RZC_439 || canbusId == CANBUS_ID_RZC_452_H;
    }

    /**
     * 调试模式使用的 code 中文标签，未知 code 返回空字符串。
     */
    public static String debugLabel(int code) {
        switch (code) {
            case U_CANBUS_ID: return "canbusId 车型协议 ID";
            case U_DOOR_ENGINE: return "发动机盖";
            case U_DOOR_FL: return "左前门";
            case U_DOOR_FR: return "右前门";
            case U_DOOR_RL: return "左后门";
            case U_DOOR_RR: return "右后门";
            case U_DOOR_TRUNK: return "后备箱";
            case U_OPTIMAL_OIL_EXPEND: return "理论最优油耗/模式";
            case U_CUR_OIL_EXPEND: return "瞬时油耗";
            case U_DRIVING_MILEAGE: return "行车里程 (raw×0.1km)";
            case U_CUR_TRIP_OIL_EXPEND: return "单程油耗";
            case U_TIRE_PRESSURE_FL: return "左前胎压";
            case U_TIRE_PRESSURE_FR: return "右前胎压";
            case U_TIRE_PRESSURE_RL: return "左后胎压";
            case U_TIRE_PRESSURE_RR: return "右后胎压";
            case U_TIRE_TEMP_FL: return "左前胎温";
            case U_TIRE_TEMP_FR: return "右前胎温";
            case U_TIRE_TEMP_RL: return "左后胎温";
            case U_TIRE_TEMP_RR: return "右后胎温";
            case U_TIRE_ALARM_FL: return "左前胎压报警";
            case U_TIRE_ALARM_FR: return "右前胎压报警";
            case U_TIRE_ALARM_RL: return "左后胎压报警";
            case U_TIRE_ALARM_RR: return "右后胎压报警";
            case 114: return "右转向摄像头";
            case 115: return "后视镜折叠";
            case 116: return "恢复车辆设置";
            case 117: return "倒车雨刷辅助";
            case 118: return "遥控解锁";
            case 119: return "行车自动落锁";
            case 120: return "熄火自动落锁";
            case 121: return "关窗/关顶窗";
            case 122: return "自动空调";
            case 123: return "开窗通风";
            case 124: return "空调自动干燥";
            case 125: return "前灯延时";
            case 126: return "一键转向次数";
            case 127: return "胎压复位";
            case 128: return "冰雪音量";
            case 129: return "提示音量";
            case 130: return "报警音量";
            case 131: return "部分自动解锁";
            case 132: return "空调自动清洁";
            case 133: return "车窗延时";
            case 134: return "车窗灯光";
            case 135: return "遥控车窗";
            case 136: return "喇叭音效模式";
            case 137: return "解锁反馈模式";
            case 139: return "日间行车灯";
            case 140: return "氛围灯开关";
            case 141: return "自动远光";
            case 154: return "氛围灯亮度";
            case 165: return "氛围灯颜色";
            case 168: return "驾驶模式记忆";
            case 169: return "氛围灯自动";
            case 170: return "氛围灯自动类型";
            case 171: return "仪表蜂鸣音量";
            case 172: return "仪表主题";
            default: return "";
        }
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
        // 实车确认：code 100 原始值单位为 0.1 km，27 -> 2.7 km。
        return String.format(Locale.US, "%.1f km", raw / 10.0f);
    }

    public static String mileageValueText(boolean seen, int raw) {
        if (!seen) {
            return "--";
        }
        return String.format(Locale.US, "%.1f", raw / 10.0f);
    }

    /**
     * MainServer 使用 persist.fyt.track_angle_max（默认 40°）做轨迹角度上限，
     * module 0 的 code 41 是原始字节：直行中心为 max*2，范围 0..max*4。
     * 角度 = (raw - max*2) / 2，单位为度；直行时 RAW≈80（默认 max=40）。
     */
    public static float steeringDegrees(int raw) {
        int max = readTrackAngleMax();
        int center = max * 2;
        return (raw - center) / 2.0f;
    }

    public static String steeringAngleValueText(boolean seen, int raw) {
        if (!seen) {
            return "--";
        }
        return String.format(Locale.US, "%+.1f", steeringDegrees(raw));
    }

    public static String steeringRawText(boolean seen, int raw) {
        int max = readTrackAngleMax();
        if (!seen) {
            return "等待 MAIN module code 41（直行 RAW≈" + (max * 2) + "）";
        }
        return String.format(Locale.US, "RAW %d · 中心 %d · 上限 ±%d°",
                raw, max * 2, max);
    }

    private static int readTrackAngleMax() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method getInt = sp.getMethod("getInt", String.class, int.class);
            int value = (Integer) getInt.invoke(null, "persist.fyt.track_angle_max", 40);
            if (value > 0 && value <= 180) {
                return value;
            }
        } catch (Throwable ignored) {
        }
        return 40;
    }

    public static String fuelLevelValueText(Snapshot s) {
        if (U_FUEL_LEVEL < 0 || !s.seen(U_FUEL_LEVEL)) {
            return "--";
        }
        return String.valueOf(s.value(U_FUEL_LEVEL));
    }

    public static String fuelLevelRawText(Snapshot s) {
        if (U_FUEL_LEVEL < 0) {
            return "0439 未上报油量 · 需 OBD/CAN";
        }
        if (!s.seen(U_FUEL_LEVEL)) {
            return "等待油量数据";
        }
        return "RAW " + s.value(U_FUEL_LEVEL) + " · 待实车校准";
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
        public final int steeringRaw;
        public final boolean steeringSeen;
        public final long steeringUpdateMs;

        public Snapshot(int canbusId, int[] values, boolean[] seen, int lastCode, long lastUpdateMs,
                        int steeringRaw, boolean steeringSeen, long steeringUpdateMs) {
            this.canbusId = canbusId;
            this.values = values;
            this.seen = seen;
            this.lastCode = lastCode;
            this.lastUpdateMs = lastUpdateMs;
            this.steeringRaw = steeringRaw;
            this.steeringSeen = steeringSeen;
            this.steeringUpdateMs = steeringUpdateMs;
        }

        public int value(int code) {
            return code >= 0 && code < values.length ? values[code] : 0;
        }

        public boolean seen(int code) {
            return code >= 0 && code < seen.length && seen[code];
        }
    }
}
