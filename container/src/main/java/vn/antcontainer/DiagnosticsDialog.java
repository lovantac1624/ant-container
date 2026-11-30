package vn.antcontainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.widget.Toast;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

import vn.antcontainer.databinding.DialogDiagnosticsBinding;
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

/**
 * Hiển thị hộp thoại Nhật Ký Ant Container.
 * Khi có quyền overlay hoặc được mở từ nút nổi, hộp thoại luôn dùng cửa sổ overlay
 * để nằm phía trên màn ảo (Virtual Display).
 */
public final class DiagnosticsDialog {

    private static final ExecutorService WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("DiagnosticsDialog", true);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean LOADING = new AtomicBoolean(false);
    private static WeakReference<AlertDialog> sActiveDialog = new WeakReference<>(null);

    private DiagnosticsDialog() {}

    public static void show(Context context) {
        if (context == null) return;
        String pkg = context.getApplicationContext()
                .getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString("game", "");
        show(context, pkg, null);
    }

    @SuppressWarnings("deprecation")
    static void show(Context context, String packageName, Runnable onDismiss) {
        if (context == null || !LOADING.compareAndSet(false, true)) return;

        final Context appCtx = context.getApplicationContext();
        final String resolvedPkg = packageName != null ? packageName : "";

        WORKER.execute(() -> {
            String report;
            try {
                report = LaunchDiagnostics.report(appCtx, resolvedPkg);
            } catch (Throwable error) {
                report = android.util.Log.getStackTraceString(error);
            }
            final String value = report;
            MAIN.post(() -> {
                LOADING.set(false);
                presentDialog(context, appCtx, resolvedPkg, value, onDismiss);
            });
        });
    }

    private static void presentDialog(
            Context context,
            Context appCtx,
            String resolvedPkg,
            String reportText,
            Runnable onDismiss) {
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

        try {
            DialogDiagnosticsBinding diagBinding =
                    DialogDiagnosticsBinding.inflate(LayoutInflater.from(dialogCtx));
            diagBinding.tvDiagnosticsLog.setText(reportText);
            final AtomicBoolean exporting = new AtomicBoolean(false);
            diagBinding.btnExportTxt.setOnClickListener(view -> {
                if (exporting.get()) {
                    return;
                }
                showExportActionMenu(context, dialogCtx, appCtx, resolvedPkg, useOverlay, diagBinding, exporting);
            });

            AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                    .setTitle("Nhật Ký Ant Container")
                    .setView(diagBinding.getRoot())
                    .setPositiveButton("Sao chép", (d, which) -> {
                        ClipboardManager cm = (ClipboardManager) appCtx.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText(
                                    "AntContainer Log",
                                    diagBinding.tvDiagnosticsLog.getText().toString()));
                        }
                    })
                    .setNegativeButton("Đóng", null)
                    .setNeutralButton("Xóa nhật ký", null)
                    .create();

            if (useOverlay && dialog.getWindow() != null) {
                dialog.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
            }

            dialog.setOnDismissListener(d -> {
                if (sActiveDialog.get() == dialog) {
                    sActiveDialog.clear();
                }
                if (onDismiss != null) {
                    onDismiss.run();
                }
                FloatingBubbleManager.ensureBubbleVisibleAfterDialog(appCtx);
            });

