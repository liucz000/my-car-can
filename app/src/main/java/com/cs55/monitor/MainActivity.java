package com.cs55.monitor;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.Bundle;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TreeSet;

public class MainActivity extends Activity implements CanbusClient.Listener {
    private static final int MAX_DEBUG_LINES = 1000;

    private CanbusClient client;

    private TextView tvStatus;
    private TextView tvCanbusId;
    private TextView tvOilCurrent;
    private TextView tvOilCurrentRaw;
    private TextView tvOilTrip;
    private TextView tvMileage;
    private TextView tvVoltage;
    private TextView tvVoltageRaw;
    private TextView tvSteeringAngle;
    private TextView tvSteeringRaw;
    private TextView tvFuelLevel;
    private TextView tvFuelLevelRaw;
    private TextView tvDebug;
    private int batteryVoltageMv = -1;

    private DoorDiagramView doorDiagram;
    private TireDiagramView tireDiagram;
    private GaugeView gaugeRpm;
    private GaugeView gaugeWater;
    private GaugeView gaugeTurbo;

    private LinearLayout debugOverlay;
    private TextView tvDebugSummary;
    private TextView tvDebugCodes;
    private ListView lvDebug;
    private ArrayAdapter<String> debugAdapter;
    private final ArrayList<String> debugLines = new ArrayList<>();
    private final TreeSet<Integer> debugCodes = new TreeSet<>();
    private int debugEventCount = 0;
    private int lastCanbusId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View root = findViewById(R.id.root);
        root.setBackground(new CockpitBackgroundDrawable(getResources().getDisplayMetrics().density));

        bindViews();
        configureGauges();
        setupDebugOverlay();
        animateEntrance();

        client = new CanbusClient(this, this);
    }

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBatteryFromIntent(intent);
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        resetDebugLog(false);
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            updateBatteryFromIntent(battery);
        }
        if (batteryVoltageMv <= 0) {
            int fallbackMv = readSysfsVoltageMv();
            if (fallbackMv > 0) {
                updateBatteryVoltage(fallbackMv);
            }
        }
        client.start();
    }

    @Override
    protected void onStop() {
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Throwable ignored) {
        }
        client.stop();
        super.onStop();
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
        tvVoltage = findViewById(R.id.tvVoltage);
        tvVoltageRaw = findViewById(R.id.tvVoltageRaw);
        tvSteeringAngle = findViewById(R.id.tvSteeringAngle);
        tvSteeringRaw = findViewById(R.id.tvSteeringRaw);
        tvFuelLevel = findViewById(R.id.tvFuelLevel);
        tvFuelLevelRaw = findViewById(R.id.tvFuelLevelRaw);
        tvDebug = findViewById(R.id.tvDebug);

        doorDiagram = findViewById(R.id.doorDiagram);
        tireDiagram = findViewById(R.id.tireDiagram);
        gaugeRpm = findViewById(R.id.gaugeRpm);
        gaugeWater = findViewById(R.id.gaugeWater);
        gaugeTurbo = findViewById(R.id.gaugeTurbo);

        debugOverlay = findViewById(R.id.debugOverlay);
        tvDebugSummary = findViewById(R.id.tvDebugSummary);
        tvDebugCodes = findViewById(R.id.tvDebugCodes);
        lvDebug = findViewById(R.id.lvDebug);
    }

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

    private void configureGauges() {
        gaugeRpm.setConfig("转速 RPM", "r/min", 8000f, 0xFFFFB84D);
        gaugeWater.setConfig("水温 TEMP", "℃", 120f, 0xFF4CE0E6);
        gaugeTurbo.setConfig("涡轮 BOOST", "kPa", 200f, 0xFFFF5D5D);
    }

    private void animateEntrance() {
        int[] ids = {
                R.id.panelDoors,
                R.id.panelTires,
                R.id.panelVehicle,
                R.id.panelEconomy,
                R.id.panelEngine,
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
        tvFuelLevel.setText(Cs55Protocol.fuelLevelValueText(s));
        tvFuelLevelRaw.setText(Cs55Protocol.fuelLevelRawText(s));

        boolean rpmDefined = Cs55Protocol.U_RPM >= 0;
        gaugeRpm.setReading(
                rpmDefined ? s.value(Cs55Protocol.U_RPM) : Float.NaN,
                rpmDefined && s.seen(Cs55Protocol.U_RPM),
                rpmDefined);

        boolean waterDefined = Cs55Protocol.U_WATER_TEMP >= 0;
        gaugeWater.setReading(
                waterDefined ? s.value(Cs55Protocol.U_WATER_TEMP) : Float.NaN,
                waterDefined && s.seen(Cs55Protocol.U_WATER_TEMP),
                waterDefined);

        boolean turboDefined = Cs55Protocol.U_TURBO_PRESSURE >= 0;
        gaugeTurbo.setReading(
                turboDefined ? s.value(Cs55Protocol.U_TURBO_PRESSURE) : Float.NaN,
                turboDefined && s.seen(Cs55Protocol.U_TURBO_PRESSURE),
                turboDefined);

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

    private void updateBatteryFromIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        int mv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        if (mv > 0) {
            updateBatteryVoltage(mv);
        }
    }

    private void updateBatteryVoltage(int mv) {
        batteryVoltageMv = mv;
        if (tvVoltage != null) {
            tvVoltage.setText(String.format(Locale.US, "%.1f", mv / 1000.0f));
        }
        if (tvVoltageRaw != null) {
            tvVoltageRaw.setText(String.format(Locale.US,
                    "RAW %d mV · Android BatteryManager", mv));
        }
    }

    private int readSysfsVoltageMv() {
        String[] paths = {
                "/sys/class/power_supply/battery/voltage_now",
                "/sys/class/power_supply/battery/voltage_avg",
                "/sys/class/power_supply/battery/batt_vol"
        };
        for (String path : paths) {
            BufferedReader reader = null;
            try {
                reader = new BufferedReader(new InputStreamReader(new FileInputStream(path)));
                String line = reader.readLine();
                if (line == null) {
                    continue;
                }
                int raw = Integer.parseInt(line.trim());
                if (raw > 0) {
                    return raw > 100000 ? raw / 1000 : raw;
                }
            } catch (Throwable ignored) {
            } finally {
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return -1;
    }
}
