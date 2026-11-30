package vn.antcontainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Activity trong suốt (android:exported="false") thực hiện luồng SAF Export / Import (.zip)
 * khi được gọi từ menu nổi overlay hoặc từ {@link DataBackupDialog}.
 */
public final class DataBackupTransferActivity extends Activity {

    static final String EXTRA_MODE = "extra_backup_mode";
    static final String EXTRA_SCOPE = "extra_backup_scope";
    static final String MODE_EXPORT = "export";
    static final String MODE_IMPORT = "import";

    private static final int REQ_EXPORT_DOCUMENT = 6201;
    private static final int REQ_IMPORT_DOCUMENT = 6202;

    private static final ExecutorService WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("DataBackupTransfer", true);
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);

    private static final String STATE_WAITING_FOR_PICKER = "waiting_for_picker";

    private boolean ownsBusy;
    private int workersInFlight;
    private boolean waitingForPicker;
    private String mode;
    private String scope;
    private AlertDialog progressDialog;
    private AlertDialog activeDialog;
    private volatile File stagedImportZip;

    static Intent createExportIntent(Context context, String scope) {
        Intent intent = new Intent(context, DataBackupTransferActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        intent.putExtra(EXTRA_MODE, MODE_EXPORT);
        intent.putExtra(EXTRA_SCOPE,
                DataBackupArchive.SCOPE_CONFIG_ONLY.equals(scope)
                        ? DataBackupArchive.SCOPE_CONFIG_ONLY
                        : DataBackupArchive.SCOPE_FULL);
        return intent;
    }

    static Intent createImportIntent(Context context) {
        Intent intent = new Intent(context, DataBackupTransferActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        intent.putExtra(EXTRA_MODE, MODE_IMPORT);
        return intent;
    }

    static Intent buildExportDocumentIntent(String fileName) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        return intent;
    }

    static Intent buildImportDocumentIntent() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream"
        });
        return intent;
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!BUSY.compareAndSet(false, true)) {
            OverlayDisplayContext.showToast(
                    getApplicationContext(),
                    "Đang có tiến trình sao lưu/khôi phục chạy.",
                    Toast.LENGTH_SHORT);
            safeFinish(false);
            return;
        }
        ownsBusy = true;
        Intent intent = getIntent();
        mode = intent != null ? intent.getStringExtra(EXTRA_MODE) : MODE_EXPORT;
        scope = intent != null ? intent.getStringExtra(EXTRA_SCOPE) : DataBackupArchive.SCOPE_FULL;
        if (!DataBackupArchive.SCOPE_CONFIG_ONLY.equals(scope)) {
            scope = DataBackupArchive.SCOPE_FULL;
        }
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_WAITING_FOR_PICKER)) {
            waitingForPicker = true;
            return;
        }

        if (MODE_IMPORT.equals(mode)) {
            launchImportPicker();
        } else {
            launchExportPicker();
        }
    }

    @SuppressWarnings("deprecation")
    private void launchExportPicker() {
        String defaultName = DataBackupManager.defaultBackupFileName(scope, System.currentTimeMillis());
        try {
            waitingForPicker = true;
            startActivityForResult(buildExportDocumentIntent(defaultName), REQ_EXPORT_DOCUMENT);
        } catch (ActivityNotFoundException noPicker) {
            waitingForPicker = false;
            runFallbackExport();
        } catch (Throwable err) {
            LaunchDiagnostics.record("Backup export picker failed: " + err.getClass().getSimpleName());
            OverlayDisplayContext.showToast(
                    getApplicationContext(),
                    "Không mở được trình chọn nơi lưu: " + err.getMessage(),
                    Toast.LENGTH_LONG);
            safeFinish(true);
        }
    }

    @SuppressWarnings("deprecation")
    private void launchImportPicker() {
        try {
            waitingForPicker = true;
            startActivityForResult(buildImportDocumentIntent(), REQ_IMPORT_DOCUMENT);
        } catch (ActivityNotFoundException noPicker) {
            OverlayDisplayContext.showToast(
                    getApplicationContext(),
                    "Thiết bị không có trình chọn tệp hệ thống (DocumentsUI).",
                    Toast.LENGTH_LONG);
            safeFinish(true);
        } catch (Throwable err) {
            LaunchDiagnostics.record("Backup import picker failed: " + err.getClass().getSimpleName());
            OverlayDisplayContext.showToast(
                    getApplicationContext(),
                    "Không mở được trình chọn tệp: " + err.getMessage(),
                    Toast.LENGTH_LONG);
            safeFinish(true);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (!ownsBusy) return;
        waitingForPicker = false;
        if (requestCode == REQ_EXPORT_DOCUMENT) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                OverlayDisplayContext.showToast(getApplicationContext(), "Đã hủy sao lưu.", Toast.LENGTH_SHORT);
                safeFinish(true);
                return;
            }
            runExportToUri(data.getData());
            return;
        }
        if (requestCode == REQ_IMPORT_DOCUMENT) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                OverlayDisplayContext.showToast(getApplicationContext(), "Đã hủy khôi phục.", Toast.LENGTH_SHORT);
                safeFinish(true);
                return;
            }
            runInspectAndConfirmImport(data.getData());
            return;
        }
        safeFinish(true);
    }

    private void runExportToUri(Uri destinationUri) {
        final Context appCtx = getApplicationContext();
        final String exportScope = scope;
        showProgressDialog("Đang sao lưu dữ liệu...", "Đang chuẩn bị đóng gói tệp sao lưu (.zip)...");

        submitWorker(() -> {
            DataBackupArchive.ExportResult result = null;
            String displayName = null;
            String errorMsg = null;
            try {
                result = DataBackupManager.exportToUri(
                        appCtx,
                        destinationUri,
                        exportScope,
                        (phase, done, total, bytes) -> runOnUiThread(() -> updateProgressMessage(
                                ("verify".equals(phase) ? "Đang kiểm tra " : "Đang đóng gói ")
                                        + done + (total > 0 ? "/" + total : "") + " tệp ("
                                        + DataBackupManager.formatByteSize(bytes) + ")...")));
                displayName = LaunchDiagnostics.resolveDisplayName(
                        appCtx, destinationUri, DataBackupManager.defaultBackupFileName(exportScope, System.currentTimeMillis()));
            } catch (Throwable err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                LaunchDiagnostics.record("Backup export failed: " + err.getClass().getSimpleName() + ": " + errorMsg);
            }
            final DataBackupArchive.ExportResult finalResult = result;
            final String finalDisplay = displayName;
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                dismissProgressDialog();
                if (finalResult != null) {
                    String msg = "Đã sao lưu: " + finalDisplay
                            + " (" + finalResult.fileCount + " tệp, "
                            + DataBackupManager.formatByteSize(finalResult.uncompressedBytes) + ")";
                    OverlayDisplayContext.showToast(appCtx, msg, Toast.LENGTH_LONG);
                } else {
                    showErrorDialog("Sao lưu thất bại", finalError != null ? finalError : "Lỗi không xác định");
                    return;
                }
                safeFinish(true);
            });
        });
    }

    private void runFallbackExport() {
        final Context appCtx = getApplicationContext();
        final String exportScope = scope;
        showProgressDialog("Đang sao lưu dữ liệu...", "Đang ghi tệp sao lưu vào thư mục backups...");

        submitWorker(() -> {
            File savedFile = null;
            DataBackupArchive.ExportResult[] resHolder = new DataBackupArchive.ExportResult[1];
            String errorMsg = null;
            try {
                savedFile = DataBackupManager.exportToFallbackFile(
                        appCtx,
                        exportScope,
                        (phase, done, total, bytes) -> runOnUiThread(() -> updateProgressMessage(
                                ("verify".equals(phase) ? "Đang kiểm tra " : "Đang đóng gói ")
                                        + done + (total > 0 ? "/" + total : "") + " tệp ("
                                        + DataBackupManager.formatByteSize(bytes) + ")...")),
                        resHolder);
            } catch (Throwable err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                LaunchDiagnostics.record("Backup fallback export failed: " + err.getClass().getSimpleName() + ": " + errorMsg);
            }
            final File finalFile = savedFile;
            final DataBackupArchive.ExportResult finalResult = resHolder[0];
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                dismissProgressDialog();
                if (finalFile != null && finalResult != null) {
                    OverlayDisplayContext.showToast(
                            appCtx,
                            "Đã lưu backup: " + finalFile.getAbsolutePath(),
                            Toast.LENGTH_LONG);
                    safeFinish(true);
                } else {
                    showErrorDialog("Sao lưu thất bại", finalError != null ? finalError : "Lỗi không xác định");
                }
            });
        });
    }

    private void runInspectAndConfirmImport(Uri sourceUri) {
        final Context appCtx = getApplicationContext();
        showProgressDialog("Đang kiểm tra bản sao lưu...", "Đang đọc tệp và đối chiếu SHA-256...");

        submitWorker(() -> {
            File tempZip = null;
            DataBackupArchive.BackupManifest manifest = null;
            String errorMsg = null;
            try {
                tempZip = DataBackupManager.stageImportUriToTempFile(appCtx, sourceUri);
                stagedImportZip = tempZip;
                manifest = DataBackupArchive.inspectAndVerifyArchive(
                        tempZip,
                        (phase, done, total, bytes) -> runOnUiThread(() -> updateProgressMessage(
                                "Đang kiểm tra SHA-256: " + done + " tệp ("
                                        + DataBackupManager.formatByteSize(bytes) + ")...")));
            } catch (Throwable err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                LaunchDiagnostics.record("Backup inspect failed: " + err.getClass().getSimpleName() + ": " + errorMsg);
                if (tempZip != null) {
                    //noinspection ResultOfMethodCallIgnored
                    tempZip.delete();
                }
                stagedImportZip = null;
            }
            final DataBackupArchive.BackupManifest finalManifest = manifest;
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                dismissProgressDialog();
                if (finalManifest == null) {
                    showErrorDialog("Bản sao lưu không hợp lệ", finalError != null ? finalError : "Không đọc được tệp .zip");
                    return;
                }
                showRestoreConfirmDialog(finalManifest);
            });
        });
    }

    private void showRestoreConfirmDialog(DataBackupArchive.BackupManifest manifest) {
        if (isFinishing() || isDestroyed()) {
            cleanupTempImport();
            safeFinish(true);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Xác nhận khôi phục dữ liệu")
                .setMessage(DataBackupManager.formatBackupPreviewMessage(this, manifest))
                .setCancelable(false)
                .setNegativeButton("Hủy", (d, which) -> {
                    cleanupTempImport();
                    safeFinish(true);
                })
                .setPositiveButton("Khôi phục ngay", (d, which) -> runRestoreFromStagedZip())
                .create();
        activeDialog = dialog;
        dialog.show();
    }

    private void runRestoreFromStagedZip() {
        final File zipFile = stagedImportZip;
        if (zipFile == null || !zipFile.isFile()) {
            showErrorDialog("Khôi phục thất bại", "Tệp sao lưu tạm không còn tồn tại.");
            return;
        }
        final Context appCtx = getApplicationContext();
        showProgressDialog("Đang khôi phục dữ liệu...", "Đang dừng các vùng chạy và giải nén bản sao lưu...");

        submitWorker(() -> {
            DataBackupArchive.RestoreResult result = null;
            String errorMsg = null;
            boolean needsRecovery = false;
            try {
                result = DataBackupManager.restoreFromStagedZip(
                        appCtx,
                        zipFile,
                        (phase, done, total, bytes) -> runOnUiThread(() -> {
                            if ("apply".equals(phase)) {
                                updateProgressMessage("Đang áp dụng dữ liệu khôi phục...");
                            } else {
                                updateProgressMessage("Đang giải nén & kiểm tra " + done + " tệp ("
                                        + DataBackupManager.formatByteSize(bytes) + ")...");
                            }
                        }));
            } catch (Throwable err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                needsRecovery = err instanceof DataBackupArchive.RestoreRecoveryException;
                LaunchDiagnostics.record("Backup restore failed: " + err.getClass().getSimpleName() + ": " + errorMsg);
            } finally {
                cleanupTempImport();
            }
            final DataBackupArchive.RestoreResult finalResult = result;
            final String finalError = errorMsg;
            final boolean finalNeedsRecovery = needsRecovery;
            runOnUiThread(() -> {
                dismissProgressDialog();
                if (finalResult != null) {
                    String summary = finalResult.manifest.isFullBackup()
                            ? ("Đã khôi phục " + finalResult.manifest.regionIds.size()
                                    + " vùng (" + finalResult.restoredFileCount + " tệp). Đang khởi động lại...")
                            : ("Đã khôi phục cấu hình (" + finalResult.restoredFileCount + " tệp). Đang khởi động lại...");
                    OverlayDisplayContext.showToast(appCtx, summary, Toast.LENGTH_LONG);
                    DataBackupRestartActivity.restart(this);
                    finish();
                    clearWindowTransition();
                } else if (finalNeedsRecovery && !isFinishing() && !isDestroyed()) {
                    activeDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Cần hoàn nguyên dữ liệu")
                            .setMessage(finalError)
                            .setCancelable(false)
                            .setPositiveButton("Khởi động lại", (d, which) -> DataBackupRestartActivity.restart(this))
                            .show();
                } else {
                    showErrorDialog(
                            finalNeedsRecovery ? "Cần hoàn nguyên dữ liệu" : "Khôi phục thất bại",
                            finalError != null ? finalError : "Lỗi không xác định");
                }
            });
        });
    }

    private void showProgressDialog(String title, String message) {
        dismissProgressDialog();
        if (isFinishing() || isDestroyed()) return;
        progressDialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(false)
                .create();
        progressDialog.show();
    }

    private void updateProgressMessage(String message) {
        if (progressDialog != null && progressDialog.isShowing()) {
            progressDialog.setMessage(message);
        }
    }

    private void dismissProgressDialog() {
        if (progressDialog != null) {
            try {
                if (progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            progressDialog = null;
        }
    }

    private void showErrorDialog(String title, String message) {
        if (isFinishing() || isDestroyed()) {
            OverlayDisplayContext.showToast(getApplicationContext(), title + ": " + message, Toast.LENGTH_LONG);
            safeFinish(true);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đóng", (d, which) -> safeFinish(true))
                .setOnCancelListener(d -> safeFinish(true))
                .create();
        activeDialog = dialog;
        dialog.show();
    }

    private void cleanupTempImport() {
        File f = stagedImportZip;
        stagedImportZip = null;
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    @SuppressWarnings("deprecation")
    private void clearWindowTransition() {
        overridePendingTransition(0, 0);
    }

    private void safeFinish(boolean releaseBusy) {
        dismissProgressDialog();
        if (activeDialog != null) {
            try {
                if (activeDialog.isShowing()) {
                    activeDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            activeDialog = null;
        }
        if (releaseBusy && ownsBusy && workersInFlight == 0) {
            releaseBusy();
        }
        if (!isFinishing()) {
            finish();
        }
        clearWindowTransition();
    }

    private void submitWorker(Runnable work) {
        workersInFlight++;
        WORKER.execute(() -> {
            try {
                work.run();
            } finally {
                runOnUiThread(() -> {
                    workersInFlight--;
                    if (workersInFlight == 0 && (isFinishing() || isDestroyed())) {
                        cleanupTempImport();
                        releaseBusy();
                    }
                });
            }
        });
    }

    private void releaseBusy() {
        if (ownsBusy) {
            ownsBusy = false;
            BUSY.set(false);
            if (!isDestroyed() && !DataBackupManager.areRegionsSuspended()) {
                FloatingBubbleManager.ensureBubbleVisibleAfterDialog(getApplicationContext());
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean(STATE_WAITING_FOR_PICKER, waitingForPicker);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        dismissProgressDialog();
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
        if (workersInFlight == 0) {
            cleanupTempImport();
            releaseBusy();
        }
        super.onDestroy();
    }
}
