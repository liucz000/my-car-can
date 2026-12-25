/**
 * my-car-can 行程轨迹后端：Cloudflare Worker + D1
 *
 * 认证：请求头 Authorization: Bearer <TRIP_TOKEN>（wrangler secret put TRIP_TOKEN）
 * 接口：
 *   GET    /api/health                          健康检查（无需鉴权）
 *   POST   /api/trips                           新增 / 更新一条行程（含 polyline）
 *   GET    /api/trips?limit=&before=&device=    行程列表（按出发时间倒序，不含 polyline）
 *   GET    /api/trips/:id                       单条行程详情（含 polyline）
 *   DELETE /api/trips/:id                       删除一条行程
 *   POST   /api/live                            上报一条实时位置（主推送通道）
 *   GET    /api/live?device=                    读取设备最近位置
 *
 * polyline 为 GCJ-02 坐标的 Google Encoded Polyline（精度 1e5），
 * 4G-Car 手机端用高德 / 腾讯地图 SDK 直接解码即可绘制。
 */

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": "*",
    },
  });
}

function fail(status, error) {
  return json({ ok: false, error }, status);
}

function timingSafeEqualStr(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function authorized(request, env) {
  const token = env.TRIP_TOKEN;
  if (!token) return false;
  const header = request.headers.get("Authorization") || "";
  if (!header.startsWith("Bearer ")) return false;
  return timingSafeEqualStr(header.slice(7).trim(), token);
}

function rowToTrip(row, withPolyline) {
  const t = {
    id: row.id,
    deviceId: row.device_id || "",
    startTs: row.start_ts,
    endTs: row.end_ts,
    ongoing: !!row.ongoing,
    distanceKm: row.distance_km,
    durationSec: row.duration_sec,
    startAddr: row.start_addr || "",
    endAddr: row.end_addr || "",
    pointCount: row.point_count,
    updatedAt: row.updated_at,
  };
  if (withPolyline) t.polyline = row.polyline || "";
  return t;
}

function parseIntField(v, min, max) {
  if (typeof v !== "number" || !Number.isFinite(v) || !Number.isInteger(v)) return null;
  if (v < min || v > max) return null;
  return v;
}

function parseNumField(v, min, max) {
  if (typeof v !== "number" || !Number.isFinite(v)) return null;
  if (v < min || v > max) return null;
  return Math.round(v * 1000) / 1000;
}

function parseStrField(v, maxLen) {
  if (v === undefined || v === null) return "";
  if (typeof v !== "string") return null;
  if (v.length > maxLen) return null;
  return v;
}

async function handleUpsert(request, env) {
  let body;
  try {
    body = await request.json();
  } catch (e) {
    return fail(400, "invalid json");
  }
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    return fail(400, "invalid body");
  }

  const id = typeof body.id === "string" && /^[A-Za-z0-9_-]{6,64}$/.test(body.id) ? body.id : null;
  if (!id) return fail(400, "invalid id");

  const startTs = parseIntField(body.startTs, 946684800, 4102444800);
  if (startTs === null) return fail(400, "invalid startTs");

  const endTs = parseIntField(body.endTs === undefined ? 0 : body.endTs, 0, 4102444800);
  if (endTs === null || (endTs !== 0 && endTs < startTs)) return fail(400, "invalid endTs");

  const distanceKm = parseNumField(body.distanceKm === undefined ? 0 : body.distanceKm, 0, 100000);
  if (distanceKm === null) return fail(400, "invalid distanceKm");

  const durationSec = parseIntField(body.durationSec === undefined ? 0 : body.durationSec, 0, 2592000);
  if (durationSec === null) return fail(400, "invalid durationSec");

  const deviceId = parseStrField(body.deviceId, 64);
  const startAddr = parseStrField(body.startAddr, 300);
  const endAddr = parseStrField(body.endAddr, 300);
  const polyline = parseStrField(body.polyline, 4000000);
  if (deviceId === null || startAddr === null || endAddr === null || polyline === null) {
    return fail(400, "invalid text field");
  }

  const pointCount = parseIntField(body.pointCount === undefined ? 0 : body.pointCount, 0, 500000);
  if (pointCount === null) return fail(400, "invalid pointCount");

  const ongoing = endTs === 0 ? 1 : 0;
  const now = Math.floor(Date.now() / 1000);

  await env.DB.prepare(
    "INSERT INTO trips (id, device_id, start_ts, end_ts, ongoing, distance_km, duration_sec, start_addr, end_addr, polyline, point_count, updated_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
      "ON CONFLICT(id) DO UPDATE SET " +
      "device_id = excluded.device_id, start_ts = excluded.start_ts, end_ts = excluded.end_ts, ongoing = excluded.ongoing, " +
      "distance_km = excluded.distance_km, duration_sec = excluded.duration_sec, start_addr = excluded.start_addr, " +
      "end_addr = excluded.end_addr, polyline = excluded.polyline, point_count = excluded.point_count, updated_at = excluded.updated_at"
  )
    .bind(id, deviceId, startTs, endTs, ongoing, distanceKm, durationSec, startAddr, endAddr, polyline, pointCount, now)
    .run();

  return json({ ok: true, id, updatedAt: now });
}

