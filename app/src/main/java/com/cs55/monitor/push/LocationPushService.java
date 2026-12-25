package com.cs55.monitor.push;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.cs55.monitor.MainActivity;
import com.cs55.monitor.trip.TripConfig;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 定位推送前台服务（location 类型）。
 *
 * 定位线：GPS + 网络定位 -> 选点 -> WGS84→GCJ-02 -> 高德逆地理（和风兜底） -> LiveState
 * 推送线（主）：定位心跳 / 出发 / 停车 / 立即推送 -> Cloudflare Worker /api/live（结构化，手机端可查）
 * 推送线（备）：主通道失败时才走企业微信机器人，模板渲染 -> Outbox（落盘+退避重试）-> 企业微信
 *
 * 说明：原 CarTripNotifier 用转速（CAN）判定点火/熄火；本车 0439 协议没有转速，
 * 因此改为用 GPS 速度判定行程：速度 ≥ 15km/h 持续 10 秒算出发，< 3km/h 持续 120 秒算停车。
 * 移植并改写自 CarTripNotifier 的 service/TripService.kt、trip/TripRecorder.kt、vehicle/IgnitionDetector.kt。
 */
public final class LocationPushService extends Service {

    private static final String TAG = "CS55_PUSH";
    private static final String CHANNEL_ID = "location_push";
    private static final int NOTIF_ID = 2001;
    public static final String ACTION_PUSH_NOW = "com.cs55.monitor.action.PUSH_NOW";

    private static final double START_SPEED_KMH = 15.0;
    private static final int START_HOLD_SEC = 10;
    private static final double STOP_SPEED_KMH = 3.0;
    private static final int STOP_HOLD_SEC = 120;
    private static final double MAX_SPEED_MPS = 55.5; // 200 km/h 上限

    private final LiveState state = LiveState.get();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();

    private PushConfig config;
    private AddressResolver resolver;
    private Outbox outbox;
    private LiveUploader liveUploader;
    private LocationEngine locationEngine;
    private long lastLiveHeartbeat = 0L;

    private long lastOutboxFlush = 0L;
    private long lastAddrAttempt = 0L;
    private long lastNotifyUpdate = 0L;
    private long lastLocRetry = 0L;

    // 行程状态（主线程访问）
    private boolean tripRunning;
    private String tripId = "";
    private long tripStartElapsed;
    private double tripDistanceM;
    private LocationFix lastTripFix;
    private int movingStreak;
    private int stoppedStreak;

    // 速度估算（主线程访问）
    private float lastSpeedMps = -1f;
    private LocationFix prevSpeedFix;

    private final LocationEngine.Listener fixListener = new LocationEngine.Listener() {
        @Override
        public void onFix(LocationFix fix) {
            state.lastFix = fix;
            updateSpeed(fix);
            if (tripRunning) {
                accumulate(fix);
            }
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            LocationFix fix = state.lastFix;

            // 定位 provider 没起来时每 15 秒重试一次（比如系统刚打开定位开关）
            if (locationEngine == null && now - lastLocRetry > 15_000L) {
                lastLocRetry = now;
                LocationEngine engine = new LocationEngine(LocationPushService.this, fixListener);
                if (engine.start()) {
                    locationEngine = engine;
                    state.lastError = "";
                } else {
                    String err = engine.getLastError();
                    state.lastError = err == null ? "定位启动失败" : err;
                }
            }

            // 地址解析限频，且低精度点不触发
            if (fix != null && fix.accuracyM <= 150f && now - lastAddrAttempt > 10_000L) {
                lastAddrAttempt = now;
                final LocationFix f = fix;
                ioExec.execute(new Runnable() {
                    @Override
                    public void run() {
                        AddressInfo addr = resolver.resolve(f);
                        if (addr != null) {
                            state.lastAddress = addr;
                        }
                    }
                });
            }

            updateTrip(fix, now);

            // 云端位置心跳：行驶中 30 秒一次，静止 5 分钟一次（主推送通道）
            if (fix != null && (now - fix.elapsedMs) <= 15_000L) {
                long interval = (lastSpeedMps >= 0f && lastSpeedMps * 3.6 >= 3.0) ? 30_000L : 300_000L;
                if (now - lastLiveHeartbeat > interval) {
                    lastLiveHeartbeat = now;
                    pushHeartbeat();
                }
            }

            // 离线队列每 15 秒尝试一次
            if (now - lastOutboxFlush > 15_000L) {
                lastOutboxFlush = now;
                ioExec.execute(new Runnable() {
                    @Override
                    public void run() {
                        int sent = outbox.flush(3);
                        state.pendingMessages = outbox.pendingCount();
                        if (sent > 0) {
                            state.lastEvent = "离线队列已补发 " + sent + " 条";
                            state.lastError = "";
                        }
                    }
                });
            }

            state.pendingMessages = outbox.pendingCount();

            if (now - lastNotifyUpdate > 5_000L) {
                lastNotifyUpdate = now;
                updateNotification();
            }
            handler.postDelayed(this, 1000L);
        }
    };

