# v1.9.0（versionCode 11）

## 1. 推送通道改为主 / 备制

- 主通道：Cloudflare Worker `POST /api/live`，上报结构化定位点 `{deviceId, lat, lon, ts, acc, speed, addr, kind, note}`，`Authorization: Bearer <TRIP_TOKEN>`。
- 备用通道：企业微信机器人 webhook，**只在主通道失败（未配置 / 网络不通 / 非 2xx）时** 才投递，避免双份消息。
- 离线队列不再区分通道：两者都失败才进 `outbox.json`，15 秒一轮退避重试。
- 新增定位心跳：行驶中 30 秒、静止 5 分钟上报一次（`kind=heartbeat`），手机端可随时看到最新位置；心跳失败只记状态，不打扰用户、不落到企业微信。
- `kind` 取值：`heartbeat` / `start`（出发）/ `stop`（停车）/ `now`（手动立即推送）。

## 2. 开机自启修复

之前 `BootReceiver` 只拉起了 `TripService`，定位推送必须手动进 App 点「启动推送」。现在：

- `BootReceiver`：`BOOT_COMPLETED` / `QUICKBOOT_POWERON` / `MY_PACKAGE_REPLACED` 同时按开关拉起 `TripService`（`TripConfig.isAutoRecord()`）与 `LocationPushService`（`PushConfig.isAutoPush()`，默认开）。
- `MainActivity.onStart`：新增 `ensurePushService()` 兜底（开关开 + 已有定位权限 + 服务未运行时静默启动，不弹窗）。
- 设置页新增复选框「开机自动推送定位（云端为主，企业微信备用）」。

## 3. 服务端

- `worker/src/index.js`：新增 `POST /api/live`（UPSERT 每设备一行）、`GET /api/live?device=`。
- `worker/schema.sql`：新增 `live` 表。
- 已部署到 `https://trips.lcz.dpdns.org`，D1 `cs55_trips` 已建 `live` 表。

## 4. 其它

- `PushConfig` 新增 `isAutoPush()` / `setAutoPush()`（键 `auto_push`，默认 true）。
- 通知文案：「定位推送监听中 · 云端为主」。
- `HttpLite` 新增带 Bearer 的 `postJson(url, body, token)`，UA 升为 `CS55Monitor/1.9`，读超时 8s。