async function handleList(env, url) {
  const limitRaw = url.searchParams.get("limit");
  let limit = 30;
  if (limitRaw !== null) {
    const n = Number(limitRaw);
    if (!Number.isInteger(n) || n < 1 || n > 100) return fail(400, "invalid limit");
    limit = n;
  }
  const beforeRaw = url.searchParams.get("before");
  let before = null;
  if (beforeRaw !== null) {
    const n = Number(beforeRaw);
    if (!Number.isFinite(n) || n <= 0) return fail(400, "invalid before");
    before = Math.floor(n);
  }
  const device = url.searchParams.get("device");

  const cols = "id, device_id, start_ts, end_ts, ongoing, distance_km, duration_sec, start_addr, end_addr, point_count, updated_at";
  let stmt;
  if (device && before !== null) {
    stmt = env.DB.prepare(`SELECT ${cols} FROM trips WHERE device_id = ? AND start_ts < ? ORDER BY start_ts DESC LIMIT ?`).bind(device, before, limit);
  } else if (device) {
    stmt = env.DB.prepare(`SELECT ${cols} FROM trips WHERE device_id = ? ORDER BY start_ts DESC LIMIT ?`).bind(device, limit);
  } else if (before !== null) {
    stmt = env.DB.prepare(`SELECT ${cols} FROM trips WHERE start_ts < ? ORDER BY start_ts DESC LIMIT ?`).bind(before, limit);
  } else {
    stmt = env.DB.prepare(`SELECT ${cols} FROM trips ORDER BY start_ts DESC LIMIT ?`).bind(limit);
  }
  const res = await stmt.all();
  const rows = (res && res.results) || [];
  return json({ ok: true, count: rows.length, trips: rows.map((r) => rowToTrip(r, false)) });
}

async function handleGet(env, id) {
  const row = await env.DB.prepare("SELECT * FROM trips WHERE id = ?").bind(id).first();
  if (!row) return fail(404, "trip not found");
  return json({ ok: true, trip: rowToTrip(row, true) });
}

// ---------------- 实时位置（主推送通道） ----------------

