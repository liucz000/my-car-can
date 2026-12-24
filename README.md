# 长安 CS55 车机车辆信息监控（AI 交接说明）

本文档面向后续接手调试的 AI / 开发者，说明项目目标、逆向结论、代码结构、构建签名方式、已知问题以及后续接入 OBD/CAN 的路线。

---

## 1. 项目目标与边界

- 车型：19 款长安 CS55（车机协议菜单选择：18 款 CS55）
- 协议盒：`RZ-ChAn04`
- 车机系统：Android 10（API 29）
- 应用类型：只读车辆信息展示，**不下发任何控制/写入指令**
- 运行方式：使用 `android.uid.system` + 车机 platform 签名安装
- 当前显示（v1.8）：
  - 2019 款长安 CS55 俯视车模：车门 / 前舱盖 / 后备箱状态与四轮胎压 / 胎温直接标注在车模对应位置
  - 瞬时油耗 / 单程油耗（原始值目前为 0，见后文）
  - 行车里程（已修复为 `raw / 10`，单位 km）
  - 方向盘角度（MainServer module 0 code 41）
  - 定位推送：当前位置地址 + 企业微信机器人卡片（移植自 CarTripNotifier）
  - 全量 `updateCode` 调试流覆盖层

> **v1.8.1 变更**
> - `TripConfig` 内置默认云端行程配置：Worker 地址默认 `https://trips.lcz.dpdns.org`，设备 Token 默认使用已部署 Worker 的 `TRIP_TOKEN`（常量 `DEFAULT_WORKER_URL` / `DEFAULT_TOKEN`）。未在设置页填写或留空时自动使用默认值，安装后仅需授予「始终允许」定位即可自动记录并上传；设置页中仍可修改覆盖。
> - 版本 1.8.1(10)。

> **v1.8 变更**
> - 新增行程记录与轨迹云端同步：`com.cs55.monitor.trip`（`TripService` / `TripStore` / `TripUploader` / `PolylineCodec` / `TripConfig` / `TripState` / `BootReceiver`）。独立于企业微信推送，按 GPS 速度自动判定行程，每约 5s 或 ≥20m 采一点写本地 SQLite（`trips.db`），每 30s 及行程结束时上传到 Cloudflare Worker（`worker/`，Workers + D1），轨迹以 GCJ-02 的 Google Encoded Polyline 存储，供 4G-Car 手机 App 拉取列表与轨迹。
> - 后台开机自启：新增 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `QUICKBOOT_POWERON` 接收器 `BootReceiver`，开机后自动拉起 `TripService` 前台服务（`foregroundServiceType=location`，低优先级常驻通知）；设置页新增「云端行程轨迹」配置（Worker 地址、设备 Token、开机自动记录开关），App 打开时也会自动请求「始终允许」定位权限并兜底启动服务。
> - 首页定位卡状态行追加 `轨迹 已同步 / 待同步 N 段 / 行程中 x.x km / 仅记录本地`。版本 1.8(9)。

> **v1.7 变更**
> - 主界面改为横屏两列 Bento 深色卡片布局（`screenOrientation=sensorLandscape`），删除顶部标题栏与连接状态胶囊，连接状态移入底部调试横条。
> - 新增 `CarStatusView`：基于 `res/drawable-nodpi/car_cs55.webp`（2019 款 CS55 俯视车模）自绘，6 个车门状态胶囊贴在对应位置、4 个胎压块（胎压 bar + 胎温 + 报警）放在四轮角落并用引线连到车轮。
> - 新增 `SteeringGaugeView`：大号角度值 + 随角度旋转的方向盘图标 + 滑轨 + 原始值脚注（`READ RAW · 中心 · 上限`）。
> - 能耗卡改为「瞬时油耗 / 单程油耗 / 行车里程」紧凑三栏；定位推送卡单行摘要 + 坐标行 + 4 个操作按钮；底部调试条只保留摘要与「打开全量 updateCode →」入口，全屏调试覆盖层保留。
> - 删除 `DoorDiagramView`、`TireDiagramView`、`CockpitBackgroundDrawable`；统一 `colors.xml` / `styles.xml` 为新调色板与卡片样式；版本 1.7(8)。

> **v1.6 变更**
> - 移除读不到数据的占位功能：电瓶电压、油量、转速 / 水温 / 涡轮压力（含 `GaugeView`、`Cs55Protocol` 中 `-1` 槽位与 BatteryManager 接收器）。
> - 新增 `05 定位推送` 面板、`PushSettingsActivity`、`LocationPushService`（`foregroundServiceType=location`）与 `com.cs55.monitor.push` 子包：GPS/网络定位 → WGS84→GCJ-02 → 高德逆地理（和风兜底）→ 企业微信机器人 News/Markdown 卡片，带落盘离线队列。
> - 原 CarTripNotifier 用转速判定点火/熄火，本车没有转速，改为 GPS 速度判定行程：≥15km/h 持续 10s 算「出发」，<3km/h 持续 120s 算「停车」；另有「立即推送」手动推送当前位置。

