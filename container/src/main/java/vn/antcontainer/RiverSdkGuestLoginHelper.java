package vn.antcontainer;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import org.json.JSONObject;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Xử lý đăng nhập chế độ Khách (Guest - ANYNOMOUS_TYPE) cho RiverSDK
 * khi người dùng đóng hộp thoại đăng nhập Email (bấm nút 'X').
 */
final class RiverSdkGuestLoginHelper {

    private RiverSdkGuestLoginHelper() {}

    static class GuestOnCloseListener implements View.OnClickListener {
        private final Dialog dialog;
        private final Activity activity;
        private final Object presenter;
        private final View emailView;

        GuestOnCloseListener(Dialog dialog, Activity activity, Object presenter, View emailView) {
            this.dialog = dialog;
            this.activity = activity;
            this.presenter = presenter;
            this.emailView = emailView;
        }

        @Override
        public void onClick(View v) {
            LaunchDiagnostics.record("User clicked close (X) on Email login dialog -> Dismissing and logging in as Guest");
            try {
                if (dialog != null) {
                    dialog.dismiss();
                }
            } catch (Throwable t) {
                LaunchDiagnostics.record("Error dismissing dialog: " + t.getMessage());
            }

            Activity targetActivity = activity != null ? activity : RiverSdkLoginHook.getMainActivity();
            performGuestLogin(targetActivity, emailView, presenter);
        }
    }

    static void performGuestLogin(final Activity activity, final View emailView, final Object presenter) {
        if (activity == null) {
            LaunchDiagnostics.record("performGuestLogin: activity is null");
            return;
        }
        activity.runOnUiThread(() -> {
            try {
                updateGuestSharedPrefs(activity);
                final ClassLoader cl = activity.getClassLoader();

                // Cập nhật thirdPlatform = "mac" (Guest)
                try {
                    Class<?> userInfoClass = cl.loadClass("com.games37.riversdk.core.model.UserInformation");
                    Object userInfo = userInfoClass.getMethod("getInstance").invoke(null);
                    userInfoClass.getMethod("setThirdPlatform", String.class).invoke(userInfo, "mac");
                } catch (Throwable t) {
                    LaunchDiagnostics.record("performGuestLogin: setThirdPlatform skipped: " + t.getClass().getSimpleName());
                }

                Class<?> userTypeClass = cl.loadClass("com.games37.riversdk.core.login.model.UserType");
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object guestType = Enum.valueOf((Class<Enum>) userTypeClass, "ANYNOMOUS_TYPE");

                Class<?> hInterface = cl.loadClass("com.games37.riversdk.r1$G.h");
                Object callbackProxy = Proxy.newProxyInstance(
                        cl,
                        new Class<?>[] { hInterface },
                        new InvocationHandler() {
                            @Override
                            public Object invoke(Object proxy, Method method, Object[] args) {
                                String methodName = method.getName();
                                LaunchDiagnostics.record("Guest login callback proxy: " + methodName);
                                if ("onSuccess".equals(methodName)) {
                                    int statusCode = (args != null && args.length > 0 && args[0] instanceof Integer)
                                            ? (Integer) args[0] : 1;
                                    Object resultObj = (args != null && args.length > 1) ? args[1] : null;
                                    handleGuestLoginSuccess(activity, cl, statusCode, resultObj);
                                } else if ("onFailure".equals(methodName) || "onError".equals(methodName)) {
                                    int code = (args != null && args.length > 0 && args[0] instanceof Integer)
                                            ? (Integer) args[0] : 0;
                                    String msg = (args != null && args.length > 1 && args[1] != null)
                                            ? args[1].toString() : "error";
                                    LaunchDiagnostics.record("Guest login callback proxy failed: "
                                            + methodName + "; code=" + code + "; msg=" + msg);
                                }
                                return null;
                            }
                        }
                );

                // 1. Gọi trực tiếp qua presenter (com.games37.riversdk.f6.a)
                Object activePresenter = presenter;
                if (activePresenter == null) {
                    try {
                        Class<?> presClass = cl.loadClass("com.games37.riversdk.f6.a");
                        activePresenter = presClass.getDeclaredConstructor().newInstance();
                    } catch (Throwable t) {
                        LaunchDiagnostics.record("performGuestLogin: instantiate f6.a skipped: " + t.getClass().getSimpleName());
                    }
                }
                if (activePresenter != null) {
                    try {
                        Class<?> dataBundleClass = cl.loadClass("com.games37.riversdk.core.model.DataBundle");
                        Object dataBundle = dataBundleClass.getDeclaredConstructor().newInstance();
                        Method loginMethod = activePresenter.getClass().getMethod(
                                "a", Activity.class, userTypeClass, dataBundleClass, hInterface);
                        loginMethod.invoke(activePresenter, activity, guestType, dataBundle, callbackProxy);
                        LaunchDiagnostics.record("performGuestLogin: presenter.a(ANYNOMOUS_TYPE) succeeded!");
                        return;
                    } catch (Throwable t1) {
                        LaunchDiagnostics.record("performGuestLogin: presenter.a failed: " + t1.getMessage());
                    }
                }

                // 2. Fallback: Gọi qua presenterImpl.d(activity, callback) thông qua c6.b.a.a()
                try {
                    Class<?> glmClass = cl.loadClass("com.games37.riversdk.c6.b");
                    Object glmInstance = glmClass.getField("a").get(null);
                    Object presenterImpl = glmClass.getMethod("a").invoke(glmInstance);
                    if (presenterImpl != null) {
                        Method dMethod = presenterImpl.getClass().getMethod("d", Activity.class, hInterface);
                        dMethod.invoke(presenterImpl, activity, callbackProxy);
                        LaunchDiagnostics.record("performGuestLogin: d6.a.d(ANYNOMOUS_TYPE) succeeded!");
                        return;
                    }
                } catch (Throwable t2) {
                    LaunchDiagnostics.record("performGuestLogin: d6.a.d failed: " + t2.getMessage());
                }

                // 3. Fallback: sqSDKPlatformLogin trực tiếp với UserType.ANYNOMOUS_TYPE
                try {
                    Class<?> sdkCallbackClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallback");
                    Object loginCallback = fetchLoginSdkCallback(cl);
                    if (loginCallback != null) {
                        Class<?> riverSdkApiClass = cl.loadClass("com.games37.riversdk.core.RiverSDKApi");
                        Object apiInstance = riverSdkApiClass.getMethod("getInstance").invoke(null);
                        Method platformLogin = riverSdkApiClass.getMethod(
                                "sqSDKPlatformLogin", Activity.class, userTypeClass, sdkCallbackClass);
                        platformLogin.invoke(apiInstance, activity, guestType, loginCallback);
                        LaunchDiagnostics.record("performGuestLogin: sqSDKPlatformLogin(ANYNOMOUS_TYPE) succeeded!");
                    }
                } catch (Throwable t3) {
                    LaunchDiagnostics.record("performGuestLogin: sqSDKPlatformLogin failed: " + t3.getMessage());
                }
            } catch (Throwable fatal) {
                LaunchDiagnostics.record("performGuestLogin fatal error: " + fatal.getMessage());
            }
        });
    }

