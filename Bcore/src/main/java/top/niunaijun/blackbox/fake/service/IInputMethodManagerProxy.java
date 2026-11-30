package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;
import android.text.InputType;
import android.util.Log;
import android.util.SparseArray;
import android.view.inputmethod.EditorInfo;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.ScanClass;


@ScanClass(IInputMethodManagerProxy.class)
public class IInputMethodManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IInputMethodManagerProxy";
    private static final long NOTIFY_DEBOUNCE_MS = 1000L;
    private static final long HIDE_NOTIFY_DEBOUNCE_MS = 250L;
    private static final AtomicLong sLastNotifyTime = new AtomicLong(0L);
    private static final AtomicLong sLastHideNotifyTime = new AtomicLong(0L);

    private final IBinder mOriginBinder;

    public IInputMethodManagerProxy() {
        this(BRServiceManager.get().getService(Context.INPUT_METHOD_SERVICE));
    }

    private IInputMethodManagerProxy(IBinder binder) {
        super(binder);
        this.mOriginBinder = binder;
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = (mOriginBinder != null)
                    ? mOriginBinder
                    : BRServiceManager.get().getService(Context.INPUT_METHOD_SERVICE);
            Class<?> stubClass = Class.forName("com.android.internal.view.IInputMethodManager$Stub");
            Method asInterfaceMethod = stubClass.getMethod("asInterface", IBinder.class);
            return asInterfaceMethod.invoke(null, binder);
        } catch (Throwable t) {
            Log.d(TAG, "Fallback to raw INPUT_METHOD_SERVICE binder: " + t.getClass().getSimpleName());
            return (mOriginBinder != null)
                    ? mOriginBinder
                    : BRServiceManager.get().getService(Context.INPUT_METHOD_SERVICE);
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.INPUT_METHOD_SERVICE);
        applyGlobalInvoker(proxyInvocation);
    }

    private static final String[] GLOBAL_INVOKER_CLASSES = {
            "android.view.inputmethod.IInputMethodManagerGlobalInvoker",
            "com.android.internal.inputmethod.IInputMethodManagerGlobalInvoker"
    };

    static Field findServiceCacheField(Class<?> invokerClass, Class<?> proxyClass) {
        if (invokerClass == null) {
            return null;
        }
        Field nameFallback = null;
        for (Field field : invokerClass.getDeclaredFields()) {
            int mods = field.getModifiers();
            if (!Modifier.isStatic(mods) || Modifier.isFinal(mods)) {
                continue;
            }
            Class<?> fieldType = field.getType();
            String typeName = fieldType.getName();
            if ("com.android.internal.view.IInputMethodManager".equals(typeName)
                    || (proxyClass != null && !Object.class.equals(fieldType)
                            && fieldType.isAssignableFrom(proxyClass))) {
                return field;
            }
            String fieldName = field.getName();
            if (nameFallback == null
                    && ("sServiceCache".equals(fieldName) || "sService".equals(fieldName))) {
                nameFallback = field;
            }
        }
        return nameFallback;
    }

    static boolean hookGlobalInvokerClass(Class<?> invokerClass, Object proxyInvocation) {
        if (invokerClass == null || proxyInvocation == null) {
            return false;
        }
        Field serviceField = findServiceCacheField(invokerClass, proxyInvocation.getClass());
        if (serviceField == null) {
            return false;
        }
        try {
            serviceField.setAccessible(true);
            serviceField.set(null, proxyInvocation);
            Log.d(TAG, "Hooked " + invokerClass.getName() + "." + serviceField.getName() + " successfully");
            return true;
        } catch (Throwable t) {
            Log.d(TAG, "IInputMethodManagerGlobalInvoker field hook skipped ("
                    + invokerClass.getName() + "." + serviceField.getName() + "): "
                    + t.getClass().getSimpleName());
            return false;
        }
    }

    static boolean isGlobalInvokerBadEnv(Class<?> invokerClass, Object expectedProxy) {
        if (invokerClass == null || expectedProxy == null) {
            return false;
        }
        Field serviceField = findServiceCacheField(invokerClass, expectedProxy.getClass());
        if (serviceField == null) {
            return false;
        }
        try {
            serviceField.setAccessible(true);
            Object current = serviceField.get(null);
            return current != null && current != expectedProxy;
        } catch (Throwable t) {
            Log.d(TAG, "isBadEnv check skipped for " + invokerClass.getName()
                    + ": " + t.getClass().getSimpleName());
            return false;
        }
    }

    public static void applyGlobalInvoker(Object proxyInvocation) {
        if (proxyInvocation == null) return;
        // 1. Android 12–16+: IInputMethodManagerGlobalInvoker (android.view.inputmethod on API 34+,
        //    com.android.internal.inputmethod on API 31–33)
        boolean hookedInvoker = false;
        for (String className : GLOBAL_INVOKER_CLASSES) {
            try {
                Class<?> invokerClass = Class.forName(className);
                if (hookGlobalInvokerClass(invokerClass, proxyInvocation)) {
                    hookedInvoker = true;
                }
            } catch (ClassNotFoundException ignored) {
                // Thử tiếp tên gói còn lại theo phiên bản Android.
            } catch (Throwable t) {
                Log.d(TAG, "IInputMethodManagerGlobalInvoker lookup skipped (" + className
                        + "): " + t.getClass().getSimpleName());
            }
        }
        if (!hookedInvoker) {
            Log.d(TAG, "IInputMethodManagerGlobalInvoker hook skipped: no matching class/field");
        }

        // 2. Android 10, 11, 12, 13: InputMethodManager.sInstance and sInstanceMap
        try {
            Class<?> immClass = Class.forName("android.view.inputmethod.InputMethodManager");
            try {
                Field sInstanceField = immClass.getDeclaredField("sInstance");
                sInstanceField.setAccessible(true);
                Object imm = sInstanceField.get(null);
                if (imm != null) {
                    Field mServiceField = immClass.getDeclaredField("mService");
                    mServiceField.setAccessible(true);
                    mServiceField.set(imm, proxyInvocation);
                }
            } catch (Throwable t) {
                Log.d(TAG, "InputMethodManager.sInstance hook skipped: " + t.getClass().getSimpleName());
            }

            try {
                Field sMapField = immClass.getDeclaredField("sInstanceMap");
                sMapField.setAccessible(true);
                Object map = sMapField.get(null);
                Field mServiceField = immClass.getDeclaredField("mService");
                mServiceField.setAccessible(true);
                hookImmInstanceMap(map, mServiceField, proxyInvocation);
            } catch (Throwable t) {
                Log.d(TAG, "InputMethodManager.sInstanceMap hook skipped: " + t.getClass().getSimpleName());
            }
        } catch (Throwable t) {
            Log.d(TAG, "InputMethodManager lookup skipped: " + t.getClass().getSimpleName());
        }
    }

    static int hookImmInstanceMap(Object map, Field mServiceField, Object proxyInvocation) {
        if (map == null || mServiceField == null || proxyInvocation == null) {
            return 0;
        }
        int hooked = 0;
        try {
            if (map instanceof SparseArray<?>) {
                SparseArray<?> sparse = (SparseArray<?>) map;
                for (int i = 0; i < sparse.size(); i++) {
                    Object imm = sparse.valueAt(i);
                    if (imm != null) {
                        mServiceField.set(imm, proxyInvocation);
                        hooked++;
                    }
                }
            } else if (map instanceof Map<?, ?>) {
                for (Object imm : ((Map<?, ?>) map).values()) {
                    if (imm != null) {
                        mServiceField.set(imm, proxyInvocation);
                        hooked++;
                    }
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "InputMethodManager.sInstanceMap field set skipped: " + t.getClass().getSimpleName());
        }
        return hooked;
    }

    @Override
    public boolean isBadEnv() {
        try {
            Map<String, IBinder> cache = BRServiceManager.get().sCache();
            if (cache != null) {
                IBinder cached = cache.get(Context.INPUT_METHOD_SERVICE);
                if (cached != null && cached != this) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        Object expected = getProxyInvocation();
        for (String className : GLOBAL_INVOKER_CLASSES) {
            try {
                Class<?> invokerClass = Class.forName(className);
                if (isGlobalInvokerBadEnv(invokerClass, expected)) {
                    return true;
                }
            } catch (ClassNotFoundException ignored) {
                // Thử tiếp tên gói còn lại.
            } catch (Throwable t) {
                Log.d(TAG, "isBadEnv check skipped (" + className + "): " + t.getClass().getSimpleName());
            }
        }
        return false;
    }

    static boolean shouldNotifyShowMethod(String methodName) {
        if (methodName == null || methodName.isEmpty()) {
            return false;
        }
        String lower = methodName.toLowerCase(Locale.ROOT);
        if (lower.contains("hide")) {
            return false;
        }
        return lower.startsWith("showsoftinput") || lower.startsWith("togglesoftinput");
    }

    static boolean shouldNotifyHideMethod(String methodName) {
        if (methodName == null || methodName.isEmpty()) {
            return false;
        }
        String lower = methodName.toLowerCase(Locale.ROOT);
        return lower.startsWith("hidesoftinput") || lower.startsWith("hidemysoftinput");
    }

    static boolean shouldNotifyStartInputMethod(String methodName) {
        if (methodName == null || methodName.isEmpty()) {
            return false;
        }
        return methodName.contains("startInput") || methodName.contains("windowGainedFocus");
    }

    interface VirtualPackageChecker {
        boolean isVirtualPackage(String packageName);
    }

    /**
     * Rewrites virtual guest identity inside outbound {@code IInputMethodManager} arguments so
     * {@code InputMethodManagerService} and Gboard see {@code hostPkg}/{@code hostUserId} matching
     * {@code Binder.getCallingUid()}.
     *
     * <p>Never mutates IME component IDs (containing {@code '/'}) and only rewrites {@code userId}
     * on explicit user-scoped query methods so bitmask flags in {@code startInputOrWindowGainedFocus}
     * cannot be corrupted.
     */
    static void sanitizeImmArgs(
            String methodName,
            Object[] args,
            String hostPkg,
            int hostUserId,
            int virtualUserId,
            VirtualPackageChecker virtualPkgChecker
    ) {
        if (args == null || args.length == 0) {
            return;
        }
        boolean hasHostPkg = hostPkg != null && !hostPkg.isEmpty();
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg instanceof EditorInfo) {
                if (hasHostPkg) {
                    ((EditorInfo) arg).packageName = hostPkg;
                }
            } else if (arg instanceof String && hasHostPkg && virtualPkgChecker != null) {
                String value = (String) arg;
                if (!value.isEmpty() && !value.contains("/") && virtualPkgChecker.isVirtualPackage(value)) {
                    args[i] = hostPkg;
                }
            }
        }
        if (methodName != null && virtualUserId != hostUserId) {
            int userIdx = resolveQueryUserIdIndex(methodName, args);
            if (userIdx >= 0 && userIdx < args.length && args[userIdx] instanceof Integer) {
                int argUserId = (Integer) args[userIdx];
                if (argUserId > 0 && argUserId == virtualUserId) {
                    args[userIdx] = hostUserId;
                }
            }
        }
    }

    private static int resolveQueryUserIdIndex(String methodName, Object[] args) {
        if ("getInputMethodListAsUser".equals(methodName)) {
            return (args.length > 0 && args[0] instanceof Integer) ? 0 : -1;
        }
        if ("getInputMethodList".equals(methodName)
                || "getEnabledInputMethodList".equals(methodName)
                || "getEnabledInputMethodListAsUser".equals(methodName)
                || "getEnabledInputMethodSubtypeList".equals(methodName)
                || "getEnabledInputMethodSubtypeListAsUser".equals(methodName)
                || "getLastInputMethodSubtype".equals(methodName)
                || "getCurrentInputMethodSubtype".equals(methodName)
                || "isInputMethodPickerShownForTest".equals(methodName)) {
            for (int i = args.length - 1; i >= 0; i--) {
                if (args[i] instanceof Integer) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String methodName = method.getName();
        String hostPkg = BlackBoxCore.getHostPkg();
        int hostUserId = BUserHandle.getUserId(BlackBoxCore.getHostUid());
        int virtualUserId = BlackBoxCore.getUserId();
        String currentAppPkg = BActivityThread.getAppPackageName();
        sanitizeImmArgs(methodName, args, hostPkg, hostUserId, virtualUserId, pkg -> {
            if (pkg.equals(currentAppPkg)) {
                return true;
            }
            try {
                return BlackBoxCore.get() != null && BlackBoxCore.get().isInstalled(pkg, virtualUserId);
            } catch (Throwable ignored) {
                return false;
            }
        });
        if (shouldNotifyShowMethod(methodName)) {
            notifyShowInput();
        } else if (shouldNotifyHideMethod(methodName)) {
            notifyHideInput();
        } else if (shouldNotifyStartInputMethod(methodName) && args != null) {
            for (Object arg : args) {
                if (arg instanceof EditorInfo) {
                    EditorInfo ei = (EditorInfo) arg;
                    if (ei.inputType != InputType.TYPE_NULL) {
                        notifyShowInput();
                        break;
                    }
                }
            }
        }
        return super.invoke(proxy, method, args);
    }

    private static boolean hasActiveVirtualDisplayMarker(Context hostCtx, int regionId) {
        if (hostCtx == null || regionId <= 0) {
            return false;
        }
        try {
            return new File(hostCtx.getFilesDir(), "vd_active_" + regionId).exists();
        } catch (Throwable t) {
            Log.d(TAG, "VD marker check failed: " + t.getClass().getSimpleName());
            return false;
        }
    }

    public static void notifyShowInput() {
        try {
            int regionId = BActivityThread.getUserId();
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null || regionId <= 0 || !hasActiveVirtualDisplayMarker(ctx, regionId)) {
                return;
            }
            long now = System.currentTimeMillis();
            long prev = sLastNotifyTime.get();
            if (now - prev < NOTIFY_DEBOUNCE_MS || !sLastNotifyTime.compareAndSet(prev, now)) {
                return;
            }
            android.content.Intent intent = new android.content.Intent("vn.antcontainer.action.SHOW_INPUT");
            intent.setPackage(ctx.getPackageName());
            intent.putExtra("extra_region", regionId);
            ctx.sendBroadcast(intent);
        } catch (Throwable t) {
            Log.d(TAG, "notifyShowInput broadcast failed: " + t.getClass().getSimpleName());
        }
    }

    public static void notifyHideInput() {
        try {
            int regionId = BActivityThread.getUserId();
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null || regionId <= 0 || !hasActiveVirtualDisplayMarker(ctx, regionId)) {
                return;
            }
            long now = System.currentTimeMillis();
            long prev = sLastHideNotifyTime.get();
            if (now - prev < HIDE_NOTIFY_DEBOUNCE_MS || !sLastHideNotifyTime.compareAndSet(prev, now)) {
                return;
            }
            android.content.Intent intent = new android.content.Intent("vn.antcontainer.action.HIDE_INPUT");
            intent.setPackage(ctx.getPackageName());
            intent.putExtra("extra_region", regionId);
            ctx.sendBroadcast(intent);
        } catch (Throwable t) {
            Log.d(TAG, "notifyHideInput broadcast failed: " + t.getClass().getSimpleName());
        }
    }
}