### 重要安全约束

1. **不要添加 `cmd()` / 写操作**，当前项目只读。
2. 不要修改系统属性、不要向 CAN 总线发送帧。
3. `sharedUserId=android.uid.system` 权限很高，新增功能必须保持最小范围。
4. 公开仓库中的 `signing/` 是 7862 / 方易通公版 platform 测试密钥（见第 6 节），不是私有新密钥；不要把它替换成真正的私有密钥后提交。

---

## 2. 逆向分析结论（核心事实）

分析对象：

- `/workspace/.uploads/190000000_com.syu.ms.zip`（MainServer，包名 `com.syu.ms`）
- `/workspace/.uploads/0b22395b-..._190000000_com.syu.canbus.apk`（`com.syu.canbus`）
- 实车日志（1.txt，231 条事件，`canbusId=3932612`）

### 2.1 车型与协议

| 项目 | 值 |
|---|---|
| 实车 `DataCanbus.DATA[1000]` | `3932612` |
| 对应常量 | `CAR_452_RZC_ChangAn_18CS55_H` |
| 兼容另一 ID | `7406007` = `CAR_439_RZC_ChangAn_18CS55` |
| 共用 Callback | `Callback_0439_RZC_Changan_CX70` |
| 回调注册范围 | `0..213` + `1000` |
| 原 UI 页面 | `RzcChanganCX70IndexAct` / `SetFunc` / `TireAct`（只有车门/设置/胎压，无油量/油耗页） |

**结论：`7406007` 和 `3932612` 在 APK 中走同一套 `Callback_0439`，数据码和换算一致。**

### 2.2 0439 数据码表（已确认/推断）

| code | 含义 | 换算/说明 | 状态 |
|---|---|---|---|
| 0 | 发动机盖 | 0 关 / 非 0 开 | 已实现 |
| 1~4 | 左前/右前/左后/右后门 | 0 关 / 非 0 开 | 已实现 |
| 5 | 后备箱 | 0 关 / 非 0 开 | 已实现 |
| 98 | `U_OPTIMAL_OIL_EXPEND` | 日志恒 0；推测驾驶模式/最优油耗，不是油量 | 未用 |
| 99 | `U_CUR_OIL_EXPEND` | 日志恒 0；原 UI 无展示，单位未确认 | 已显示，待校准 |
| 100 | `U_DRIVING_MILEAGE` | **原始值 × 0.1 km**，实车确认 27 → 2.7 km | 已修复 |
| 101 | `U_CUR_TRIP_OIL_EXPEND` | 日志恒 0 | 已显示，待校准 |
| 102~105 | 四轮胎压 | `255` 无效；`kPa = raw * 1.428 - 10` | 已实现 |
| 106~109 | 四轮胎温 | `255` 无效；`℃ = raw - 40` | 已实现 |
| 110~113 | 胎压报警位域 | bit3 高温、bit7 传感器故障、bit6 低电、bit5 丢失、bit4 快漏、低 3 位压力报警 | 已实现 |
| 114~137 | 车辆舒适/锁车/灯光等设置 | 详见 `Cs55Protocol.debugLabel()` | 调试可看 |
| 138~172 | 驾驶辅助/灯光/氛围灯/仪表设置 | 详见 `debugLabel()` | 调试可看 |
| 173~213 | `U_D52_*` / `U_CARINF_D53_*` 原始位域/字节 | 日志中初始全为 0，实车运行期间也未见变化 | 仅调试 |
| 1000 | `canbusId` | 实车 `3932612` | 已识别 |
| 1037 | MainServer 下发的特征/ID | 日志值 `2031910`，不是车辆传感器数据 | 忽略 |

### 2.3 日志中确认“没有”的数据

实车日志覆盖了 0~213 全量 code，结论：

- **没有**转速 updateCode
- **没有**水温 updateCode
- **没有**涡轮压力 updateCode
- **没有**油量/剩余油量 updateCode
- **没有**电瓶电压 updateCode
- **没有**方向盘角度 updateCode（CANBUS 侧没有）
- `99` / `101` 油耗值一直为 0
- `98` 一直为 0
- `173~213` 原始字段一直为 0
- 唯一额外 code 是 `1037=[2031910]`

因此不要再从 `Callback_0439_RZC_Changan_CX70` 里找转速/水温/涡轮/油量/电压；这些必须走 OBD、原始 CAN，或 MainServer 其他模块。

### 2.4 电压数据来源（历史：v1.6 已移除该占位）

0439 回调没有电压码。v1.5 曾用如下实现（v1.6 已整体删除）：

