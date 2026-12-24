package com.cs55.monitor.push;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * 定位源：系统 GPS + 网络定位同时开，不依赖 GMS（车机普遍没有 Google 服务）。
 * 输出单一路径的"当前最优 fix"，避免 GPS/网络两条流重复积分。
 * 移植自 CarTripNotifier 的 loc/LocationEngine.kt。
 */
public final class LocationEngine {

    public interface Listener {
        void onFix(LocationFix fix);
    }

    private final LocationManager lm;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object bufferLock = new Object();
    private final ArrayList<LocationFix> buffer = new ArrayList<>();
    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            ingest(location);
        }

        @Override
        public void onProviderEnabled(String provider) {
        }

        @Override
        public void onProviderDisabled(String provider) {
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }
    };
    private LocationFix lastEmitted;
    private HandlerThread thread;
    private volatile boolean started;
    private volatile String lastError;

    public LocationEngine(Context context, Listener listener) {
        this.lm = (LocationManager) context.getApplicationContext()
                .getSystemService(Context.LOCATION_SERVICE);
        this.listener = listener;
    }

    public String getLastError() {
        return lastError;
    }

    public boolean start() {
        if (started) {
            return true;
        }
        if (lm == null) {
            lastError = "系统没有 LocationManager";
            return false;
        }
        HandlerThread t = new HandlerThread("cs55-loc");
        t.start();
        thread = t;
        Handler h = new Handler(t.getLooper());
        int registered = 0;
        StringBuilder violations = new StringBuilder();
        String[] providers = {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};
        for (String provider : providers) {
            try {
                if (!lm.isProviderEnabled(provider)) {
                    violations.append(provider).append(" 未开启; ");
                    continue;
                }
                lm.requestLocationUpdates(provider, 1000L, 0f, locationListener, h.getLooper());
                Location last = lm.getLastKnownLocation(provider);
                if (last != null) {
                    seed(last, provider);
                }
                registered++;
            } catch (SecurityException e) {
                lastError = "缺少定位权限";
                violations.append(provider).append(" 权限拒绝; ");
            } catch (Throwable e) {
                violations.append(provider).append(' ').append(e.getClass().getSimpleName()).append("; ");
            }
        }
        started = registered > 0;
        if (!started) {
            lastError = "无可用定位 provider：" + violations;
            t.quitSafely();
            thread = null;
        }
        return started;
    }

    public void stop() {
        if (!started) {
            return;
        }
        try {
            lm.removeUpdates(locationListener);
        } catch (Throwable ignored) {
        }
        started = false;
        if (thread != null) {
            thread.quitSafely();
            thread = null;
        }
    }

    private void seed(Location l, String provider) {
        long age = SystemClock.elapsedRealtimeNanos() / 1_000_000L - l.getElapsedRealtimeNanos() / 1_000_000L;
        if (age >= 0 && age <= 20_000L) {
            ingest(l);
        }
    }

    private void ingest(Location l) {
        LocationFix fix = new LocationFix(
                l.getLatitude(),
                l.getLongitude(),
                l.hasAccuracy() ? l.getAccuracy() : 9999f,
                l.hasSpeed() ? l.getSpeed() : -1f,
                l.hasBearing() ? l.getBearing() : 0f,
                l.getProvider(),
                l.getElapsedRealtimeNanos() / 1_000_000L,
                System.currentTimeMillis());
        List<LocationFix> snapshot;
        synchronized (bufferLock) {
            buffer.add(fix);
            while (buffer.size() > 16) {
                buffer.remove(0);
            }
            snapshot = new ArrayList<>(buffer);
        }
        long now = SystemClock.elapsedRealtime();
        LocationFix best = bestFix(snapshot, now, 15_000L);
        if (best == null) {
            return;
        }
        LocationFix prev = lastEmitted;
        if (prev != null && best.elapsedMs - prev.elapsedMs < 800L) {
            return;
        }
        lastEmitted = best;
        final LocationFix out = best;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (started) {
                    listener.onFix(out);
                }
            }
        });
    }

    /**
     * 选点规则：不是"时间最新"，而是"综合误差最小"。
     * score = 精度(m) + 年龄(s) * 5，GPS 额外 -5。
     */
    public static LocationFix bestFix(List<LocationFix> candidates, long nowElapsedMs, long maxAgeMs) {
        LocationFix best = null;
        double bestScore = Double.MAX_VALUE;
        for (LocationFix f : candidates) {
            if (nowElapsedMs - f.elapsedMs > maxAgeMs || f.accuracyM >= 500f) {
                continue;
            }
            double score = f.accuracyM + (nowElapsedMs - f.elapsedMs) / 1000.0 * 5.0 - (f.isGps() ? 5.0 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = f;
            }
        }
        return best;
    }
}