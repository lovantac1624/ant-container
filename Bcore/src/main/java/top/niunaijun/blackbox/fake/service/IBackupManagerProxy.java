package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import black.android.app.backup.BRIBackupManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.utils.Slog;

public class IBackupManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IBackupManagerProxy";
    public static final String BACKUP_SERVICE = "backup";

    public IBackupManagerProxy() {
        super(BRServiceManager.get().getService(BACKUP_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIBackupManagerStub.get().asInterface(BRServiceManager.get().getService(BACKUP_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(BACKUP_SERVICE);
    }

    @ProxyMethods({
            "isBackupServiceActive",
            "isBackupEnabled",
            "isBackupEnabledForUser",
            "hasBackupPassword",
            "isAppEligibleForBackup",
            "isAppEligibleForBackupForUser",
            "isUserReadyForBackup"
    })
    public static class ReturnFalse extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return false;
        }
    }

    @ProxyMethods({
            "setBackupEnabled",
            "setBackupEnabledForUser",
            "setAutoRestore",
            "setBackupProvisioned",
            "getCurrentTransport",
            "getCurrentTransportForUser",
            "getConfigurationIntent",
            "getConfigurationIntentForUser",
            "getDataManagementIntent",
            "getDataManagementIntentForUser"
    })
    public static class ReturnNull extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }

    @ProxyMethods({
            "listAllTransports",
            "listAllTransportsForUser"
    })
    public static class ReturnEmptyStringArray extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new String[0];
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        try {
            return super.invoke(proxy, method, args);
        } catch (Throwable err) {
            Throwable root = (err instanceof InvocationTargetException && err.getCause() != null)
                    ? err.getCause()
                    : err;
            if (root instanceof SecurityException) {
                Slog.w(TAG, "IBackupManager." + method.getName() + " denied by host; returning safe default", root);
                return defaultValueForReturnType(method.getReturnType());
            }
            throw err;
        }
    }

    static Object defaultValueForReturnType(Class<?> returnType) {
        if (returnType == null || returnType == void.class || returnType == Void.class) {
            return null;
        }
        if (returnType == boolean.class || returnType == Boolean.class) {
            return false;
        }
        if (returnType == int.class || returnType == Integer.class) {
            return 0;
        }
        if (returnType == long.class || returnType == Long.class) {
            return 0L;
        }
        if (returnType == short.class || returnType == Short.class) {
            return (short) 0;
        }
        if (returnType == byte.class || returnType == Byte.class) {
            return (byte) 0;
        }
        if (returnType == float.class || returnType == Float.class) {
            return 0f;
        }
        if (returnType == double.class || returnType == Double.class) {
            return 0d;
        }
        if (returnType == char.class || returnType == Character.class) {
            return '\0';
        }
        if (returnType == String[].class) {
            return new String[0];
        }
        if (List.class.isAssignableFrom(returnType)) {
            return Collections.emptyList();
        }
        return null;
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}