1. 监听 `Intent.ACTION_BATTERY_CHANGED`
2. 读取 `BatteryManager.EXTRA_VOLTAGE`（mV）
3. 没有有效值时读取 sysfs：
   - `/sys/class/power_supply/battery/voltage_now`
   - `/sys/class/power_supply/battery/voltage_avg`
   - `/sys/class/power_supply/battery/batt_vol`

注意：这是 **Android 系统电池服务**，部分车机可能显示 5V/4.2V 模拟电压，而不是 12V 电瓶电压。需要在实车确认；如果不准，后续需要从 MCU/原车 CAN/OBD 获取。

### 2.5 方向盘角度数据来源（MainServer module 0）

这是从 `com.syu.ms` 逆向出的额外通道，不在 0439 回调内：

- MainServer 模块映射：`a.g.p2(int)` 中 `module 0 -> u0.i`，`module 7 -> k0.gt`
- `u0.d.y3(int raw)`：
  - 写入 `u0.b.L2`（日志字符串 `DataMain.sSteerAngle`）
  - 调用 `I3(41, raw)`，即 **module 0 updateCode = 41**
- `u0.d.y3()` 由 `z.i` 处理 MCU 数据包 `case 100` 调用：
  `u0.d.y3(bArr[i6+1] & 255)`
- `i1.w` 中用它做轨迹角度映射，说明其中心/范围与 `persist.fyt.track_angle_max` 有关：
  - 默认 `persist.fyt.track_angle_max = 40`
  - 代码中 `f2882c = max * 4`，初始 `L2 = f2882c / 2 = max * 2 = 80`
  - 换算：`角度 = (raw - max*2) / 2.0f`（度）
  - 直行时预期 `RAW ≈ 80`，范围约 `0..160` 对应 `-40°..+40°`
  - 该公式是**根据反编译推断**，需要实车验证：如果直行 RAW 不是 80，以实车 RAW 中心重新校准

当前 `CanbusClient` 连接：

- `toolkit.getRemoteModule(7)` → CANBUS，注册 0..213 + 1000
- `toolkit.getRemoteModule(0)` → MAIN，注册 code 41

调试覆盖层会显示 `[MAIN] code=41 (方向盘角度原始值)`。

如果实车一直显示“等待 MAIN module code 41”，说明 RZ-ChAn04/MCU 没有把角度上报给 MainServer，需要 OBD/原始 CAN 补充。

### 2.6 油量 / 油耗现状（历史：v1.6 已移除油量占位）

- 0439 协议无剩余油量字段，日志确认全量 code 中没有油量
- v1.5 曾预留 `U_FUEL_LEVEL = -1` 占位卡片（v1.6 已删除）
- 油耗 99/101：
  - 原 `com.syu.canbus` 没有 18 款 CS55 的油耗 UI
  - 当前按 `0.1 L/100km` 估算（`OIL_SCALE_L_PER_100KM = 0.1f`）
  - 但日志中值恒为 0，所以没有实际校准依据
- 后续接入 OBD PID `2F` 可尝试读油量；如果车不支持，需要原始 CAN 找油量报文

---

## 3. 代码结构与实现原理

### 3.1 目录树