    public static void start(Context context) {
        Intent i = new Intent(context, LocationPushService.class);
        context.startForegroundService(i);
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, LocationPushService.class));
    }

    public static void requestPushNow(Context context) {
        Intent i = new Intent(context, LocationPushService.class);
        i.setAction(ACTION_PUSH_NOW);
        context.startForegroundService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        config = new PushConfig(this);
        resolver = new AddressResolver(config);
        liveUploader = new LiveUploader(new TripConfig(this));
        final WeComBot bot = new WeComBot(config);
        outbox = new Outbox(new File(getFilesDir(), "outbox.json"), new Outbox.Sender() {
            @Override
            public void send(String body) throws Exception {
                bot.send(body);
            }
        });
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForegroundCompat();
        } catch (Throwable e) {
            Log.e(TAG, "startForeground failed", e);
            state.lastError = "前台服务启动被系统拒绝";
            stopSelf();
            return START_NOT_STICKY;
        }
        state.serviceRunning = true;
        state.lastError = "";

        if (locationEngine == null) {
            LocationEngine engine = new LocationEngine(this, fixListener);
            if (engine.start()) {
                locationEngine = engine;
            } else {
                state.lastError = engine.getLastError() == null ? "定位启动失败" : engine.getLastError();
            }
        }

        if (intent != null && ACTION_PUSH_NOW.equals(intent.getAction())) {
            pushNow();
        }

        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (locationEngine != null) {
            locationEngine.stop();
            locationEngine = null;
        }
        ioExec.shutdownNow();
        tripRunning = false;
        state.tripRunning = false;
        state.serviceRunning = false;
        state.lastEvent = "定位推送服务已停止";
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- 行程判定（GPS 速度） ----------------

    private void updateSpeed(LocationFix fix) {
        if (fix.speedMps >= 0f) {
            lastSpeedMps = fix.speedMps;
        } else if (prevSpeedFix != null) {
            double dt = (fix.elapsedMs - prevSpeedFix.elapsedMs) / 1000.0;
            if (dt > 0.3 && dt < 15.0) {
                lastSpeedMps = (float) (distanceMeters(prevSpeedFix, fix) / dt);
            }
        }
        prevSpeedFix = fix;
    }

    private void updateTrip(LocationFix fix, long nowElapsed) {
        if (tripRunning) {
            long sec = (nowElapsed - tripStartElapsed) / 1000L;
            state.tripDurationSec = Math.max(0L, sec);
        }
        boolean fresh = fix != null && (nowElapsed - fix.elapsedMs) <= 15_000L;
        if (!fresh) {
            movingStreak = 0;
            stoppedStreak = 0;
            return;
        }
        double speedKmh = lastSpeedMps >= 0f ? lastSpeedMps * 3.6 : 0.0;
        if (!tripRunning) {
            if (config.isAutoTrip() && speedKmh >= START_SPEED_KMH) {
                movingStreak++;
            } else {
                movingStreak = 0;
            }
            if (config.isAutoTrip() && movingStreak >= START_HOLD_SEC) {
                movingStreak = 0;
                stoppedStreak = 0;
                startTrip(fix, nowElapsed);
            }
        } else {
            if (speedKmh < STOP_SPEED_KMH) {
                stoppedStreak++;
            } else {
                stoppedStreak = 0;
            }
            if (stoppedStreak >= STOP_HOLD_SEC) {
                stoppedStreak = 0;
                stopTrip(nowElapsed);
            }
        }
    }

    private void startTrip(LocationFix fix, long nowElapsed) {
        tripRunning = true;
        tripId = UUID.randomUUID().toString();
        tripStartElapsed = nowElapsed;
        tripDistanceM = 0.0;
        lastTripFix = fix;
        state.tripRunning = true;
        state.tripId = tripId;
        state.tripDistanceKm = 0.0;
        state.tripDurationSec = 0L;
        state.lastEvent = "检测到出发";

        final String id = tripId;
        final long wall = System.currentTimeMillis();
        final LocationFix f = fix;
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                AddressInfo addr = resolver.resolve(f);
                if (addr != null) {
                    state.lastAddress = addr;
                }
                Map<String, String> values = PushCards.startValues(id, addr, wall);
                dispatch(id + ":start", "start", values);
            }
        });
    }

    private void stopTrip(long nowElapsed) {
        if (!tripRunning) {
            return;
        }
        tripRunning = false;
        long durationSec = Math.max(0L, (nowElapsed - tripStartElapsed) / 1000L);
        final double distanceKm = tripDistanceM / 1000.0;
        final String id = tripId;
        final LocationFix f = state.lastFix;
        final long wall = System.currentTimeMillis();
        state.tripRunning = false;
        state.tripDistanceKm = distanceKm;
        state.tripDurationSec = durationSec;
        state.lastEvent = "检测到停车";

        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                AddressInfo addr = f != null ? resolver.resolve(f) : state.lastAddress;
                if (addr != null) {
                    state.lastAddress = addr;
                }
                Map<String, String> values = PushCards.stopValues(id, addr, distanceKm, durationSec, wall);
                dispatch(id + ":stop", "stop", values);
            }
        });
    }

    private void accumulate(LocationFix fix) {
        LocationFix prev = lastTripFix;
        lastTripFix = fix;
        if (prev == null) {
            return;
        }
        double dt = (fix.elapsedMs - prev.elapsedMs) / 1000.0;
        double haversine = distanceMeters(prev, fix);
        if (dt >= 0.3 && dt <= 15.0) {
            double speed = (fix.speedMps >= 0f && fix.speedMps <= 55f) ? fix.speedMps : haversine / dt;
            double clamped = Math.max(0.0, Math.min(MAX_SPEED_MPS, speed));
            double seg = clamped * dt;
            // 位移远大于速度积分能解释的范围 -> 跳点/漂移，丢弃这一段
            boolean plausible = !(dt < 6.0 && haversine > seg * 3 + 150);
            if (plausible) {
                tripDistanceM += Math.min(seg, 3000.0);
            }
        } else if (dt > 15.0) {
            // 断档：只用两点直线距离，且设上限
            if (haversine < 3000) {
                tripDistanceM += haversine;
            }
        }
        state.tripDistanceKm = tripDistanceM / 1000.0;
    }

    private static double distanceMeters(LocationFix a, LocationFix b) {
        float[] out = new float[1];
        Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, out);
        return out[0];
    }

    // ---------------- 推送 ----------------

    private void pushNow() {
        final LocationFix fix = state.lastFix;
        final long wall = System.currentTimeMillis();
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                if (fix == null && state.lastAddress == null) {
                    state.lastEvent = "暂无定位数据，未推送";
                    return;
                }
                AddressInfo addr = fix != null ? resolver.resolve(fix) : state.lastAddress;
                if (addr != null) {
                    state.lastAddress = addr;
                }
                Map<String, String> values = PushCards.locationValues(addr, fix, wall);
                dispatch("now:" + wall, "now", values);
            }
        });
    }

    /** 心跳：只走云端，失败不打扰用户、不落到企业微信。 */
    private void pushHeartbeat() {
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                if (!liveUploader.isConfigured()) {
                    return;
                }
                LiveUploader.Result r = liveUploader.post(state.lastFix, state.lastAddress, "heartbeat", "");
                if (r.ok) {
                    state.lastEvent = "云端位置已更新";
                    state.lastError = "";
                } else {
                    state.lastError = "云端位置上报失败：" + r.message;
                }
            }
        });
    }

    /**
     * 事件推送：先走云端（主），失败再落企业微信 webhook（备），最后进离线队列。
     * 在 ioExec 线程执行。
     */
    private void dispatch(String messageId, String kind, Map<String, String> values) {
        String body = TemplateRenderer.render(config.activeTemplate(), values);
        String label = kindLabel(kind);

        if (liveUploader.isConfigured()) {
            LiveUploader.Result r = liveUploader.post(state.lastFix, state.lastAddress, kind, body);
            if (r.ok) {
                state.lastEvent = label + " · 已推送云端";
                state.lastError = "";
                state.pendingMessages = outbox.pendingCount();
                return;
            }
            state.lastError = "云端推送失败：" + r.message;
        }

        // 备用通道：企业微信机器人
        outbox.enqueue(messageId, body);
        state.pendingMessages = outbox.pendingCount();
        int sent = 0;
        try {
            sent = outbox.flush(2);
        } catch (Throwable t) {
            state.lastError = "推送异常：" + t.getMessage();
        }
        state.pendingMessages = outbox.pendingCount();
        if (sent > 0) {
            state.lastEvent = label + " · 已推送企业微信（备用）";
            state.lastError = "";
        } else if (outbox.pendingCount() > 0) {
            String url = config.getWebhookUrl();
            if (url == null || url.isEmpty()) {
                state.lastError = "云端推送失败，且未配置企业微信 webhook，消息已存本地队列";
            } else if (state.lastError == null || state.lastError.isEmpty()) {
                state.lastError = "主备通道均失败，已进入离线队列（稍后自动重试）";
            }
        }
    }

    private static String kindLabel(String kind) {
        if ("start".equals(kind)) {
            return "出发";
        }
        if ("stop".equals(kind)) {
            return "停车";
        }
        if ("now".equals(kind)) {
            return "立即推送";
        }
        return "定位";
    }

    // ---------------- 前台通知 ----------------

    private void startForegroundCompat() {
        Notification n = buildNotification("定位推送监听中 · 云端为主");
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        lastNotifyUpdate = SystemClock.elapsedRealtime();
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        String text;
        AddressInfo addr = state.lastAddress;
        if (addr != null) {
            text = addr.poi != null && !addr.poi.isEmpty() ? addr.poi : addr.shortLine();
        } else if (state.lastFix != null) {
            text = "已定位，正在解析地址";
        } else {
            text = "等待定位";
        }
        nm.notify(NOTIF_ID, buildNotification(text));
    }

    private Notification buildNotification(String text) {
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(tripRunning ? "行程进行中 · 定位推送" : "CS55 定位推送")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                    new NotificationChannel(CHANNEL_ID, "定位推送", NotificationManager.IMPORTANCE_LOW));
        }
    }
}
