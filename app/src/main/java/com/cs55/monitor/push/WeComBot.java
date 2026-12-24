package com.cs55.monitor.push;

import org.json.JSONObject;

/** 企业微信机器人发送器。移植自 CarTripNotifier 的 notify/Notify.kt WeComBot。 */
public final class WeComBot {

    private final PushConfig config;

    public WeComBot(PushConfig config) {
        this.config = config;
    }

    /** 抛异常表示这次没发成功，由离线队列决定重试节奏。 */
    public void send(String body) throws Exception {
        String url = config.getWebhookUrl();
        if (url == null || !url.startsWith("https://")) {
            throw new IllegalStateException("webhook 必须是 https 地址");
        }
        HttpLite.Result res = HttpLite.postJson(url, body);
        if (res.code < 200 || res.code > 299) {
            throw new IllegalStateException("HTTP " + res.code);
        }
        int errcode = -1;
        try {
            errcode = new JSONObject(res.body).optInt("errcode", -1);
        } catch (Throwable ignored) {
        }
        if (errcode != 0) {
            String snippet = res.body.length() > 120 ? res.body.substring(0, 120) : res.body;
            throw new IllegalStateException("errcode=" + errcode + " " + snippet);
        }
    }
}