```text
Cs55Monitor/
├── .github/workflows/build-release.yml   # GitHub Actions 构建+签名+artifact
├── app/build.gradle                      # compileSdk 30, min/target 29, version 1.8(9)
├── app/src/main/AndroidManifest.xml      # sharedUserId=android.uid.system + 定位/前台服务权限
├── app/src/main/java/com/cs55/monitor/
│   ├── MainActivity.java                 # UI、定位推送面板、调试覆盖层、状态渲染
│   ├── PushSettingsActivity.java         # 设置页（云端行程、Key / webhook / 模板 / 自动行程）
│   ├── CanbusClient.java                 # 绑定 MainServer，module 7 + module 0 注册/回调/重连
│   ├── Cs55Protocol.java                 # 0439 code 定义、换算、Snapshot、调试标签
│   ├── CarStatusView.java                # 自绘 CS55 俯视车模 + 车门状态 + 四轮胎压/胎温
│   ├── SteeringGaugeView.java            # 自绘方向盘角度表盘（旋转方向盘 + 滑轨）
│   ├── push/                             # 定位推送模块（Java 移植自 CarTripNotifier）
│       ├── PushConfig.java               # SharedPreferences：高德/和风 Key、webhook、模板、开关
│       ├── LocationFix.java / AddressInfo.java / LiveState.java
│       ├── GeoTransform.java             # WGS84 → GCJ-02
│       ├── LocationEngine.java           # GPS + 网络定位，综合误差选点，800ms 限频
│       ├── AddressResolver.java          # 高德逆地理为主、和风兜底，45s/40m 缓存
│       ├── HttpLite.java                 # HttpURLConnection GET/POST
│       ├── TemplateRenderer.java         # 占位符替换 + JSON 转义
│       ├── WeComBot.java                 # 企业微信机器人发送 + errcode 校验
│       ├── Outbox.java                   # 落盘离线队列、幂等、指数退避
│       ├── PushCards.java                # 占位符取值（当前位置 / 出发 / 停车）
│       └── LocationPushService.java      # 定位推送前台服务
│   └── trip/                             # 行程记录与 Cloudflare 轨迹同步（v1.8）
│       ├── TripService.java              # 行程记录前台服务（开机自启，GPS 速度状态机 + 采点 + 定时上传）
│       ├── TripStore.java                # SQLite（trips.db）：trips 表 + points 表（WGS84）
│       ├── TripUploader.java             # POST {worker}/api/trips（Bearer Token）
│       ├── PolylineCodec.java            # Google Encoded Polyline 编码（精度 1e5）
│       ├── TripConfig.java               # SharedPreferences：worker_url / token / auto_record
│       ├── TripState.java                # 行程服务实时状态（首页状态行读取）
│       └── BootReceiver.java             # BOOT_COMPLETED 等广播 → 后台拉起 TripService
├── app/src/main/java/com/syu/ipc/        # 兼容 MainServer 的 AIDL 接口副本
│   ├── IRemoteToolkit.java
│   ├── IRemoteModule.java
│   ├── IModuleCallback.java
│   └── ModuleObject.java
├── app/src/main/res/layout/activity_main.xml
├── app/src/main/res/layout/activity_push_settings.xml
├── app/src/main/res/values/{colors,styles}.xml
├── app/src/main/res/drawable/...         # 卡片/按钮/徽章等新样式 drawable
├── app/src/main/res/drawable-nodpi/car_cs55.webp  # 2019 CS55 俯视车模（透明底）
├── signing/
│   ├── platform.pk8                      # 公版 platform 私钥
│   └── platform.x509.pem                 # 公版 platform 证书
├── worker/                               # Cloudflare Workers + D1 行程后端
│   ├── src/index.js                      # Worker 路由：/api/health、/api/trips、/api/trips/:id
│   ├── schema.sql                        # D1 建表（trips）
│   ├── wrangler.toml                     # Worker / D1 绑定配置
│   └── README.md                         # 部署步骤、接口说明、curl 自测、手机端对接
└── README.md
```

### 3.2 AIDL 兼容层

原 APK 中 `com.syu.ipc` 的接口被复制到本项目同名 package 下，保证 Binder 事务码一致：

- `IRemoteToolkit.getRemoteModule(int)`
- `IRemoteModule.register(IModuleCallback, int code, int flag)`
- `IRemoteModule.unregister(IModuleCallback, int code)`
- `IModuleCallback.update(int updateCode, int[] ints, float[] flts, String[] strs)`

客户端绑定：

```java
Intent intent = new Intent("com.syu.ms.toolkit");
intent.setComponent(new ComponentName("com.syu.ms", "app.ToolkitService"));
appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE);
```

### 3.3 CanbusClient 逻辑

- 启动时 `start()`：
  - 重置状态（`canbusId=-1`、`data[]`、`seen[]`、调试序号、方向盘原始值）
  - 绑定 `ToolkitService`
- `onServiceConnected`：
  1. `getRemoteModule(7)`，注册 `REGISTER_CODES = [0..213, 1000]`
  2. `getRemoteModule(0)`，注册 `MAIN_CODE_STEERING = 41`
  3. 失败则重试（延迟 1500ms）
- CANBUS 回调：
  - 每次回调构造 `DebugEvent`，记录时间、序号、来源 `CAN`、code、原始 `ints/flts/strs`
  - 更新 `data[code]`、`seen[code]`、`canbusId`、`lastCode`
  - 构造不可变 `Snapshot`（数组 clone），切回主线程通知 listener
  - 同时 `Log.d("CS55_DEBUG", event.formatLine())`
- MAIN 回调：
  - 只处理 code 41；记录 `steeringRaw`、`steeringSeen`、`steeringUpdateMs`
  - 同样生成 `DebugEvent`（来源 `MAIN`）和 `Snapshot`
- `stop()`：
  - 取消重试
  - 注销 214 个 CANBUS code 和 MAIN code 41
  - `unbindService`
- 线程：
  - Binder 回调在 Binder 线程 → `synchronized(lock)` 更新状态
  - `mainHandler.post` 到主线程通知 UI
  - `started` / `bound` 为 `volatile`

### 3.4 Snapshot 设计

`Cs55Protocol.Snapshot` 持有：

- `canbusId`
- `values[214]`、`seen[214]`
- `lastCode`、`lastUpdateMs`
- `steeringRaw`、`steeringSeen`、`steeringUpdateMs`

UI 每次收到 Snapshot 全量重绘文本/自定义 View；数据量很小，不会造成性能问题。

### 3.5 里程修复逻辑

`Cs55Protocol.mileageValueText()`：

