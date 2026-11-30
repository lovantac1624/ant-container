package vn.antcontainer;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;

/**
 * Activity trong suốt (không export) phục vụ 2 luồng xuất nhật ký .txt từ hộp thoại overlay:
 * <ul>
 *   <li>{@link #MODE_SAVE_AS}: mở trình chọn nơi lưu hệ thống ({@code ACTION_CREATE_DOCUMENT}) và ghi file vào Uri đã chọn.</li>
 *   <li>{@link #MODE_SHARE}: mở Share Sheet ({@code ACTION_SEND}) chia sẻ file .txt qua {@link DiagnosticsLogProvider}.</li>
 * </ul>
 */
public final class DiagnosticsExportActivity extends Activity {

    static final String EXTRA_MODE = "extra_export_mode";
    static final String EXTRA_FILE_NAME = "extra_export_file_name";
    static final String MODE_SAVE_AS = "save_as";
    static final String MODE_SHARE = "share";

    private static final int REQ_CREATE_DOCUMENT = 6101;
    private static final int REQ_SHARE_DOCUMENT = 6102;
    private static final ExecutorService WORKER =
            LaunchDiagnostics.newNamedDaemonExecutor("DiagnosticsExport", true);

    private String stagedFileName;

    static Intent createIntent(Context context, String mode, String fileName) {
        Intent intent = new Intent(context, DiagnosticsExportActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        intent.putExtra(EXTRA_MODE, mode);
        intent.putExtra(EXTRA_FILE_NAME, fileName);
        return intent;
    }

    static Intent buildCreateDocumentIntent(String fileName) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        return intent;
    }

    static Intent buildShareChooserIntent(Uri contentUri, String fileName) {
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
        sendIntent.putExtra(Intent.EXTRA_SUBJECT, fileName);
        sendIntent.setClipData(ClipData.newRawUri(fileName, contentUri));
        sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(sendIntent, "Gửi nhật ký Ant Container");
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return chooser;
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        String mode = intent != null ? intent.getStringExtra(EXTRA_MODE) : null;
        stagedFileName = intent != null ? intent.getStringExtra(EXTRA_FILE_NAME) : null;

        if (!DiagnosticsLogProvider.isSafeExportFileName(stagedFileName)) {
            OverlayDisplayContext.showToast(getApplicationContext(), "Tên file nhật ký không hợp lệ.", Toast.LENGTH_SHORT);
            safeFinish();
            return;
        }

        File stagedFile;
        try {
            stagedFile = DiagnosticsLogProvider.resolveSharedLogFile(getCacheDir(), stagedFileName);
        } catch (Throwable err) {
            OverlayDisplayContext.showToast(getApplicationContext(), "Không tìm thấy file nhật ký tạm.", Toast.LENGTH_SHORT);
            safeFinish();
            return;
        }
        if (!stagedFile.isFile()) {
            OverlayDisplayContext.showToast(getApplicationContext(), "File nhật ký tạm không tồn tại.", Toast.LENGTH_SHORT);
            safeFinish();
            return;
        }

        if (savedInstanceState != null) {
            return;
        }

        if (MODE_SHARE.equals(mode)) {
            launchShareSheet(stagedFileName);
        } else {
            launchSaveAsPicker(stagedFile);
        }
    }

