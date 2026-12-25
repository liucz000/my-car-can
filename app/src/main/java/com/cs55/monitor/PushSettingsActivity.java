package com.cs55.monitor;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.cs55.monitor.push.LocationPushService;
import com.cs55.monitor.push.PushConfig;
import com.cs55.monitor.trip.TripConfig;
import com.cs55.monitor.trip.TripService;

/** 设置页：云端行程轨迹（Cloudflare Worker）+ 定位推送（高德 / 和风 Key、企业微信 webhook、模板）。 */
public final class PushSettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_push_settings);

        final PushConfig cfg = new PushConfig(this);
        final EditText etAmap = findViewById(R.id.etAmapKey);
        final EditText etQweather = findViewById(R.id.etQweatherKey);
        final EditText etWebhook = findViewById(R.id.etWebhook);
        final CheckBox cbNews = findViewById(R.id.cbNews);
        final CheckBox cbAutoTrip = findViewById(R.id.cbAutoTrip);
        final EditText etNews = findViewById(R.id.etNewsTemplate);
        final EditText etMarkdown = findViewById(R.id.etMarkdownTemplate);
        final TripConfig tripCfg = new TripConfig(this);
        final EditText etWorkerUrl = findViewById(R.id.etTripWorkerUrl);
        final EditText etTripToken = findViewById(R.id.etTripToken);
        final CheckBox cbAutoRecord = findViewById(R.id.cbAutoRecord);
        final CheckBox cbAutoPush = findViewById(R.id.cbAutoPush);

        etWorkerUrl.setText(tripCfg.getWorkerUrl());
        etTripToken.setText(tripCfg.getToken());
        cbAutoRecord.setChecked(tripCfg.isAutoRecord());
        cbAutoPush.setChecked(cfg.isAutoPush());

        etAmap.setText(cfg.getAmapKey());
        etQweather.setText(cfg.getQweatherKey());
        etWebhook.setText(cfg.getWebhookUrl());
        cbNews.setChecked(cfg.isUseNews());
        cbAutoTrip.setChecked(cfg.isAutoTrip());
        etNews.setText(cfg.getNewsTemplate());
        etMarkdown.setText(cfg.getMarkdownTemplate());

        findViewById(R.id.btnSavePush).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.setAmapKey(etAmap.getText().toString());
                cfg.setQweatherKey(etQweather.getText().toString());
                cfg.setWebhookUrl(etWebhook.getText().toString());
                cfg.setUseNews(cbNews.isChecked());
                cfg.setAutoTrip(cbAutoTrip.isChecked());
                String news = etNews.getText().toString();
                cfg.setNewsTemplate(news.trim().isEmpty() ? PushConfig.DEFAULT_NEWS : news);
                String md = etMarkdown.getText().toString();
                cfg.setMarkdownTemplate(md.trim().isEmpty() ? PushConfig.DEFAULT_MARKDOWN : md);
                tripCfg.setWorkerUrl(etWorkerUrl.getText().toString());
                tripCfg.setToken(etTripToken.getText().toString());
                boolean autoRecord = cbAutoRecord.isChecked();
                tripCfg.setAutoRecord(autoRecord);
                if (autoRecord) {
                    TripService.start(PushSettingsActivity.this);
                } else {
                    TripService.stop(PushSettingsActivity.this);
                }
                boolean autoPush = cbAutoPush.isChecked();
                cfg.setAutoPush(autoPush);
                if (autoPush) {
                    LocationPushService.start(PushSettingsActivity.this);
                } else {
                    LocationPushService.stop(PushSettingsActivity.this);
                }
                Toast.makeText(PushSettingsActivity.this, "已保存", Toast.LENGTH_SHORT).show();
                finish();
            }
        });

        TextView btnReset = findViewById(R.id.btnResetTemplates);
        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                etNews.setText(PushConfig.DEFAULT_NEWS);
                etMarkdown.setText(PushConfig.DEFAULT_MARKDOWN);
                Toast.makeText(PushSettingsActivity.this, "已恢复默认模板，点保存生效", Toast.LENGTH_SHORT).show();
            }
        });
    }
}