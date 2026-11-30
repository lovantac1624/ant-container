package vn.antcontainer;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Giám sát vòng đời Activity cho RiverSDK để giữ chế độ {@code GlobalBaseLoginManager}
 * ({@code PREF_USER_MODE = "1"}) nhằm hiển thị bảng chọn đăng nhập gốc (5 icon: Google/Gmail,
 * Facebook, Email, Khách...) khi region chưa lưu tài khoản thực.
 *
 * <p>Cờ {@link #FORCE_EMAIL_LOGIN_UI} đang tắt để không ẩn {@code GlobalLoginContentView},
 * không tự nhảy sang {@code GlobalEmailLoginView} và không ghi đè nút đóng {@code ivClose}.</p>
 */
final class RiverSdkLoginHook {

    static final boolean FORCE_EMAIL_LOGIN_UI = false;

    private static final Set<View> sTransformedContentViews =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static volatile boolean sHookInstalled = false;
    private static volatile boolean sEmailDialogShown = false;
    private static volatile WeakReference<Activity> sMainActivity = null;

    private RiverSdkLoginHook() {}

    static void resetForNewSession() {
        sEmailDialogShown = false;
    }

    static Activity getMainActivity() {
        return sMainActivity != null ? sMainActivity.get() : null;
    }

    static void setup(Context context) {
        if (sHookInstalled) return;
        sHookInstalled = true;

        GameLoginIsolation.forceGlobalBaseLoginManager(context.getClassLoader(), context);
        if (FORCE_EMAIL_LOGIN_UI) {
            installWindowManagerGlobalHook();
        }

        if (context instanceof Application) {
            Application application = (Application) context;
            application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                    GameLoginIsolation.forceGlobalBaseLoginManager(activity.getClassLoader(), activity);
                    if (FORCE_EMAIL_LOGIN_UI) {
                        scanViews(activity);
                    }
                }

                @Override
                public void onActivityStarted(Activity activity) {
                    GameLoginIsolation.forceGlobalBaseLoginManager(activity.getClassLoader(), activity);
                    if (FORCE_EMAIL_LOGIN_UI) {
                        scanViews(activity);
                    }
                }

                @Override
                public void onActivityResumed(final Activity activity) {
                    GameLoginIsolation.forceGlobalBaseLoginManager(activity.getClassLoader(), activity);
                    if (FORCE_EMAIL_LOGIN_UI) {
                        scanViews(activity);
                        schedulePeriodicScan(activity, 40);
                    }

                    if (activity != null && !activity.getClass().getName().contains("SDKLoginActivity")) {
                        sMainActivity = new WeakReference<>(activity);
                    }
                }

                @Override public void onActivityPaused(Activity activity) {}
                @Override public void onActivityStopped(Activity activity) {}
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
                @Override public void onActivityDestroyed(Activity activity) {}
            });
            LaunchDiagnostics.record("RiverSdkLoginHook: ActivityLifecycleCallbacks registered (forceEmailUi="
                    + FORCE_EMAIL_LOGIN_UI + ")");
        }
    }

    private static void installWindowManagerGlobalHook() {
        try {
            Class<?> wmgClass = Class.forName("android.view.WindowManagerGlobal");
            Method getInstanceMethod = wmgClass.getDeclaredMethod("getInstance");
            getInstanceMethod.setAccessible(true);
            Object wmg = getInstanceMethod.invoke(null);
            if (wmg == null) return;

            Field mViewsField = wmgClass.getDeclaredField("mViews");
            mViewsField.setAccessible(true);
            Object original = mViewsField.get(wmg);
            if (original instanceof ArrayList) {
                @SuppressWarnings("unchecked")
                ArrayList<View> origList = (ArrayList<View>) original;
                if (origList.getClass().getName().contains("MonitoredLoginViewsList")) {
                    return;
                }
                ArrayList<View> wrapper = new ArrayList<View>(origList) {
                    @Override
                    public boolean add(View view) {
                        boolean result = super.add(view);
                        try {
                            onRootViewAdded(view);
                        } catch (Throwable t) {
                            LaunchDiagnostics.record("Error in MonitoredLoginViewsList.add: " + t.getMessage());
                        }
                        return result;
                    }
                };
                mViewsField.set(wmg, wrapper);
                LaunchDiagnostics.record("RiverSdkLoginHook: WindowManagerGlobal.mViews hook installed");
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: WindowManagerGlobal hook skipped: " + t.getMessage());
        }
    }

    private static void onRootViewAdded(final View root) {
        if (root == null) return;
        checkAndTransformViews(root);
        root.post(() -> checkAndTransformViews(root));
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                checkAndTransformViews(v);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {}
        });
    }

    private static void schedulePeriodicScan(final Activity activity, final int remaining) {
        if (activity == null || remaining <= 0) return;
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (decor != null) {
            decor.postDelayed(() -> {
                scanViews(activity);
                schedulePeriodicScan(activity, remaining - 1);
            }, 300);
        }
    }

    private static void scanViews(Activity activity) {
        if (activity != null && activity.getWindow() != null) {
            checkAndTransformViews(activity.getWindow().getDecorView());
        }
        try {
            Class<?> wmgClass = Class.forName("android.view.WindowManagerGlobal");
            Method getInstanceMethod = wmgClass.getDeclaredMethod("getInstance");
            getInstanceMethod.setAccessible(true);
            Object wmg = getInstanceMethod.invoke(null);
            if (wmg != null) {
                Field mViewsField = wmgClass.getDeclaredField("mViews");
                mViewsField.setAccessible(true);
                Object list = mViewsField.get(wmg);
                if (list instanceof List) {
                    List<?> views = (List<?>) list;
                    for (int i = 0; i < views.size(); i++) {
                        Object item = views.get(i);
                        if (item instanceof View) {
                            checkAndTransformViews((View) item);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: scanViews error: " + t.getClass().getSimpleName());
        }
    }

    private static void checkAndTransformViews(View root) {
        if (!FORCE_EMAIL_LOGIN_UI || root == null) return;
        View loginContentView = findViewByTagOrClass(root, "GlobalLoginContentView");
        if (loginContentView != null) {
            transformToEmailLogin(loginContentView);
        }
        checkAndHookEmailDialog(root);
    }

    private static View findViewByTagOrClass(View view, String token) {
        if (view == null) return null;
        if (token.equals(view.getTag()) || view.getClass().getName().contains(token)) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                View res = findViewByTagOrClass(vg.getChildAt(i), token);
                if (res != null) return res;
            }
        }
        return null;
    }

    private static void transformToEmailLogin(final View loginContentView) {
        if (loginContentView == null || sTransformedContentViews.contains(loginContentView)) return;
        sTransformedContentViews.add(loginContentView);

        LaunchDiagnostics.record("RiverSdkLoginHook: Detected GlobalLoginContentView -> Hiding 5 icons and showing Email login!");
        try {
            loginContentView.setVisibility(View.INVISIBLE);
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: hide content view failed: " + t.getClass().getSimpleName());
        }

        loginContentView.post(() -> {
            try {
                Method showEmail = loginContentView.getClass().getMethod("showEmailLoginView");
                showEmail.setAccessible(true);
                showEmail.invoke(loginContentView);
                sEmailDialogShown = true;
                LaunchDiagnostics.record("RiverSdkLoginHook: showEmailLoginView successfully invoked!");
            } catch (Throwable t) {
                LaunchDiagnostics.record("RiverSdkLoginHook: Error calling showEmailLoginView: " + t.getMessage());
                Activity act = loginContentView.getContext() instanceof Activity
                        ? (Activity) loginContentView.getContext()
                        : getMainActivity();
                if (act != null) {
                    showEmailDialogDirectly(act);
                }
            }

            final Runnable hookTask = () -> {
                try {
                    checkAndHookEmailDialog(loginContentView.getRootView());
                } catch (Throwable t) {
                    LaunchDiagnostics.record("RiverSdkLoginHook: delayed hook check error: " + t.getClass().getSimpleName());
                }
            };
            loginContentView.post(hookTask);
            loginContentView.postDelayed(hookTask, 100);
            loginContentView.postDelayed(hookTask, 300);
            loginContentView.postDelayed(hookTask, 600);
            loginContentView.postDelayed(hookTask, 1000);
        });
    }

    private static void showEmailDialogDirectly(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        activity.runOnUiThread(() -> {
            if (sEmailDialogShown) return;
            try {
                ClassLoader cl = activity.getClassLoader();
                Class<?> userTypeClass = cl.loadClass("com.games37.riversdk.core.login.model.UserType");
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object emailType = Enum.valueOf((Class<Enum>) userTypeClass, "EMAIL_TYPE");

                // Cách 1: Gọi qua com.games37.riversdk.c6.b.a.a().a(activity, EMAIL_TYPE)
                try {
                    Class<?> glmClass = cl.loadClass("com.games37.riversdk.c6.b");
                    Object glmInstance = glmClass.getField("a").get(null);
                    Object presenterImpl = glmClass.getMethod("a").invoke(glmInstance);
                    if (presenterImpl != null) {
                        Method showMethod = presenterImpl.getClass().getMethod("a", Activity.class, userTypeClass);
                        showMethod.invoke(presenterImpl, activity, emailType);
                        sEmailDialogShown = true;
                        LaunchDiagnostics.record("showEmailDialogDirectly: via d6.a.a succeeded!");
                        return;
                    }
                } catch (Throwable t1) {
                    LaunchDiagnostics.record("showEmailDialogDirectly via c6.b failed: " + t1.getMessage());
                }

                // Cách 2: Tạo trực tiếp GlobalPlatformLoginDialog(activity, new com.games37.riversdk.f6.a(), EMAIL_TYPE).show()
                try {
                    Class<?> dialogClass = cl.loadClass("com.games37.riversdk.global.login.view.GlobalPlatformLoginDialog");
                    Class<?> presenterClass = cl.loadClass("com.games37.riversdk.f6.a");
                    Object presenter = presenterClass.getDeclaredConstructor().newInstance();
                    Object dialog = dialogClass.getConstructor(Activity.class, presenterClass, userTypeClass)
                            .newInstance(activity, presenter, emailType);
                    Method showMethod = dialogClass.getMethod("show");
                    showMethod.invoke(dialog);
                    sEmailDialogShown = true;
                    LaunchDiagnostics.record("showEmailDialogDirectly: via new GlobalPlatformLoginDialog succeeded!");
                } catch (Throwable t2) {
                    LaunchDiagnostics.record("showEmailDialogDirectly via Dialog constructor failed: " + t2.getMessage());
                }
            } catch (Throwable fatal) {
                LaunchDiagnostics.record("showEmailDialogDirectly fatal error: " + fatal.getMessage());
            }
        });
    }

    private static void checkAndHookEmailDialog(View root) {
        if (root == null) return;
        final View emailView = findViewByTagOrClass(root, "GlobalEmailLoginView");
        if (emailView == null) return;

        sEmailDialogShown = true;

        View closeBtn = null;
        try {
            Field f = emailView.getClass().getDeclaredField("ivClose");
            f.setAccessible(true);
            closeBtn = (View) f.get(emailView);
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: ivClose field lookup fallback: " + t.getClass().getSimpleName());
        }

        if (closeBtn == null) {
            int id = emailView.getResources().getIdentifier("iv_sdk_close", "id", emailView.getContext().getPackageName());
            if (id != 0) {
                closeBtn = emailView.findViewById(id);
            }
        }

        if (closeBtn == null) {
            LaunchDiagnostics.record("RiverSdkLoginHook: ivClose not found in GlobalEmailLoginView");
            return;
        }
        if (isOurListenerAttached(closeBtn)) {
            return;
        }

        LaunchDiagnostics.record("RiverSdkLoginHook: Found GlobalEmailLoginView! Setting up Guest-on-Close hook.");

        Dialog d = null;
        Activity act = null;
        Object pres = null;
        try {
            Class<?> superCls = emailView.getClass().getSuperclass(); // BasePlatformLoginView
            if (superCls != null) {
                d = (Dialog) readFieldSafe(superCls, emailView, "mBaseDialog");
                act = (Activity) readFieldSafe(superCls, emailView, "mActivity");
                pres = readFieldSafe(superCls, emailView, "mPresenter");
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: error reading BasePlatformLoginView: " + t.getMessage());
        }

        if (act == null && emailView.getContext() instanceof Activity) {
            act = (Activity) emailView.getContext();
        }
        if (act == null) {
            act = getMainActivity();
        }

        closeBtn.setOnClickListener(new RiverSdkGuestLoginHelper.GuestOnCloseListener(d, act, pres, emailView));
        LaunchDiagnostics.record("RiverSdkLoginHook: Guest-on-Close hook successfully active on ivClose!");
    }

    private static Object readFieldSafe(Class<?> cls, Object target, String fieldName) {
        try {
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(target);
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: field " + fieldName + " unavailable: " + t.getClass().getSimpleName());
            return null;
        }
    }

    private static boolean isOurListenerAttached(View view) {
        if (view == null) return false;
        try {
            Field infoField = View.class.getDeclaredField("mListenerInfo");
            infoField.setAccessible(true);
            Object info = infoField.get(view);
            if (info != null) {
                Field clickField = info.getClass().getDeclaredField("mOnClickListener");
                clickField.setAccessible(true);
                Object l = clickField.get(info);
                return l instanceof RiverSdkGuestLoginHelper.GuestOnCloseListener;
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("RiverSdkLoginHook: mListenerInfo read failed: " + t.getClass().getSimpleName());
        }
        return false;
    }
}
