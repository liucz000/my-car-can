package com.cs55.monitor.push;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 企业微信卡片占位符取值（移植自 CarTripNotifier 的 notify/Notify.kt Cards）。
 * 不再包含 电压 / 水温 / 转速 等车机协议读不到的数据。
 */
public final class PushCards {

    private PushCards() {
    }

    public static String formatTime(long wallClock) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date(wallClock));
    }

    /** 立即推送：当前位置卡片。 */
    public static Map<String, String> locationValues(AddressInfo address, LocationFix fix, long wallClock) {
        String addr = addressText(address);
        String time = formatTime(wallClock);
        StringBuilder desc = new StringBuilder();
        desc.append("时间：").append(time).append('\n').append("位置：").append(addr);
        if (fix != null) {
            desc.append('\n').append(String.format(Locale.US, "坐标：%.6f, %.6f（±%.0fm）",
                    fix.lat, fix.lon, fix.accuracyM));
        }
        Map<String, String> m = baseValues(address, time);
        m.put("标题", "CS55 当前位置");
        m.put("描述", desc.toString());
        m.put("距离", "--");
        m.put("时长", "--");
        m.put("行程号", "--");
        if (fix != null) {
            m.put("坐标", String.format(Locale.US, "%.6f, %.6f", fix.lat, fix.lon));
            m.put("精度", String.format(Locale.US, "±%.0fm", fix.accuracyM));
        }
        return m;
    }

    /** 行程开始卡片。 */
    public static Map<String, String> startValues(String tripId, AddressInfo address, long wallClock) {
        String addr = addressText(address);
        String time = formatTime(wallClock);
        Map<String, String> m = baseValues(address, time);
        m.put("标题", "车辆出发");
        m.put("描述", "出发时间：" + time + "\n位置：" + addr);
        m.put("距离", "0.0 km");
        m.put("时长", "0 秒");
        m.put("行程号", shortTripId(tripId));
        return m;
    }

    /** 行程结束卡片。 */
    public static Map<String, String> stopValues(String tripId, AddressInfo address,
                                                 double distanceKm, long durationSec, long wallClock) {
        String addr = addressText(address);
        String time = formatTime(wallClock);
        String distance = String.format(Locale.CHINA, "%.1f km", distanceKm);
        String duration = formatDuration(durationSec);
        Map<String, String> m = baseValues(address, time);
        m.put("标题", "车辆停车");
        m.put("描述", "停车时间：" + time + "\n位置：" + addr + "\n里程：" + distance + "｜时长：" + duration);
        m.put("距离", distance);
        m.put("时长", duration);
        m.put("行程号", shortTripId(tripId));
        return m;
    }

    private static Map<String, String> baseValues(AddressInfo a, String time) {
        Map<String, String> m = new HashMap<>();
        m.put("地址", addressText(a));
        m.put("道路", a != null && a.street != null ? a.street : "--");
        m.put("下条道路", a != null ? (a.nextRoad != null ? a.nextRoad
                : (a.street != null ? a.street : "--")) : "--");
        m.put("poi", a != null && a.poi != null ? a.poi : "--");
        m.put("时间", time);
        m.put("链接", "");
        m.put("图片", "");
        return m;
    }

    public static String addressText(AddressInfo a) {
        if (a == null) {
            return "--";
        }
        return a.fullText();
    }

    private static String shortTripId(String tripId) {
        if (tripId == null) {
            return "--";
        }
        return tripId.length() > 8 ? tripId.substring(0, 8) : tripId;
    }

    private static String formatDuration(long sec) {
        long m = sec / 60;
        long s = sec % 60;
        if (m > 0) {
            return m + " 分 " + s + " 秒";
        }
        return s + " 秒";
    }
}