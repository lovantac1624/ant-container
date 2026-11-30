package vn.antcontainer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import top.niunaijun.blackbox.utils.Slog;

/**
 * Receiver nhận sự kiện từ các tiến trình vùng game (:p0, :p1...) gửi về tiến trình chính
 * để đồng bộ danh sách cửa sổ trong nút nổi dùng chung.
 */
public final class FloatingBubbleReceiver extends BroadcastReceiver {
    public static final String ACTION_REGISTER = "vn.antcontainer.action.REGISTER_WINDOW";
    public static final String ACTION_MINIMIZE = "vn.antcontainer.action.MINIMIZE_WINDOW";
    public static final String ACTION_RESTORE = "vn.antcontainer.action.RESTORE_WINDOW";
    public static final String ACTION_FOCUS = "vn.antcontainer.action.FOCUS_WINDOW";
    public static final String ACTION_CLOSE = "vn.antcontainer.action.CLOSE_WINDOW";
    public static final String ACTION_UNREGISTER = "vn.antcontainer.action.UNREGISTER_WINDOW";
    public static final String ACTION_AUTOCLICK_TAP = "vn.antcontainer.action.AUTOCLICK_TAP";

    public static final String EXTRA_REGION = "extra_region";
    public static final String EXTRA_TASK_ID = "extra_task_id";
    public static final String EXTRA_PACKAGE = "extra_package";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_TAP_X = "extra_tap_x";
    public static final String EXTRA_TAP_Y = "extra_tap_y";
    public static final String EXTRA_TAP_DURATION = "extra_tap_duration";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        int region = intent.getIntExtra(EXTRA_REGION, -1);
        int taskId = intent.getIntExtra(EXTRA_TASK_ID, -1);
        String pkg = intent.getStringExtra(EXTRA_PACKAGE);
        String title = intent.getStringExtra(EXTRA_TITLE);

        Slog.d("FloatingBubbleReceiver", "Action: " + action + ", region: " + region + ", task: " + taskId);

        switch (action) {
            case ACTION_FOCUS:
                FloatingBubbleManager.activateWindow(context, region, taskId);
                break;
            case ACTION_CLOSE:
                FloatingBubbleManager.closeRequestedWindow(context, region, taskId);
                break;
            case ACTION_REGISTER:
                FloatingBubbleManager.registerWindow(context, region, taskId, pkg, title, false);
                break;
            case ACTION_MINIMIZE:
                // BUG-06 FIX: Only update the minimized flag; do NOT overwrite pkg/title
                // with potentially-null broadcast extras. Use registerWindow only when
                // pkg is non-null so we don't corrupt an existing WindowEntry.
                if (pkg != null) {
                    FloatingBubbleManager.registerWindow(context, region, taskId, pkg, title, true);
                } else {
                    FloatingBubbleManager.setWindowMinimized(region, true);
                }
                break;
            case ACTION_RESTORE:
                // BUG-06 FIX: Same as above for restore.
                if (pkg != null) {
                    FloatingBubbleManager.registerWindow(context, region, taskId, pkg, title, false);
                } else {
                    FloatingBubbleManager.setWindowMinimized(region, false);
                }
                break;
            case ACTION_UNREGISTER:
                FloatingBubbleManager.unregisterWindow(context, region, taskId);
                break;
            case ACTION_AUTOCLICK_TAP:
                float tapX = intent.getFloatExtra(EXTRA_TAP_X, 0f);
                float tapY = intent.getFloatExtra(EXTRA_TAP_Y, 0f);
                long tapDur = intent.getLongExtra(EXTRA_TAP_DURATION, 25);
                AntAutoClickService clickService = AntAutoClickService.getInstance();
                if (clickService != null) {
                    clickService.performTap(tapX, tapY, tapDur, null);
                } else {
                    Slog.w("FloatingBubbleReceiver", "AntAutoClickService instance is null! Tap dropped for (" + tapX + ", " + tapY + ")");
                }
                break;
        }
    }
}