async function handleLivePost(request, env) {
  let body;
  try {
    body = await request.json();
  } catch (e) {
    return fail(400, "invalid json");
  }
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    return fail(400, "invalid body");
  }

  const lat = parseNumField(body.lat, -90, 90);
  const lon = parseNumField(body.lon, -180, 180);
  if (lat === null || lon === null) return fail(400, "invalid lat/lon");

  const ts = parseIntField(body.ts === undefined ? Math.floor(Date.now() / 1000) : body.ts, 946684800, 4102444800);
  if (ts === null) return fail(400, "invalid ts");

  const deviceId = parseStrField(body.deviceId, 64) || "cs55-headunit";
  const kind = parseStrField(body.kind, 32);
  const addr = parseStrField(body.addr, 300);
  const note = parseStrField(body.note, 200);
  if (kind === null || addr === null || note === null) return fail(400, "invalid text field");

  const acc = body.acc === undefined || body.acc === null ? null : parseNumField(body.acc, 0, 100000);
  const speed = body.speed === undefined || body.speed === null ? null : parseNumField(body.speed, 0, 500);

  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare(
    "INSERT INTO live (device_id, lat, lon, ts, acc, speed, addr, kind, note, updated_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
      "ON CONFLICT(device_id) DO UPDATE SET " +
      "lat = excluded.lat, lon = excluded.lon, ts = excluded.ts, acc = excluded.acc, " +
      "speed = excluded.speed, addr = excluded.addr, kind = excluded.kind, " +
      "note = excluded.note, updated_at = excluded.updated_at"
  )
    .bind(deviceId, lat, lon, ts, acc, speed, addr, kind, note, now)
    .run();

  return json({ ok: true, deviceId, ts, updatedAt: now });
}

async function handleLiveGet(env, url) {
  const device = url.searchParams.get("device") || "cs55-headunit";
  const row = await env.DB.prepare("SELECT * FROM live WHERE device_id = ?").bind(device).first();
  if (!row) return json({ ok: true, live: null });
  return json({
    ok: true,
    live: {
      deviceId: row.device_id,
      lat: row.lat,
      lon: row.lon,
      ts: row.ts,
      acc: row.acc,
      speed: row.speed,
      addr: row.addr || "",
      kind: row.kind || "",
      note: row.note || "",
      updatedAt: row.updated_at,
    },
  });
}

async function handleDelete(env, id) {
  const res = await env.DB.prepare("DELETE FROM trips WHERE id = ?").bind(id).run();
  const changes = res && res.meta && typeof res.meta.changes === "number" ? res.meta.changes : 0;
  return json({ ok: true, id, deleted: changes > 0 });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    if (request.method === "OPTIONS") {
      return new Response(null, {
        status: 204,
        headers: {
          "access-control-allow-origin": "*",
          "access-control-allow-methods": "GET,POST,DELETE,OPTIONS",
          "access-control-allow-headers": "Authorization, Content-Type",
          "access-control-max-age": "86400",
        },
      });
    }

    if (!env.DB) return fail(500, "D1 binding DB missing");

    if (path === "/api/health" && request.method === "GET") {
      return json({ ok: true, service: "my-car-can-trips", ts: Math.floor(Date.now() / 1000) });
    }
    if (!path.startsWith("/api/")) return fail(404, "not found");
    if (!authorized(request, env)) return fail(401, "unauthorized");

    try {
      if (path === "/api/live") {
        if (request.method === "POST") return await handleLivePost(request, env);
        if (request.method === "GET") return await handleLiveGet(env, url);
        return fail(405, "method not allowed");
      }
      if (path === "/api/trips") {
        if (request.method === "POST") return await handleUpsert(request, env);
        if (request.method === "GET") return await handleList(env, url);
        return fail(405, "method not allowed");
      }
      if (path.startsWith("/api/trips/")) {
        let id;
        try {
          id = decodeURIComponent(path.slice("/api/trips/".length));
        } catch (e) {
          return fail(400, "invalid id");
        }
        if (!/^[A-Za-z0-9_-]{1,64}$/.test(id)) return fail(400, "invalid id");
        if (request.method === "GET") return await handleGet(env, id);
        if (request.method === "DELETE") return await handleDelete(env, id);
        return fail(405, "method not allowed");
      }
      return fail(404, "not found");
    } catch (e) {
      return fail(500, "internal error: " + (e && e.message ? e.message : "unknown"));
    }
  },
};