    // Synchronous commit() is required so RiverSDK reads the updated guest auto-login flags immediately.
    @SuppressLint("ApplySharedPref")
    private static void updateGuestSharedPrefs(Context context) {
        LaunchDiagnostics.record("performGuestLogin: updating SharedPreferences for ANYNOMOUS_TYPE");
        for (String file : GameLoginIsolation.RIVER_STORAGE_FILES) {
            try {
                context.getSharedPreferences(file, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean("PREF_AUTOLOGIN_V2", true)
                        .putBoolean("PREF_AUTO_LOGON_FLAG", true)
                        .putString("PREF_USERTYPE", "ANYNOMOUS_TYPE")
                        .putString("PREF_CUR_USERTYPE", "ANYNOMOUS_TYPE")
                        .commit();
            } catch (Throwable t) {
                LaunchDiagnostics.record("performGuestLogin: write prefs failed (" + file + "): " + t.getClass().getSimpleName());
            }
        }
    }

    private static Object fetchLoginSdkCallback(ClassLoader cl) {
        try {
            Class<?> cbInstanceClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallbackInstance");
            Object cbInstance = cbInstanceClass.getMethod("a").invoke(null);
            Class<?> cbTypeClass = cl.loadClass("com.games37.riversdk.core.callback.SDKCallbackInstance$SDKCallbackType");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object loginType = Enum.valueOf((Class<Enum>) cbTypeClass, "LOGIN");
            Object callback = cbInstanceClass.getMethod("d", cbTypeClass).invoke(cbInstance, loginType);
            if (callback == null) {
                callback = cbInstanceClass.getMethod("b", cbTypeClass).invoke(cbInstance, loginType);
            }
            return callback;
        } catch (Throwable t) {
            LaunchDiagnostics.record("fetchLoginSdkCallback error: " + t.getMessage());
            return null;
        }
    }

    private static void handleGuestLoginSuccess(
            final Activity activity, final ClassLoader cl, final int statusCode, final Object resultObj) {
        Runnable action = () -> doHandleGuestLoginSuccess(activity, cl, statusCode, resultObj);
        if (activity != null) {
            activity.runOnUiThread(action);
        } else {
            new Handler(Looper.getMainLooper()).post(action);
        }
    }

    private static Map<String, String> extractParamsMap(Object resultObj) {
        Map<String, String> paramsMap = new HashMap<>();
        if (resultObj instanceof Map) {
            Map<?, ?> rawMap = (Map<?, ?>) resultObj;
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    paramsMap.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        } else if (resultObj instanceof JSONObject) {
            try {
                JSONObject json = (JSONObject) resultObj;
                Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    paramsMap.put(k, json.optString(k));
                }
            } catch (Throwable t) {
                LaunchDiagnostics.record("extractParamsMap JSON error: " + t.getClass().getSimpleName());
            }
        }
        return paramsMap;
    }

