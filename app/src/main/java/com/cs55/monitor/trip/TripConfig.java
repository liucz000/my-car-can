package com.cs55.monitor.trip;

import android.content.Context;
import android.content.SharedPreferences;

/** 行程轨迹同步配置（SharedPreferences: cs55_trip）。 */
public final class TripConfig {

    private static final String PREFS = "cs55_trip";

    private final SharedPreferences sp;

    public TripConfig(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Cloudflare Worker 基础地址，如 https://my-car-can-trips.xxx.workers.dev（不带末尾 /）。 */
    public String getWorkerUrl() {
        String v = sp.getString("worker_url", "");
        v = v == null ? "" : v.trim();
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }

    public void setWorkerUrl(String v) {
        sp.edit().putString("worker_url", v == null ? "" : v.trim()).apply();
    }

    /** 与 Worker 环境变量 TRIP_TOKEN 一致的设备 Token。 */
    public String getToken() {
        String v = sp.getString("token", "");
        return v == null ? "" : v.trim();
    }

    public void setToken(String v) {
        sp.edit().putString("token", v == null ? "" : v.trim()).apply();
    }

    /** 开机后台自动记录行程并同步；默认开启。 */
    public boolean isAutoRecord() {
        return sp.getBoolean("auto_record", true);
    }

    public void setAutoRecord(boolean v) {
        sp.edit().putBoolean("auto_record", v).apply();
    }

    public boolean isCloudSyncConfigured() {
        return !getWorkerUrl().isEmpty() && !getToken().isEmpty();
    }
}