```java
return String.format(Locale.US, "%.1f", raw / 10.0f);
```

日志验证：

```text
#101 code=100 ints=[25]  -> 2.5 km
#217 code=100 ints=[26]  -> 2.6 km
#218 code=100 ints=[27]  -> 2.7 km
#219 code=100 ints=[28]  -> 2.8 km
```

### 3.6 调试模式

- `CanbusClient` 固定注册全量 `0..213` + `1000`（不是可切换；当前整个版本就是调试版）
- `MainActivity` 的覆盖层：
  - `btnOpenDebug` 显示 `debugOverlay`
  - 统计：事件总数、不同 code 集合（`TreeSet<Integer>`）、保留条数、`canbusId`
  - 每个 code 用 `Cs55Protocol.debugLabel(code)` 显示中文标签
  - `ListView` 最多保留 `MAX_DEBUG_LINES = 1000` 条
  - 按钮：复制日志、清空、返回
- logcat 过滤：

```bash
adb logcat -s CS55_DEBUG
```

日志行格式：

```text
08:03:47.233  #101  [CAN]  code=100 (行车里程 (raw×0.1km))  ints=[25]
08:xx:xx.xxx  #x    [MAIN] code=41 (方向盘角度原始值)  ints=[80]
```

### 3.7 UI 结构（v1.7 Bento 布局）

`activity_main.xml` 为横屏两列布局（根 `FrameLayout` 背景 `@color/bg_cockpit`，无顶部标题栏）：

1. 左列 `01 / 车身 · 胎压 BODY / TPMS`（`panelCar`）
   - 标题行：`tvDoorBadge`（N 门关闭 / N 门打开 / 等待数据）、`tvTireBadge`（胎压正常 / 胎压异常 / 胎压 --）
   - `CarStatusView` `carStatus`：CS55 俯视车模，6 个门胶囊（前舱盖 / 左前门 / 右前门 / 左后门 / 右后门 / 后备箱，关闭绿 / 打开红 / 未收到灰），4 个胎压块（左前 FL、右前 FR、左后 RL、右后 RR；`%.2f bar` + 胎温 + 胎压比例条；报警变红）
2. 右列上半并排：
   - `02 / 转向 STEERING`：`SteeringGaugeView` `steerGauge`（角度值、旋转方向盘、滑轨、脚注 `RAW · 中心 · 上限`）
   - `03 / 能耗 ECONOMY`：`tvOilCurrent`（瞬时油耗 L/100km）、`tvOilTrip`（单程油耗）、`tvMileage`（行车里程 km）
3. 右列 `04 / 定位推送 LOCATION`（`panelLocation`）
   - `tvLocAddress` / `tvLocDetail` / `tvLocStatus`（单行摘要）/ `tvLocCoords` / `tvLocBadge`
   - 按钮：`btnLocStart` 启动推送、`btnLocPush` 立即推送、`btnLocSettings` 设置、`btnLocStop` 停止
4. 底部调试横条（`panelDebug`）：`tvStatus` 连接状态（● 绿/琥珀/红）、`tvDebugStrip`（事件 / code / 保留条数）、`btnOpenDebug`「打开全量 updateCode →」
5. `debugOverlay` 全屏覆盖层（`tvDebugSummary` / `tvDebugCodes` / `lvDebug` / `btnCopyDebug` / `btnClearDebug` / `btnCloseDebug`）

### 3.8 定位推送模块

- `LocationPushService`：`foregroundServiceType=location` 的前台服务，主线程 tick（1s）负责地址限频解析（10s）、行程判定、离线队列补发（15s）、通知刷新（5s）；网络/逆地理/推送都在单线程 `ioExec` 上串行执行。
- 行程判定（无转速的替代方案）：GPS 速度 ≥15km/h 持续 10s → 推「车辆出发」卡片；<3km/h 持续 120s → 推「车辆停车」卡片（里程/时长由定位积分 + haversine 得出，带跳点过滤与 200km/h 上限）。
- 地址：`GeoTransform` 把 GPS 的 WGS84 转 GCJ-02 后请求高德 `v3/geocode/regeo`（`extensions=all`，取省/市/区/镇/街道/门牌/POI/邻近道路）；失败时用和风 `geoapi`（WGS84 两位小数）兜底。两者都没配置时显示「未配置 Key」。
- 推送：模板是整段企业微信 JSON body，占位符 `{标题} {描述} {地址} {道路} {下条道路} {poi} {坐标} {精度} {距离} {时长} {时间} {链接} {图片} {行程号}`；渲染时做 JSON 转义；发送失败进入 `/data/data/com.cs55.monitor/files/outbox.json` 离线队列，指数退避重试（20s 起，最长 10 分钟）。
- 设置页：高德 Key（必填）、和风 Key（可选）、企业微信 webhook（https）、News/Markdown 选择、模板编辑、自动行程开关（默认开）。
- 权限：`INTERNET`、`ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_LOCATION`、`POST_NOTIFICATIONS`；Android 10 首次点「启动推送」会弹定位授权。

