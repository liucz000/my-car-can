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

import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * 只读 CANBUS / MAIN 客户端：绑定 com.syu.ms/app.ToolkitService。
 *
 * - module 7 CANBUS：调试版本注册 0439 全部 0..213 + 1000(canbusId)
 * - module 0 MAIN：注册 code 41（DataMain.sSteerAngle 方向盘原始角度）
 * 所有收到的 updateCode 都记录为 DebugEvent，不下发任何 cmd()。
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
     * 一次模块回调的完整快照，保留原始数组便于调试。
     */
    public static final class DebugEvent {
        public final long seq;
        public final long timeMs;
        public final String source;
        public final int code;
        public final int[] ints;
        public final float[] flts;
        public final String[] strs;

        public DebugEvent(long seq, long timeMs, String source, int code,
                          int[] ints, float[] flts, String[] strs) {
            this.seq = seq;
            this.timeMs = timeMs;
            this.source = source;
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
            sb.append("  [").append(source).append(']');
            sb.append("  code=").append(code);
            String label;
            if ("MAIN".equals(source) && code == Cs55Protocol.MAIN_CODE_STEERING) {
                label = "方向盘角度原始值";
            } else {
                label = Cs55Protocol.debugLabel(code);
            }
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
    private static final int MODULE_MAIN = 0;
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
    private int steeringRaw = -1;
    private boolean steeringSeen = false;
    private long steeringUpdateMs = 0L;
    private long debugSeq = 0L;

    private volatile boolean started;
    private volatile boolean bound;
    private IRemoteModule canbusModule;
    private IRemoteModule mainModule;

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
                        "CAN",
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
                snapshot = buildSnapshotLocked();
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

    private final IModuleCallback mainCallback = new IModuleCallback.Stub() {
        @Override
        public void update(int updateCode, int[] ints, float[] flts, String[] strs) {
            if (!started) {
                return;
            }
            if (updateCode != Cs55Protocol.MAIN_CODE_STEERING || ints == null || ints.length == 0) {
                return;
            }
            DebugEvent event;
            Cs55Protocol.Snapshot snapshot;
            synchronized (lock) {
                long now = System.currentTimeMillis();
                steeringRaw = ints[0];
                steeringSeen = true;
                steeringUpdateMs = now;
                debugSeq++;
                event = new DebugEvent(
                        debugSeq,
                        now,
                        "MAIN",
                        updateCode,
                        ints.clone(),
                        flts == null ? null : flts.clone(),
                        strs == null ? null : strs.clone());
                snapshot = buildSnapshotLocked();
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

                try {
                    IRemoteModule main = toolkit.getRemoteModule(MODULE_MAIN);
                    if (main != null) {
                        mainModule = main;
                        main.register(mainCallback, Cs55Protocol.MAIN_CODE_STEERING, 1);
                    } else {
                        Log.w(TAG, "MAIN module 0 unavailable; steering angle disabled");
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Register MAIN steering angle failed: " + t.getMessage());
                }

                reportConnection(true, "已连接 MainServer（CANBUS 全量 + MAIN 方向盘）");
            } catch (Throwable t) {
                reportWarning("注册 CANBUS 回调失败: " + t.getMessage());
                disconnectAndRetry();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bound = false;
            canbusModule = null;
            mainModule = null;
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
        IRemoteModule main;
        synchronized (lock) {
            module = canbusModule;
            main = mainModule;
            canbusModule = null;
            mainModule = null;
        }
        if (module != null) {
            for (int code : REGISTER_CODES) {
                try {
                    module.unregister(callback, code);
                } catch (Throwable ignored) {
                }
            }
        }
        if (main != null) {
            try {
                main.unregister(mainCallback, Cs55Protocol.MAIN_CODE_STEERING);
            } catch (Throwable ignored) {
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
        steeringRaw = -1;
        steeringSeen = false;
        steeringUpdateMs = 0L;
        debugSeq = 0L;
        for (int i = 0; i < data.length; i++) {
            data[i] = 0;
            seen[i] = false;
        }
    }

    private Cs55Protocol.Snapshot buildSnapshotLocked() {
        return new Cs55Protocol.Snapshot(
                canbusId,
                data.clone(),
                seen.clone(),
                lastCode,
                lastUpdateMs,
                steeringRaw,
                steeringSeen,
                steeringUpdateMs);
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
        mainModule = null;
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
