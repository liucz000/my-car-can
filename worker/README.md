# my-car-can 行程轨迹后端（Cloudflare Workers + D1）

车机端 `com.cs55.monitor` 的 `TripService` 会把每段行程（起止时间、里程、时长、起终点地址、GCJ-02 轨迹 polyline）上传到这里；4G-Car 手机 App 通过只读接口拉取行程列表和轨迹。

免费额度参考（个人用车完全够用）：Workers 每天 10 万次请求、D1 免费 5GB 存储 + 每天数百万行读。

## 一、部署（一次性，5 分钟）

在装了 Node.js 的电脑上执行（首次使用把 `wrangler` 换成 `npx wrangler`）：

```bash
cd worker

# 1. 登录 Cloudflare（浏览器里授权自己的账号）
npx wrangler login

# 2. 创建 D1 数据库
npx wrangler d1 create cs55_trips
#    输出里有一行 database_id = "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
#    把它填到 wrangler.toml 的 database_id = "..."（替换占位符）

# 3. 建表
npx wrangler d1 execute cs55_trips --remote --file=./schema.sql

# 4. 设置设备 Token（自己生成一串长随机字符串，例如 openssl rand -hex 24）
npx wrangler secret put TRIP_TOKEN

# 5. 部署
npx wrangler deploy
#    成功后输出 https://my-car-can-trips.<你的子域>.workers.dev
```

> 国内访问 `workers.dev` 偶尔不稳，建议在 Cloudflare 控制台给 Worker 绑一个自己的域名（Workers Routes / Custom Domain），车机端填自定义域名地址即可。

## 二、车机端配置

车机 App → 首页「04 定位推送」→「设置」→「云端行程轨迹 · Cloudflare Workers」：

- **Worker 地址**：`https://my-car-can-trips.<你的子域>.workers.dev`（或自定义域名，不带末尾 `/`）
- **设备 Token**：与 `TRIP_TOKEN` 一致
- **开机后台自动记录行程**：保持勾选 → 保存

保存后首次会请求「始终允许」定位权限；授权后 `TripService` 以低优先级前台服务常驻（通知栏显示「CS55 行程记录」），并在系统 `BOOT_COMPLETED` 后自动拉起，无需打开 App 界面。首页定位卡状态行会显示 `轨迹 已同步 / 待同步 N 段 / 行程中 x.x km`。

## 三、接口

除 `/api/health` 外都需要请求头 `Authorization: Bearer <TRIP_TOKEN>`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 健康检查，返回 `{ok:true, service, ts}` |
| POST | `/api/trips` | 新增/更新一条行程（按 `id` upsert；进行中行程每 30s 局部更新一次） |
| GET | `/api/trips?limit=30&before=<startTs>&device=<id>` | 行程列表，按 `startTs` 倒序，不含 `polyline` |
| GET | `/api/trips/:id` | 单条行程详情，含 `polyline` |
| DELETE | `/api/trips/:id` | 删除一条行程 |

`POST /api/trips` body（车机端已按此格式发送）：

```json
{
  "id": "20261225-083012-482",
  "deviceId": "cs55-headunit",
  "startTs": 1798143012,
  "endTs": 1798150200,
  "ongoing": 0,
  "distanceKm": 18.4,
  "durationSec": 7188,
  "startAddr": "湖北省荆门市…",
  "endAddr": "湖北省荆门市…",
  "pointCount": 246,
  "polyline": "}~pgE…"
}
```

字段约束：`id` 为 6~64 位字母数字 `_-`；`startTs/endTs` 为秒级时间戳（`endTs=0` 表示行程进行中）；`distanceKm` 0~100000；`durationSec` 0~2592000；`polyline` 是 **GCJ-02** 坐标的 Google Encoded Polyline（精度 1e5），手机端高德/腾讯地图 SDK 直接解码绘制，无需再纠偏。

列表返回示例：

```json
{
  "ok": true,
  "count": 2,
  "trips": [
    {
      "id": "20261225-083012-482",
      "deviceId": "cs55-headunit",
      "startTs": 1798143012,
      "endTs": 1798150200,
      "ongoing": false,
      "distanceKm": 18.4,
      "durationSec": 7188,
      "startAddr": "湖北省荆门市…",
      "endAddr": "湖北省荆门市…",
      "pointCount": 246,
      "updatedAt": 1798150320
    }
  ]
}
```

## 四、联调 / 自测

```bash
# 健康检查
curl https://<worker域名>/api/health

# 写一条测试行程
curl -X POST https://<worker域名>/api/trips \
  -H "Authorization: Bearer <TRIP_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"id":"test-20261225-001","deviceId":"cs55-headunit","startTs":1798143012,"endTs":1798150200,"ongoing":0,"distanceKm":1.2,"durationSec":688,"startAddr":"测试起点","endAddr":"测试终点","pointCount":2,"polyline":"_p~iF~ps|U_ulLnnqC"}'

# 查列表 / 查详情
curl -H "Authorization: Bearer <TRIP_TOKEN>" "https://<worker域名>/api/trips?limit=10"
curl -H "Authorization: Bearer <TRIP_TOKEN>" "https://<worker域名>/api/trips/test-20261225-001"

# 删除测试数据
curl -X DELETE -H "Authorization: Bearer <TRIP_TOKEN>" "https://<worker域名>/api/trips/test-20261225-001"
```

本地离线开发（不需要 Cloudflare 账号）：

```bash
npx wrangler dev --local --d1 DB=cs55_trips --persist-to .wrangler/state
# 首次前先建表：npx wrangler d1 execute cs55_trips --local --file=./schema.sql
# 本地 token 用 --var TRIP_TOKEN:devtoken 或写进 .dev.vars（已 gitignore）
```

## 五、手机端（4G-Car）对接要点

- 列表页：`GET /api/trips?limit=50` 按 `startTs` 倒序展示出发时间、起终点地址、里程、时长。
- 轨迹页：`GET /api/trips/{id}` 取 `polyline` → `Polyline` 解码（高德 `BitmapDescriptorFactory` / 腾讯 `PolylineOptions` 均有现成解码或自行按 1e5 精度解码）→ 画线 + 起终点 Marker。
- 行程进行中可轮询列表/详情（`ongoing: true` 时每 30s 会更新），不需要推送/长连接。
