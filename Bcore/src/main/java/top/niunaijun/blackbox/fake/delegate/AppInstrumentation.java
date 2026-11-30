package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.util.Log;

import java.lang.reflect.Field;

import black.android.app.BRActivity;
import black.android.app.BRActivityThread;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.fake.service.IInputMethodManagerProxy;
import top.niunaijun.blackbox.fake.service.IWindowManagerProxy;
import top.niunaijun.blackbox.utils.HackAppUtils;
import top.niunaijun.blackbox.utils.compat.ActivityCompat;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

public final class AppInstrumentation extends BaseInstrumentationDelegate implements IInjectHook {

    private static final String TAG = AppInstrumentation.class.getSimpleName();
    private static final String KEEP_ALIVE_DISABLED_MARKER = "keep_alive_disabled";
    private static final String PIXEL_COPY_LISTENER_IFACE =
            "android.view.PixelCopy$OnPixelCopyFinishedListener";
    private static final long[] PRESERVED_CLEANUP_DELAYS_MS = new long[] { 150L, 500L, 1500L, 3000L };

    private static AppInstrumentation sAppInstrumentation;
    private final android.os.Handler mMainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.Map<Activity, android.content.BroadcastReceiver> mMinimizeReceivers =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final java.util.Map<Activity, android.view.ViewTreeObserver.OnGlobalFocusChangeListener> mFocusListeners =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final java.util.Map<Activity, java.util.List<Runnable>> mPreservedCleanupTasks =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static AppInstrumentation get() {
        if (sAppInstrumentation == null) {
            synchronized (AppInstrumentation.class) {
                if (sAppInstrumentation == null) {
                    sAppInstrumentation = new AppInstrumentation();
                }
            }
        }
        return sAppInstrumentation;
    }

    public AppInstrumentation() {
    }

