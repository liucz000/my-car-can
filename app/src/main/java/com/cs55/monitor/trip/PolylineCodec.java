package com.cs55.monitor.trip;

/**
 * Google Encoded Polyline 编码（精度 1e5），与高德 / 腾讯 / Google 地图通用的 decode 算法兼容。
 * 坐标需先转换为 GCJ-02，手机端地图 SDK 可直接解码绘制。
 */
public final class PolylineCodec {

    private PolylineCodec() {
    }

    public static String encode(double[] lats, double[] lons) {
        if (lats == null || lons == null || lats.length != lons.length) {
            return "";
        }
        StringBuilder sb = new StringBuilder(lats.length * 12);
        long prevLat = 0L;
        long prevLon = 0L;
        for (int i = 0; i < lats.length; i++) {
            long lat = Math.round(lats[i] * 1e5);
            long lon = Math.round(lons[i] * 1e5);
            encodeValue(lat - prevLat, sb);
            encodeValue(lon - prevLon, sb);
            prevLat = lat;
            prevLon = lon;
        }
        return sb.toString();
    }

    private static void encodeValue(long value, StringBuilder sb) {
        long v = value < 0 ? ~(value << 1) : (value << 1);
        while (v >= 0x20) {
            sb.append((char) ((0x20 | (v & 0x1f)) + 63));
            v >>= 5;
        }
        sb.append((char) (v + 63));
    }
}
