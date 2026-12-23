package com.syu.ipc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

public interface IRemoteToolkit extends IInterface {
    String DESCRIPTOR = "com.syu.ipc.IRemoteToolkit";
    int TRANSACTION_getRemoteModule = 1;

    IRemoteModule getRemoteModule(int moduleCode) throws RemoteException;

    abstract class Stub extends Binder implements IRemoteToolkit {
        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IRemoteToolkit asInterface(IBinder obj) {
            if (obj == null) {
                return null;
            }
            IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
            if (iin instanceof IRemoteToolkit) {
                return (IRemoteToolkit) iin;
            }
            return new Proxy(obj);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == TRANSACTION_getRemoteModule) {
                data.enforceInterface(DESCRIPTOR);
                int moduleCode = data.readInt();
                IRemoteModule result = getRemoteModule(moduleCode);
                reply.writeNoException();
                reply.writeStrongBinder(result != null ? result.asBinder() : null);
                return true;
            }
            if (code == IBinder.INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static class Proxy implements IRemoteToolkit {
            private final IBinder mRemote;

            Proxy(IBinder remote) {
                mRemote = remote;
            }

            @Override
            public IBinder asBinder() {
                return mRemote;
            }

            @Override
            public IRemoteModule getRemoteModule(int moduleCode) throws RemoteException {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(moduleCode);
                    mRemote.transact(TRANSACTION_getRemoteModule, data, reply, 0);
                    reply.readException();
                    return IRemoteModule.Stub.asInterface(reply.readStrongBinder());
                } finally {
                    reply.recycle();
                    data.recycle();
                }
            }
        }
    }
}