### 3.9 行程记录与云端同步（v1.8）

- **服务**：`TripService`（location 类型前台服务，通知渠道 `trip_record`，常驻低优先级通知），独立于企业微信 `LocationPushService`；两者可同时运行。
- **行程判定**：与推送服务同一套 GPS 速度状态机——速度 ≥15km/h 持续 10s 出发，<3km/h 持续 120s 停车；行程中超过 10 分钟没有新定位也会自动收尾（地库/断电场景）。服务异常退出后重启时 `TripStore.closeOrphanOngoing()` 会把遗留的未收尾行程补上 `end_ts`。
- **采点**：精度 ≤120m 才落点；距上一点 ≥4.5s 或 ≥20m 才记录；短时位移超出速度积分合理范围（跳点）丢弃；里程积分与推送服务一致（速度积分 + 200km/h 上限 + 跳点过滤）。点以 WGS84 存入 `points(trip_id, seq, lat, lon, ts, speed)`。
- **上传**：行程有变化（新点 / 收尾 / 补起终点地址）就把 `trips.synced` 置 0；每 30s 和行程结束时按 `start_ts ASC` 取最多 5 条待同步行程，转 GCJ-02 → `PolylineCodec` 编码 → `POST {workerUrl}/api/trips`（`Authorization: Bearer {token}`，10s/15s 超时）；成功 markSynced，失败保留待下次重试。未配置 Worker 地址/Token 时只本地记录。
- **地址**：行程开始/结束时复用 `AddressResolver`（高德为主、和风兜底，配置在 `cs55_push` 里；未配 Key 则地址留空）。
- **开机自启**：`BootReceiver` 监听 `BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`、`QUICKBOOT_POWERON`，若 `TripConfig.isAutoRecord()` 为真则 `startForegroundService(TripService)`；`MainActivity.onStart` 也会兜底启动，并在首次运行时请求「始终允许」定位（`ACCESS_FINE_LOCATION` + `ACCESS_BACKGROUND_LOCATION`）。开关关闭时设置页保存会停掉服务。
- **设置项**：`PushSettingsActivity` 顶部「云端行程轨迹 · Cloudflare Workers」卡片：Worker 地址、设备 Token、开机后台自动记录（保存即生效）。v1.8.1 起默认 Worker 地址 `https://trips.lcz.dpdns.org`、默认 Token 已内置在 `TripConfig.DEFAULT_WORKER_URL` / `DEFAULT_TOKEN`，不填也能直接上传。
- **Worker 接口**（详见 `worker/README.md`）：`GET /api/health`；`POST /api/trips`（upsert）；`GET /api/trips?limit=&before=&device=`（列表不含 polyline）；`GET /api/trips/:id`（含 polyline）；`DELETE /api/trips/:id`。D1 表 `trips`（`worker/schema.sql`）。

---

## 4. 构建与签名

### 4.1 本地/CI 参数

- Gradle：7.5
- Android Gradle Plugin：7.4.2
- JDK：17（CI 中用 17；AGP 7.4.2 可运行）
- compileSdk：30
- minSdk / targetSdk：**29 / 29**（Android 10）
- applicationId：`com.cs55.monitor`
- versionCode：10
- versionName：1.8.1
- 无第三方依赖（无 AndroidX）

### 4.2 GitHub Actions 工作流

文件：`.github/workflows/build-release.yml`

流程：

1. `actions/checkout@v4`
2. `actions/setup-java@v4`，Temurin JDK 17
3. `gradle/actions/setup-gradle@v4`，Gradle 7.5
4. 安装 Android SDK `platforms;android-30`、`build-tools;30.0.3`
   - 注意：`ANDROID_HOME=/usr/local/lib/android/sdk`
   - `sdkmanager` 需要 JDK 17，否则报 `JAVA_HOME is set to an invalid directory` / 版本检查失败
5. `gradle :app:assembleRelease --no-daemon --stacktrace`
   - 生成 `app/build/outputs/apk/release/app-release-unsigned.apk`
6. `zipalign -f -p 4` 对齐
7. `apksigner sign --key signing/platform.pk8 --cert signing/platform.x509.pem ...`
8. `apksigner verify --verbose --print-certs`
9. `actions/upload-artifact@v4` 上传 `cs55-monitor-release-apk`

`app/build.gradle` 中关闭了 release lint：

```groovy
lintOptions {
    checkReleaseBuilds false
    abortOnError false
}
```

原因：targetSdk 28/29 会在 `lintVitalRelease` 报 `ExpiredTargetSdkVersion`，本项目是车机侧载，不面向 Play。

### 4.3 签名密钥说明

