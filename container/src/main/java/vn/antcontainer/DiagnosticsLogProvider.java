package vn.antcontainer;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ContentProvider chỉ-đọc (android:exported="false", grantUriPermissions="true")
 * dành riêng cho thư mục tạm {@code cache/shared_logs/} để chia sẻ file nhật ký .txt
 * qua Share Sheet hệ thống mà không để lộ bất kỳ đường dẫn nội bộ nào khác.
 */
public final class DiagnosticsLogProvider extends ContentProvider {

    static final String SHARED_LOGS_DIR = "shared_logs";
    static final String AUTHORITY_SUFFIX = ".diagnostics.provider";
    private static final int MAX_STAGED_FILES = 5;
    private static final Pattern SAFE_TXT_FILE_NAME =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,120}\\.txt$");

    static String authority(Context context) {
        return context.getPackageName() + AUTHORITY_SUFFIX;
    }

    static boolean isSafeExportFileName(String fileName) {
        return fileName != null
                && !fileName.contains("..")
                && SAFE_TXT_FILE_NAME.matcher(fileName).matches();
    }

    static String extractFileNameFromPathSegments(List<String> segments) {
        if (segments == null || segments.size() != 2) {
            return null;
        }
        if (!SHARED_LOGS_DIR.equals(segments.get(0))) {
            return null;
        }
        String name = segments.get(1);
        return isSafeExportFileName(name) ? name : null;
    }

    static Uri buildContentUri(Context context, String fileName) {
        if (context == null || !isSafeExportFileName(fileName)) {
            throw new IllegalArgumentException("Tên file xuất không hợp lệ: " + fileName);
        }
        return new Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath(SHARED_LOGS_DIR)
                .appendPath(fileName)
                .build();
    }

    static File resolveSharedLogFile(File cacheDir, String fileName) throws IOException {
        if (cacheDir == null || !isSafeExportFileName(fileName)) {
            throw new SecurityException("Đường dẫn file nhật ký không hợp lệ");
        }
        File sharedDir = new File(cacheDir, SHARED_LOGS_DIR).getCanonicalFile();
        File target = new File(sharedDir, fileName).getCanonicalFile();
        File parent = target.getParentFile();
        if (parent == null || !sharedDir.equals(parent)) {
            throw new SecurityException("File nhật ký nằm ngoài thư mục shared_logs");
        }
        return target;
    }

    static File writeSharedLogFile(File cacheDir, String fileName, byte[] bytes) throws IOException {
        if (cacheDir == null) {
            throw new IOException("Cache directory unavailable");
        }
        if (!isSafeExportFileName(fileName)) {
            throw new IOException("Tên file nhật ký không hợp lệ: " + fileName);
        }
        File sharedDir = new File(cacheDir, SHARED_LOGS_DIR);
        if (!sharedDir.exists() && !sharedDir.mkdirs() && !sharedDir.isDirectory()) {
            throw new IOException("Không tạo được thư mục tạm lưu log: " + sharedDir.getAbsolutePath());
        }
        pruneOldFiles(sharedDir, MAX_STAGED_FILES - 1);
        File target = resolveSharedLogFile(cacheDir, fileName);
        try (FileOutputStream out = new FileOutputStream(target)) {
            if (bytes != null && bytes.length > 0) {
                out.write(bytes);
            }
            out.flush();
        }
        return target;
    }

    private static void pruneOldFiles(File sharedDir, int maxKeep) {
        File[] existing = sharedDir.listFiles((dir, name) -> isSafeExportFileName(name));
        if (existing == null || existing.length <= maxKeep) {
            return;
        }
        Arrays.sort(existing, Comparator.comparingLong(File::lastModified).reversed());
        for (int i = Math.max(0, maxKeep); i < existing.length; i++) {
            try {
                //noinspection ResultOfMethodCallIgnored
                existing[i].delete();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolveUriFile(Uri uri) {
        Context context = getContext();
        if (context == null || uri == null) {
            return null;
        }
        String fileName = extractFileNameFromPathSegments(uri.getPathSegments());
        if (fileName == null) {
            return null;
        }
        try {
            File file = resolveSharedLogFile(context.getCacheDir(), fileName);
            return file.isFile() ? file : null;
        } catch (IOException | SecurityException err) {
            return null;
        }
    }

    @Override
    public String getType(Uri uri) {
        return resolveUriFile(uri) != null ? "text/plain" : null;
    }

    @Override
    public Cursor query(
            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder) {
        File file = resolveUriFile(uri);
        if (file == null) {
            return null;
        }
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("DiagnosticsLogProvider chỉ hỗ trợ chế độ đọc (r)");
        }
        File file = resolveUriFile(uri);
        if (file == null) {
            throw new FileNotFoundException("Không tìm thấy file nhật ký: " + uri);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
