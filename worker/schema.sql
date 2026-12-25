-- my-car-can 行程轨迹表（Cloudflare D1 / SQLite）
-- 执行：wrangler d1 execute cs55_trips --remote --file=./schema.sql

CREATE TABLE IF NOT EXISTS trips (
  id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL DEFAULT '',
  start_ts INTEGER NOT NULL,
  end_ts INTEGER NOT NULL DEFAULT 0,
  ongoing INTEGER NOT NULL DEFAULT 0,
  distance_km REAL NOT NULL DEFAULT 0,
  duration_sec INTEGER NOT NULL DEFAULT 0,
  start_addr TEXT NOT NULL DEFAULT '',
  end_addr TEXT NOT NULL DEFAULT '',
  polyline TEXT NOT NULL DEFAULT '',
  point_count INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_trips_start_ts ON trips(start_ts DESC);
CREATE INDEX IF NOT EXISTS idx_trips_device_start ON trips(device_id, start_ts DESC);

-- 实时位置（主推送通道）：每台设备只保留最近一个点
CREATE TABLE IF NOT EXISTS live (
  device_id TEXT PRIMARY KEY,
  lat REAL NOT NULL,
  lon REAL NOT NULL,
  ts INTEGER NOT NULL,
  acc REAL,
  speed REAL,
  addr TEXT NOT NULL DEFAULT '',
  kind TEXT NOT NULL DEFAULT '',
  note TEXT NOT NULL DEFAULT '',
  updated_at INTEGER NOT NULL
);
