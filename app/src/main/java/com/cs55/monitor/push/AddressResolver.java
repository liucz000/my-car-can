package com.cs55.monitor.push;

import android.location.Location;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * 地址解析：高德逆地理为主（省/市/区/街道/门牌/POI/邻近道路齐全），
 * 和风 GeoAPI 作为省市级兜底。
 * 移植自 CarTripNotifier 的 loc/AddressResolver.kt。
 */
public final class AddressResolver {

    private final PushConfig config;
    private volatile AddressInfo cached;
    private long lastAttemptAt = 0L;

    public AddressResolver(PushConfig config) {
        this.config = config;
    }

    public AddressInfo cachedOrNull() {
        return cached;
    }

    /**
     * 同步解析，调用方必须在后台线程执行。
     * 命中缓存（同点 40 米内且 45 秒内）直接返回，避免每帧都打接口。
     */
    public AddressInfo resolve(LocationFix fix) {
        AddressInfo c = cached;
        if (c != null && c.basedOn != null) {
            float[] d = new float[1];
            Location.distanceBetween(c.basedOn.lat, c.basedOn.lon, fix.lat, fix.lon, d);
            long ageMs = System.currentTimeMillis() - c.resolvedAtWallClock;
            // 100 米精度的网络定位不做地址刷新，否则地址会来回跳
            if (d[0] < 40f && ageMs < 45_000L && fix.accuracyM <= 150f) {
                return c;
            }
        }
        long now = System.currentTimeMillis();
        if (now - lastAttemptAt < 3000L && cached != null) {
            return cached;
        }
        lastAttemptAt = now;

        AddressInfo amap = null;
        try {
            amap = queryAmap(fix);
        } catch (Throwable ignored) {
        }
        if (amap != null && (amap.formatted != null || amap.street != null)) {
            cached = amap;
            return amap;
        }
        AddressInfo qw = null;
        try {
            qw = queryQWeather(fix);
        } catch (Throwable ignored) {
        }
        AddressInfo result;
        if (qw != null) {
            result = qw;
        } else {
            String source = (isBlank(config.getAmapKey()) && isBlank(config.getQweatherKey()))
                    ? "未配置 Key" : "解析失败";
            result = new AddressInfo(null, null, null, null, null, null, null, null,
                    null, source, System.currentTimeMillis(), fix);
        }
        cached = result;
        return result;
    }

    private AddressInfo queryAmap(LocationFix fix) throws Exception {
        String key = config.getAmapKey();
        if (isBlank(key)) {
            return null;
        }
        // 关键：高德要 GCJ-02
        double[] gcj = GeoTransform.wgs84ToGcj02(fix.lat, fix.lon);
        String loc = String.format(Locale.US, "%.6f,%.6f", gcj[1], gcj[0]);
        String url = "https://restapi.amap.com/v3/geocode/regeo?key=" + key
                + "&location=" + loc + "&extensions=all&radius=200&roadlevel=0";
        HttpLite.Result res = HttpLite.getJson(url);
        if (res.code != 200 || res.body.isEmpty()) {
            return null;
        }
        JSONObject root = new JSONObject(res.body);
        if (!"1".equals(root.optString("status"))) {
            return null;
        }
        JSONObject rg = root.optJSONObject("regeocode");
        if (rg == null) {
            return null;
        }
        JSONObject comp = rg.optJSONObject("addressComponent");

        String province = comp == null ? null : str(comp, "province");
        String city = comp == null ? null : str(comp, "city");
        String district = comp == null ? null : str(comp, "district");
        String township = comp == null ? null : str(comp, "township");
        JSONObject streetNumberObj = comp == null ? null : comp.optJSONObject("streetNumber");
        String street = streetNumberObj == null ? null : str(streetNumberObj, "street");
        String number = streetNumberObj == null ? null : str(streetNumberObj, "number");

        // 直辖市 city 返回空数组
        if (isBlank(city)) {
            city = province;
        }

        String poi = null;
        JSONArray pois = rg.optJSONArray("pois");
        if (pois != null && pois.length() > 0) {
            JSONObject first = pois.optJSONObject(0);
            if (first != null) {
                poi = str(first, "name");
            }
        }
        String nextRoad = nearestOtherRoad(rg.optJSONArray("roads"), street);

        String formatted = str(rg, "formatted_address");
        if (province == null && city == null && district == null && formatted == null) {
            return null;
        }

        return new AddressInfo(province, city, district, township, street, number, poi, nextRoad,
                formatted, "amap", System.currentTimeMillis(), fix);
    }

    private static String nearestOtherRoad(JSONArray roads, String currentStreet) {
        if (roads == null) {
            return null;
        }
        int n = Math.min(roads.length(), 5);
        for (int i = 0; i < n; i++) {
            JSONObject o = roads.optJSONObject(i);
            String name = o == null ? null : str(o, "name");
            if (!isBlank(name) && !name.equals(currentStreet)) {
                return name;
            }
        }
        return null;
    }

    private AddressInfo queryQWeather(LocationFix fix) throws Exception {
        String key = config.getQweatherKey();
        if (isBlank(key)) {
            return null;
        }
        // 和风只吃 WGS84，且坐标要求两位小数
        String loc = String.format(Locale.US, "%.2f,%.2f", fix.lon, fix.lat);
        String url = "https://geoapi.qweather.com/v2/city/lookup?location=" + loc
                + "&range=cn&number=1&key=" + encode(key);
        HttpLite.Result res = HttpLite.getJson(url);
        if (res.code != 200 || res.body.isEmpty()) {
            return null;
        }
        JSONObject root = new JSONObject(res.body);
        if (!"200".equals(root.optString("code"))) {
            return null;
        }
        JSONArray arr = root.optJSONArray("location");
        if (arr == null || arr.length() == 0) {
            return null;
        }
        JSONObject first = arr.optJSONObject(0);
        if (first == null) {
            return null;
        }
        String adm1 = str(first, "adm1");
        String adm2 = str(first, "adm2");
        String name = str(first, "name");
        StringBuilder sb = new StringBuilder();
        String[] parts = {adm1, adm2, name};
        for (String p : parts) {
            if (!isBlank(p) && sb.indexOf(p) < 0) {
                sb.append(p);
            }
        }
        String formatted = sb.length() == 0 ? null : sb.toString();
        return new AddressInfo(adm1, !isBlank(adm2) ? adm2 : name, null, null, null, null, null, null,
                formatted, "qweather", System.currentTimeMillis(), fix);
    }

    private static String encode(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return v;
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** JSONObject.optString 会把 JSONNull 变成 "null"，这里只取非空字符串。 */
    private static String str(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) {
            return null;
        }
        Object v = o.opt(key);
        if (v instanceof String && !((String) v).trim().isEmpty()) {
            return (String) v;
        }
        return null;
    }
}