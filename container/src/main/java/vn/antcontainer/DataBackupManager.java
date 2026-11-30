package vn.antcontainer;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.compat.AntGoogleServicesRoute;

/**
 * Android-side coordinator for exporting and importing Ant Container backups.
 *
 * <p>Resolves host/BlackBox paths, quiesces virtual processes cleanly before backup/restore,
 * and performs a clean app restart after restore so {@code SharedPreferences} and the
 * {@code :black} engine reload restored files from disk.</p>
 */
public final class DataBackupManager {

    private static final String PREFS_REGIONS = "regions_v1";
    private static final String BACKUP_WORK_DIR = "backup_work";
    private static final String FALLBACK_BACKUP_DIR = "backups";
    private static final String TEMP_IMPORT_PREFIX = "backup_import_";
    // Staging accepts any archive the ZIP32 format itself can hold (just
    // under 4 GiB); it is not the safety limit. The restore-side guards in
    // DataBackupArchive (total uncompressed bytes, per-entry size, entry
    // count, manifest hashes) are what actually bound an import, and they
    // report their own sizes when they trip.
    private static final long MAX_IMPORT_ZIP_BYTES =
            4L * 1024L * 1024L * 1024L - 64L * 1024L * 1024L;
    private static volatile boolean regionsSuspended;

    // One backup operation at a time, across every entry point. Before
    // this, the unattended auto backup could start a second export while
    // a manual restore was swapping region data (its idle gate is met
    // precisely while a restore has every region stopped), producing a
    // torn archive and clearing the shared suspend flag mid-restore.
    private static final Object sOperationLock = new Object();
    private static boolean operationActive;

    static final class BackupBusyException extends IOException {
        BackupBusyException() {
            super("Đang có một thao tác sao lưu hoặc khôi phục khác đang chạy");
        }
    }

    static boolean isBackupOperationActive() {
        synchronized (sOperationLock) {
            return operationActive;
        }
    }

    private static void beginBackupOperation() throws BackupBusyException {
        synchronized (sOperationLock) {
            if (operationActive) {
                throw new BackupBusyException();
            }
            operationActive = true;
        }
    }

    private static void endBackupOperation() {
        synchronized (sOperationLock) {
            operationActive = false;
        }
    }
    static volatile String startupRecoveryError;
    private static final int COPY_BUFFER_SIZE = 32 * 1024;

    private DataBackupManager() {}

    static DataBackupArchive.StorageLayout buildStorageLayout(Context context) {
        File dataDir = resolveAppDataDir(context);
        File hostPrefsDir = new File(dataDir, "shared_prefs");
        File hostFilesDir = context.getFilesDir();
        File virtualRoot = new File(context.getCacheDir().getParentFile(), "blackbox");
        File externalVirtualRoot = context.getExternalFilesDir("blackbox");
        File workRoot = new File(dataDir, BACKUP_WORK_DIR);
        return new DataBackupArchive.StorageLayout(
                hostPrefsDir,
                hostFilesDir,
                virtualRoot,
                externalVirtualRoot,
                workRoot);
    }

    static void recoverAtStartup(Context context) throws IOException {
        File workRoot = new File(resolveAppDataDir(context), BACKUP_WORK_DIR);
        if (new File(workRoot, "restore_pending").isDirectory()) {
            boolean mainProcess = context.getPackageName().equals(DataBackupRestartActivity.processName(context));
            DataBackupArchive.recoverPendingRestoreAtStartup(buildStorageLayout(context), mainProcess);
        }
    }

