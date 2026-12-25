package com.cs55.monitor;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.cs55.monitor.push.AddressInfo;
import com.cs55.monitor.push.LiveState;
import com.cs55.monitor.push.LocationFix;
import com.cs55.monitor.push.LocationPushService;
import com.cs55.monitor.push.PushConfig;
import com.cs55.monitor.trip.TripConfig;
import com.cs55.monitor.trip.TripService;
import com.cs55.monitor.trip.TripState;

import java.util.ArrayList;
import java.util.Locale;
import java.util.TreeSet;

public class MainActivity extends Activity implements CanbusClient.Listener {
    private static final int MAX_DEBUG_LINES = 1000;
    private static final int REQ_LOCATION = 2001;
    private static final int REQ_TRIP_LOCATION = 2002;

    private static final int COLOR_GREEN = 0xFF6FE3B4;
    private static final int COLOR_AMBER = 0xFFFFB454;
    private static final int COLOR_RED = 0xFFFF7A70;
    private static final int COLOR_SECONDARY = 0xFF93A6AF;
    private static final int COLOR_MUTED = 0xFF5E727C;

    private CanbusClient client;
    private boolean requestingTripPerm = false;
    private boolean tripPermDenied = false;

    private TextView tvStatus;
    private TextView tvOilCurrent;
    private TextView tvOilTrip;
    private TextView tvMileage;
    private TextView tvDoorBadge;
    private TextView tvTireBadge;
    private TextView tvDebugStrip;

    private CarStatusView carStatus;
    private SteeringGaugeView steerGauge;

    private View debugOverlay;
    private TextView tvDebugSummary;
    private TextView tvDebugCodes;
    private ListView lvDebug;
    private ArrayAdapter<String> debugAdapter;
    private final ArrayList<String> debugLines = new ArrayList<>();
    private final TreeSet<Integer> debugCodes = new TreeSet<>();
    private int debugEventCount = 0;
    private int lastCanbusId = -1;

    // 定位推送面板
    private final LiveState live = LiveState.get();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private TextView tvLocAddress;
    private TextView tvLocDetail;
    private TextView tvLocCoords;
    private TextView tvLocStatus;
    private TextView tvLocBadge;

