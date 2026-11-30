package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import java.lang.reflect.Method;
import java.util.ArrayList;

import black.android.content.pm.BRUserInfo;
import black.android.os.BRIUserManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.utils.compat.UserRestrictionsCompat;


public class IUserManagerProxy extends BinderInvocationStub {
    public IUserManagerProxy() {
        super(BRServiceManager.get().getService(Context.USER_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIUserManagerStub.get().asInterface(BRServiceManager.get().getService(Context.USER_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.USER_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethods({"getApplicationRestrictions", "getApplicationRestrictionsForUser"})
    public static class GetApplicationRestrictions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return UserRestrictionsCompat.queryHost(who, method, args,
                    BlackBoxCore.getHostPkg(), BlackBoxCore.getHostUserId());
        }
    }

    @ProxyMethods({"getSeedAccountOptions", "getSeedAccountName", "getSeedAccountType"})
    public static class GetSeedAccount extends MethodHook {
        @Override protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                // Regions do not have administrator-provisioned seed accounts.
                // Do not query protected account-provisioning data from the outer Android user.
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isUserOfType")
    public static class IsUserOfType extends MethodHook {
        @Override protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                Boolean result = top.niunaijun.blackbox.utils.compat.RegionUserType.query(
                        BActivityThread.getUserId(), BlackBoxCore.getHostUserId(), args);
                if (result != null) return result;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProfileParent")
    public static class GetProfileParent extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                // Full region users have no Android managed-profile parent.
                return null;
            }
            Object blackBox = BRUserInfo.get()._new(BActivityThread.getUserId(), "BlackBox", BRUserInfo.get().FLAG_PRIMARY());
            return blackBox;
        }
    }

    @ProxyMethod("getUsers")
    public static class getUsers extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }
}
