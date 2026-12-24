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
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.cs55.monitor.push.AddressInfo;
import com.cs55.monitor.push.LiveState;
import com.cs55.monitor.push.LocationFix;
import com.cs55.monitor.push.LocationPushService;

import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TreeSet;

public class MainActivity extends Activity implements CanbusClient.Listener {
    private static final int MAX_DEBUG_LINES = 1000;
    private static final int REQ_LOCATION = 2001;

    private CanbusClient client;

    private TextView tvStatus;
    private TextView tvCanbusId;
    private TextView tvOilCurrent;
    private TextView tvOilCurrentRaw;
    private TextView tvOilTrip;
    private TextView tvMileage;
    private TextView tvSteeringAngle;
    private TextView tvSteeringRaw;
    private TextView tvDebug;

    private DoorDiagramView doorDiagram;
    private TireDiagramView tireDiagram;

    private LinearLayout debugOverlay;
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

        View root = findViewById(R.id.root);
        root.setBackground(new CockpitBackgroundDrawable(getResources().getDisplayMetrics().density));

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
        tvCanbusId = findViewById(R.id.tvCanbusId);
        tvOilCurrent = findViewById(R.id.tvOilCurrent);
        tvOilCurrentRaw = findViewById(R.id.tvOilCurrentRaw);
        tvOilTrip = findViewById(R.id.tvOilTrip);
        tvMileage = findViewById(R.id.tvMileage);
        tvSteeringAngle = findViewById(R.id.tvSteeringAngle);
        tvSteeringRaw = findViewById(R.id.tvSteeringRaw);
        tvDebug = findViewById(R.id.tvDebug);

        doorDiagram = findViewById(R.id.doorDiagram);
        tireDiagram = findViewById(R.id.tireDiagram);

        debugOverlay = findViewById(R.id.debugOverlay);
        tvDebugSummary = findViewById(R.id.tvDebugSummary);
        tvDebugCodes = findViewById(R.id.tvDebugCodes);
        lvDebug = findViewById(R.id.lvDebug);

        tvLocAddress = findViewById(R.id.tvLocAddress);
        tvLocDetail = findViewById(R.id.tvLocDetail);
        tvLocCoords = findViewById(R.id.tvLocCoords);
        tvLocStatus = findViewById(R.id.tvLocStatus);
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
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, REQ_LOCATION);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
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

        StringBuilder sb = new StringBuilder();
        sb.append(live.serviceRunning ? "服务：运行中" : "服务：未启动");
        sb.append(" · 待发送 ").append(live.pendingMessages).append(" 条");
        if (live.tripRunning) {
            sb.append("\n行程中 · ").append(String.format(Locale.US, "%.2f km", live.tripDistanceKm))
                    .append(" · ").append(formatDuration(live.tripDurationSec));
        } else {
            sb.append(" · 行程空闲");
        }
        if (live.lastEvent != null && !live.lastEvent.isEmpty()) {
            sb.append("\n最近事件：").append(live.lastEvent);
        }
        boolean hasError = live.lastError != null && !live.lastError.isEmpty();
        if (hasError) {
            sb.append("\n错误：").append(live.lastError);
        }
        tvLocStatus.setText(sb.toString());
        tvLocStatus.setTextColor(Color.parseColor(hasError ? "#FFC66D" : "#8096A3"));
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
                R.id.panelDoors,
                R.id.panelTires,
                R.id.panelVehicle,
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
        tvStatus.setText("● " + message);
        tvStatus.setTextColor(Color.parseColor(connected ? "#7CF0C4" : "#FFC66D"));
        tvStatus.setBackgroundResource(connected
                ? R.drawable.bg_status_ok
                : R.drawable.bg_status_warn);
    }

    @Override
    public void onWarning(String message) {
        tvStatus.setText("● " + message);
        tvStatus.setTextColor(Color.parseColor("#FF8A80"));
        tvStatus.setBackgroundResource(R.drawable.bg_status_error);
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
        if (s.canbusId < 0) {
            tvCanbusId.setText("canbusId 等待上报");
            tvCanbusId.setTextColor(Color.parseColor("#8096A3"));
        } else {
            boolean supported = Cs55Protocol.isSupportedCanbusId(s.canbusId);
            tvCanbusId.setText(String.format(Locale.US, "canbusId %d · %s",
                    s.canbusId, supported ? "RZC 18款 CS55" : "非目标车型"));
            tvCanbusId.setTextColor(supported
                    ? Color.parseColor("#8096A3")
                    : Color.parseColor("#FF8A65"));
        }

        doorDiagram.setSnapshot(s);
        tireDiagram.setSnapshot(s);

        tvOilCurrent.setText(Cs55Protocol.oilValueText(
                s.seen(Cs55Protocol.U_CUR_OIL_EXPEND), s.value(Cs55Protocol.U_CUR_OIL_EXPEND)));
        tvOilCurrentRaw.setText(Cs55Protocol.oilRawText(
                s.seen(Cs55Protocol.U_CUR_OIL_EXPEND), s.value(Cs55Protocol.U_CUR_OIL_EXPEND)));

        tvOilTrip.setText(Cs55Protocol.oilValueText(
                s.seen(Cs55Protocol.U_CUR_TRIP_OIL_EXPEND), s.value(Cs55Protocol.U_CUR_TRIP_OIL_EXPEND)));
        tvMileage.setText(Cs55Protocol.mileageValueText(
                s.seen(Cs55Protocol.U_DRIVING_MILEAGE), s.value(Cs55Protocol.U_DRIVING_MILEAGE)));

        tvSteeringAngle.setText(Cs55Protocol.steeringAngleValueText(
                s.steeringSeen, s.steeringRaw));
        tvSteeringRaw.setText(Cs55Protocol.steeringRawText(
                s.steeringSeen, s.steeringRaw));

        if (s.lastCode >= 0) {
            int lastValue = s.lastCode == Cs55Protocol.U_CANBUS_ID
                    ? s.canbusId : s.value(s.lastCode);
            String time = String.format(Locale.US, "%tT", new Date(s.lastUpdateMs));
            tvDebug.setText(String.format(Locale.US,
                    "全量注册 0~213 · canbusId=%d · lastCode=%d · value=%d · %s",
                    s.canbusId, s.lastCode, lastValue, time));
        }
        updateDebugSummary();
    }

    private void updateDebugSummary() {
        if (tvDebugSummary == null || tvDebugCodes == null) {
            return;
        }
        String idText = lastCanbusId >= 0 ? "canbusId=" + lastCanbusId : "canbusId 未知";
        tvDebugSummary.setText(String.format(Locale.US,
                "事件 %d · 不同 code %d · 保留 %d 条 · %s",
                debugEventCount, debugCodes.size(), debugLines.size(), idText));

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