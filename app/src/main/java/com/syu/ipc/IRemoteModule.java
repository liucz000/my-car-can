package com.syu.ipc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

public interface IRemoteModule extends IInterface {
    String DESCRIPTOR = "com.syu.ipc.IRemoteModule";
    int TRANSACTION_cmd = 1;
    int TRANSACTION_get = 2;
    int TRANSACTION_register = 3;
    int TRANSACTION_unregister = 4;

    void cmd(int cmdCode, int[] ints, float[] flts, String[] strs) throws RemoteException;

    ModuleObject get(int getCode, int[] ints, float[] flts, String[] strs) throws RemoteException;

    void register(IModuleCallback callback, int updateCode, int update) throws RemoteException;

    void unregister(IModuleCallback callback, int updateCode) throws RemoteException;

    abstract class Stub extends Binder implements IRemoteModule {
        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IRemoteModule asInterface(IBinder obj) {
            if (obj == null) {
                return null;
            }
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IRemoteModule) {
                return (IRemoteModule) iin;
            }
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            switch (code) {
                case TRANSACTION_cmd: {
                    data.enforceInterface(DESCRIPTOR);
                    int cmdCode = data.readInt();
                    int[] ints = data.createIntArray();
                    float[] flts = data.createFloatArray();
                    String[] strs = data.createStringArray();
                    cmd(cmdCode, ints, flts, strs);
                    return true;
                }
                case TRANSACTION_get: {
                    data.enforceInterface(DESCRIPTOR);
                    int getCode = data.readInt();
                    int[] ints = data.createIntArray();
                    float[] flts = data.createFloatArray();
                    String[] strs = data.createStringArray();
                    ModuleObject result = get(getCode, ints, flts, strs);
                    reply.writeNoException();
                    if (result != null) {
                        reply.writeInt(1);
                        reply.writeIntArray(result.ints);
                        reply.writeFloatArray(result.flts);
                        reply.writeStringArray(result.strs);
                    } else {
                        reply.writeInt(0);
                    }
                    return true;
                }
                case TRANSACTION_register: {
                    data.enforceInterface(DESCRIPTOR);
                    IModuleCallback callback = IModuleCallback.Stub.asInterface(data.readStrongBinder());
                    int updateCode = data.readInt();
                    int update = data.readInt();
                    register(callback, updateCode, update);
                    return true;
                }
                case TRANSACTION_unregister: {
                    data.enforceInterface(DESCRIPTOR);
                    IModuleCallback callback = IModuleCallback.Stub.asInterface(data.readStrongBinder());
                    int updateCode = data.readInt();
                    unregister(callback, updateCode);
                    return true;
                }
                case IBinder.INTERFACE_TRANSACTION:
                    reply.writeString(DESCRIPTOR);
                    return true;
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }

        private static class Proxy implements IRemoteModule {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            @Override
            public void cmd(int cmdCode, int[] ints, float[] flts, String[] strs) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(cmdCode);
                    data.writeIntArray(ints);
                    data.writeFloatArray(flts);
                    data.writeStringArray(strs);
                    mRemote.transact(TRANSACTION_cmd, data, reply, 1);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public ModuleObject get(int getCode, int[] ints, float[] flts, String[] strs) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(getCode);
                    data.writeIntArray(ints);
                    data.writeFloatArray(flts);
                    data.writeStringArray(strs);
                    mRemote.transact(TRANSACTION_get, data, reply, 0);
                    reply.readException();
                    if (reply.readInt() != 0) {
                        ModuleObject result = new ModuleObject();
                        result.ints = reply.createIntArray();
                        result.flts = reply.createFloatArray();
                        result.strs = reply.createStringArray();
                        return result;
                    }
                    return null;
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public void register(IModuleCallback callback, int updateCode, int update) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeStrongBinder(callback != null ? callback.asBinder() : null);
                    data.writeInt(updateCode);
                    data.writeInt(update);
                    mRemote.transact(TRANSACTION_register, data, reply, 1);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }

            @Override
            public void unregister(IModuleCallback callback, int updateCode) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeStrongBinder(callback != null ? callback.asBinder() : null);
                    data.writeInt(updateCode);
                    mRemote.transact(TRANSACTION_unregister, data, reply, 1);
                    reply.readException();
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
