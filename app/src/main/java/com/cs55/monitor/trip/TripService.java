package com.cs55.monitor.trip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.cs55.monitor.MainActivity;
import com.cs55.monitor.push.AddressInfo;
import com.cs55.monitor.push.AddressResolver;
import com.cs55.monitor.push.LocationEngine;
import com.cs55.monitor.push.LocationFix;
import com.cs55.monitor.push.PushConfig;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 行程记录前台服务（location 类型），支持开机自启。
 *
 * 记录线：GPS/网络定位 -> 速度状态机（≥15km/h 10s 出发，<3km/h 120s 停车）
 *        -> 采点（约 5s 或 ≥20m）-> SQLite（trips.db）
 * 同步线：数据有变化（新点 / 收尾 / 补地址）标记 synced=0，
 *        每 30s 及行程结束时上传到 Cloudflare Worker（POST /api/trips），失败下次重试。
 * 独立于原企业微信推送服务（LocationPushService），不配 Worker 时仅本地记录。
 */
public final class TripService extends Service {

    private static final String TAG = "CS55_TRIP";
    private static final String CHANNEL_ID = "trip_record";
    private static final int NOTIF_ID = 2002;

    private static final double START_SPEED_KMH = 15.0;
    private static final int START_HOLD_SEC = 10;
    private static final double STOP_SPEED_KMH = 3.0;
    private static final int STOP_HOLD_SEC = 120;
    private static final double MAX_SPEED_MPS = 55.5; // 200 km/h 上限
    private static final float MAX_POINT_ACCURACY_M = 120f;
    private static final long MIN_POINT_INTERVAL_MS = 4500L;
    private static final double MIN_POINT_DISTANCE_M = 20.0;
    private static final long MAX_FIX_GAP_MS = 600_000L; // 10 分钟无定位则收尾
    private static final long SYNC_INTERVAL_MS = 30_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final TripState state = TripState.get();

    private TripConfig config;
    private TripStore store;
    private TripUploader uploader;
    private AddressResolver resolver;
    private LocationEngine locationEngine;

    private LocationFix lastFix;
    private float lastSpeedMps = -1f;
    private LocationFix prevSpeedFix;
    private int movingStreak;
    private int stoppedStreak;

    // 行程状态（主线程访问）
    private boolean tripRunning;
    private String tripId = "";
    private long tripStartElapsed;
    private double tripDistanceM;
    private LocationFix lastTripFix;
    private LocationFix lastRecordedFix;
    private int pointSeq = -1;

    private long lastSyncAttempt = 0L;
    private long lastNotifyUpdate = 0L;
    private long lastLocRetry = 0L;
    private long lastPendingRefresh = 0L;
    private boolean uploading = false;
    private volatile boolean destroyed = false;

