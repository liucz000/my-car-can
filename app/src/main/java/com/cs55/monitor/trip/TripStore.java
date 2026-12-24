package com.cs55.monitor.trip;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 行程轨迹本地库（trips.db）。
 * points 表存原始 WGS84 定位点；上传时再转 GCJ-02 并编码成 polyline。
 * synced=0 表示该行程自上次同步后有变化（新点、收尾、补地址），需要上传。
 */
public final class TripStore extends SQLiteOpenHelper {

    private static final String DB_NAME = "trips.db";
    private static final int DB_VERSION = 1;

    private static volatile TripStore instance;

    public static TripStore get(Context context) {
        if (instance == null) {
            synchronized (TripStore.class) {
                if (instance == null) {
                    instance = new TripStore(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private TripStore(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE trips ("
                + "id TEXT PRIMARY KEY,"
                + "start_ts INTEGER NOT NULL,"
                + "end_ts INTEGER NOT NULL DEFAULT 0,"
                + "distance_m REAL NOT NULL DEFAULT 0,"
                + "duration_s INTEGER NOT NULL DEFAULT 0,"
                + "start_addr TEXT NOT NULL DEFAULT '',"
                + "end_addr TEXT NOT NULL DEFAULT '',"
                + "point_count INTEGER NOT NULL DEFAULT 0,"
                + "synced INTEGER NOT NULL DEFAULT 0,"
                + "updated_at INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_trips_start ON trips(start_ts DESC)");
        db.execSQL("CREATE INDEX idx_trips_synced ON trips(synced)");
        db.execSQL("CREATE TABLE points ("
                + "trip_id TEXT NOT NULL,"
                + "seq INTEGER NOT NULL,"
                + "lat REAL NOT NULL,"
                + "lon REAL NOT NULL,"
                + "ts INTEGER NOT NULL,"
                + "speed REAL NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(trip_id, seq))");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public static final class Trip {
        public String id;
        public long startTs;
        public long endTs;
        public double distanceM;
        public long durationSec;
        public String startAddr = "";
        public String endAddr = "";
        public int pointCount;
        public boolean synced;
        public long updatedAt;

        public boolean ongoing() {
            return endTs == 0L;
        }
    }

    public void createTrip(String id, long startTs) {
        ContentValues v = new ContentValues();
        v.put("id", id);
        v.put("start_ts", startTs);
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("trips", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void addPoint(String tripId, int seq, double lat, double lon, long ts, double speedMps) {
        ContentValues v = new ContentValues();
        v.put("trip_id", tripId);
        v.put("seq", seq);
        v.put("lat", lat);
        v.put("lon", lon);
        v.put("ts", ts);
        v.put("speed", speedMps);
        getWritableDatabase().insertWithOnConflict("points", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void updateProgress(String tripId, double distanceM, long durationSec, int pointCount) {
        ContentValues v = new ContentValues();
        v.put("distance_m", distanceM);
        v.put("duration_s", durationSec);
        v.put("point_count", pointCount);
        v.put("synced", 0);
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("trips", v, "id=?", new String[]{tripId});
    }

    public void updateStartAddress(String tripId, String addr) {
        updateText(tripId, "start_addr", addr);
    }

    public void updateEndAddress(String tripId, String addr) {
        updateText(tripId, "end_addr", addr);
    }

    private void updateText(String tripId, String column, String addr) {
        if (addr == null || addr.isEmpty()) {
            return;
        }
        ContentValues v = new ContentValues();
        v.put(column, addr);
        v.put("synced", 0);
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("trips", v, "id=?", new String[]{tripId});
    }

    public void finishTrip(String tripId, long endTs, double distanceM, long durationSec) {
        ContentValues v = new ContentValues();
        v.put("end_ts", endTs);
        v.put("distance_m", distanceM);
        v.put("duration_s", durationSec);
        v.put("synced", 0);
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("trips", v, "id=?", new String[]{tripId});
    }

    /** 服务刚启动时把上次异常退出遗留的未收尾行程补上 end_ts，避免永远显示“进行中”。 */
    public void closeOrphanOngoing() {
        // end_ts 取最后更新时间，没有可用时间点时退化为 start_ts+60s
        getWritableDatabase().execSQL("UPDATE trips SET end_ts = CASE WHEN updated_at > start_ts THEN updated_at ELSE start_ts + 60 END, synced = 0 WHERE end_ts = 0");
    }

    public List<Trip> getPending(int limit) {
        List<Trip> list = new ArrayList<>();
        Cursor c = getReadableDatabase().query("trips", null, "synced=0", null, null, null,
                "start_ts ASC", String.valueOf(limit));
        try {
            while (c.moveToNext()) {
                list.add(readTrip(c));
            }
        } finally {
            c.close();
        }
        return list;
    }

    public void markSynced(String id) {
        ContentValues v = new ContentValues();
        v.put("synced", 1);
        getWritableDatabase().update("trips", v, "id=?", new String[]{id});
    }

    public int countPending() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM trips WHERE synced=0", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public int countTrips() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM trips", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public Trip getTrip(String id) {
        Cursor c = getReadableDatabase().query("trips", null, "id=?", new String[]{id}, null, null, null);
        try {
            return c.moveToFirst() ? readTrip(c) : null;
        } finally {
            c.close();
        }
    }

    /** 返回该行程全部点：每项 {lat(WGS84), lon(WGS84), ts, speed}，按 seq 升序。 */
    public List<double[]> loadPoints(String tripId) {
        List<double[]> pts = new ArrayList<>();
        Cursor c = getReadableDatabase().query("points",
                new String[]{"lat", "lon", "ts", "speed"}, "trip_id=?",
                new String[]{tripId}, null, null, "seq ASC");
        try {
            while (c.moveToNext()) {
                pts.add(new double[]{c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getDouble(3)});
            }
        } finally {
            c.close();
        }
        return pts;
    }

    private static Trip readTrip(Cursor c) {
        Trip t = new Trip();
        t.id = c.getString(c.getColumnIndexOrThrow("id"));
        t.startTs = c.getLong(c.getColumnIndexOrThrow("start_ts"));
        t.endTs = c.getLong(c.getColumnIndexOrThrow("end_ts"));
        t.distanceM = c.getDouble(c.getColumnIndexOrThrow("distance_m"));
        t.durationSec = c.getLong(c.getColumnIndexOrThrow("duration_s"));
        t.startAddr = c.getString(c.getColumnIndexOrThrow("start_addr"));
        t.endAddr = c.getString(c.getColumnIndexOrThrow("end_addr"));
        t.pointCount = c.getInt(c.getColumnIndexOrThrow("point_count"));
        t.synced = c.getInt(c.getColumnIndexOrThrow("synced")) != 0;
        t.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        return t;
    }
}
