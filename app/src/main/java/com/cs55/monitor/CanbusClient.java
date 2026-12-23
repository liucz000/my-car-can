package com.cs55.monitor;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.syu.ipc.IModuleCallback;
import com.syu.ipc.IRemoteModule;
import com.syu.ipc.IRemoteToolkit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 只读 CANBUS 客户端：绑定 com.syu.ms/app.ToolkitService，取 module 7。
 *
 * 调试版本会注册 0439 协议的全部数据码 0..213 + 1000(canbusId)，
 * 并把收到的每一个 updateCode 原样记录为 DebugEvent。
 */
public final class CanbusClient {
    private static final String TAG = "CS55_DEBUG";

    public interface Listener {
        void onConnectionChanged(boolean connected, String message);

        void onSnapshot(Cs55Protocol.Snapshot snapshot);

        void onDebugEvent(DebugEvent event);

        void onWarning(String message);
    }

    /**
     * 一次 CANBUS 回调的完整快照，保留原始数组便于调试。
     */
    public static final class DebugEvent {
        public final long seq;
        public final long timeMs;
        public final int code;
        public final int[] ints;
        public final float[] flts;
        public final String[] strs;

        public DebugEvent(long seq, long timeMs, int code, int[] ints, float[] flts, String[] strs) {
            this.seq = seq;
            this.timeMs = timeMs;
            this.code = code;
            this.ints = ints;
            this.flts = flts;
            this.strs = strs;
        }

