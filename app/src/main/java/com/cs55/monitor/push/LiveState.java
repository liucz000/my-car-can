package com.cs55.monitor.push;

/** 定位推送的全局实时数据池，Activity 与 LocationPushService 共用。 */
public final class LiveState {

    private static final LiveState INSTANCE = new LiveState();

    public static LiveState get() {
        return INSTANCE;
    }

    private LiveState() {
    }

    public volatile LocationFix lastFix;
    public volatile AddressInfo lastAddress;
    public volatile boolean serviceRunning;
    public volatile String lastError = "";
    public volatile String lastEvent = "";
    public volatile boolean tripRunning;
    public volatile double tripDistanceKm;
    public volatile long tripDurationSec;
    public volatile String tripId = "";
    public volatile int pendingMessages;
}