    @Override
    public void injectHook() {
        try {
            Instrumentation mInstrumentation = getCurrInstrumentation();
            if (mInstrumentation == this || checkInstrumentation(mInstrumentation))
                return;
            mBaseInstrumentation = (Instrumentation) mInstrumentation;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInstrumentation(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private Instrumentation getCurrInstrumentation() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mInstrumentation();
    }

    @Override
    public boolean isBadEnv() {
        return !checkInstrumentation(getCurrInstrumentation());
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            assert clazz != null;
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (Instrumentation.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object obj = field.get(instrumentation);
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    } catch (Exception e) {
                        return false;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkHCallback() {
        HookManager.get().checkEnv(HCallbackProxy.class);
    }

    private void checkActivity(Activity activity) {
        Log.d(TAG, "callActivityOnCreate: " + activity.getClass().getName());
        HackAppUtils.enableQQLogOutput(activity.getPackageName(), activity.getClassLoader());
        checkHCallback();
        HookManager.get().checkEnv(IActivityClientProxy.class);
        HookManager.get().checkEnv(IInputMethodManagerProxy.class);
        HookManager.get().checkEnv(IWindowManagerProxy.class);
        ActivityInfo info = BRActivity.get(activity).mActivityInfo();
        ContextCompat.fix(activity);
        ActivityCompat.fix(activity);
        if (info.theme != 0) {
            activity.getTheme().applyStyle(info.theme, true);
        }
        ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        ContextCompat.fix(context);

        return super.newApplication(cl, className, context);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle, PersistableBundle persistentState) {
        checkActivity(activity);
        super.callActivityOnCreate(activity, icicle, persistentState);
        if (isGameActivity(activity)) {
            registerMinimizeReceiver(activity);
            setupInputDetection(activity);
        }
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        checkActivity(activity);
        super.callActivityOnCreate(activity, icicle);
        if (isGameActivity(activity)) {
            registerMinimizeReceiver(activity);
            setupInputDetection(activity);
        }
    }

    private void setupInputDetection(final Activity activity) {
        if (activity == null || mFocusListeners.containsKey(activity)) return;
        try {
            android.view.Window window = activity.getWindow();
            if (window == null) return;
            android.view.View decor = window.getDecorView();
            if (decor == null) return;
            android.view.ViewTreeObserver.OnGlobalFocusChangeListener listener = (oldFocus, newFocus) -> {
                if (newFocus != null && (newFocus instanceof android.widget.EditText || newFocus.onCheckIsTextEditor())) {
                    top.niunaijun.blackbox.fake.service.IInputMethodManagerProxy.notifyShowInput();
                }
            };
            decor.getViewTreeObserver().addOnGlobalFocusChangeListener(listener);
            mFocusListeners.put(activity, listener);
        } catch (Throwable t) {
            Log.d(TAG, "setupInputDetection skipped: " + t.getClass().getSimpleName());
        }
    }

    private void registerMinimizeReceiver(final Activity activity) {
        if (activity == null || mMinimizeReceivers.containsKey(activity)) return;
        try {
            android.content.IntentFilter filter = new android.content.IntentFilter("vn.antcontainer.action.MINIMIZE_REGION");
            android.content.BroadcastReceiver receiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    int targetRegion = intent.getIntExtra("extra_region", -1);
                    int currentRegion = BActivityThread.getUserId();
                    if (targetRegion == -1 || targetRegion == currentRegion) {
                        activity.runOnUiThread(() -> {
                            try {
                                boolean ok = activity.moveTaskToBack(true);
                                if (!ok) activity.moveTaskToBack(false);
                            } catch (Throwable error) {
                                Log.w(TAG, "Unable to minimize virtual activity", error);
                            }
                        });
                    }
                }
            };
            if (android.os.Build.VERSION.SDK_INT >= 33) { // Android 13 TIRAMISU
                activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                activity.registerReceiver(receiver, filter);
            }
            mMinimizeReceivers.put(activity, receiver);
        } catch (Throwable error) {
            Log.w(TAG, "Unable to register minimize receiver", error);
        }
    }

    @Override
    public void callActivityOnDestroy(Activity activity) {
        cleanupActivityHooks(activity);
        super.callActivityOnDestroy(activity);
    }

    private void cleanupActivityHooks(Activity activity) {
        if (activity == null) return;
        cancelPreservedCleanup(activity);
        android.content.BroadcastReceiver receiver = mMinimizeReceivers.remove(activity);
        if (receiver != null) {
            try {
                activity.unregisterReceiver(receiver);
            } catch (Throwable t) {
                Log.d(TAG, "unregisterReceiver skipped: " + t.getClass().getSimpleName());
            }
        }
        android.view.ViewTreeObserver.OnGlobalFocusChangeListener listener = mFocusListeners.remove(activity);
        if (listener != null) {
            try {
                android.view.Window window = activity.getWindow();
                android.view.View decor = (window != null) ? window.peekDecorView() : null;
                if (decor != null && decor.getViewTreeObserver().isAlive()) {
                    decor.getViewTreeObserver().removeOnGlobalFocusChangeListener(listener);
                }
            } catch (Throwable t) {
                Log.d(TAG, "removeOnGlobalFocusChangeListener skipped: " + t.getClass().getSimpleName());
            }
        }
    }

    @Override
    public void callApplicationOnCreate(Application app) {
        checkHCallback();
        super.callApplicationOnCreate(app);
    }

    public Activity newActivity(ClassLoader cl, String className, Intent intent) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        try {
            return super.newActivity(cl, className, intent);
        } catch (ClassNotFoundException e) {
            return mBaseInstrumentation.newActivity(cl, className, intent);
        }
    }

    private static boolean isGameActivity(Activity activity) {
        if (activity == null) return false;
        String name = activity.getClass().getName();
        return !name.startsWith("vn.antcontainer.")
                && !name.startsWith("top.niunaijun.blackbox.")
                && !name.contains("SignInActivity")
                && !name.contains("Google")
                && !name.contains("LauncherActivity");
    }

    private static boolean isKeepAliveEnabled(Context context) {
        // Đọc cờ liên tiến trình từ thư mục host thực (không bị ảo hóa sang data dir của game).
        try {
            Context hostCtx = BlackBoxCore.getContext();
            if (hostCtx != null) {
                java.io.File disabledMarker = new java.io.File(hostCtx.getFilesDir(), KEEP_ALIVE_DISABLED_MARKER);
                if (disabledMarker.exists()) {
                    return false;
                }
                return hostCtx.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                        .getBoolean("keep_alive_enabled", true);
            }
        } catch (Throwable t) {
            Log.d(TAG, "Host keep-alive check failed: " + t.getClass().getSimpleName());
        }
        if (context == null) return true;
        try {
            return context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                    .getBoolean("keep_alive_enabled", true);
        } catch (Throwable t) {
            return true;
        }
    }

    private static Object findUnityPlayer(Activity activity) {
        if (activity == null) return null;
        try {
            Class<?> clazz = activity.getClass();
            while (clazz != null && !clazz.equals(Object.class)) {
                try {
                    java.lang.reflect.Field playerField = clazz.getDeclaredField("mUnityPlayer");
                    playerField.setAccessible(true);
                    return playerField.get(activity);
                } catch (NoSuchFieldException e) {
                    clazz = clazz.getSuperclass();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "findUnityPlayer error: " + t.getMessage());
        }
        return null;
    }

    private static void resumeUnityPlayer(Activity activity) {
        Object player = findUnityPlayer(activity);
        if (player == null) return;
        try {
            try {
                java.lang.reflect.Method resumeMethod = player.getClass().getMethod("resume");
                resumeMethod.invoke(player);
            } catch (Throwable error) {
                Log.d(TAG, "UnityPlayer resume skipped: " + error.getMessage());
            }
            try {
                java.lang.reflect.Method focusMethod = player.getClass().getMethod("windowFocusChanged", boolean.class);
                focusMethod.invoke(player, true);
            } catch (Throwable error) {
                Log.d(TAG, "UnityPlayer focus skipped: " + error.getMessage());
            }
        } catch (Throwable t) {
            Log.w(TAG, "resumeUnityPlayer error: " + t.getMessage());
        }
    }

    /**
     * Clears Unity's {@code PixelCopy} preserved-content overlay view (e.g. {@code com.unity3d.player.J})
     * which stays stuck over {@code unitySurfaceView} when keep-alive resumes {@code UnityPlayer}
     * during {@code onPause}/{@code onStop} before {@code surfaceDestroyed}/{@code surfaceCreated}.
     */
    static boolean invokeHidePreservedContent(Object player) {
        if (player == null) {
            return false;
        }
        java.lang.reflect.Method target = null;
        Class<?> cls = player.getClass();
        while (cls != null && cls != Object.class) {
            try {
                java.lang.reflect.Method m = cls.getDeclaredMethod("hidePreservedContent");
                if (m.getParameterTypes().length == 0) {
                    target = m;
                    if ("com.unity3d.player.UnityPlayer".equals(cls.getName())) {
                        break;
                    }
                }
            } catch (NoSuchMethodException ignored) {
            }
            cls = cls.getSuperclass();
        }
        if (target == null) {
            return false;
        }
        try {
            target.setAccessible(true);
            target.invoke(player);
            return true;
        } catch (Throwable error) {
            Log.d(TAG, "UnityPlayer hidePreservedContent skipped: " + error.getClass().getSimpleName());
            return false;
        }
    }

    static boolean isPixelCopyOverlayClass(Class<?> cls) {
        Class<?> current = cls;
        while (current != null && current != Object.class) {
            if (implementsInterfaceName(current, PIXEL_COPY_LISTENER_IFACE)) {
                return true;
            }
            current = current.getSuperclass();
        }
        return false;
    }

    private static boolean implementsInterfaceName(Class<?> type, String targetName) {
        if (type == null) {
            return false;
        }
        for (Class<?> iface : type.getInterfaces()) {
            if (targetName.equals(iface.getName()) || implementsInterfaceName(iface, targetName)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasPixelCopyOverlayChild(Object player) {
        if (!(player instanceof android.view.ViewGroup)) {
            return false;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) player;
        int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            android.view.View child = group.getChildAt(i);
            if (child != null
                    && !(child instanceof android.view.ViewGroup)
                    && !(child instanceof android.view.SurfaceView)
                    && isPixelCopyOverlayClass(child.getClass())) {
                return true;
            }
        }
        return false;
    }

    static int removeStalePixelCopyOverlays(Object player) {
        if (!(player instanceof android.view.ViewGroup)) {
            return 0;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) player;
        int removed = 0;
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            android.view.View child = group.getChildAt(i);
            if (child != null
                    && !(child instanceof android.view.ViewGroup)
                    && !(child instanceof android.view.SurfaceView)
                    && isPixelCopyOverlayClass(child.getClass())) {
                group.removeViewAt(i);
                removed++;
            }
        }
        return removed;
    }

    private void clearUnityPreservedOverlay(Activity activity, String stage) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        Object player = findUnityPlayer(activity);
        if (player == null) {
            return;
        }
        boolean hadOverlay = hasPixelCopyOverlayChild(player);
        boolean hidden = invokeHidePreservedContent(player);
        int fallbackRemoved = (!hidden || hasPixelCopyOverlayChild(player))
                ? removeStalePixelCopyOverlays(player)
                : 0;
        if (hadOverlay || fallbackRemoved > 0) {
            String msg = "Cleared stale Unity PixelCopy overlay (" + stage + "): activity="
                    + activity.getClass().getSimpleName()
                    + "; hidePreserved=" + hidden
                    + "; fallbackRemoved=" + fallbackRemoved;
            Log.i(TAG, msg);
            BActivityThread.reportBindDiagnostic(msg);
        }
    }

    private void scheduleUnityPreservedOverlayCleanup(Activity activity) {
        if (activity == null) {
            return;
        }
        cancelPreservedCleanup(activity);
        clearUnityPreservedOverlay(activity, "0ms");
        if (findUnityPlayer(activity) == null) {
            return;
        }
        java.lang.ref.WeakReference<Activity> ref = new java.lang.ref.WeakReference<>(activity);
        java.util.List<Runnable> tasks = new java.util.ArrayList<>(PRESERVED_CLEANUP_DELAYS_MS.length);
        for (long delayMs : PRESERVED_CLEANUP_DELAYS_MS) {
            String stage = delayMs + "ms";
            Runnable task = () -> clearUnityPreservedOverlay(ref.get(), stage);
            tasks.add(task);
            mMainHandler.postDelayed(task, delayMs);
        }
        mPreservedCleanupTasks.put(activity, tasks);
    }

    private void cancelPreservedCleanup(Activity activity) {
        if (activity == null) {
            return;
        }
        java.util.List<Runnable> tasks = mPreservedCleanupTasks.remove(activity);
        if (tasks != null) {
            for (Runnable task : tasks) {
                mMainHandler.removeCallbacks(task);
            }
        }
    }

    @Override
    public void callActivityOnPause(Activity activity) {
        // Luôn gọi super để Android framework đặt mCalled = true, tránh SuperNotCalledException
        cancelPreservedCleanup(activity);
        super.callActivityOnPause(activity);
        if (isGameActivity(activity) && isKeepAliveEnabled(activity)) {
            // Sau khi hoàn tất lifecycle onPause hợp lệ, khôi phục ngay trạng thái chạy ngầm cho Unity Engine
            resumeUnityPlayer(activity);
        }
    }

    @Override
    public void callActivityOnStop(Activity activity) {
        // Luôn gọi super để Android framework hoàn tất lifecycle an toàn
        super.callActivityOnStop(activity);
        if (isGameActivity(activity) && isKeepAliveEnabled(activity)) {
            // Giữ cho Unity Engine và socket mạng tiếp tục chạy khi cửa sổ bị ẩn vào nút bong bóng
            resumeUnityPlayer(activity);
        }
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        super.callActivityOnResume(activity);
        if (isGameActivity(activity)) {
            resumeUnityPlayer(activity);
            scheduleUnityPreservedOverlayCleanup(activity);
        }
    }
}
