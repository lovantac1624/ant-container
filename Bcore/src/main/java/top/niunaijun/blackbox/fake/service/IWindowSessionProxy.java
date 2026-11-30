package top.niunaijun.blackbox.fake.service;

import android.os.IInterface;
import android.view.WindowManager;

import java.lang.reflect.Method;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;



public class IWindowSessionProxy extends BinderInvocationStub {
    public static final String TAG = "WindowSessionStub";

    private IInterface mSession;

    public IWindowSessionProxy(IInterface session) {
        super(session.asBinder());
        mSession = session;
    }

    @Override
    protected Object getWho() {
        return mSession;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {

    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object getProxyInvocation() {
        return super.getProxyInvocation();
    }

    static int extractDisplayId(Object[] args) {
        if (args == null) {
            return 0;
        }
        int attrsIdx = -1;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof WindowManager.LayoutParams) {
                attrsIdx = i;
                break;
            }
        }
        int displayIdx = (attrsIdx >= 0) ? (attrsIdx + 2) : -1;
        if (displayIdx >= 0 && displayIdx < args.length && args[displayIdx] instanceof Integer) {
            return (Integer) args[displayIdx];
        }
        return 0;
    }

    static boolean shouldStripFlagSecure(boolean configDisableFlagSecure, Object[] args) {
        if (configDisableFlagSecure) {
            return true;
        }
        return extractDisplayId(args) > 0;
    }

    static void fixWindowLayoutParams(Object[] args, String hostPkg, boolean disableFlagSecure) {
        if (args == null) {
            return;
        }
        for (Object arg : args) {
            if (arg instanceof WindowManager.LayoutParams) {
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) arg;
                if (hostPkg != null && !hostPkg.isEmpty()) {
                    lp.packageName = hostPkg;
                }
                if (disableFlagSecure) {
                    lp.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
                }
            }
        }
    }

    /**
     * Normalizes the {@code userId} argument in {@code addToDisplay*AsUser} calls.
     * Across Android 10–15, {@code userId} sits at {@code attrsIndex + 3}
     * ({@code attrs, viewVisibility, displayId, userId}).
     */
    static void fixUserIdArg(Object[] args, String methodName, int hostUserId, int virtualUserId) {
        if (args == null || methodName == null || !methodName.endsWith("AsUser")) {
            return;
        }
        if (virtualUserId == hostUserId) {
            return;
        }
        int attrsIdx = -1;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof WindowManager.LayoutParams) {
                attrsIdx = i;
                break;
            }
        }
        int userIdx = (attrsIdx >= 0) ? (attrsIdx + 3) : -1;
        if (userIdx >= 0 && userIdx < args.length && args[userIdx] instanceof Integer) {
            int argUserId = (Integer) args[userIdx];
            if (argUserId > 0 && argUserId == virtualUserId) {
                args[userIdx] = hostUserId;
            }
        }
    }

    @ProxyMethod("addToDisplay")
    public static class AddToDisplay extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            boolean stripSecure = shouldStripFlagSecure(BlackBoxCore.get().isDisableFlagSecure(), args);
            fixWindowLayoutParams(args, BlackBoxCore.getHostPkg(), stripSecure);
            if (args != null) {
                for (Object arg : args) {
                    if (arg instanceof WindowManager.LayoutParams) {
                        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) arg;
                        int softState = lp.softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE;
                        if (softState == WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                                || softState == WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                                || (lp.getTitle() != null && lp.getTitle().toString().toLowerCase().contains("keyboard"))) {
                            IInputMethodManagerProxy.notifyShowInput();
                        }
                    }
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("addToDisplayAsUser")
    public static class AddToDisplayAsUser extends AddToDisplay {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            fixUserIdArg(
                    args,
                    method != null ? method.getName() : "addToDisplayAsUser",
                    BUserHandle.getUserId(BlackBoxCore.getHostUid()),
                    BlackBoxCore.getUserId());
            return super.hook(who, method, args);
        }
    }

    @ProxyMethod("addToDisplayWithoutInputChannel")
    public static class AddToDisplayWithoutInputChannel extends AddToDisplay {
    }

    @ProxyMethod("addToDisplayWithoutInputChannelAsUser")
    public static class AddToDisplayWithoutInputChannelAsUser extends AddToDisplayAsUser {
    }

    @ProxyMethods({"relayout", "relayoutAsync"})
    public static class Relayout extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            fixWindowLayoutParams(args, BlackBoxCore.getHostPkg(), BlackBoxCore.get().isDisableFlagSecure());
            return method.invoke(who, args);
        }
    }
}
