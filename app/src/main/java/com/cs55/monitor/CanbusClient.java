package com.cs55.monitor;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.syu.ipc.IModuleCallback;
import com.syu.ipc.IRemoteModule;
import com.syu.ipc.IRemoteToolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * 只读 CANBUS 客户端：绑定 com.syu.ms/app.ToolkitService，取 module 7。
 */
public final class CanbusClient {
    public interface Listener {
        void onConnectionChanged(boolean connected, String message);

        void onSnapshot(Cs55Protocol.Snapshot snapshot);

        void onWarning(String message);
    }

    private static final String MS_PACKAGE = "com.syu.ms";
    private static final String MS_SERVICE = "app.ToolkitService";
    private static final String MS_ACTION = "com.syu.ms.toolkit";
    private static final int MODULE_CANBUS = 7;
    private static final long RETRY_DELAY_MS = 1500L;

    // 只注册当前页面需要的数据，避免空调等高频数据引起无谓刷新。
    // 后续若在 Cs55Protocol 中填入真实的 U_RPM / U_WATER_TEMP / U_TURBO_PRESSURE，
    // buildRegisterCodes() 会自动把非负 code 加入注册列表。
    private static final int[] REGISTER_CODES = buildRegisterCodes();

    private static int[] buildRegisterCodes() {
        List<Integer> codes = new ArrayList<>();
        codes.add(Cs55Protocol.U_CANBUS_ID);
        codes.add(Cs55Protocol.U_DOOR_ENGINE);
        codes.add(Cs55Protocol.U_DOOR_FL);
        codes.add(Cs55Protocol.U_DOOR_FR);
        codes.add(Cs55Protocol.U_DOOR_RL);
        codes.add(Cs55Protocol.U_DOOR_RR);
        codes.add(Cs55Protocol.U_DOOR_TRUNK);
        codes.add(Cs55Protocol.U_OPTIMAL_OIL_EXPEND);
        codes.add(Cs55Protocol.U_CUR_OIL_EXPEND);
        codes.add(Cs55Protocol.U_DRIVING_MILEAGE);
        codes.add(Cs55Protocol.U_CUR_TRIP_OIL_EXPEND);
        codes.add(Cs55Protocol.U_TIRE_PRESSURE_FL);
        codes.add(Cs55Protocol.U_TIRE_PRESSURE_FR);
        codes.add(Cs55Protocol.U_TIRE_PRESSURE_RL);
        codes.add(Cs55Protocol.U_TIRE_PRESSURE_RR);
        codes.add(Cs55Protocol.U_TIRE_TEMP_FL);
        codes.add(Cs55Protocol.U_TIRE_TEMP_FR);
        codes.add(Cs55Protocol.U_TIRE_TEMP_RL);
        codes.add(Cs55Protocol.U_TIRE_TEMP_RR);
        codes.add(Cs55Protocol.U_TIRE_ALARM_FL);
        codes.add(Cs55Protocol.U_TIRE_ALARM_FR);
        codes.add(Cs55Protocol.U_TIRE_ALARM_RL);
        codes.add(Cs55Protocol.U_TIRE_ALARM_RR);
        addIfValid(codes, Cs55Protocol.U_RPM);
        addIfValid(codes, Cs55Protocol.U_WATER_TEMP);
        addIfValid(codes, Cs55Protocol.U_TURBO_PRESSURE);
        int[] result = new int[codes.size()];
        for (int i = 0; i < codes.size(); i++) {
            result[i] = codes.get(i);
        }
        return result;
    }

    private static void addIfValid(List<Integer> codes, int code) {
        if (code < 0 || codes.contains(code)) {
            return;
        }
        codes.add(code);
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
            if (!started || ints == null || ints.length == 0) {
                return;
            }
            int value = ints[0];
            Cs55Protocol.Snapshot snapshot;
            synchronized (lock) {
                lastCode = updateCode;
                lastUpdateMs = System.currentTimeMillis();
                if (updateCode == Cs55Protocol.U_CANBUS_ID) {
                    canbusId = value;
                } else if (updateCode >= 0 && updateCode < Cs55Protocol.MAX_CODE) {
                    data[updateCode] = value;
                    seen[updateCode] = true;
                } else {
                    return;
                }
                snapshot = new Cs55Protocol.Snapshot(
                        canbusId, data.clone(), seen.clone(), lastCode, lastUpdateMs);
            }
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (started) {
                        listener.onSnapshot(snapshot);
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
                reportConnection(true, "已连接 MainServer（CANBUS）");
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
