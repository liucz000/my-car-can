package com.cs55.monitor.push;

import com.cs55.monitor.trip.TripConfig;

import org.json.JSONObject;

/**
 * 云端定位上传器（主推送通道）：POST {workerUrl}/api/live。
 * 与企业微信机器人（备用通道）共用同一套 Worker 地址 / Token。
 */
public final class LiveUploader {

    public static final class Result {
        public final boolean ok;
        public final String message;

        public Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message == null ? "" : message;
        }
    }

    private final TripConfig config;

    public LiveUploader(TripConfig config) {
        this.config = config;
    }

    public boolean isConfigured() {
        return config.isCloudSyncConfigured();
    }

    /**
     * 上报一个定位点。
     *
     * @param kind heartbeat / start / stop / now
     */
    public Result post(LocationFix fix, AddressInfo addr, String kind, String note) {
        if (!isConfigured()) {
            return new Result(false, "未配置云端");
        }
        if (fix == null) {
            return new Result(false, "暂无定位数据");
        }
        try {
            JSONObject o = new JSONObject();
            o.put("deviceId", "cs55-headunit");
            o.put("lat", fix.lat);
            o.put("lon", fix.lon);
            o.put("ts", fix.wallClockMs > 0 ? fix.wallClockMs / 1000 : System.currentTimeMillis() / 1000);
            o.put("acc", Math.round(fix.accuracyM));
            if (fix.speedMps >= 0f) {
                o.put("speed", Math.round(fix.speedMps * 3.6f * 10) / 10.0);
            }
            o.put("kind", kind == null ? "heartbeat" : kind);
            o.put("addr", addr == null ? "" : safe(addr.fullText()));
            o.put("note", safe(note));

            String base = config.getWorkerUrl();
            HttpLite.Result r = HttpLite.postJson(base + "/api/live", o.toString(), config.getToken());
            if (r.code >= 200 && r.code <= 299) {
                return new Result(true, "已推送云端");
            }
            return new Result(false, "HTTP " + r.code + " " + truncate(r.body, 100));
        } catch (Exception e) {
            String msg = e.getMessage();
            return new Result(false, e.getClass().getSimpleName() + (msg == null ? "" : ": " + msg));
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.replace('\n', ' ').trim();
        return t.length() <= max ? t : t.substring(0, max) + "...";
    }
}