    private static File resolveAppDataDir(Context appCtx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            File dir = appCtx.getDataDir();
            if (dir != null) {
                return dir;
            }
        }
        File filesDir = appCtx.getFilesDir();
        if (filesDir != null && filesDir.getParentFile() != null) {
            return filesDir.getParentFile();
        }
        return appCtx.getCacheDir().getParentFile();
    }

    static DataBackupArchive.ExportMetadata collectMetadata(Context context, String scope, long nowMs) {
        Context appCtx = context.getApplicationContext();
        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE);
        String gamePackage = prefs.getString("game", "");
        Set<String> rawRegions = prefs.getStringSet("regions", Collections.emptySet());

        TreeSet<Integer> regionIds = new TreeSet<>();
        if (rawRegions != null) {
            for (String raw : rawRegions) {
                if (DataBackupArchive.isValidRegionDirName(raw)) {
                    regionIds.add(Integer.parseInt(raw));
                }
            }
        }
        // Also discover any existing numeric region dirs in BlackBox if not yet in SharedPrefs
        if (DataBackupArchive.SCOPE_FULL.equals(scope)) {
            addDiskRegions(buildStorageLayout(appCtx), regionIds);
        }

        Map<Integer, String> regionNames = new TreeMap<>();
        for (Integer id : regionIds) {
            String name = prefs.getString("name_" + id, "ACC " + id);
            regionNames.put(id, name != null ? name : ("ACC " + id));
        }

        String appVersion = "";
        try {
            PackageInfo pi = appCtx.getPackageManager().getPackageInfo(appCtx.getPackageName(), 0);
            if (pi != null && pi.versionName != null) {
                appVersion = pi.versionName;
            }
        } catch (Throwable ignored) {
        }
        String deviceModel = (Build.MANUFACTURER != null ? Build.MANUFACTURER : "")
                + " " + (Build.MODEL != null ? Build.MODEL : "");

        return new DataBackupArchive.ExportMetadata(
                scope,
                nowMs,
                appVersion,
                deviceModel.trim(),
                Build.VERSION.SDK_INT,
                gamePackage != null ? gamePackage : "",
                new ArrayList<>(regionIds),
                regionNames);
    }

    static String defaultBackupFileName(String scope, long nowMs) {
        String tag = DataBackupArchive.SCOPE_CONFIG_ONLY.equals(scope) ? "config" : "full";
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(nowMs));
        return "ant_container_backup_" + tag + "_" + stamp + ".zip";
    }

    static int countConfiguredRegions(Context context) {
        if (context == null) return 0;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_REGIONS, Context.MODE_PRIVATE);
        Set<String> raw = prefs.getStringSet("regions", Collections.emptySet());
        if (raw == null) return 0;
        int count = 0;
        for (String id : raw) {
            if (DataBackupArchive.isValidRegionDirName(id)) {
                count++;
            }
        }
        return count;
    }

    static boolean areRegionsSuspended() {
        return regionsSuspended;
    }

    private static void stopRunningRegionsAndProcesses(Context appCtx, boolean includeBlackEngine) throws IOException {
        FutureTask<List<Integer>> stopUi = new FutureTask<>(() -> RegionSessionCoordinator.closeAllWindows(appCtx));
        if (!new Handler(Looper.getMainLooper()).post(stopUi)) {
            throw new IOException("Không thể đóng các vùng đang chạy");
        }
        try {
            for (int region : stopUi.get(5, TimeUnit.SECONDS)) {
                RegionSessionCoordinator.awaitRegionStop(region);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Đã gián đoạn khi dừng các vùng", error);
        } catch (ExecutionException | TimeoutException error) {
            throw new IOException("Chưa dừng được các vùng đang chạy", error);
        } catch (Exception error) {
            throw new IOException("Có vùng chưa dừng xong", error);
        } finally {
            stopUi.cancel(false);
        }
        AntKeepAliveService.stop(appCtx);
        ActivityManager manager = (ActivityManager) appCtx.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            throw new IOException("Không kiểm tra được tiến trình đang chạy");
        }
        String prefix = appCtx.getPackageName();
        List<Integer> processes = childProcesses(manager, prefix, includeBlackEngine);
        for (int pid : processes) {
            Process.killProcess(pid);
        }
        long deadline = SystemClock.elapsedRealtime() + 5_000L;
        do {
            if (childProcesses(manager, prefix, includeBlackEngine).isEmpty()) {
                return;
            }
            SystemClock.sleep(50);
        } while (!Thread.currentThread().isInterrupted() && SystemClock.elapsedRealtime() < deadline);
        throw new IOException("Tiến trình của vùng hoặc BlackBox vẫn đang chạy");
    }

    private static List<Integer> childProcesses(ActivityManager manager, String hostPackage, boolean includeBlackEngine) {
        List<Integer> result = new ArrayList<>();
        List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) {
            return result;
        }
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (process != null && process.uid == Process.myUid() && process.pid > 0 && process.pid != Process.myPid()
                    && process.processName != null && process.processName.startsWith(hostPackage + ":")) {
                String suffix = process.processName.substring(hostPackage.length() + 1);
                if (suffix.matches("p[0-9]+") || (includeBlackEngine && "black".equals(suffix))) {
                    result.add(process.pid);
                }
            }
        }
        return result;
    }

    private static DataBackupArchive.ExportResult stageExport(
            Context context, String scope, File staged, DataBackupArchive.ProgressListener progress) throws IOException {
        beginBackupOperation();
        try {
            return stageExportLocked(context, scope, staged, progress);
        } finally {
            endBackupOperation();
        }
    }

    private static DataBackupArchive.ExportResult stageExportLocked(
            Context context, String scope, File staged, DataBackupArchive.ProgressListener progress) throws IOException {
        boolean full = DataBackupArchive.SCOPE_FULL.equals(scope);
        DataBackupArchive.StorageLayout layout = buildStorageLayout(context);
        if (full && layout.externalVirtualRoot == null) {
            throw new IOException("Không truy cập được bộ nhớ ngoài của các vùng");
        }
        if (full) {
            regionsSuspended = true;
        }
        DataBackupArchive.ExportResult result;
        try {
            if (full) {
                stopRunningRegionsAndProcesses(context, false);
            }
            DataBackupArchive.ExportMetadata metadata = collectMetadata(context, scope, System.currentTimeMillis());
            try (OutputStream out = new FileOutputStream(staged)) {
                result = DataBackupArchive.exportToStream(layout, metadata, out, progress);
            }
        } finally {
            if (full) {
                regionsSuspended = false;
            }
        }
        DataBackupArchive.inspectAndVerifyArchive(staged, progress);
        return result;
    }

    static DataBackupArchive.ExportResult exportToUri(
            Context context, Uri destinationUri, String scope,
            DataBackupArchive.ProgressListener progress) throws IOException {
        Context appCtx = context.getApplicationContext();
        File staged = null;
        try {
            staged = File.createTempFile("backup_export_", ".tmp", appCtx.getCacheDir());
            DataBackupArchive.ExportResult result = stageExport(appCtx, scope, staged, progress);
            try (InputStream in = new FileInputStream(staged);
                 OutputStream out = appCtx.getContentResolver().openOutputStream(destinationUri, "wt")) {
                if (out == null) {
                    throw new IOException("Không mở được luồng ghi tới vị trí đã chọn");
                }
                byte[] buffer = new byte[COPY_BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
            return result;
        } catch (IOException | RuntimeException error) {
            boolean removed = false;
            try {
                removed = DocumentsContract.deleteDocument(appCtx.getContentResolver(), destinationUri);
            } catch (Exception cleanupError) {
                error.addSuppressed(cleanupError);
            }
            if (!removed) {
                throw new IOException(error.getMessage()
                        + "\nCó thể còn tệp trống hoặc chưa hoàn chỉnh tại vị trí đã chọn.", error);
            }
            throw error;
        } finally {
            if (staged != null) staged.delete();
        }
    }

    static File exportToFallbackFile(
            Context context, String scope, DataBackupArchive.ProgressListener progress,
            DataBackupArchive.ExportResult[] outResult) throws IOException {
        Context appCtx = context.getApplicationContext();
        File dir = appCtx.getExternalFilesDir(FALLBACK_BACKUP_DIR);
        if (dir == null) {
            dir = new File(appCtx.getFilesDir(), FALLBACK_BACKUP_DIR);
        }
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Không tạo được thư mục sao lưu: " + dir);
        }
        long now = System.currentTimeMillis();
        File destination = new File(dir, defaultBackupFileName(scope, now));
        while (destination.exists()) {
            now += 1_000L;
            destination = new File(dir, defaultBackupFileName(scope, now));
        }
        File staged = File.createTempFile("backup_export_", ".tmp", dir);
        try {
            DataBackupArchive.ExportResult result = stageExport(appCtx, scope, staged, progress);
            Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE);
            if (outResult != null && outResult.length > 0) {
                outResult[0] = result;
            }
            return destination;
        } finally {
            staged.delete();
        }
    }

    static File stageImportUriToTempFile(Context context, Uri sourceUri) throws IOException {
        Context appCtx = context.getApplicationContext();
        File cacheDir = appCtx.getCacheDir();
        if (cacheDir == null) {
            throw new IOException("Không truy cập được thư mục cache tạm");
        }
        cleanupOldTempImportFiles(cacheDir);
        InputStream in = appCtx.getContentResolver().openInputStream(sourceUri);
        if (in == null) {
            throw new IOException("Không đọc được tệp sao lưu đã chọn");
        }
        long total = 0L;
        byte[] buf = new byte[COPY_BUFFER_SIZE];
        File tempFile = null;
        try (InputStream managedIn = new BufferedInputStream(in, COPY_BUFFER_SIZE)) {
            tempFile = File.createTempFile(TEMP_IMPORT_PREFIX, ".zip", cacheDir);
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tempFile), COPY_BUFFER_SIZE)) {
                int read;
                while ((read = managedIn.read(buf)) != -1) {
                    if (total > MAX_IMPORT_ZIP_BYTES - read) {
                        throw new IOException("Tệp sao lưu vượt quá giới hạn dung lượng an toàn (tối đa "
                                + (MAX_IMPORT_ZIP_BYTES / (1024L * 1024L)) + " MiB)");
                    }
                    out.write(buf, 0, read);
                    total += read;
                }
            }
        } catch (IOException | RuntimeException err) {
            if (tempFile != null) tempFile.delete();
            throw err;
        }
        if (total == 0L) {
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
            throw new IOException("Tệp sao lưu rỗng");
        }
        return tempFile;
    }

    static DataBackupArchive.RestoreResult restoreFromStagedZip(
            Context context, File stagedZip, DataBackupArchive.ProgressListener progress) throws IOException {
        beginBackupOperation();
        try {
            return restoreFromStagedZipLocked(context, stagedZip, progress);
        } finally {
            endBackupOperation();
        }
    }

    private static DataBackupArchive.RestoreResult restoreFromStagedZipLocked(
            Context context, File stagedZip, DataBackupArchive.ProgressListener progress) throws IOException {
        Context appCtx = context.getApplicationContext();
        DataBackupArchive.StorageLayout layout = buildStorageLayout(appCtx);
        try {
            return DataBackupArchive.restoreFromArchive(stagedZip, layout, progress,
                    (manifest, stage) -> {
                        if (manifest.isFullBackup()) {
                            if (layout.externalVirtualRoot == null) {
                                throw new IOException("Không truy cập được bộ nhớ ngoài của các vùng");
                            }
                            checkRestorePackages(appCtx, stage);
                        }
                    }, () -> {
                        regionsSuspended = true;
                        stopRunningRegionsAndProcesses(appCtx, true);
                    });
        } catch (IOException | RuntimeException error) {
            regionsSuspended = error instanceof DataBackupArchive.RestoreRecoveryException;
            throw error;
        }
    }

    private static void checkRestorePackages(Context context, File stage) throws IOException {
        File regions = new File(stage, "host_prefs/regions_v1.xml");
        if (!regions.isFile()) {
            return;
        }
        Map<Integer, String> byRegion = new TreeMap<>();
        Set<Integer> configured = new TreeSet<>();
        String defaultGame = "";
        try (InputStream in = new FileInputStream(regions)) {
            XmlPullParser parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
            parser.setInput(in, "UTF-8");
            int event;
            while ((event = parser.next()) != XmlPullParser.END_DOCUMENT) {
                if (event != XmlPullParser.START_TAG) {
                    continue;
                }
                String key = parser.getAttributeValue(null, "name");
                if (parser.getDepth() == 2 && "string".equals(parser.getName())) {
                    if ("game".equals(key)) {
                        defaultGame = parser.nextText().trim();
                    } else if (key != null && key.startsWith("region_game_")) {
                        String region = key.substring("region_game_".length());
                        if (DataBackupArchive.isValidRegionDirName(region)) {
                            byRegion.put(Integer.parseInt(region), parser.nextText().trim());
                        }
                    }
                } else if (parser.getDepth() == 2 && "set".equals(parser.getName()) && "regions".equals(key)) {
                    while ((event = parser.nextTag()) == XmlPullParser.START_TAG) {
                        if ("string".equals(parser.getName())) {
                            String region = parser.nextText();
                            if (DataBackupArchive.isValidRegionDirName(region)) {
                                configured.add(Integer.parseInt(region));
                            }
                        } else {
                            throw new IOException("Danh sách vùng của bản sao lưu không hợp lệ");
                        }
                    }
                }
            }
        } catch (XmlPullParserException error) {
            throw new IOException("Không đọc được cấu hình vùng trong bản sao lưu", error);
        }

        PackageManager system = context.getPackageManager();
        BlackBoxCore core = BlackBoxCore.get();
        for (int region : configured) {
            String game = byRegion.getOrDefault(region, defaultGame);
            if (game.isEmpty()) {
                continue;
            }
            requireRestorePackage(system, core, game, region);
            if (AntGoogleServicesRoute.requiresGoogle(game)) {
                requireRestorePackage(system, core, RegionGoogleServices.GMS, region);
            }
        }
    }

    private static void requireRestorePackage(PackageManager system, BlackBoxCore core, String pkg, int region)
            throws IOException {
        if (!pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")) {
            throw new IOException("Tên gói không hợp lệ trong cấu hình vùng " + region);
        }
        if (core.isInstalled(pkg, region)) {
            return;
        }
        try {
            PackageInfo info = system.getPackageInfo(pkg, 0);
            if (info.applicationInfo != null && info.applicationInfo.enabled) {
                return;
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // The normal region launch can register the package only when Android has its APK.
        }
        throw new IOException("Thiết bị chưa có gói " + pkg + " cần cho vùng " + region);
    }

    private static void addDiskRegions(DataBackupArchive.StorageLayout layout, Set<Integer> regions) {
        for (File root : new File[]{layout.bbUserRootDir(), layout.bbUserDeRootDir(), layout.bbExtEmulatedRootDir()}) {
            File[] dirs = root == null ? null : root.listFiles();
            if (dirs != null) {
                for (File dir : dirs) {
                    if (dir.isDirectory() && DataBackupArchive.isValidRegionDirName(dir.getName())) {
                        regions.add(Integer.parseInt(dir.getName()));
                    }
                }
            }
        }
    }

    static void cleanupOldTempImportFiles(File cacheDir) {
        if (cacheDir == null || !cacheDir.isDirectory()) return;
        File[] files = cacheDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isFile() && f.getName().startsWith(TEMP_IMPORT_PREFIX) && f.getName().endsWith(".zip")) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    static String formatByteSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    static String formatBackupPreviewMessage(Context context, DataBackupArchive.BackupManifest manifest) {
        String scopeLabel = manifest.isFullBackup()
                ? "Toàn bộ (Vùng + Tài khoản Google/Game + Xếp Gạch + AutoClick)"
                : "Chỉ cấu hình nhẹ (Xếp Gạch + AutoClick)";
        String timeStr = manifest.createdAtMs > 0L
                ? new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                        .format(new Date(manifest.createdAtMs))
                : "Không rõ";
        StringBuilder sb = new StringBuilder();
        sb.append("• Chế độ: ").append(scopeLabel).append('\n');
        sb.append("• Thời gian tạo: ").append(timeStr).append('\n');
        if (!manifest.deviceModel.isEmpty()) {
            sb.append("• Thiết bị nguồn: ").append(manifest.deviceModel)
                    .append(manifest.androidSdk > 0 ? (" (API " + manifest.androidSdk + ")") : "")
                    .append('\n');
        }
        if (manifest.isFullBackup()) {
            sb.append("• Số vùng: ").append(manifest.regionIds.size()).append(" vùng");
            if (!manifest.regionNames.isEmpty()) {
                sb.append(" (");
                int shown = 0;
                for (String name : manifest.regionNames.values()) {
                    if (shown > 0) sb.append(", ");
                    sb.append(name);
                    shown++;
                    if (shown >= 5) {
                        if (manifest.regionNames.size() > shown) {
                            sb.append(", +").append(manifest.regionNames.size() - shown);
                        }
                        break;
                    }
                }
                sb.append(')');
            }
            sb.append('\n');
        }
        sb.append("• Số tệp: ").append(manifest.entryCount)
                .append(" (").append(formatByteSize(manifest.totalUncompressedBytes)).append(")\n");
        sb.append("• Kiểm tra SHA-256: Hợp lệ ✓\n");
        if (manifest.version == DataBackupArchive.LEGACY_FORMAT_VERSION) {
            sb.append("• ZIP v1 có thể thiếu tệp mà công cụ cũ đã bỏ qua. Kiểm tra bản sao trước khi ghi đè.\n");
        }
        sb.append('\n');
        if (manifest.isFullBackup()) {
            Set<Integer> current = new TreeSet<>(RegionSessionCoordinator.getAllCreatedRegions(context));
            addDiskRegions(buildStorageLayout(context), current);
            Set<Integer> incoming = new TreeSet<>(manifest.regionIds);
            for (String path : manifest.entriesByPath.keySet()) {
                if (path.startsWith(DataBackupArchive.PREFIX_BB_USER)
                        || path.startsWith(DataBackupArchive.PREFIX_BB_USER_DE)
                        || path.startsWith(DataBackupArchive.PREFIX_BB_EXT)) {
                    int regionStart = path.indexOf('/') + 1;
                    incoming.add(Integer.parseInt(path.substring(regionStart, path.indexOf('/', regionStart))));
                }
            }
            Set<Integer> removed = new TreeSet<>(current);
            removed.removeAll(incoming);
            current.retainAll(incoming);
            if (!current.isEmpty()) {
                sb.append("• Vùng sẽ được thay thế: ").append(current).append('\n');
            }
            if (!removed.isEmpty()) {
                sb.append("• Vùng sẽ bị xóa: ").append(removed).append('\n');
            }
            sb.append("Khôi phục sẽ dừng các vùng đang chạy và khởi động lại Ant Container.");
        } else {
            sb.append("Khôi phục sẽ cập nhật cấu hình Xếp Gạch và AutoClick, dừng các vùng đang chạy "
                    + "và khởi động lại Ant Container.");
        }
        return sb.toString();
    }
}
