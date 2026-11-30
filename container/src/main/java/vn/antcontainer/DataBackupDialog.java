package vn.antcontainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.widget.Toast;

import java.lang.ref.WeakReference;

import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

/**
 * Hộp thoại chọn phạm vi sao lưu (Export) và kích hoạt luồng khôi phục (Import)
 * tương thích cửa sổ overlay phía trên VirtualDisplay.
 */
public final class DataBackupDialog {

    private static WeakReference<AlertDialog> sActiveDialog = new WeakReference<>(null);

    private DataBackupDialog() {}

    public static void showExportOptions(Context context, int runningCount) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        boolean canOverlay = Settings.canDrawOverlays(appCtx);
        boolean useOverlay = canOverlay
                && (!(context instanceof Activity) || VirtualDisplayOverlayWindow.getFirstRunningRegion() > 0);
        if (!useOverlay && context instanceof Activity) {
            Activity act = (Activity) context;
            if (act.isFinishing() || act.isDestroyed()) return;
        }

        dismissActive();
        Context dialogCtx = useOverlay
                ? new ContextThemeWrapper(
                        OverlayDisplayContext.forDefaultDisplayDialog(appCtx),
                        android.R.style.Theme_DeviceDefault_Dialog_Alert)
                : context;

        int regionCount = DataBackupManager.countConfiguredRegions(appCtx);
        final CharSequence[] items = new CharSequence[]{
                "📦 Export toàn bộ (" + regionCount + " vùng + Tài khoản + Xếp Gạch)",
                "⚙ Export cấu hình nhẹ (Chỉ Xếp Gạch & AutoClick)"
        };

        AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                .setTitle("Sao lưu dữ liệu (.zip)")
                .setItems(items, (d, which) -> {
                    String chosenScope = (which == 1)
                            ? DataBackupArchive.SCOPE_CONFIG_ONLY
                            : DataBackupArchive.SCOPE_FULL;
                    if (DataBackupArchive.SCOPE_FULL.equals(chosenScope) && runningCount > 0) {
                        confirmStopRunningBeforeExport(context, dialogCtx, appCtx, useOverlay, runningCount, chosenScope);
                    } else {
                        startTransfer(context, appCtx, useOverlay,
                                DataBackupTransferActivity.createExportIntent(appCtx, chosenScope));
                    }
                })
                .setNegativeButton("Hủy", null)
                .create();

        if (useOverlay && dialog.getWindow() != null) {
            dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        dialog.setOnDismissListener(d -> {
            if (sActiveDialog.get() == dialog) {
                sActiveDialog.clear();
            }
            FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appCtx);
        });
        try {
            dialog.show();
            sActiveDialog = new WeakReference<>(dialog);
        } catch (Throwable err) {
            LaunchDiagnostics.record("DataBackupDialog export menu failed: " + err.getClass().getSimpleName());
            OverlayDisplayContext.showToast(appCtx, "Không mở được tùy chọn sao lưu.", Toast.LENGTH_SHORT);
        }
    }

    public static void launchImport(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        dismissActive();
        startTransfer(context, appCtx, true, DataBackupTransferActivity.createImportIntent(appCtx));
    }

    private static void confirmStopRunningBeforeExport(
            Context hostContext,
            Context dialogCtx,
            Context appCtx,
            boolean useOverlay,
            int runningCount,
            String scope) {
        AlertDialog confirm = new AlertDialog.Builder(dialogCtx)
                .setTitle("Tạm dừng vùng đang chạy?")
                .setMessage("Hiện có " + runningCount + " vùng đang chạy. Sao lưu toàn bộ sẽ tạm tắt các vùng này "
                        + "để tránh hỏng cơ sở dữ liệu tài khoản và tiến trình game (giữ nguyên shared assets). Tiếp tục?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Tắt & Sao lưu", (d, which) ->
                        startTransfer(hostContext, appCtx, useOverlay,
                                DataBackupTransferActivity.createExportIntent(appCtx, scope)))
                .create();
        if (useOverlay && confirm.getWindow() != null) {
            confirm.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        try {
            confirm.show();
            sActiveDialog = new WeakReference<>(confirm);
        } catch (Throwable err) {
            LaunchDiagnostics.record("DataBackupDialog confirm failed: " + err.getClass().getSimpleName());
            OverlayDisplayContext.showToast(appCtx, "Không mở được xác nhận dừng vùng.", Toast.LENGTH_SHORT);
        }
    }

    private static void startTransfer(Context hostContext, Context appCtx, boolean useOverlay, Intent intent) {
        dismissActive();
        if (!useOverlay && hostContext instanceof Activity) {
            Activity act = (Activity) hostContext;
            if (!act.isFinishing() && !act.isDestroyed()) {
                try {
                    act.startActivity(intent);
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
        try {
            appCtx.startActivity(intent);
        } catch (Throwable err) {
            LaunchDiagnostics.record("DataBackupTransferActivity launch failed: " + err.getClass().getSimpleName());
            OverlayDisplayContext.showToast(
                    appCtx,
                    "Không mở được trình sao lưu/khôi phục: " + err.getMessage(),
                    Toast.LENGTH_LONG);
        }
    }

    static void dismissActive() {
        AlertDialog existing = sActiveDialog.get();
        sActiveDialog.clear();
        if (existing != null) {
            try {
                if (existing.isShowing()) {
                    existing.dismiss();
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
