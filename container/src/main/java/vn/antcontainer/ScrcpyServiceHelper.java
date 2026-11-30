package vn.antcontainer;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Áp dụng kỹ thuật ServiceManager Wrapper từ scrcpy:
 * Caching IBinder và Method reflection để gọi ActivityTaskManager/WindowManager
 * với hiệu năng cao nhất, không bị overhead lặp lại phản xạ và xử lý fallback mượt mà.
 */
public final class ScrcpyServiceHelper {
    private static final Map<String, Object> SERVICE_CACHE = new ConcurrentHashMap<>();
    private static Method sMoveTaskToBack2Arg = null;
    private static Method sMoveTaskToBack1Arg = null;
    private static boolean sMoveTaskMethodInitialized = false;

    public static Object getActivityTaskManager() {
        Object cached = SERVICE_CACHE.get("activity_task");
        if (cached != null) return cached;
        try {
            Class<?> atmClass = Class.forName("android.app.ActivityTaskManager");
            Method getService = atmClass.getMethod("getService");
            Object atm = getService.invoke(null);
            if (atm != null) {
                SERVICE_CACHE.put("activity_task", atm);
                return atm;
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("ATM service lookup failed: " + t.getMessage());
        }
        return null;
    }

    public static boolean moveTaskToBack(int taskId, boolean nonRoot) {
        if (taskId <= 0) return false;
        Object atm = getActivityTaskManager();
        if (atm == null) return false;

        synchronized (ScrcpyServiceHelper.class) {
            if (!sMoveTaskMethodInitialized) {
                try {
                    sMoveTaskToBack2Arg = atm.getClass().getMethod("moveTaskToBack", int.class, boolean.class);
                } catch (NoSuchMethodException e) {
                    LaunchDiagnostics.recordThrottled(
                            "scrcpy_atm_2arg",
                            "ATM.moveTaskToBack(int,boolean) unavailable, probing 1-arg",
                            60_000L);
                }
                try {
                    sMoveTaskToBack1Arg = atm.getClass().getMethod("moveTaskToBack", int.class);
                } catch (NoSuchMethodException e) {
                    LaunchDiagnostics.recordThrottled(
                            "scrcpy_atm_1arg",
                            "ATM.moveTaskToBack(int) unavailable on this API level",
                            60_000L);
                }
                sMoveTaskMethodInitialized = true;
            }
        }

        try {
            if (sMoveTaskToBack2Arg != null) {
                Object res = sMoveTaskToBack2Arg.invoke(atm, taskId, nonRoot);
                return res instanceof Boolean ? (Boolean) res : true;
            } else if (sMoveTaskToBack1Arg != null) {
                Object res = sMoveTaskToBack1Arg.invoke(atm, taskId);
                return res instanceof Boolean ? (Boolean) res : true;
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("ScrcpyServiceHelper moveTaskToBack error: " + t.getMessage());
        }
        return false;
    }
}
