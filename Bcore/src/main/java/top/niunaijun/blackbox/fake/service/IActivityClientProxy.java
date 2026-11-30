package top.niunaijun.blackbox.fake.service;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import black.android.app.BRActivityClient;
import black.android.app.BRActivityClientActivityClientControllerSingleton;
import black.android.util.BRSingleton;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.frameworks.BActivityManager;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ScanClass;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.TaskDescriptionCompat;


@ScanClass(ActivityManagerCommonProxy.class)
public class IActivityClientProxy extends ClassInvocationStub {
    public static final String TAG = "IActivityClientProxy";
    private final Object who;

    public IActivityClientProxy(Object who) {
        this.who = who;
    }

    @Override
    protected Object getWho() {
        Object base = who;
        if (base == null) {
            Object currentBase = getBase();
            if (currentBase != null && !(currentBase instanceof Proxy)) {
                return currentBase;
            }
            Object instance = BRActivityClient.get().getInstance();
            if (instance != null) {
                Object singleton = BRActivityClient.get(instance).INTERFACE_SINGLETON();
                if (singleton != null) {
                    base = BRSingleton.get(singleton).get();
                }
            }
        }
        java.util.Set<Object> visited = new java.util.HashSet<>();
        while (base instanceof Proxy) {
            if (!visited.add(base)) {
                break;
            }
            java.lang.reflect.InvocationHandler handler = Proxy.getInvocationHandler(base);
            if (handler instanceof ClassInvocationStub) {
                Object nextBase = ((ClassInvocationStub) handler).getBase();
                if (nextBase == null || nextBase == base) {
                    break;
                }
                base = nextBase;
            } else {
                break;
            }
        }
        return base;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        try {
            Object instance = BRActivityClient.get().getInstance();
            if (instance == null) {
                return;
            }
            Object singleton = BRActivityClient.get(instance).INTERFACE_SINGLETON();
            if (singleton == null) {
                return;
            }
            BRSingleton.get(singleton)._set_mInstance(proxyInvocation);
            try {
                BRActivityClientActivityClientControllerSingleton.get(singleton)._set_mKnownInstance(proxyInvocation);
            } catch (Throwable error) {
                Slog.d(TAG, "Unable to set mKnownInstance: " + error.getMessage());
            }
            try {
                BRActivityClient.get().setActivityClientController(proxyInvocation);
            } catch (Throwable error) {
                Slog.d(TAG, "Unable to set ActivityClientController: " + error.getMessage());
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    @Override
    public boolean isBadEnv() {
        try {
            Object instance = BRActivityClient.get().getInstance();
            if (instance == null) {
                return false;
            }
            Object singleton = BRActivityClient.get(instance).INTERFACE_SINGLETON();
            if (singleton == null) {
                return false;
            }
            try {
                Object known = BRActivityClientActivityClientControllerSingleton.get(singleton).mKnownInstance();
                if (known instanceof Proxy) {
                    return false;
                }
            } catch (Throwable error) {
                Slog.d(TAG, "mKnownInstance unavailable: " + error.getMessage());
            }
            Object controller = BRSingleton.get(singleton).get();
            return !(controller instanceof Proxy);
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public Object getProxyInvocation() {
        return super.getProxyInvocation();
    }

    @Override
    public void onlyProxy(boolean o) {
        super.onlyProxy(o);
    }

    @ProxyMethod("getCallingPackage")
    public static class GetCallingPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder token = (IBinder) args[0];
            String caller = BlackBoxCore.getBActivityManager().getCallingPackage(token, BActivityThread.getUserId());
            if (caller == null || BlackBoxCore.getHostPkg().equals(caller)) {
                if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                        BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                    String guest = ActivityManagerCommonProxy.resolveGuestCaller(BActivityThread.getUserId());
                    if (guest != null) caller = guest;
                }
            }
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                BActivityThread.reportBindDiagnostic("Google Activity caller: method=getCallingPackage; package=" + caller);
            }
            return caller;
        }
    }

    @ProxyMethod("getCallingActivity")
    public static class GetCallingActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder token = (IBinder) args[0];
            ComponentName caller = BlackBoxCore.getBActivityManager().getCallingActivity(token, BActivityThread.getUserId());
            if (caller == null || BlackBoxCore.getHostPkg().equals(caller.getPackageName())) {
                if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                        BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                    String guest = ActivityManagerCommonProxy.resolveGuestCaller(BActivityThread.getUserId());
                    if (guest != null) {
                        return new ComponentName(guest, "com.google.android.gms.auth.api.signin.internal.SignInHubActivity");
                    }
                }
            }
            return caller;
        }
    }

    @ProxyMethod("finishActivity")
    public static class FinishActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder token = (IBinder) args[0];
            BActivityManager.get().onFinishActivity(token);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityResumed")
    public static class ActivityResumed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder token = (IBinder) args[0];
            BActivityManager.get().onActivityResumed(token);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityDestroyed")
    public static class ActivityDestroyed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IBinder token = (IBinder) args[0];
            BActivityManager.get().onActivityDestroyed(token);
            return method.invoke(who, args);
        }
    }

    
    @ProxyMethod("setTaskDescription")
    public static class SetTaskDescription extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ActivityManager.TaskDescription td = (ActivityManager.TaskDescription) args[1];
            args[1] = TaskDescriptionCompat.fix(td);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getTaskForActivity")
    public static class GetTaskForActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (who != null && !(who instanceof Proxy)) {
                    return method.invoke(who, args);
                }
            } catch (Throwable error) {
                Slog.w(TAG, "getTaskForActivity failed", error);
            }
            return 0;
        }
    }
}