    @SuppressWarnings("deprecation")
    private void launchSaveAsPicker(File stagedFile) {
        try {
            startActivityForResult(buildCreateDocumentIntent(stagedFile.getName()), REQ_CREATE_DOCUMENT);
        } catch (ActivityNotFoundException noPicker) {
            // Fallback cho thiết bị không có DocumentsUI (ví dụ ROM tối giản)
            final Context appCtx = getApplicationContext();
            WORKER.execute(() -> {
                String savedPath = null;
                String errorMsg = null;
                try {
                    byte[] raw = Files.readAllBytes(stagedFile.toPath());
                    String content = new String(raw, StandardCharsets.UTF_8);
                    savedPath = LaunchDiagnostics.exportTextToTxt(appCtx, content, System.currentTimeMillis());
                } catch (Throwable err) {
                    errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                }
                final String finalPath = savedPath;
                final String finalError = errorMsg;
                runOnUiThread(() -> {
                    if (finalPath != null) {
                        LaunchDiagnostics.record("Exported diagnostics txt (fallback): " + finalPath);
                        OverlayDisplayContext.showToast(appCtx, "Đã lưu nhật ký: " + finalPath, Toast.LENGTH_LONG);
                    } else {
                        OverlayDisplayContext.showToast(appCtx, "Lỗi lưu nhật ký: " + finalError, Toast.LENGTH_LONG);
                    }
                    safeFinish();
                });
            });
        } catch (Throwable err) {
            LaunchDiagnostics.record("Diagnostics save picker failed: " + err.getMessage());
            OverlayDisplayContext.showToast(getApplicationContext(), "Không mở được trình chọn nơi lưu.", Toast.LENGTH_LONG);
            safeFinish();
        }
    }

    @SuppressWarnings("deprecation")
    private void launchShareSheet(String fileName) {
        try {
            Uri shareUri = DiagnosticsLogProvider.buildContentUri(this, fileName);
            LaunchDiagnostics.record("Opening share sheet for diagnostics txt: " + fileName);
            startActivityForResult(buildShareChooserIntent(shareUri, fileName), REQ_SHARE_DOCUMENT);
        } catch (ActivityNotFoundException noShareApp) {
            OverlayDisplayContext.showToast(getApplicationContext(),
                    "Không tìm thấy ứng dụng để chia sẻ file .txt.", Toast.LENGTH_LONG);
            safeFinish();
        } catch (Throwable err) {
            LaunchDiagnostics.record("Diagnostics share sheet failed: " + err.getMessage());
            OverlayDisplayContext.showToast(getApplicationContext(),
                    "Không mở được bảng chia sẻ: " + err.getMessage(), Toast.LENGTH_LONG);
            safeFinish();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SHARE_DOCUMENT) {
            safeFinish();
            return;
        }
        if (requestCode != REQ_CREATE_DOCUMENT) {
            safeFinish();
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            OverlayDisplayContext.showToast(getApplicationContext(), "Đã hủy lưu nhật ký.", Toast.LENGTH_SHORT);
            safeFinish();
            return;
        }

        final Uri destinationUri = data.getData();
        final Context appCtx = getApplicationContext();
        final String fileName = stagedFileName;

        WORKER.execute(() -> {
            String displayName = null;
            String errorMsg = null;
            try {
                File stagedFile = DiagnosticsLogProvider.resolveSharedLogFile(appCtx.getCacheDir(), fileName);
                LaunchDiagnostics.copyFileToUri(appCtx, stagedFile, destinationUri);
                displayName = LaunchDiagnostics.resolveDisplayName(appCtx, destinationUri, fileName);
            } catch (IOException | SecurityException err) {
                errorMsg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
            }
            final String finalDisplay = displayName;
            final String finalError = errorMsg;
            runOnUiThread(() -> {
                if (finalDisplay != null) {
                    LaunchDiagnostics.record("Exported diagnostics txt via picker: " + finalDisplay
                            + " (" + destinationUri + ")");
                    OverlayDisplayContext.showToast(appCtx, "Đã lưu nhật ký: " + finalDisplay, Toast.LENGTH_LONG);
                } else {
                    LaunchDiagnostics.record("Diagnostics picker save failed: " + finalError);
                    OverlayDisplayContext.showToast(appCtx, "Lỗi lưu nhật ký: " + finalError, Toast.LENGTH_LONG);
                }
                safeFinish();
            });
        });
    }

    private void safeFinish() {
        if (!isFinishing() && !isDestroyed()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                finishAndRemoveTask();
            } else {
                finish();
            }
        }
    }
}
