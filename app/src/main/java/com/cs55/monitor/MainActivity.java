package com.cs55.monitor;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity implements CanbusClient.Listener {
    private CanbusClient client;

    private TextView tvStatus;
    private TextView tvCanbusId;
    private TextView tvOilCurrent;
    private TextView tvOilCurrentRaw;
    private TextView tvOilTrip;
    private TextView tvMileage;
    private TextView tvDebug;

    private DoorDiagramView doorDiagram;
    private TireDiagramView tireDiagram;
    private GaugeView gaugeRpm;
    private GaugeView gaugeWater;
    private GaugeView gaugeTurbo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View root = findViewById(R.id.root);
        root.setBackground(new CockpitBackgroundDrawable(getResources().getDisplayMetrics().density));

        bindViews();
        configureGauges();
        animateEntrance();

        client = new CanbusClient(this, this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        client.start();
    }

    @Override
    protected void onStop() {
        client.stop();
        super.onStop();
    }

    private void bindViews() {
        tvStatus = findViewById(R.id.tvStatus);
        tvCanbusId = findViewById(R.id.tvCanbusId);
        tvOilCurrent = findViewById(R.id.tvOilCurrent);
        tvOilCurrentRaw = findViewById(R.id.tvOilCurrentRaw);
        tvOilTrip = findViewById(R.id.tvOilTrip);
        tvMileage = findViewById(R.id.tvMileage);
        tvDebug = findViewById(R.id.tvDebug);

        doorDiagram = findViewById(R.id.doorDiagram);
        tireDiagram = findViewById(R.id.tireDiagram);
        gaugeRpm = findViewById(R.id.gaugeRpm);
        gaugeWater = findViewById(R.id.gaugeWater);
        gaugeTurbo = findViewById(R.id.gaugeTurbo);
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

    private void render(Cs55Protocol.Snapshot s) {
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
                    "canbusId=%d · lastCode=%d · value=%d · %s",
                    s.canbusId, s.lastCode, lastValue, time));
        }
    }
}
