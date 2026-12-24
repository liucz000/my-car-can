package com.cs55.monitor.trip;

/** 行程记录服务的全局实时状态，TripService 写、MainActivity 读。 */
public final class TripState {

    private static final TripState INSTANCE = new TripState();

    public static TripState get() {
        return INSTANCE;
    }

    private TripState() {
    }

    public volatile boolean serviceRunning;
    public volatile boolean running;
    public volatile String tripId = "";
    public volatile double distanceKm;
    public volatile long durationSec;
    public volatile int pendingUploads;
    public volatile String lastSync = "";
    public volatile String lastError = "";
}
