package com.cs55.monitor.trip;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 开机自启：系统启动完成 / 应用更新后，在后台拉起行程记录前台服务（不弹界面）。
 * 是否启动受设置页「开机自动记录行程」开关控制（默认开）。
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
            if (!new TripConfig(context).isAutoRecord()) {
                return;
            }
            TripService.start(context);
        } catch (Throwable t) {
            Log.e(TAG, "boot auto-start failed", t);
        }
    }
}
