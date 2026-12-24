package com.cs55.monitor.push;

/** 一条定位结果。时间统一用 elapsedRealtime，避免系统改时间导致积分异常。 */
public final class LocationFix {

    public final double lat;
    public final double lon;
    public final float accuracyM;
    public final float speedMps;
    public final float bearing;
    public final String provider;
    public final long elapsedMs;
    public final long wallClockMs;

    public LocationFix(double lat, double lon, float accuracyM, float speedMps, float bearing,
                       String provider, long elapsedMs, long wallClockMs) {
        this.lat = lat;
        this.lon = lon;
        this.accuracyM = accuracyM;
        this.speedMps = speedMps;
        this.bearing = bearing;
        this.provider = provider == null ? "unknown" : provider;
        this.elapsedMs = elapsedMs;
        this.wallClockMs = wallClockMs;
    }

    public boolean isGps() {
        return "gps".equals(provider);
    }
}