- 密钥来自用户上传的 `7862签名.zip`，是 7862/方易通公版 platform 密钥（等同 AOSP testkey 体系）
- 证书 SHA-256：

```text
C8:A2:E9:BC:CF:59:7C:2F:B6:DC:66:BE:E2:93:FC:13:F2:FC:47:EC:77:BC:6B:2B:0D:52:C1:1F:51:19:2A:B8
```

- 当前 GitHub token 没有 `secrets: write` 权限（`gh secret list` 403），所以密钥文件直接放在 `signing/` 中
- 后续如果 token 有权限，建议迁移到 Actions Secrets：
  - `PLATFORM_PK8_BASE64`
  - `PLATFORM_X509_PEM_BASE64`
  - 然后删除仓库中的 `signing/` 目录并修改 workflow
- 安装要求：
  - APK 含 `sharedUserId=android.uid.system`
  - 必须与车机 ROM 的 platform 签名一致
  - 不一致会报 `INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`
  - 部分 ROM 需要推到 `/system/priv-app/` 并重启

---

## 5. 已知问题与限制

1. **转速 / 水温 / 涡轮压力 / 油量 / 电瓶电压**：0439 无 updateCode，v1.6 已从 UI 和 `Cs55Protocol` 中移除（不再有占位卡片/仪表），不要伪造数据。
2. **油耗 99/101**：日志恒 0，当前系数 0.1 只是占位假设，未经实车校准。
3. **方向盘角度**：module 0 code 41 是否由 RZ-ChAn04 上报尚未验证；直行 RAW 中心需实车确认（理论 80）。
4. **`code 1037`**：MainServer 特征值，不是传感器数据，无需处理。
5. **debug 版本注册了全部 214 个 code**：回调数量比正式版多，后续正式版应按需精简注册列表。
6. **行程判定不是点火信号**：原 CarTripNotifier 用转速判定点火/熄火；本车没有转速，改为 GPS 速度阈值。停车 120s 才算到达，堵车/等红灯时间过长可能提前结束行程；只在服务运行时统计。
7. **定位推送依赖联网与配置**：需要高德 Web 服务 Key（或和风 Key）和已在「推送设置」填好的企业微信 webhook；服务在后台运行时需要保持定位权限，部分系统可能要求关闭电池优化。
8. **前台服务类型**：`LocationPushService` 声明 `foregroundServiceType="location"`，Android 10 用 `startForeground(id, notification, FOREGROUND_SERVICE_TYPE_LOCATION)`；如果车机 ROM 限制后台定位，服务启动会显示错误并自动停止。

---

## 6. 实车验证步骤

1. 安装 `dist` / Actions artifact 的 APK
2. 打开应用，确认顶部 `canbusId` 显示 `3932612` 或 `7406007`
3. 查看：
   - 车门开关是否变化
   - 胎压/胎温是否有效
   - 行车里程是否为 `2.x km`
   - 方向盘转动时角度是否变化（`RAW` 是否接近 80）
4. 定位推送：
   - 点「推送设置」填高德 Key + 企业微信 webhook，保存
   - 点「启动推送」并允许定位权限，等待 `tvLocAddress` 出现地址
   - 点「立即推送」→ 企业微信收到「CS55 当前位置」卡片
   - 行驶 ≥15km/h 保持 10s → 应收到「车辆出发」；停车 ≥120s → 应收到「车辆停车」
5. 打开全量调试流，操作车门/灯光/挂挡/行驶
6. 复制日志或：

```bash
adb logcat -s CS55_DEBUG
```

7. 如方向盘角度一直无 `[MAIN] code=41`，说明 MCU/协议盒未提供该数据。
8. 定位推送调试日志：`adb logcat -s CS55_PUSH`。

---

## 7. 后续接入 OBD / 原始 CAN 的路线

### 7.1 OBD-II（优先推荐）

目标：读取转速、水温、油量；减少对协议盒的依赖。

标准 OBD Mode 01：

| 数据 | PID | 请求 | 换算 |
|---|---|---|---|
| 转速 | `0C` | `010C` | `((A*256)+B)/4` rpm |
| 水温 | `05` | `0105` | `A - 40` ℃ |
| 车速 | `0D` | `010D` | `A` km/h |
| 油量（若支持） | `2F` | `012F` | `A * 100 / 255` % |
| 进气歧管压力 | `0B` | `010B` | `A` kPa |
| 大气压 | `33` | `0133` | `A` kPa |
| 涡轮压力估算 | `0B - 33` | | 近似值 |

实施建议：

1. 先用 ELM327（USB/蓝牙）连车验证 `010C`、`0105`、`012F` 是否返回数据
2. 在 APK 中增加 OBD 模块：
   - USB ELM327：`usb-serial-for-android` 或 Android USB Host + 串口
   - 蓝牙 ELM327：Bluetooth SPP（Android 10 可用）
   - 定时发送 `010C` / `0105` / `012F`，解析响应
   - 重新在 UI 中增加对应卡片/仪表（v1.6 已删除原占位）