    private final Runnable locationRefresh = new Runnable() {
        @Override
        public void run() {
            renderLocation();
            uiHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupDebugOverlay();
        setupLocationPanel();
        animateEntrance();

        client = new CanbusClient(this, this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        resetDebugLog(false);
        client.start();
        ensureTripService();
        ensurePushService();
        uiHandler.removeCallbacks(locationRefresh);
        uiHandler.post(locationRefresh);
    }

    @Override
    protected void onStop() {
        uiHandler.removeCallbacks(locationRefresh);
        client.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (debugOverlay != null && debugOverlay.getVisibility() == View.VISIBLE) {
            showDebugOverlay(false);
        } else {
            super.onBackPressed();
        }
    }

    private void bindViews() {
        tvStatus = findViewById(R.id.tvStatus);
        tvOilCurrent = findViewById(R.id.tvOilCurrent);
        tvOilTrip = findViewById(R.id.tvOilTrip);
        tvMileage = findViewById(R.id.tvMileage);
        tvDoorBadge = findViewById(R.id.tvDoorBadge);
        tvTireBadge = findViewById(R.id.tvTireBadge);
        tvDebugStrip = findViewById(R.id.tvDebugStrip);

        carStatus = findViewById(R.id.carStatus);
        steerGauge = findViewById(R.id.steerGauge);

        debugOverlay = findViewById(R.id.debugOverlay);
        tvDebugSummary = findViewById(R.id.tvDebugSummary);
        tvDebugCodes = findViewById(R.id.tvDebugCodes);
        lvDebug = findViewById(R.id.lvDebug);

        tvLocAddress = findViewById(R.id.tvLocAddress);
        tvLocDetail = findViewById(R.id.tvLocDetail);
        tvLocCoords = findViewById(R.id.tvLocCoords);
        tvLocStatus = findViewById(R.id.tvLocStatus);
        tvLocBadge = findViewById(R.id.tvLocBadge);

        setBadge(tvDoorBadge, "等待数据", 0);
        setBadge(tvTireBadge, "胎压 --", 0);
    }

    // ---------------- 定位推送面板 ----------------

    private void setupLocationPanel() {
        findViewById(R.id.btnLocStart).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ensureLocationPermission()) {
                    LocationPushService.start(MainActivity.this);
                    Toast.makeText(MainActivity.this, "定位推送已启动", Toast.LENGTH_SHORT).show();
                }
            }
        });
        findViewById(R.id.btnLocStop).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LocationPushService.stop(MainActivity.this);
                Toast.makeText(MainActivity.this, "定位推送已停止", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btnLocPush).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ensureLocationPermission()) {
                    LocationPushService.requestPushNow(MainActivity.this);
                    Toast.makeText(MainActivity.this, "已请求推送当前位置", Toast.LENGTH_SHORT).show();
                }
            }
        });
        findViewById(R.id.btnLocSettings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, PushSettingsActivity.class));
            }
        });
        renderLocation();
    }

    private boolean ensureLocationPermission() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
        }, REQ_LOCATION);
        return false;
    }

    /** 自动拉起定位推送（主通道为云端）：开着开关且已授权时，不必再手动点「启动推送」。 */
    private void ensurePushService() {
        PushConfig cfg = new PushConfig(this);
        if (!cfg.isAutoPush()) {
            return;
        }
        if (com.cs55.monitor.push.LiveState.get().serviceRunning) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        LocationPushService.start(this);
    }

    /** 开机自启的行程记录服务：授权后确保在后台运行（未开启自动记录时不动）。 */
    private void ensureTripService() {
        TripConfig cfg = new TripConfig(this);
        if (!cfg.isAutoRecord()) {
            return;
        }
        boolean fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean bg = checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!fine || !bg) {
            if (!requestingTripPerm && !tripPermDenied) {
                requestingTripPerm = true;
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_BACKGROUND_LOCATION
                }, REQ_TRIP_LOCATION);
            }
            return;
        }
        if (!TripState.get().serviceRunning) {
            TripService.start(this);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_TRIP_LOCATION) {
            requestingTripPerm = false;
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) {
                ensureTripService();
            } else {
                tripPermDenied = true;
            }
            return;
        }
        if (requestCode != REQ_LOCATION) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            LocationPushService.start(this);
            Toast.makeText(this, "定位推送已启动", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "缺少定位权限，无法启动定位推送", Toast.LENGTH_LONG).show();
        }
        ensureTripService();
    }

    private void renderLocation() {
        if (tvLocAddress == null) {
            return;
        }
        LocationFix fix = live.lastFix;
        AddressInfo addr = live.lastAddress;
        if (addr != null) {
            String head = (addr.poi != null && !addr.poi.isEmpty())
                    ? addr.poi
                    : (addr.formatted != null && !addr.formatted.isEmpty() ? addr.formatted : addr.shortLine());
            tvLocAddress.setText(head);
            tvLocDetail.setText(addr.shortLine() + " · 来源 " + addr.source);
        } else {
            tvLocAddress.setText(fix != null ? "已定位，正在解析地址..." : "等待定位...");
            tvLocDetail.setText(live.serviceRunning ? "定位中" : "未启动定位推送服务");
        }
        if (fix != null) {
            tvLocCoords.setText(String.format(Locale.US, "%.5f, %.5f · ±%.0fm · %s",
                    fix.lat, fix.lon, fix.accuracyM, fix.provider));
        } else {
            tvLocCoords.setText("—");
        }

        boolean hasError = live.lastError != null && !live.lastError.isEmpty();
        StringBuilder sb = new StringBuilder();
        sb.append(live.serviceRunning ? "运行中" : "未启动");
        sb.append(" · 待发送 ").append(live.pendingMessages).append(" 条 · ");
        if (live.tripRunning) {
            sb.append("行程中 ").append(String.format(Locale.US, "%.2f km", live.tripDistanceKm))
                    .append(' ').append(formatDuration(live.tripDurationSec));
        } else {
            sb.append("行程空闲");
        }
        if (live.lastEvent != null && !live.lastEvent.isEmpty()) {
            sb.append(" · ").append(live.lastEvent);
        }
        if (hasError) {
            sb.append(" · 错误：").append(live.lastError);
        }
        sb.append(" · 轨迹 ").append(tripStatusText());
        tvLocStatus.setText(sb.toString());
        tvLocStatus.setTextColor(hasError ? COLOR_AMBER : COLOR_MUTED);

        if (tvLocBadge != null) {
            if (live.serviceRunning) {
                setBadge(tvLocBadge, "运行中", 1);
            } else {
                setBadge(tvLocBadge, "未启动", 0);
            }
        }
    }

    private String tripStatusText() {
        TripState ts = TripState.get();
        TripConfig cfg = new TripConfig(this);
        if (!ts.serviceRunning) {
            if (!cfg.isAutoRecord()) {
                return "已关闭";
            }
            return cfg.isCloudSyncConfigured() ? "启动中" : "未运行";
        }
        if (ts.running) {
            return String.format(Locale.US, "行程中 %.1f km", ts.distanceKm);
        }
        if (!cfg.isCloudSyncConfigured()) {
            return "仅记录本地";
        }
        if (ts.pendingUploads > 0) {
            return "待同步 " + ts.pendingUploads + " 段";
        }
        return "已同步";
    }

    private static String formatDuration(long sec) {
        if (sec >= 3600) {
            return String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60);
        }
        return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }

    // ---------------- 调试覆盖层 ----------------

    private void setupDebugOverlay() {
        debugAdapter = new ArrayAdapter<>(this, R.layout.item_debug_event, debugLines);
        lvDebug.setAdapter(debugAdapter);
        lvDebug.setTranscriptMode(ListView.TRANSCRIPT_MODE_ALWAYS_SCROLL);

        findViewById(R.id.btnOpenDebug).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDebugOverlay(true);
            }
        });
        findViewById(R.id.btnCloseDebug).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDebugOverlay(false);
            }
        });
        findViewById(R.id.btnCopyDebug).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyDebugLog();
            }
        });
        findViewById(R.id.btnClearDebug).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetDebugLog(true);
            }
        });
        updateDebugSummary();
    }

    private void animateEntrance() {
        int[] ids = {
                R.id.panelCar,
                R.id.panelSteer,
                R.id.panelEconomy,
                R.id.panelLocation,
                R.id.panelDebug
        };
        float offset = 18f * getResources().getDisplayMetrics().density;
        for (int i = 0; i < ids.length; i++) {
            View view = findViewById(ids[i]);
            if (view == null) {
                continue;
            }
            view.setAlpha(0f);
            view.setTranslationY(offset);
            view.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(i * 70L)
                    .setDuration(420L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    @Override
    public void onConnectionChanged(boolean connected, String message) {
        if (tvStatus == null) {
            return;
        }
        tvStatus.setText("● " + message);
        tvStatus.setTextColor(connected ? COLOR_GREEN : COLOR_AMBER);
    }

    @Override
    public void onWarning(String message) {
        if (tvStatus == null) {
            return;
        }
        tvStatus.setText("● " + message);
        tvStatus.setTextColor(COLOR_RED);
    }

    @Override
    public void onSnapshot(Cs55Protocol.Snapshot s) {
        render(s);
    }

    @Override
    public void onDebugEvent(CanbusClient.DebugEvent event) {
        debugEventCount++;
        debugCodes.add(event.code);
        debugLines.add(event.formatLine());
        while (debugLines.size() > MAX_DEBUG_LINES) {
            debugLines.remove(0);
        }
        debugAdapter.notifyDataSetChanged();
        if (debugOverlay != null && debugOverlay.getVisibility() == View.VISIBLE) {
            lvDebug.setSelection(debugAdapter.getCount() - 1);
        }
        updateDebugSummary();
    }

    private void render(Cs55Protocol.Snapshot s) {
        lastCanbusId = s.canbusId;

        carStatus.setSnapshot(s);

        float deg = s.steeringSeen ? Cs55Protocol.steeringDegrees(s.steeringRaw) : 0f;
        steerGauge.setState(s.steeringSeen, deg, s.steeringRaw, s.steeringSeen);

        tvOilCurrent.setText(Cs55Protocol.oilValueText(
                s.seen(Cs55Protocol.U_CUR_OIL_EXPEND), s.value(Cs55Protocol.U_CUR_OIL_EXPEND)));
        tvOilTrip.setText(Cs55Protocol.oilValueText(
                s.seen(Cs55Protocol.U_CUR_TRIP_OIL_EXPEND), s.value(Cs55Protocol.U_CUR_TRIP_OIL_EXPEND)));
        tvMileage.setText(Cs55Protocol.mileageValueText(
                s.seen(Cs55Protocol.U_DRIVING_MILEAGE), s.value(Cs55Protocol.U_DRIVING_MILEAGE)));

        updateDoorBadge(s);
        updateTireBadge(s);
        updateDebugSummary();
    }

    private void updateDoorBadge(Cs55Protocol.Snapshot s) {
        int[] codes = {
                Cs55Protocol.U_DOOR_ENGINE,
                Cs55Protocol.U_DOOR_FL,
                Cs55Protocol.U_DOOR_FR,
                Cs55Protocol.U_DOOR_RL,
                Cs55Protocol.U_DOOR_RR,
                Cs55Protocol.U_DOOR_TRUNK
        };
        int seen = 0;
        int open = 0;
        for (int code : codes) {
            if (s.seen(code)) {
                seen++;
                if (s.value(code) != 0) {
                    open++;
                }
            }
        }
        if (seen == 0) {
            setBadge(tvDoorBadge, "等待数据", 0);
        } else if (open > 0) {
            setBadge(tvDoorBadge, open + " 门打开", 2);
        } else {
            setBadge(tvDoorBadge, (seen == 6 ? 6 : seen) + " 门关闭", 1);
        }
    }

    private void updateTireBadge(Cs55Protocol.Snapshot s) {
        int[] pCodes = {
                Cs55Protocol.U_TIRE_PRESSURE_FL,
                Cs55Protocol.U_TIRE_PRESSURE_FR,
                Cs55Protocol.U_TIRE_PRESSURE_RL,
                Cs55Protocol.U_TIRE_PRESSURE_RR
        };
        int[] aCodes = {
                Cs55Protocol.U_TIRE_ALARM_FL,
                Cs55Protocol.U_TIRE_ALARM_FR,
                Cs55Protocol.U_TIRE_ALARM_RL,
                Cs55Protocol.U_TIRE_ALARM_RR
        };
        boolean alarm = false;
        int ok = 0;
        for (int i = 0; i < 4; i++) {
            if (s.seen(pCodes[i]) && Cs55Protocol.pressureValid(s.value(pCodes[i]))) {
                ok++;
            }
            if (s.seen(aCodes[i]) && !Cs55Protocol.tireAlarmText(s.value(aCodes[i])).isEmpty()) {
                alarm = true;
            }
        }
        if (alarm) {
            setBadge(tvTireBadge, "胎压异常", 2);
        } else if (ok == 4) {
            setBadge(tvTireBadge, "胎压正常", 1);
        } else {
            setBadge(tvTireBadge, "胎压 --", 0);
        }
    }

    /** type: 0 中性/等待, 1 正常(绿), 2 异常(红) */
    private void setBadge(TextView tv, String text, int type) {
        if (tv == null) {
            return;
        }
        tv.setText(text);
        if (type == 1) {
            tv.setBackgroundResource(R.drawable.bg_badge_green);
            tv.setTextColor(COLOR_GREEN);
        } else if (type == 2) {
            tv.setBackgroundResource(R.drawable.bg_badge_red);
            tv.setTextColor(COLOR_RED);
        } else {
            tv.setBackgroundResource(R.drawable.bg_badge_muted);
            tv.setTextColor(COLOR_SECONDARY);
        }
    }

    private void updateDebugSummary() {
        if (tvDebugSummary == null || tvDebugCodes == null) {
            return;
        }
        String idText = lastCanbusId >= 0 ? "canbusId=" + lastCanbusId : "canbusId 未知";
        String summary = String.format(Locale.US,
                "事件 %d · 不同 code %d · 保留 %d 条 · %s",
                debugEventCount, debugCodes.size(), debugLines.size(), idText);
        tvDebugSummary.setText(summary);
        if (tvDebugStrip != null) {
            tvDebugStrip.setText(String.format(Locale.US,
                    "事件 %d · code %d · 保留 %d 条", debugEventCount, debugCodes.size(), debugLines.size()));
        }

        StringBuilder sb = new StringBuilder("已上报 code：");
        if (debugCodes.isEmpty()) {
            sb.append("（等待数据）");
        } else {
            for (Integer code : debugCodes) {
                sb.append(code);
                String label = Cs55Protocol.debugLabel(code);
                if (!label.isEmpty()) {
                    sb.append('(').append(label).append(')');
                }
                sb.append("  ");
            }
        }
        tvDebugCodes.setText(sb.toString());
    }

    private void resetDebugLog(boolean showToast) {
        debugEventCount = 0;
        debugCodes.clear();
        debugLines.clear();
        if (debugAdapter != null) {
            debugAdapter.notifyDataSetChanged();
        }
        updateDebugSummary();
        if (showToast) {
            Toast.makeText(this, "调试日志已清空", Toast.LENGTH_SHORT).show();
        }
    }

    private void showDebugOverlay(boolean show) {
        if (debugOverlay == null) {
            return;
        }
        debugOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            debugOverlay.bringToFront();
            updateDebugSummary();
            if (debugAdapter.getCount() > 0) {
                lvDebug.setSelection(debugAdapter.getCount() - 1);
            }
        }
    }

    private void copyDebugLog() {
        StringBuilder report = new StringBuilder();
        report.append(tvDebugSummary.getText()).append('\n');
        report.append(tvDebugCodes.getText()).append("\n\n");
        for (String line : debugLines) {
            report.append(line).append('\n');
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) {
            Toast.makeText(this, "剪贴板不可用", Toast.LENGTH_SHORT).show();
            return;
        }
        cm.setPrimaryClip(ClipData.newPlainText("CS55 CANBUS debug", report.toString()));
        Toast.makeText(this, "已复制 " + debugLines.size() + " 条调试日志", Toast.LENGTH_SHORT).show();
    }
}
