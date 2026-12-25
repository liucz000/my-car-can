package com.cs55.monitor.push;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 定位推送配置（SharedPreferences: cs55_push）。
 * 移植自 CarTripNotifier 的 core/Config.kt，去掉与车辆总线相关的模板占位。
 */
public final class PushConfig {

    private static final String PREFS = "cs55_push";

    public static final String DEFAULT_NEWS =
            "{\"msgtype\":\"news\",\"news\":{\"articles\":[{\"title\":\"{标题}\",\"description\":\"{描述}\",\"url\":\"{链接}\",\"picurl\":\"{图片}\"}]}}";

    public static final String DEFAULT_MARKDOWN =
            "{\"msgtype\":\"markdown\",\"markdown\":{\"content\":\"**{标题}**\\n> 时间：{时间}\\n> 位置：{地址}\\n> 下条道路：{下条道路}\\n> 距离：{距离}｜时长：{时长}\"}}";

    private final SharedPreferences sp;

    public PushConfig(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getAmapKey() {
        return sp.getString("amap_key", "");
    }

    public void setAmapKey(String v) {
        sp.edit().putString("amap_key", v == null ? "" : v.trim()).apply();
    }

    public String getQweatherKey() {
        return sp.getString("qweather_key", "");
    }

    public void setQweatherKey(String v) {
        sp.edit().putString("qweather_key", v == null ? "" : v.trim()).apply();
    }

    public String getWebhookUrl() {
        return sp.getString("webhook", "");
    }

    public void setWebhookUrl(String v) {
        sp.edit().putString("webhook", v == null ? "" : v.trim()).apply();
    }

    /** true 使用 News 卡片，false 使用 Markdown。 */
    public boolean isUseNews() {
        return sp.getBoolean("use_news", true);
    }

    public void setUseNews(boolean v) {
        sp.edit().putBoolean("use_news", v).apply();
    }

    /** 开机 / 打开应用后自动启动定位推送服务；默认开启。 */
    public boolean isAutoPush() {
        return sp.getBoolean("auto_push", true);
    }

    public void setAutoPush(boolean v) {
        sp.edit().putBoolean("auto_push", v).apply();
    }

    /** true：按 GPS 速度自动判定出发/停车并推送行程卡片。 */
    public boolean isAutoTrip() {
        return sp.getBoolean("auto_trip", true);
    }

    public void setAutoTrip(boolean v) {
        sp.edit().putBoolean("auto_trip", v).apply();
    }

    public String getMarkdownTemplate() {
        return sp.getString("tpl_markdown", DEFAULT_MARKDOWN);
    }

    public void setMarkdownTemplate(String v) {
        sp.edit().putString("tpl_markdown", v).apply();
    }

    public String getNewsTemplate() {
        return sp.getString("tpl_news", DEFAULT_NEWS);
    }

    public void setNewsTemplate(String v) {
        sp.edit().putString("tpl_news", v).apply();
    }

    public String activeTemplate() {
        return isUseNews() ? getNewsTemplate() : getMarkdownTemplate();
    }
}