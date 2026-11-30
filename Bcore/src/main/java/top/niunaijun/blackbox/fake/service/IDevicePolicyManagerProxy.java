package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Context;

import java.lang.reflect.Method;

import black.android.app.admin.BRIDevicePolicyManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat;


public class IDevicePolicyManagerProxy extends BinderInvocationStub {
    public IDevicePolicyManagerProxy() {
        super(BRServiceManager.get().getService(Context.DEVICE_POLICY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIDevicePolicyManagerStub.get().asInterface(BRServiceManager.get().getService(Context.DEVICE_POLICY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.DEVICE_POLICY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    private static boolean isRegionalGoogleProcess() {
        return GoogleConnectivityCompat.applies(
                BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName());
    }

    @ProxyMethod("notifyPendingSystemUpdate")
    public static class NotifyPendingSystemUpdate extends MethodHook {
        @Override protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (isRegionalGoogleProcess()) {
                // Guest GMS does not manage Android system updates on the host.
                // Keep this notification inside the virtual environment.
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getStorageEncryptionStatus")
    public static class GetStorageEncryptionStatus extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getDeviceOwnerComponent")
    public static class GetDeviceOwnerComponent extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (isRegionalGoogleProcess()) {
                // Unmanaged consumer regions have no enterprise device owner; returning a
                // non-null placeholder makes PreAddAccount treat the device as MDM-managed.
                return null;
            }
            return new ComponentName("", "");
        }
    }

    @ProxyMethods({"getDeviceOwnerComponentOnAnyUser", "getProfileOwner", "getProfileOwnerAsUser"})
    public static class GetEnterpriseOwnersForGoogle extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (isRegionalGoogleProcess()) {
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getDeviceOwnerName")
    public static class getDeviceOwnerName extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (isRegionalGoogleProcess()) {
                return null;
            }
            return "BlackBox";
        }
    }

    @ProxyMethod("getProfileOwnerName")
    public static class getProfileOwnerName extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (isRegionalGoogleProcess()) {
                return null;
            }
            return "BlackBox";
        }
    }

    @ProxyMethod("isDeviceProvisioned")
    public static class isDeviceProvisioned extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }
}
