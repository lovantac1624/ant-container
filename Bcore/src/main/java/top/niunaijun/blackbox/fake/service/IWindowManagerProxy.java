package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;
import android.os.IInterface;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;

import black.android.os.BRServiceManager;
import black.android.view.BRIWindowManagerStub;
import black.android.view.BRWindowManagerGlobal;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;


public class IWindowManagerProxy extends BinderInvocationStub {
    public static final String TAG = "WindowManagerStub";

    private final IBinder mOriginBinder;

    public IWindowManagerProxy() {
        this(BRServiceManager.get().getService("window"));
    }

    private IWindowManagerProxy(IBinder binder) {
        super(binder);
        this.mOriginBinder = binder;
    }

    @Override
    protected Object getWho() {
        IBinder binder = (mOriginBinder != null) ? mOriginBinder : BRServiceManager.get().getService("window");
        return BRIWindowManagerStub.get().asInterface(binder);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("window");
        BRWindowManagerGlobal.get()._set_sWindowManagerService(null);
        if (BRWindowManagerGlobal.get()._check_sWindowSession() != null) {
            BRWindowManagerGlobal.get()._set_sWindowSession(null);
        }
    }

    @Override
    public boolean isBadEnv() {
        try {
            Map<String, IBinder> cache = BRServiceManager.get().sCache();
            if (cache != null) {
                IBinder cached = cache.get("window");
                if (cached != null && cached != this) {
                    return true;
                }
            }
            IInterface wm = BRWindowManagerGlobal.get().sWindowManagerService();
            if (wm != null && wm != getProxyInvocation()) {
                return true;
            }
            if (BRWindowManagerGlobal.get()._check_sWindowSession() != null) {
                IInterface session = BRWindowManagerGlobal.get().sWindowSession();
                if (session != null && !(session instanceof Proxy)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    @ProxyMethod("openSession")
    public static class OpenSession extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface session = (IInterface) method.invoke(who, args);
            IWindowSessionProxy IWindowSessionProxy = new IWindowSessionProxy(session);
            IWindowSessionProxy.injectHook();
            return IWindowSessionProxy.getProxyInvocation();
        }
    }
}