    private static void doHandleGuestLoginSuccess(
            final Activity activity, final ClassLoader cl, final int statusCode, final Object resultObj) {
        LaunchDiagnostics.record("handleGuestLoginSuccess: statusCode=" + statusCode + "; result=" + resultObj);
        try {
            final Map<String, String> paramsMap = extractParamsMap(resultObj);

            // Đóng SDKLoginActivity nếu còn đang mở
            if (activity != null && activity.getClass().getName().contains("SDKLoginActivity")) {
                try {
                    activity.finish();
                } catch (Throwable t) {
                    LaunchDiagnostics.record("handleGuestLoginSuccess: finish SDKLoginActivity error: " + t.getClass().getSimpleName());
                }
            }

            // Delegate to official GlobalLoginView$b nếu có thể
            boolean delegatedOfficial = false;
            try {
                Class<?> bClass = cl.loadClass("com.games37.riversdk.global.login.view.GlobalLoginView$b");
                Class<?> presClass = cl.loadClass("com.games37.riversdk.f6.a");
                Object pres = presClass.getDeclaredConstructor().newInstance();
                Object officialCallback = bClass.getConstructor(Activity.class, presClass, boolean.class)
                        .newInstance(activity, pres, true);
                Method succMethod = bClass.getMethod("onSuccess", int.class, Map.class);
                succMethod.invoke(officialCallback, statusCode, paramsMap);
                delegatedOfficial = true;
                LaunchDiagnostics.record("handleGuestLoginSuccess: Successfully executed GlobalLoginView$b.onSuccess!");
            } catch (Throwable tOfficial) {
                LaunchDiagnostics.record("handleGuestLoginSuccess: GlobalLoginView$b delegation skipped: " + tOfficial.getMessage());
            }

            // Nếu chưa delegate thành công qua GlobalLoginView$b, chuyển thủ công qua c6.b.a.a()
            if (!delegatedOfficial) {
                Object unityCallback = fetchLoginSdkCallback(cl);
                if (unityCallback != null) {
                    try {
                        Class<?> glmClass = cl.loadClass("com.games37.riversdk.c6.b");
                        Object glmInstance = glmClass.getField("a").get(null);
                        Class<?> r1aClass = cl.loadClass("com.games37.riversdk.r1$G.a");
                        Method callback2Game = glmClass.getMethod("a", Map.class, r1aClass);
                        callback2Game.invoke(glmInstance, paramsMap, unityCallback);
                        LaunchDiagnostics.record("handleGuestLoginSuccess: forwarded via c6.b.a(serverParams, unityCallback)");
                    } catch (Throwable tGlm) {
                        LaunchDiagnostics.record("handleGuestLoginSuccess: c6.b.a error: " + tGlm.getMessage());
                        try {
                            Method onResult = unityCallback.getClass().getMethod("onResult", int.class, Map.class);
                            onResult.invoke(unityCallback, 1, paramsMap);
                            LaunchDiagnostics.record("handleGuestLoginSuccess: direct unityCallback.onResult invoked");
                        } catch (Throwable tOnResult) {
                            LaunchDiagnostics.record("handleGuestLoginSuccess: direct onResult error: " + tOnResult.getMessage());
                        }
                    }
                }
            }

            // Bảo đảm gửi thông điệp loginSuccess sang Unity
            try {
                Class<?> sqUtilClass = cl.loadClass("com.games37.sdk.SqUtil");
                Method loginSuccMethod = null;
                for (Method m : sqUtilClass.getDeclaredMethods()) {
                    if (m.getName().equals("access$100") || m.getName().equals("loginSuccess")) {
                        loginSuccMethod = m;
                        break;
                    }
                }
                if (loginSuccMethod != null) {
                    loginSuccMethod.setAccessible(true);
                    loginSuccMethod.invoke(null, paramsMap);
                    LaunchDiagnostics.record("handleGuestLoginSuccess: SqUtil.loginSuccess directly invoked!");
                }
            } catch (Throwable tSq) {
                LaunchDiagnostics.record("handleGuestLoginSuccess: SqUtil direct invoke exception: " + tSq.getMessage());
            }

            // Direct fallback via AndroidToUnity.instance().SendSDKMessage("loginSuccess", json)
            try {
                Class<?> atuClass = cl.loadClass("com.eyugame.mysdk.AndroidToUnity");
                Object atuInstance = atuClass.getMethod("instance").invoke(null);
                String jsonStr = (String) atuClass.getMethod("JSONStringer", Map.class).invoke(null, paramsMap);
                atuClass.getMethod("SendSDKMessage", String.class, String.class)
                        .invoke(atuInstance, "loginSuccess", jsonStr);
                LaunchDiagnostics.record("handleGuestLoginSuccess: AndroidToUnity SendSDKMessage sent!");
            } catch (Throwable tAtu) {
                LaunchDiagnostics.record("handleGuestLoginSuccess: AndroidToUnity exception: " + tAtu.getMessage());
            }
        } catch (Throwable fatal) {
            LaunchDiagnostics.record("handleGuestLoginSuccess fatal error: " + fatal.getMessage());
        }
    }
}
