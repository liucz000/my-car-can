package com.syu.ipc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

public interface IModuleCallback extends IInterface {
    String DESCRIPTOR = "com.syu.ipc.IModuleCallback";
    int TRANSACTION_update = 1;

    void update(int updateCode, int[] ints, float[] flts, String[] strs) throws RemoteException;

    abstract class Stub extends Binder implements IModuleCallback {
        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IModuleCallback asInterface(IBinder obj) {
            if (obj == null) {
                return null;
            }
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IModuleCallback) {
                return (IModuleCallback) iin;
            }
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == TRANSACTION_update) {
                data.enforceInterface(DESCRIPTOR);
                int updateCode = data.readInt();
                int[] ints = data.createIntArray();
                float[] flts = data.createFloatArray();
                String[] strs = data.createStringArray();
                update(updateCode, ints, flts, strs);
                return true;
            }
            if (code == IBinder.INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static class Proxy implements IModuleCallback {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            @Override
            public void update(int updateCode, int[] ints, float[] flts, String[] strs) throws RemoteException {
                Parcel data = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(updateCode);
                    data.writeIntArray(ints);
                    data.writeFloatArray(flts);
                    data.writeStringArray(strs);
                    mRemote.transact(TRANSACTION_update, data, null, 1);
                } finally {
                    data.recycle();
                }
            }
        }
    }
}