    private final LocationEngine.Listener fixListener = new LocationEngine.Listener() {
        @Override
        public void onFix(LocationFix fix) {
            lastFix = fix;
            updateSpeed(fix);
            if (tripRunning) {
                accumulate(fix);
                maybeRecordPoint(fix);
            }
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (destroyed) {
                return;
            }
            long now = SystemClock.elapsedRealtime();

            if (locationEngine == null && now - lastLocRetry > 15_000L) {
                lastLocRetry = now;
                LocationEngine engine = new LocationEngine(TripService.this, fixListener);
                if (engine.start()) {
                    locationEngine = engine;
                    state.lastError = "";
                } else {
                    String err = engine.getLastError();
                    state.lastError = err == null ? "定位启动失败" : err;
                }
            }

            updateTrip(now);

            state.serviceRunning = true;
            state.running = tripRunning;
            state.tripId = tripId;
            if (tripRunning) {
                state.distanceKm = tripDistanceM / 1000.0;
                state.durationSec = Math.max(0L, (now - tripStartElapsed) / 1000L);
            }

            if (now - lastPendingRefresh > 5_000L) {
                lastPendingRefresh = now;
                ioExec.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) {
                            state.pendingUploads = store.countPending();
                        }
                    }
                });
            }

            if (now - lastSyncAttempt > SYNC_INTERVAL_MS && !uploading) {
                lastSyncAttempt = now;
                uploading = true;
                ioExec.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            flushUploads();
                        } finally {
                            uploading = false;
                        }
                    }
                });
            }

            if (now - lastNotifyUpdate > 5_000L) {
                lastNotifyUpdate = now;
                updateNotification();
            }
            handler.postDelayed(this, 1000L);
        }
    };

    public static void start(Context context) {
        Intent i = new Intent(context, TripService.class);
        try {
            context.startForegroundService(i);
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, TripService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        config = new TripConfig(this);
        store = TripStore.get(this);
        uploader = new TripUploader(config);
        resolver = new AddressResolver(new PushConfig(this));
        createChannel();
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    store.closeOrphanOngoing();
                } catch (Throwable ignored) {
                }
            }
        });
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

        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (tripRunning) {
            long now = SystemClock.elapsedRealtime();
            long durationSec = Math.max(0L, (now - tripStartElapsed) / 1000L);
            try {
                store.finishTrip(tripId, System.currentTimeMillis(), tripDistanceM, durationSec);
            } catch (Throwable ignored) {
            }
            tripRunning = false;
        }
        if (locationEngine != null) {
            locationEngine.stop();
            locationEngine = null;
        }
        ioExec.shutdown();
        state.serviceRunning = false;
        state.running = false;
        state.tripId = "";
        state.distanceKm = 0;
        state.durationSec = 0;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- 速度 / 行程判定 ----------------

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

    private void updateTrip(long nowElapsed) {
        LocationFix fix = lastFix;
        if (tripRunning && fix != null && nowElapsed - fix.elapsedMs > MAX_FIX_GAP_MS) {
            stopTrip(fix.elapsedMs + MAX_FIX_GAP_MS / 2);
            return;
        }
        boolean fresh = fix != null && (nowElapsed - fix.elapsedMs) <= 15_000L;
        if (!fresh) {
            movingStreak = 0;
            stoppedStreak = 0;
            return;
        }
        double speedKmh = lastSpeedMps >= 0f ? lastSpeedMps * 3.6 : 0.0;
        if (!tripRunning) {
            if (config.isAutoRecord() && speedKmh >= START_SPEED_KMH) {
                movingStreak++;
            } else {
                movingStreak = 0;
            }
            if (config.isAutoRecord() && movingStreak >= START_HOLD_SEC) {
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
        long wall = System.currentTimeMillis();
        tripRunning = true;
        tripId = generateId(wall);
        tripStartElapsed = nowElapsed;
        tripDistanceM = 0.0;
        lastTripFix = fix;
        lastRecordedFix = null;
        pointSeq = -1;
        state.running = true;
        state.tripId = tripId;
        state.distanceKm = 0.0;
        state.durationSec = 0L;
        state.lastError = "";

        final String id = tripId;
        final LocationFix first = fix;
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                store.createTrip(id, first.wallClockMs);
            }
        });
        if (fix.accuracyM <= MAX_POINT_ACCURACY_M) {
            lastRecordedFix = fix;
            pointSeq = 0;
            final double lat = fix.lat;
            final double lon = fix.lon;
            final long ts = fix.wallClockMs;
            final double spd = fix.speedMps;
            ioExec.execute(new Runnable() {
                @Override
                public void run() {
                    store.addPoint(id, 0, lat, lon, ts, spd);
                    store.updateProgress(id, 0.0, 0L, 1);
                }
            });
        }
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                String addr = resolveText(first);
                if (!addr.isEmpty()) {
                    store.updateStartAddress(id, addr);
                }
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
            if (haversine < 3000) {
                tripDistanceM += haversine;
            }
        }
    }

    private void maybeRecordPoint(LocationFix fix) {
        if (fix.accuracyM > MAX_POINT_ACCURACY_M) {
            return;
        }
        LocationFix prev = lastRecordedFix;
        if (prev != null) {
            double dt = (fix.elapsedMs - prev.elapsedMs) / 1000.0;
            if (dt <= 0) {
                return;
            }
            double dist = distanceMeters(prev, fix);
            if (dt * 1000.0 < MIN_POINT_INTERVAL_MS && dist < MIN_POINT_DISTANCE_M) {
                return;
            }
            if (dt < 6.0 && dist > dt * MAX_SPEED_MPS + 150.0) {
                return; // 跳点
            }
        }
        lastRecordedFix = fix;
        pointSeq++;
        final String id = tripId;
        final int seq = pointSeq;
        final double lat = fix.lat;
        final double lon = fix.lon;
        final long ts = fix.wallClockMs;
        final double spd = fix.speedMps;
        final double distM = tripDistanceM;
        final long durSec = Math.max(0L, (fix.elapsedMs - tripStartElapsed) / 1000L);
        final int count = pointSeq + 1;
        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                store.addPoint(id, seq, lat, lon, ts, spd);
                store.updateProgress(id, distM, durSec, count);
            }
        });
    }

    private void stopTrip(long nowElapsed) {
        if (!tripRunning) {
            return;
        }
        tripRunning = false;
        long durationSec = Math.max(0L, (nowElapsed - tripStartElapsed) / 1000L);
        final double distanceM = tripDistanceM;
        final String id = tripId;
        final long wall = System.currentTimeMillis();
        final LocationFix endFix = lastFix != null ? lastFix : lastTripFix;
        state.running = false;
        state.tripId = "";
        state.distanceKm = 0.0;
        state.durationSec = 0L;

        ioExec.execute(new Runnable() {
            @Override
            public void run() {
                store.finishTrip(id, wall, distanceM, durationSec);
                String addr = endFix != null ? resolveText(endFix) : "";
                if (!addr.isEmpty()) {
                    store.updateEndAddress(id, addr);
                }
                flushUploads();
            }
        });
        lastSyncAttempt = SystemClock.elapsedRealtime();
    }

    // ---------------- 云端同步 ----------------

    private void flushUploads() {
        if (destroyed) {
            return;
        }
        try {
            if (!uploader.isConfigured()) {
                state.lastSync = "未配置云端同步";
                state.pendingUploads = store.countPending();
                return;
            }
            List<TripStore.Trip> pending = store.getPending(5);
            for (TripStore.Trip t : pending) {
                List<double[]> pts = store.loadPoints(t.id);
                if (pts.isEmpty()) {
                    store.markSynced(t.id);
                    continue;
                }
                TripUploader.Result r = uploader.upload(t, pts);
                if (r.ok) {
                    store.markSynced(t.id);
                    state.lastSync = String.format(Locale.US, "已同步 %tT", new Date());
                    state.lastError = "";
                } else {
                    state.lastError = "轨迹同步失败：" + r.message;
                    break;
                }
            }
            state.pendingUploads = store.countPending();
        } catch (Throwable e) {
            state.lastError = "轨迹同步异常：" + e.getMessage();
        }
    }

    private String resolveText(LocationFix fix) {
        try {
            AddressInfo addr = resolver.resolve(fix);
            if (addr == null) {
                return "";
            }
            String text = addr.fullText();
            if (text == null || text.isEmpty() || "--".equals(text)) {
                return "";
            }
            return text;
        } catch (Throwable t) {
            return "";
        }
    }

    private String generateId(long wallMs) {
        String time = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(wallMs));
        return time + "-" + String.format(Locale.US, "%03d", random.nextInt(1000));
    }

    private static double distanceMeters(LocationFix a, LocationFix b) {
        float[] out = new float[1];
        Location.distanceBetween(a.lat, a.lon, b.lat, b.lon, out);
        return out[0];
    }

    // ---------------- 前台通知 ----------------

    private void startForegroundCompat() {
        Notification n = buildNotification("行程记录待命中");
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        lastNotifyUpdate = SystemClock.elapsedRealtime();
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        String text;
        if (tripRunning) {
            text = String.format(Locale.US, "行程中 · %.1f km", tripDistanceM / 1000.0);
        } else if (state.pendingUploads > 0) {
            text = "待同步 " + state.pendingUploads + " 段行程";
        } else if (uploader.isConfigured()) {
            text = "后台待命 · 云端已连接";
        } else {
            text = "后台待命 · 仅本地记录（未配置云端）";
        }
        nm.notify(NOTIF_ID, buildNotification(text));
    }

    private Notification buildNotification(String text) {
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(tripRunning ? "行程记录中" : "CS55 行程记录")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                    new NotificationChannel(CHANNEL_ID, "行程记录", NotificationManager.IMPORTANCE_LOW));
        }
    }
}