        public String formatLine() {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.US, "%tT.%03d",
                    new Date(timeMs), timeMs % 1000L));
            sb.append("  #").append(seq);
            sb.append("  code=").append(code);
            String label = Cs55Protocol.debugLabel(code);
            if (!label.isEmpty()) {
                sb.append(" (").append(label).append(')');
            }
            if (ints != null) {
                sb.append("  ints=").append(Arrays.toString(ints));
            }
            if (flts != null && flts.length > 0) {
                sb.append("  flts=").append(Arrays.toString(flts));
            }
            if (strs != null && strs.length > 0) {
                sb.append("  strs=").append(Arrays.toString(strs));
            }
            return sb.toString();
        }
    }

    private static final String MS_PACKAGE = "com.syu.ms";
    private static final String MS_SERVICE = "app.ToolkitService";
    private static final String MS_ACTION = "com.syu.ms.toolkit";
    private static final int MODULE_CANBUS = 7;
    private static final long RETRY_DELAY_MS = 1500L;

    // 调试模式：注册 Callback_0439_RZC_Changan_CX70 的全部 0..213，另加 1000 车型 ID。
    private static final int[] REGISTER_CODES = buildFullRegisterCodes();

    private static int[] buildFullRegisterCodes() {
        int[] result = new int[Cs55Protocol.MAX_CODE + 1];
        for (int i = 0; i < Cs55Protocol.MAX_CODE; i++) {
            result[i] = i;
        }
        result[Cs55Protocol.MAX_CODE] = Cs55Protocol.U_CANBUS_ID;
        return result;
    }

    private final Context appContext;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();

    private final int[] data = new int[Cs55Protocol.MAX_CODE];
    private final boolean[] seen = new boolean[Cs55Protocol.MAX_CODE];
    private int canbusId = -1;
    private int lastCode = -1;
    private long lastUpdateMs = 0L;
    private long debugSeq = 0L;

    private volatile boolean started;
    private volatile boolean bound;
    private IRemoteModule canbusModule;

    private final Runnable retryRunnable = new Runnable() {
        @Override
        public void run() {
            if (started && !bound) {
                bind();
            }
        }
    };

    private final IModuleCallback callback = new IModuleCallback.Stub() {
        @Override
        public void update(int updateCode, int[] ints, float[] flts, String[] strs) {
            if (!started) {
                return;
            }
            DebugEvent event;
            Cs55Protocol.Snapshot snapshot;
            synchronized (lock) {
                long now = System.currentTimeMillis();
                lastCode = updateCode;
                lastUpdateMs = now;
                debugSeq++;
                event = new DebugEvent(
                        debugSeq,
                        now,
                        updateCode,
                        ints == null ? null : ints.clone(),
                        flts == null ? null : flts.clone(),
                        strs == null ? null : strs.clone());

                boolean hasInt = ints != null && ints.length > 0;
                int value = hasInt ? ints[0] : 0;
                if (updateCode == Cs55Protocol.U_CANBUS_ID) {
                    if (hasInt) {
                        canbusId = value;
                    }
                } else if (updateCode >= 0 && updateCode < Cs55Protocol.MAX_CODE && hasInt) {
                    data[updateCode] = value;
                    seen[updateCode] = true;
                }
                snapshot = new Cs55Protocol.Snapshot(
                        canbusId, data.clone(), seen.clone(), lastCode, lastUpdateMs);
            }
            final DebugEvent finalEvent = event;
            final Cs55Protocol.Snapshot finalSnapshot = snapshot;
            Log.d(TAG, finalEvent.formatLine());
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (started) {
                        listener.onDebugEvent(finalEvent);
                        listener.onSnapshot(finalSnapshot);
                    }
                }
            });
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (!started) {
                try {
                    appContext.unbindService(connection);
                } catch (Throwable ignored) {
                }
                return;
            }
            bound = true;
            mainHandler.removeCallbacks(retryRunnable);
            try {
                IRemoteToolkit toolkit = IRemoteToolkit.Stub.asInterface(service);
                if (toolkit == null) {
                    reportWarning("ToolkitService 返回空 Binder");
                    disconnectAndRetry();
                    return;
                }
                IRemoteModule module = toolkit.getRemoteModule(MODULE_CANBUS);
                if (module == null) {
                    reportWarning("MainServer 没有 CANBUS 模块（module 7）");
                    disconnectAndRetry();
                    return;
                }
                canbusModule = module;
                for (int code : REGISTER_CODES) {
                    module.register(callback, code, 1);
                }
                reportConnection(true, "已连接 MainServer（CANBUS 全量调试）");
            } catch (Throwable t) {
                reportWarning("注册 CANBUS 回调失败: " + t.getMessage());
                disconnectAndRetry();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bound = false;
            canbusModule = null;
            reportConnection(false, "MainServer 断开，重连中...");
            scheduleRetry();
        }
    };

    public CanbusClient(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        synchronized (lock) {
            if (started) {
                return;
            }
            started = true;
            resetStateLocked();
        }
        reportConnection(false, "正在连接 MainServer...");
        bind();
    }

    public void stop() {
        started = false;
        mainHandler.removeCallbacks(retryRunnable);

        IRemoteModule module;
        synchronized (lock) {
            module = canbusModule;
            canbusModule = null;
        }
        if (module != null) {
            for (int code : REGISTER_CODES) {
                try {
                    module.unregister(callback, code);
                } catch (Throwable ignored) {
                }
            }
        }
        if (bound) {
            try {
                appContext.unbindService(connection);
            } catch (Throwable ignored) {
            }
            bound = false;
        }
    }

    private void resetStateLocked() {
        canbusId = -1;
        lastCode = -1;
        lastUpdateMs = 0L;
        debugSeq = 0L;
        for (int i = 0; i < data.length; i++) {
            data[i] = 0;
            seen[i] = false;
        }
    }

    private void bind() {
        if (!started || bound) {
            return;
        }
        Intent intent = new Intent(MS_ACTION);
        intent.setComponent(new ComponentName(MS_PACKAGE, MS_SERVICE));
        try {
            boolean ok = appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!ok) {
                reportConnection(false, "绑定 MainServer 失败，重试中...");
                scheduleRetry();
            }
        } catch (Throwable t) {
            reportWarning("绑定 MainServer 异常: " + t.getMessage());
            scheduleRetry();
        }
    }

    private void scheduleRetry() {
        if (!started) {
            return;
        }
        mainHandler.removeCallbacks(retryRunnable);
        mainHandler.postDelayed(retryRunnable, RETRY_DELAY_MS);
    }

    private void disconnectAndRetry() {
        canbusModule = null;
        if (bound) {
            try {
                appContext.unbindService(connection);
            } catch (Throwable ignored) {
            }
            bound = false;
        }
        reportConnection(false, "MainServer 连接异常，重试中...");
        scheduleRetry();
    }

    private void reportConnection(final boolean connected, final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (started) {
                    listener.onConnectionChanged(connected, message);
                }
            }
        });
    }

    private void reportWarning(final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (started) {
                    listener.onWarning(message);
                }
            }
        });
    }
}