            dialog.show();
            sActiveDialog = new WeakReference<>(dialog);

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(button -> {
                if (!LOADING.compareAndSet(false, true)) return;
                WORKER.execute(() -> {
                    String updated;
                    try {
                        LaunchDiagnostics.clear();
                        updated = LaunchDiagnostics.report(appCtx, resolvedPkg);
                    } catch (Exception error) {
                        updated = "Lỗi khi xóa nhật ký: " + error.getMessage();
                    }
                    final String fresh = updated;
                    MAIN.post(() -> {
                        LOADING.set(false);
                        if (dialog.isShowing()) {
                            diagBinding.tvDiagnosticsLog.setText(fresh);
                        }
                    });
                });
            });
        } catch (Throwable err) {
            LaunchDiagnostics.record("DiagnosticsDialog show failed: " + err.getMessage());
        }
    }

    private static void showExportActionMenu(
            Context hostContext,
            Context dialogCtx,
            Context appCtx,
            String resolvedPkg,
            boolean useOverlay,
            DialogDiagnosticsBinding diagBinding,
            AtomicBoolean exporting) {
        final CharSequence[] options = new CharSequence[]{
                "📁 Chọn nơi lưu (.txt)",
                "📤 Gửi file (.txt)"
        };
        AlertDialog chooser = new AlertDialog.Builder(dialogCtx)
                .setTitle("Xuất nhật ký (.txt)")
                .setItems(options, (d, which) -> {
                    String mode = (which == 1)
                            ? DiagnosticsExportActivity.MODE_SHARE
                            : DiagnosticsExportActivity.MODE_SAVE_AS;
                    startStagedExport(hostContext, appCtx, resolvedPkg, useOverlay, mode, diagBinding, exporting);
                })
                .setNegativeButton("Hủy", null)
                .create();
        if (useOverlay && chooser.getWindow() != null) {
            chooser.getWindow().setType(AutoClickUiKit.getOverlayWindowType());
        }
        try {
            chooser.show();
        } catch (Throwable err) {
            LaunchDiagnostics.record("Diagnostics export menu failed: " + err.getMessage());
        }
    }

    private static void startStagedExport(
            Context hostContext,
            Context appCtx,
            String resolvedPkg,
            boolean useOverlay,
            String mode,
            DialogDiagnosticsBinding diagBinding,
            AtomicBoolean exporting) {
        if (!exporting.compareAndSet(false, true)) {
            return;
        }
        diagBinding.btnExportTxt.setEnabled(false);
        diagBinding.btnExportTxt.setText("Đang tạo...");
        diagBinding.tvDiagnosticsExportStatus.setText(
                DiagnosticsExportActivity.MODE_SHARE.equals(mode)
                        ? "Đang chuẩn bị file .txt để gửi..."
                        : "Đang chuẩn bị file .txt để lưu...");

        WORKER.execute(() -> {
            File stagedFile = null;
            String errorMsg = null;
            try {
                stagedFile = LaunchDiagnostics.stageReportForExport(appCtx, resolvedPkg);
            } catch (Throwable err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
            }
            final File finalFile = stagedFile;
            final String finalError = errorMsg;
            MAIN.post(() -> {
                exporting.set(false);
                diagBinding.btnExportTxt.setEnabled(true);
                diagBinding.btnExportTxt.setText("Xuất .txt");
                if (finalFile == null) {
                    diagBinding.tvDiagnosticsExportStatus.setText("Xuất thất bại: " + finalError);
                    OverlayDisplayContext.showToast(appCtx, "Lỗi tạo file log: " + finalError, Toast.LENGTH_LONG);
                    return;
                }
                android.content.Intent exportIntent =
                        DiagnosticsExportActivity.createIntent(appCtx, mode, finalFile.getName());
                if (!useOverlay && hostContext instanceof Activity) {
                    Activity hostActivity = (Activity) hostContext;
                    if (!hostActivity.isFinishing() && !hostActivity.isDestroyed()) {
                        try {
                            hostActivity.startActivity(exportIntent);
                            dismissActive();
                            return;
                        } catch (Throwable err) {
                            LaunchDiagnostics.record("Activity-scoped export launch fallback: " + err.getMessage());
                        }
                    }
                }
                // Đóng hộp thoại overlay trước khi mở picker / Share Sheet để không che UI hệ thống.
                dismissActive();
                try {
                    appCtx.startActivity(exportIntent);
                } catch (Throwable err) {
                    String msg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                    LaunchDiagnostics.record("DiagnosticsExportActivity launch failed: " + msg);
                    OverlayDisplayContext.showToast(appCtx, "Không mở được trình xuất log: " + msg, Toast.LENGTH_LONG);
                }
            });
        });
    }

    private static void dismissActive() {
        AlertDialog previous = sActiveDialog.get();
        if (previous != null && previous.isShowing()) {
            try {
                previous.dismiss();
            } catch (Throwable err) {
                LaunchDiagnostics.record("DiagnosticsDialog previous dismiss skipped: " + err.getClass().getSimpleName());
            }
        }
        sActiveDialog.clear();
    }
}
