package top.niunaijun.blackbox.fake.delegate;

import android.app.IServiceConnection;
import android.content.ComponentName;
import android.content.Intent;
import android.os.IBinder;
import android.os.RemoteException;

import android.os.Build;
import android.os.Parcel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import black.android.app.BRIServiceConnectionO;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.service.ActivityManagerHookPolicy;
import top.niunaijun.blackbox.fake.service.IActivityManagerProxy;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class ServiceConnectionDelegate extends IServiceConnection.Stub {
    private static final Map<IBinder, ServiceConnectionDelegate> sServiceConnectDelegate =
            new ConcurrentHashMap<>();
    private static volatile boolean sGoogleServicesParked = false;
    private final IServiceConnection mConn;
    private final IBinder mBaseBinder;
    private final ComponentName mComponentName;
    private final String mTargetPackage;
    private volatile boolean mHostUnbound = false;

    private ServiceConnectionDelegate(IServiceConnection mConn, IBinder baseBinder,
                                      ComponentName targetComponent, String targetPackage) {
        this.mConn = mConn;
        this.mBaseBinder = baseBinder;
        this.mComponentName = targetComponent;
        this.mTargetPackage = targetPackage;
    }

    public static ServiceConnectionDelegate getDelegate(IBinder iBinder) {
        if (iBinder == null) return null;
        return sServiceConnectDelegate.get(iBinder);
    }

    public static void setGoogleServicesParked(boolean parked) {
        sGoogleServicesParked = parked;
    }

    public static boolean isGoogleServicesParked() {
        return sGoogleServicesParked;
    }

    /**
     * Proactively unbinds all tracked host {@code BIND_AUTO_CREATE} connections targeting
     * Google service packages in the current guest process so Android's {@code system_server}
     * will not respawn empty {@code ProxyService} stub processes when GMS is stopped/parked.
     */
    public static int unbindAllGoogleConnections() {
        int unboundCount = 0;
        List<ServiceConnectionDelegate> snapshot = new ArrayList<>(sServiceConnectDelegate.values());
        for (ServiceConnectionDelegate delegate : snapshot) {
            if (delegate == null) continue;
            if (!ActivityManagerHookPolicy.shouldUnbindGoogleConnection(
                    delegate.mTargetPackage, delegate.mHostUnbound)) {
                continue;
            }
            if (delegate.releaseFromHost()) {
                unboundCount++;
            }
        }
        return unboundCount;
    }

    public static void markUnbound(IServiceConnection connection) {
        if (connection == null) return;
        if (connection instanceof ServiceConnectionDelegate) {
            ServiceConnectionDelegate delegate = (ServiceConnectionDelegate) connection;
            delegate.mHostUnbound = true;
            if (delegate.mBaseBinder != null) {
                sServiceConnectDelegate.remove(delegate.mBaseBinder, delegate);
            }
            return;
        }
        IBinder binder = connection.asBinder();
        if (binder != null) {
            ServiceConnectionDelegate removed = sServiceConnectDelegate.remove(binder);
            if (removed != null) {
                removed.mHostUnbound = true;
            }
        }
    }

    private boolean releaseFromHost() {
        if (mHostUnbound) {
            return false;
        }
        mHostUnbound = true;
        if (mBaseBinder != null) {
            sServiceConnectDelegate.remove(mBaseBinder, this);
        }
        boolean hostReleased = IActivityManagerProxy.unbindHostServiceDirect(this);
        if (mBaseBinder != null) {
            try {
                BlackBoxCore.getBActivityManager().unbindService(mBaseBinder, BActivityThread.getUserId());
            } catch (Throwable ignored) {
            }
        }
        return hostReleased;
    }

    public static IServiceConnection createProxy(IServiceConnection base, Intent intent) {
        final IBinder iBinder = base.asBinder();
        ServiceConnectionDelegate delegate = sServiceConnectDelegate.get(iBinder);
        if (delegate == null || delegate.mHostUnbound) {
            try {
                iBinder.linkToDeath(new IBinder.DeathRecipient() {
                    @Override
                    public void binderDied() {
                        sServiceConnectDelegate.remove(iBinder);
                        iBinder.unlinkToDeath(this, 0);
                    }
                }, 0);
            } catch (RemoteException e) {
                e.printStackTrace();
            }
            ComponentName comp = intent != null ? intent.getComponent() : null;
            String targetPkg = (comp != null && comp.getPackageName() != null)
                    ? comp.getPackageName()
                    : (intent != null ? intent.getPackage() : null);
            delegate = new ServiceConnectionDelegate(base, iBinder, comp, targetPkg);
            sServiceConnectDelegate.put(iBinder, delegate);
        }
        return delegate;
    }

    @Override
    public void connected(ComponentName name, IBinder service) throws RemoteException {
        connected(name, service, false);
    }

    /**
     * Fix 8 (API 37): IServiceConnection gained a new IBinderSession parameter in Android 17.
     * Since we compile against SDK 36, IBinderSession isn't available as a type.
     * Override onTransact() to intercept the Binder dispatch before super() tries to call
     * the abstract 4-param connected() method and throws AbstractMethodError.
     *
     * Transaction code FIRST_CALL_TRANSACTION (1) is used for connected() in the Stub.
     * On API 37 the Parcel layout is: [descriptor] ComponentName IBinder(service)
     *   IBinder(IBinderSession) boolean(dead)
     * We read all four, discard the session, and delegate to our 3-param implementation.
     */
    @Override
    public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (Build.VERSION.SDK_INT >= 37
                && code == android.os.IBinder.FIRST_CALL_TRANSACTION) {
            data.enforceInterface(DESCRIPTOR);
            // AIDL always precedes a nullable Parcelable arg with a presence flag
            // (readInt() != 0) before the actual writeToParcel payload — must be
            // consumed first or every subsequent read is off by 4 bytes.
            ComponentName name = null;
            if (data.readInt() != 0) {
                name = ComponentName.CREATOR.createFromParcel(data);
            }
            IBinder service = data.readStrongBinder();
            // Read and discard IBinderSession (it extends IBinder internally)
            if (data.dataAvail() > 4) { // more than a boolean left → session IBinder present
                data.readStrongBinder();
            }
            boolean dead = data.readBoolean();
            this.connected(name, service, dead);
            if (reply != null) reply.writeNoException();
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    public void connected(ComponentName name, IBinder service, boolean dead) throws RemoteException {
        if (sGoogleServicesParked && (service == null || dead)
                && ActivityManagerHookPolicy.shouldUnbindGoogleConnection(mTargetPackage, mHostUnbound)) {
            releaseFromHost();
        }
        if (BuildCompat.isOreo()) {
            BRIServiceConnectionO.get(mConn).connected(mComponentName, service, dead);
        } else {
            mConn.connected(name, service);
        }
    }
}
