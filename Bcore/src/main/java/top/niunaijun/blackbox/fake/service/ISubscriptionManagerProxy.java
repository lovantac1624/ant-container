package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import black.android.os.BRServiceManager;
import black.com.android.internal.telephony.BRISubStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.*;
import top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat;
import top.niunaijun.blackbox.utils.compat.SubscriptionQueryCompat;

public final class ISubscriptionManagerProxy extends BinderInvocationStub {
    public ISubscriptionManagerProxy() { super(BRServiceManager.get().getService("isub")); }
    @Override protected Object getWho() {
        return BRISubStub.get().asInterface(BRServiceManager.get().getService("isub"));
    }
    @Override protected void inject(Object base, Object proxy) { replaceSystemService("isub"); }
    @Override public boolean isBadEnv() { return false; }

    @ProxyMethod("getActiveSubIdList")
    public static class ActiveIds extends MethodHook {
        private final java.util.concurrent.atomic.AtomicBoolean reported = new java.util.concurrent.atomic.AtomicBoolean();
        @Override protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            boolean scoped = GoogleConnectivityCompat.applies(BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName());
            return SubscriptionQueryCompat.readAvailable(() -> {
                try { return (int[]) method.invoke(who, args); }
                catch (InvocationTargetException error) { throw error.getCause(); }
            }, scoped, () -> {
                if (reported.compareAndSet(false, true)) {
                    for (top.niunaijun.blackbox.app.configuration.AppLifecycleCallback callback
                            : BlackBoxCore.get().getAppLifecycleCallbacks()) {
                        callback.onCompatibilityWarning("Google subscriptions unavailable: host lacks privileged phone permission; returning no active IDs");
                    }
                }
            });
        }
    }
}
