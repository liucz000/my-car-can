package com.cs55.monitor.trip;

import com.cs55.monitor.push.GeoTransform;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * 把一条行程（含轨迹 polyline）上传到 Cloudflare Worker：
 * POST {workerUrl}/api/trips ，Authorization: Bearer {token}
 * polyline 为 GCJ-02 坐标的 Google Encoded Polyline（精度 1e5），手机端高德/腾讯地图可直接解码。
 */
public final class TripUploader {

    public static final class Result {
        public final boolean ok;
        public final String message;

        public Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message == null ? "" : message;
        }
    }

    private final TripConfig config;

    public TripUploader(TripConfig config) {
        this.config = config;
    }

    public boolean isConfigured() {
        return config.isCloudSyncConfigured();
    }

    public Result upload(TripStore.Trip trip, List<double[]> points) {
        if (!isConfigured()) {
            return new Result(false, "未配置 Worker 地址或 Token");
        }
        String base = config.getWorkerUrl();
        if (!base.startsWith("https://") && !base.startsWith("http://")) {
            return new Result(false, "Worker 地址需以 https:// 开头");
        }
        HttpURLConnection conn = null;
        try {
            JSONObject body = buildBody(trip, points);
            byte[] data = body.toString().getBytes("UTF-8");
            conn = (HttpURLConnection) new URL(base + "/api/trips").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + config.getToken());
            conn.setRequestProperty("User-Agent", "CS55Monitor-Trip/1.0");
            OutputStream os = conn.getOutputStream();
            try {
                os.write(data);
            } finally {
                os.close();
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String resp = readAll(in);
            if (code == 200 || code == 201) {
                return new Result(true, "已同步");
            }
            return new Result(false, "HTTP " + code + " " + truncate(resp, 120));
        } catch (Exception e) {
            String msg = e.getMessage();
            return new Result(false, e.getClass().getSimpleName() + (msg == null ? "" : ": " + msg));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private JSONObject buildBody(TripStore.Trip trip, List<double[]> points) throws Exception {
        int n = points.size();
        double[] lats = new double[n];
        double[] lons = new double[n];
        for (int i = 0; i < n; i++) {
            double[] p = points.get(i);
            double[] gcj = GeoTransform.wgs84ToGcj02(p[0], p[1]);
            lats[i] = gcj[0];
            lons[i] = gcj[1];
        }
        String polyline = PolylineCodec.encode(lats, lons);

        JSONObject o = new JSONObject();
        o.put("id", trip.id);
        o.put("deviceId", "cs55-headunit");
        o.put("startTs", trip.startTs);
        o.put("endTs", trip.endTs);
        o.put("ongoing", trip.endTs == 0L ? 1 : 0);
        o.put("distanceKm", Math.round(trip.distanceM) / 1000.0);
        o.put("durationSec", trip.durationSec);
        o.put("startAddr", safe(trip.startAddr));
        o.put("endAddr", safe(trip.endAddr));
        o.put("pointCount", n);
        o.put("polyline", polyline);
        return o;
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

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[2048];
            int n;
            while ((n = reader.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
            return sb.toString();
        } finally {
            reader.close();
        }
    }
}
