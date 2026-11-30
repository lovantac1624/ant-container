package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import black.android.app.BRIAlarmManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat;


public class IAlarmManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IAlarmManagerProxy";

    public IAlarmManagerProxy() {
        super(BRServiceManager.get().getService(Context.ALARM_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIAlarmManagerStub.get().asInterface(BRServiceManager.get().getService(Context.ALARM_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.ALARM_SERVICE);
    }

    @ProxyMethod("set")
    public static class Set extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args == null) {
                return null;
            }
            String hostPkg = BlackBoxCore.getHostPkg();
            Object[] sanitized = SchedulerHookPolicy.sanitizeAlarmSetArgs(args, hostPkg, false);
            boolean isGoogle = GoogleConnectivityCompat.applies(hostPkg, BActivityThread.getAppPackageName());
            int type = (sanitized.length > 1 && sanitized[1] instanceof Integer) ? (Integer) sanitized[1] : -1;
            boolean hasOp = sanitized.length > 6 && sanitized[6] != null;
            boolean hasListener = sanitized.length > 7 && sanitized[7] != null;
            try {
                return method.invoke(who, sanitized);
            } catch (InvocationTargetException ite) {
                Throwable cause = ite.getCause();
                if (cause instanceof SecurityException || cause instanceof IllegalArgumentException) {
                    Object[] downgraded = SchedulerHookPolicy.sanitizeAlarmSetArgs(args, hostPkg, true);
                    try {
                        Object res = method.invoke(who, downgraded);
                        if (isGoogle) {
                            BActivityThread.reportBindDiagnostic("Google alarm set: type=" + type
                                    + "; hasOp=" + hasOp + "; hasListener=" + hasListener + "; mode=inexact-fallback");
                        }
                        return res;
                    } catch (Throwable retryErr) {
                        Throwable root = (retryErr instanceof InvocationTargetException && retryErr.getCause() != null)
                                ? retryErr.getCause() : retryErr;
                        Slog.w(TAG, "AlarmManager.set retry failed", root);
                        if (isGoogle) {
                            BActivityThread.reportBindDiagnostic("Google alarm set failed: type=" + type
                                    + "; error=" + root.getClass().getSimpleName());
                        }
                        return null;
                    }
                }
                Slog.w(TAG, "AlarmManager.set failed", cause != null ? cause : ite);
                return null;
            } catch (Throwable err) {
                Slog.w(TAG, "AlarmManager.set error", err);
                return null;
            }
        }
    }

    @ProxyMethod("canScheduleExactAlarms")
    public static class CanScheduleExactAlarms extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            return method.invoke(who, args);
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
