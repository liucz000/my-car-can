package com.cs55.monitor.trip;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.cs55.monitor.push.LocationPushService;
import com.cs55.monitor.push.PushConfig;

/**
 * 开机自启：系统启动完成 / 应用更新后，在后台同时拉起
 * 行程记录服务（TripService）与定位推送服务（LocationPushService），不弹界面。
 * 分别受设置页「开机自动记录行程」「开机自动推送定位」开关控制（均默认开）。
 */
public final class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "CS55_TRIP";
    private static final String ACTION_QUICKBOOT = "android.intent.action.QUICKBOOT_POWERON";
    private static final String ACTION_HTC_QUICKBOOT = "com.htc.intent.action.QUICKBOOT_POWERON";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) {
            return;
        }
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || ACTION_QUICKBOOT.equals(action)
                || ACTION_HTC_QUICKBOOT.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if (!boot) {
            return;
        }
        try {
            if (new TripConfig(context).isAutoRecord()) {
                TripService.start(context);
            }
        } catch (Throwable t) {
            Log.e(TAG, "boot trip start failed", t);
        }
        try {
            if (new PushConfig(context).isAutoPush()) {
                LocationPushService.start(context);
            }
        } catch (Throwable t) {
            Log.e(TAG, "boot push start failed", t);
        }
    }
}
