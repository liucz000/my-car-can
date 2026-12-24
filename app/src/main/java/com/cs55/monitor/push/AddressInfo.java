package com.cs55.monitor.push;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析出来的地址。字段可为空，但"未知"和"没查到"通过 source 区分。
 * 移植自 CarTripNotifier 的 core/Models.kt Address。
 */
public final class AddressInfo {

    public final String province;
    public final String city;
    public final String district;
    public final String township;
    public final String street;
    public final String streetNumber;
    public final String poi;
    public final String nextRoad;
    public final String formatted;
    public final String source;
    public final long resolvedAtWallClock;
    public final LocationFix basedOn;

    public AddressInfo(String province, String city, String district, String township,
                       String street, String streetNumber, String poi, String nextRoad,
                       String formatted, String source, long resolvedAtWallClock,
                       LocationFix basedOn) {
        this.province = province;
        this.city = city;
        this.district = district;
        this.township = township;
        this.street = street;
        this.streetNumber = streetNumber;
        this.poi = poi;
        this.nextRoad = nextRoad;
        this.formatted = formatted;
        this.source = source == null ? "-" : source;
        this.resolvedAtWallClock = resolvedAtWallClock;
        this.basedOn = basedOn;
    }

    /** 省市区镇 + 街道门牌；为空时退回 formatted 或 "--"。 */
    public String shortLine() {
        StringBuilder sb = new StringBuilder();
        appendDistinct(sb, province);
        appendDistinct(sb, city);
        appendDistinct(sb, district);
        appendDistinct(sb, township);
        String st = join(street, streetNumber);
        if (!st.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(st);
        }
        if (sb.length() == 0) {
            return formatted != null && !formatted.isEmpty() ? formatted : "--";
        }
        return sb.toString();
    }

    /** 推送卡片用：地址优先用结构化字段拼，formatted_address 只作兜底。 */
    public String fullText() {
        List<String> parts = new ArrayList<>();
        addDistinct(parts, province);
        addDistinct(parts, city);
        addDistinct(parts, district);
        addDistinct(parts, township);
        String road = join(street, streetNumber);
        if (!road.isEmpty()) {
            parts.add(road);
        } else if (formatted != null && !formatted.isEmpty()) {
            parts.add(formatted);
        }
        if (poi != null && !poi.isEmpty()) {
            parts.add(poi);
        }
        if (parts.isEmpty()) {
            return "--";
        }
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(p);
        }
        return sb.toString();
    }

    private static void appendDistinct(StringBuilder sb, String v) {
        if (v == null || v.isEmpty()) {
            return;
        }
        if (sb.length() >= v.length() && sb.substring(sb.length() - v.length()).equals(v)) {
            return;
        }
        sb.append(v);
    }

    private static void addDistinct(List<String> list, String v) {
        if (v != null && !v.isEmpty() && !list.contains(v)) {
            list.add(v);
        }
    }

    private static String join(String a, String b) {
        String x = a == null ? "" : a;
        String y = b == null ? "" : b;
        return x + y;
    }
}