3. 注意：先确认车机 USB 口能 Host 模式；Android 10 权限/串口设备节点需要适配

### 7.2 原始 CAN 抓包

如果 OBD PID 不支持或需要厂家私有数据：

- OBD 口：6 CAN-H、14 CAN-L、4/5 GND、16 +12V；通常 500 kbps
- 工具：CANable / PCAN / MCP2515 + SN65HVD230
- **只听模式**，不允许主动发帧：

```bash
sudo ip link set can0 type can bitrate 500000 listen-only on
sudo ip link set can0 up
candump -L can0 > cs55_can.log
```

- 对比怠速/踩油门/暖机时变化的 CAN ID 和字节，反推转速、水温、油量
- 也可以抓 RZ-ChAn04 线束 CAN，但可能只有车身 CAN，不一定含发动机数据
- 拿到原始日志后可做 DBC 或回填 `Cs55Protocol` / 新模块

### 7.3 关于旧占位槽位

v1.6 已删除 `Cs55Protocol` 中的 `U_RPM` / `U_WATER_TEMP` / `U_TURBO_PRESSURE` / `U_FUEL_LEVEL`（均为 `-1` 占位）以及 `GaugeView`：

- 如果后续通过 CANBUS/MAIN 拿到数据码，直接新增 code 常量并在 `CanbusClient` 注册该 code
- 如果通过 OBD 拿到数据，建议扩展 `Snapshot` 或新增 OBD 字段，避免和 CANBUS code 混用
- 重新加 UI 时再按真实数据设计卡片，不要再放读不到数据的占位

### 7.4 方向盘角度校准

- 当前：module 0 code 41，公式 `(raw - max*2)/2`，`max` 反射读取 `persist.fyt.track_angle_max`（默认 40）
- 实车如果 `RAW` 直行不是 80，按实际值调整中心：
  - 例如直行 RAW=128，说明中心不是 `max*2`
  - 需记录左打死/右打死 RAW 范围，再改 `steeringDegrees()` 和 `steeringRawText()`

---

## 8. 交接检查清单

- [x] `canbusId=3932612` 验证
- [x] 车门 `0~5`
- [x] 胎压/胎温 `102~109`
- [x] 行车里程 `100` 按 ×0.1 km 显示
- [x] 全量 `0~213` 调试流
- [x] 电压占位（v1.6 已移除）
- [x] v1.7 Bento UI / CS55 俯视车模（待在车机验证不同屏幕密度下的显示效果）
- [x] v1.8 行程记录 + Cloudflare Worker 同步代码完成（Worker 已部署至 `https://trips.lcz.dpdns.org`；v1.8.1 已内置默认地址与 Token）
- [ ] 车机实车验证行程判定与上传
- [ ] 车机实车：开机广播是否正常拉起 TripService（部分定制 ROM 需在车机设置里允许自启）
- [ ] 车机实车：Android 10 后台定位权限授予后，熄屏/后台能否持续收到 GPS 点
- [x] 方向盘角度（MAIN module 0 code 41，待实车确认）
- [ ] 电压是否为真实 12V 电瓶值
- [ ] 方向盘角度直行 RAW 中心
- [ ] 油量（需 OBD PID 2F / 原始 CAN）
- [ ] 转速 / 水温（需 OBD PID 0C / 05 或原始 CAN）
- [ ] 涡轮压力（需 OBD MAP-大气压估算或原始 CAN）
- [ ] 油耗 99/101 单位校准

---

## 9. 参考反编译类

后续 AI 在本地重新分析原 APK 时可重点看：

- `com.syu.canbus`：
  - `Callback_0439_RZC_Changan_CX70`（0439 全部字段）
  - `DataCanbus` / `ConnectionCanbus`（module 7）
  - `RzcChanganCX70IndexAct` / `RzcChanganCX70SetFunc` / `RzcChanganCX70TireAct`
- `com.syu.ms`：
  - `app.ToolkitService`
  - `a.g`（module ID 映射：0=Main, 7=Canbus, 10=Steer）
  - `k0.gt`（Canbus-TRAN）
  - `u0.d`（MainServer module 0；`I3(41, ...)` 方向盘角度）
  - `u0.b`（`L2` = `DataMain.sSteerAngle`）
  - `z.i`（MCU 数据包解析；`case 100 -> u0.d.y3()`）
  - `i1.w`（方向盘角度到 0..255 的映射，`persist.fyt.track_angle_max`）
  - `k0.qj`（Outlander 等其它协议的 `driving_fuel` 广播，**不适用于本车**）

> 注：当前仓库只包含应用源码和文档，不包含反编译 APK 及其产物；上述路径是分析时的参考位置，重新调试时可直接在对应 APK 中搜索同名类。
