package vn.antcontainer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Pure ZIP backup and restore engine for Ant Container.
 *
 * <p>Design guarantees:</p>
 * <ul>
 *   <li>Every payload entry is checksummed with SHA-256 in {@code backup_manifest.json}.</li>
 *   <li>Strict Zip-Slip / path-traversal validation, symlink skipping, entry-count caps, and
 *       overflow-safe byte-size limits prevent corrupted or malicious archives from damaging storage.</li>
 *   <li>Regenerable caches and shared Unity asset bundles ({@code app_chimera}, {@code fonts},
 *       {@code river_logs}, {@code storage/emulated/shared}, {@code data/app}) are never copied or deleted.</li>
 *   <li>Restore extracts and verifies 100% of SHA-256 digests in a staging directory first, then swaps
 *       into place with automatic rollback if any move fails.</li>
 * </ul>
 */
public final class DataBackupArchive {

    public static final String FORMAT_NAME = "ant_container_backup";
    public static final int FORMAT_VERSION = 2;
    public static final int LEGACY_FORMAT_VERSION = 1;
    public static final String MANIFEST_ENTRY = "backup_manifest.json";

    public static final String SCOPE_FULL = "full";
    public static final String SCOPE_CONFIG_ONLY = "config_only";

    static final String PREFIX_HOST_PREFS = "host_prefs/";
    static final String PREFIX_HOST_FILES = "host_files/";
    static final String PREFIX_BB_SYSTEM = "bb_system/";
    static final String PREFIX_BB_USER = "bb_user/";
    static final String PREFIX_BB_USER_DE = "bb_user_de/";
    static final String PREFIX_BB_EXT = "bb_ext/";

    public static final int MAX_ENTRY_COUNT = 60_000;
    public static final long MAX_SINGLE_ENTRY_BYTES = 64L * 1024L * 1024L;
    // Leave room below the ZIP32 offset limit for compression overhead and ZIP metadata.
    private static final int MAX_TOTAL_UNCOMPRESSED_GIB = 3;
    public static final long MAX_TOTAL_UNCOMPRESSED_BYTES = MAX_TOTAL_UNCOMPRESSED_GIB * 1024L * 1024L * 1024L;
    private static final int MAX_MANIFEST_BYTES = 16 * 1024 * 1024;
    private static final int IO_BUFFER_SIZE = 32 * 1024;

    private static final Pattern SAFE_HOST_PREF_XML =
            Pattern.compile("^(regions_v1|ant_autoclick_prefs|autoclick_[A-Za-z0-9._-]+|xepgach_[A-Za-z0-9._-]+)\\.xml$");
    private static final Pattern SAFE_CONFIG_ONLY_PREF_XML =
            Pattern.compile("^(ant_autoclick_prefs|autoclick_[A-Za-z0-9._-]+|xepgach_[A-Za-z0-9._-]+)\\.xml$");
    private static final Pattern SAFE_HOST_MARKER_FILE =
            Pattern.compile("^(keep_alive_disabled|region_fullscreen_[1-9][0-9]{0,5})$");
    private static final Pattern NUMERIC_REGION_DIR = Pattern.compile("^[1-9][0-9]{0,5}$");

    private static final Set<String> ALLOWED_BB_SYSTEM_FILES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "user.conf",
            "accounts.conf",
            "fake-location.conf",
            "xposed-module.conf"
    )));

    private static final Set<String> SKIPPED_VIRTUAL_DIR_NAMES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "cache",
            "code_cache",
            "app_chimera",
            "app_dg_cache",
            "app_bugly",
            "app_crashrecord",
            "app_textures",
            "river_logs",
            "UnityCache",
            "ABAsset",
            "CustomDatas",
            "il2cpp",
            "obb",
            "lib",
            "oat"
    )));

    private static final Set<String> SKIPPED_GMS_FILES_SUBDIRS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "fonts",
            "unpacked",
            "clearcut",
            // Downloaded language splits (~1.5 MB per region, identical in
            // every region); GMS fetches them again on demand.
            "locale_patches"
    )));

    private DataBackupArchive() {}

    public static final class StorageLayout {
        public final File hostPrefsDir;
        public final File hostFilesDir;
        public final File virtualRoot;
        public final File externalVirtualRoot;
        public final File workRoot;

        public StorageLayout(
                File hostPrefsDir,
                File hostFilesDir,
                File virtualRoot,
                File externalVirtualRoot,
                File workRoot) {
            this.hostPrefsDir = hostPrefsDir;
            this.hostFilesDir = hostFilesDir;
            this.virtualRoot = virtualRoot;
            this.externalVirtualRoot = externalVirtualRoot;
            this.workRoot = workRoot;
        }

        public File bbSystemDir() {
            return virtualRoot != null ? new File(virtualRoot, "system") : null;
        }

        public File bbUserRootDir() {
            return virtualRoot != null ? new File(virtualRoot, "data/user") : null;
        }

        public File bbUserDeRootDir() {
            return virtualRoot != null ? new File(virtualRoot, "data/user_de") : null;
        }

        public File bbExtEmulatedRootDir() {
            return externalVirtualRoot != null ? new File(externalVirtualRoot, "storage/emulated") : null;
        }
    }

    public static final class ExportMetadata {
        public final String scope;
        public final long createdAtMs;
        public final String appVersion;
        public final String deviceModel;
        public final int androidSdk;
        public final String gamePackage;
        public final List<Integer> regionIds;
        public final Map<Integer, String> regionNames;

        public ExportMetadata(
                String scope,
                long createdAtMs,
                String appVersion,
                String deviceModel,
                int androidSdk,
                String gamePackage,
                List<Integer> regionIds,
                Map<Integer, String> regionNames) {
            this.scope = SCOPE_CONFIG_ONLY.equals(scope) ? SCOPE_CONFIG_ONLY : SCOPE_FULL;
            this.createdAtMs = createdAtMs;
            this.appVersion = appVersion != null ? appVersion : "";
            this.deviceModel = deviceModel != null ? deviceModel : "";
            this.androidSdk = androidSdk;
            this.gamePackage = gamePackage != null ? gamePackage : "";
            List<Integer> sortedIds = new ArrayList<>();
            if (regionIds != null) {
                TreeSet<Integer> unique = new TreeSet<>();
                for (Integer id : regionIds) {
                    if (id != null && id > 0) unique.add(id);
                }
                sortedIds.addAll(unique);
            }
            this.regionIds = Collections.unmodifiableList(sortedIds);
            Map<Integer, String> namesCopy = new TreeMap<>();
            if (regionNames != null) {
                for (Map.Entry<Integer, String> e : regionNames.entrySet()) {
                    if (e.getKey() != null && e.getKey() > 0 && e.getValue() != null) {
                        namesCopy.put(e.getKey(), e.getValue());
                    }
                }
            }
            this.regionNames = Collections.unmodifiableMap(namesCopy);
        }
    }

    public static final class ManifestEntry {
        public final String path;
        public final long size;
        public final String sha256;

        public ManifestEntry(String path, long size, String sha256) {
            this.path = path;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    public static final class BackupManifest {
        public final int version;
        public final String scope;
        public final long createdAtMs;
        public final String appVersion;
        public final String deviceModel;
        public final int androidSdk;
        public final String gamePackage;
        public final List<Integer> regionIds;
        public final Map<Integer, String> regionNames;
        public final int entryCount;
        public final long totalUncompressedBytes;
        public final Map<String, ManifestEntry> entriesByPath;

        public BackupManifest(
                int version,
                String scope,
                long createdAtMs,
                String appVersion,
                String deviceModel,
                int androidSdk,
                String gamePackage,
                List<Integer> regionIds,
                Map<Integer, String> regionNames,
                int entryCount,
                long totalUncompressedBytes,
                Map<String, ManifestEntry> entriesByPath) {
            this.version = version;
            this.scope = scope;
            this.createdAtMs = createdAtMs;
            this.appVersion = appVersion;
            this.deviceModel = deviceModel;
            this.androidSdk = androidSdk;
            this.gamePackage = gamePackage;
            this.regionIds = Collections.unmodifiableList(new ArrayList<>(regionIds));
            this.regionNames = Collections.unmodifiableMap(new TreeMap<>(regionNames));
            this.entryCount = entryCount;
            this.totalUncompressedBytes = totalUncompressedBytes;
            this.entriesByPath = Collections.unmodifiableMap(new LinkedHashMap<>(entriesByPath));
        }

        public boolean isFullBackup() {
            return SCOPE_FULL.equals(scope);
        }
    }

    public static final class ExportResult {
        public final int fileCount;
        public final long uncompressedBytes;
        public final int regionCount;
        public final String scope;

        public ExportResult(int fileCount, long uncompressedBytes, int regionCount, String scope) {
            this.fileCount = fileCount;
            this.uncompressedBytes = uncompressedBytes;
            this.regionCount = regionCount;
            this.scope = scope;
        }
    }

    public static final class RestoreResult {
        public final BackupManifest manifest;
        public final int restoredFileCount;
        public final long restoredBytes;

        public RestoreResult(BackupManifest manifest, int restoredFileCount, long restoredBytes) {
            this.manifest = manifest;
            this.restoredFileCount = restoredFileCount;
            this.restoredBytes = restoredBytes;
        }
    }

    public interface ProgressListener {
        void onProgress(String phase, int completedFiles, int totalFiles, long processedBytes);
    }

    private static final class SourceItem {
        final String archivePath;
        final File sourceFile;

        SourceItem(String archivePath, File sourceFile) {
            this.archivePath = archivePath;
            this.sourceFile = sourceFile;
        }
    }

    public static boolean isBackupableHostPref(String fileName) {
        return fileName != null && SAFE_HOST_PREF_XML.matcher(fileName).matches();
    }

    public static boolean isBackupableHostPrefForScope(String fileName, String scope) {
        if (fileName == null) return false;
        if (SCOPE_CONFIG_ONLY.equals(scope)) {
            return SAFE_CONFIG_ONLY_PREF_XML.matcher(fileName).matches();
        }
        return SAFE_HOST_PREF_XML.matcher(fileName).matches();
    }

    public static boolean isBackupableHostMarkerFile(String fileName) {
        return fileName != null && SAFE_HOST_MARKER_FILE.matcher(fileName).matches();
    }

    public static boolean isAllowedBlackBoxSystemFile(String fileName) {
        return fileName != null && ALLOWED_BB_SYSTEM_FILES.contains(fileName);
    }

    public static boolean isValidRegionDirName(String name) {
        return name != null && NUMERIC_REGION_DIR.matcher(name).matches();
    }

    /**
     * Checks whether a relative path inside a virtual region directory ({@code <pkg>/...}) should
     * be skipped because it is a regenerable cache, temp lock, or disposable log directory.
     */
    public static boolean shouldSkipVirtualRelativePath(String relativePath, boolean isDirectory) {
        if (relativePath == null || relativePath.isEmpty()) {
            return true;
        }
        String normalized = relativePath.replace('\\', '/');
        String[] parts = normalized.split("/");
        if (parts.length == 0) {
            return true;
        }
        String last = parts[parts.length - 1];
        if (!isDirectory) {
            if (last.endsWith(".lock") || last.endsWith(".tmp") || last.endsWith(".bak")) {
                return true;
            }
            // Chromium WebView metrics scratch files: a fixed 4 MB per WebView
            // profile in every region (~128 MB across 31 regions of pure
            // telemetry that Chromium recreates on first use).
            if (last.startsWith("BrowserMetrics") && last.endsWith(".pma")) {
                return true;
            }
        }
        int dirLimit = isDirectory ? parts.length : parts.length - 1;
        for (int i = 0; i < dirLimit; i++) {
            String seg = parts[i];
            if (SKIPPED_VIRTUAL_DIR_NAMES.contains(seg) || seg.startsWith("app_webview")) {
                return true;
            }
            // Inside com.google.android.gms/files/{fonts,unpacked,clearcut}
            if (i >= 2
                    && "com.google.android.gms".equals(parts[i - 2])
                    && "files".equals(parts[i - 1])
                    && SKIPPED_GMS_FILES_SUBDIRS.contains(seg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Strict Zip-Slip and allowlist validator for archive entry names.
     */
    public static boolean isSafeArchiveEntryPath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || rawPath.length() > 512) {
            return false;
        }
        if (rawPath.indexOf('\\') >= 0 || rawPath.indexOf('\0') >= 0 || rawPath.startsWith("/")) {
            return false;
        }
        for (int i = 0; i < rawPath.length(); i++) {
            char c = rawPath.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        if (MANIFEST_ENTRY.equals(rawPath)) {
            return true;
        }
        String[] segments = rawPath.split("/", -1);
        for (String seg : segments) {
            if (seg.isEmpty() || ".".equals(seg) || "..".equals(seg)) {
                return false;
            }
        }
        if (rawPath.startsWith(PREFIX_HOST_PREFS)) {
            return segments.length == 2 && isBackupableHostPref(segments[1]);
        }
        if (rawPath.startsWith(PREFIX_HOST_FILES)) {
            return segments.length == 2 && isBackupableHostMarkerFile(segments[1]);
        }
        if (rawPath.startsWith(PREFIX_BB_SYSTEM)) {
            return segments.length == 2 && isAllowedBlackBoxSystemFile(segments[1]);
        }
        if (rawPath.startsWith(PREFIX_BB_USER)
                || rawPath.startsWith(PREFIX_BB_USER_DE)
                || rawPath.startsWith(PREFIX_BB_EXT)) {
            return segments.length >= 3 && isValidRegionDirName(segments[1]);
        }
        return false;
    }

    public static ExportResult exportToStream(
            StorageLayout layout,
            ExportMetadata metadata,
            OutputStream destination,
            ProgressListener progress) throws IOException {
        if (layout == null || metadata == null || destination == null) {
            throw new IllegalArgumentException("Tham số sao lưu không hợp lệ");
        }
        List<SourceItem> items = collectExportItems(layout, metadata.scope);
        if (items.isEmpty()) {
            throw new IOException("Không có dữ liệu thuộc phạm vi đã chọn để sao lưu");
        }
        if (items.size() > MAX_ENTRY_COUNT) {
            throw new IOException("Số lượng tệp vượt quá giới hạn sao lưu (" + items.size() + " > " + MAX_ENTRY_COUNT + ")");
        }
        long plannedBytes = 0L;
        for (SourceItem item : items) {
            plannedBytes += checkExportFileSize(item);
        }
        checkExportTotalSize(plannedBytes);

        List<ManifestEntry> manifestEntries = new ArrayList<>(items.size());
        long totalBytes = 0L;
        int completed = 0;
        byte[] buffer = new byte[IO_BUFFER_SIZE];

        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(destination, IO_BUFFER_SIZE))) {
            zos.setLevel(Deflater.DEFAULT_COMPRESSION);

            for (SourceItem item : items) {
                long fileLen = checkExportFileSize(item);
                checkExportTotalSize(totalBytes + fileLen);

                ZipEntry entry = new ZipEntry(item.archivePath);
                long mtime = item.sourceFile.lastModified();
                if (mtime > 0L) {
                    entry.setTime(mtime);
                }
                zos.putNextEntry(entry);

                MessageDigest sha256 = newSha256();
                long written = 0L;
                try (InputStream in = new BufferedInputStream(new FileInputStream(item.sourceFile), IO_BUFFER_SIZE)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (written + read > MAX_SINGLE_ENTRY_BYTES
                                || (totalBytes + written + read) > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            throw new IOException("Tệp thay đổi vượt ngưỡng trong lúc sao lưu: " + item.archivePath);
                        }
                        zos.write(buffer, 0, read);
                        sha256.update(buffer, 0, read);
                        written += read;
                    }
                }
                if (written != fileLen || item.sourceFile.length() != fileLen
                        || item.sourceFile.lastModified() != mtime) {
                    throw new IOException("Tệp thay đổi trong lúc sao lưu: " + item.archivePath);
                }
                zos.closeEntry();

                totalBytes += written;
                manifestEntries.add(new ManifestEntry(item.archivePath, written, toHex(sha256.digest())));
                completed++;
                if (progress != null && (completed == items.size() || completed % 15 == 0 || completed == 1)) {
                    progress.onProgress("export", completed, items.size(), totalBytes);
                }
            }

            byte[] manifestBytes = serializeManifest(metadata, manifestEntries, totalBytes);
            if (manifestBytes.length > MAX_MANIFEST_BYTES) {
                throw new IOException("Manifest sao lưu vượt giới hạn dung lượng");
            }
            ZipEntry manifestEntry = new ZipEntry(MANIFEST_ENTRY);
            manifestEntry.setTime(metadata.createdAtMs);
            zos.putNextEntry(manifestEntry);
            zos.write(manifestBytes);
            zos.closeEntry();
            zos.finish();
            zos.flush();
        }

        return new ExportResult(
                manifestEntries.size(),
                totalBytes,
                metadata.regionIds.size(),
                metadata.scope);
    }

    private static long checkExportFileSize(SourceItem item) throws IOException {
        if (!item.sourceFile.isFile() || isSymlink(item.sourceFile)) {
            throw new IOException("Tệp không còn đọc được khi sao lưu: " + item.archivePath);
        }
        long fileLen = item.sourceFile.length();
        if (fileLen < 0L || fileLen > MAX_SINGLE_ENTRY_BYTES) {
            throw new IOException("Tệp vượt giới hạn 64 MiB: " + item.archivePath);
        }
        return fileLen;
    }

    private static void checkExportTotalSize(long bytes) throws IOException {
        if (bytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
            throw new IOException("Tổng dung lượng sao lưu là " + bytes + " byte, vượt giới hạn "
                    + MAX_TOTAL_UNCOMPRESSED_GIB + " GiB");
        }
    }

    /**
     * Validates a backup archive completely (structure, path safety, limits, and every entry's SHA-256)
     * without writing anything to disk.
     */
    public static BackupManifest inspectAndVerifyArchive(
            File zipFile,
            ProgressListener progress) throws IOException {
        if (zipFile == null || !zipFile.isFile()) {
            throw new IOException("Không tìm thấy tệp sao lưu");
        }
        return readAndVerifyZip(zipFile, null, progress);
    }

    /**
     * Extracts and verifies 100% of archive entries into a staging directory, then atomically swaps
     * into {@link StorageLayout} with automatic rollback if any file-system move fails.
     */
    public static RestoreResult restoreFromArchive(
            File zipFile, StorageLayout layout, ProgressListener progress) throws IOException {
        return restoreFromArchive(zipFile, layout, progress, null, null);
    }

    interface RestorePreparation {
        void prepare(BackupManifest manifest, File stage) throws IOException;
    }

    interface BeforeApply {
        void quiesce() throws IOException;
    }

    static synchronized RestoreResult restoreFromArchive(
            File zipFile, StorageLayout layout, ProgressListener progress,
            RestorePreparation preparation, BeforeApply beforeApply) throws IOException {
        if (zipFile == null || !zipFile.isFile()) {
            throw new IOException("Không tìm thấy tệp sao lưu");
        }
        if (layout == null || layout.workRoot == null) {
            throw new IllegalArgumentException("Thiếu cấu hình thư mục đích");
        }

        ensureDir(layout.workRoot);
        try (FileChannel channel = openRestoreLock(layout); FileLock ignored = channel.lock()) {
            return restoreLocked(zipFile, layout, progress, preparation, beforeApply);
        }
    }

    private static RestoreResult restoreLocked(
            File zipFile, StorageLayout layout, ProgressListener progress,
            RestorePreparation preparation, BeforeApply beforeApply) throws IOException {
        File pending = new File(layout.workRoot, "restore_pending");
        try {
            recoverPendingRestore(layout);
        } catch (IOException error) {
            throw new RestoreRecoveryException("Cần hoàn nguyên phiên khôi phục trước: " + error.getMessage(), error);
        }
        Files.createDirectory(pending.toPath());
        File stage = new File(pending, "stage");
        BackupManifest manifest;
        try {
            Files.createDirectory(stage.toPath());
            manifest = readAndVerifyZip(zipFile, stage, progress);
            if (manifest.entryCount == 0) {
                throw new IOException("Bản sao lưu không có tệp để khôi phục");
            }
            if (preparation != null) {
                preparation.prepare(manifest, stage);
            }
            if (beforeApply != null) {
                writeMarker(pending, "quiescing");
                beforeApply.quiesce();
            }
            if (progress != null) {
                progress.onProgress("apply", manifest.entryCount, manifest.entryCount, manifest.totalUncompressedBytes);
            }
            applyRestore(layout, manifest, pending, stage);
        } catch (IOException | RuntimeException error) {
            try {
                recoverPendingRestore(layout);
            } catch (IOException recoveryError) {
                error.addSuppressed(recoveryError);
                throw new RestoreRecoveryException("Khôi phục bị gián đoạn. Dữ liệu cũ được giữ để thử hoàn nguyên "
                        + "khi mở lại Ant Container: " + recoveryError.getMessage(), error);
            }
            throw error;
        }

        try {
            recoverPendingRestore(layout);
        } catch (IOException ignored) {
            // The commit is durable. Startup can retry cleanup without rolling back.
        }
        return new RestoreResult(manifest, manifest.entryCount, manifest.totalUncompressedBytes);
    }

    static final class RestoreRecoveryException extends IOException {
        RestoreRecoveryException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static BackupManifest readAndVerifyZip(
            File zipFile,
            File stagingDir,
            ProgressListener progress) throws IOException {
        File canonicalStage = stagingDir != null ? stagingDir.getCanonicalFile() : null;
        String canonicalStagePrefix = canonicalStage != null
                ? canonicalStage.getPath() + File.separator
                : null;

        Map<String, ManifestEntry> observedEntries = new LinkedHashMap<>();
        byte[] manifestBytes = null;
        long totalBytes = 0L;
        int entryCount = 0;
        byte[] buffer = new byte[IO_BUFFER_SIZE];

        try (ZipFile zip = new ZipFile(zipFile)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    throw new IOException("Bản sao lưu chứa mục thư mục: " + entry.getName());
                }
                String name = entry.getName();
                if (!isSafeArchiveEntryPath(name)) {
                    throw new IOException("Đường dẫn tệp không hợp lệ trong bản sao lưu: " + name);
                }

                if (MANIFEST_ENTRY.equals(name)) {
                    if (manifestBytes != null) {
                        throw new IOException("Bản sao lưu chứa trùng lặp backup_manifest.json");
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        manifestBytes = readBoundedBytes(in, MAX_MANIFEST_BYTES);
                    }
                    continue;
                }

                entryCount++;
                if (entryCount > MAX_ENTRY_COUNT) {
                    throw new IOException("Bản sao lưu vượt quá giới hạn số tệp (" + MAX_ENTRY_COUNT + ")");
                }
                if (observedEntries.containsKey(name)) {
                    throw new IOException("Bản sao lưu chứa tệp trùng lặp: " + name);
                }

                MessageDigest sha256 = newSha256();
                long entrySize = 0L;

                File canonicalTarget = null;
                if (canonicalStage != null) {
                    File target = new File(canonicalStage, name);
                    canonicalTarget = target.getCanonicalFile();
                    if (!canonicalTarget.getPath().startsWith(canonicalStagePrefix)) {
                        throw new IOException("Phát hiện vượt thư mục staging (Zip Slip): " + name);
                    }
                    ensureDir(canonicalTarget.getParentFile());
                }

                FileOutputStream rawOut = canonicalTarget == null ? null
                        : new FileOutputStream(canonicalTarget);
                try (InputStream in = zip.getInputStream(entry);
                     OutputStream fileOut = rawOut == null ? null
                             : new BufferedOutputStream(rawOut, IO_BUFFER_SIZE)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (entrySize > (MAX_SINGLE_ENTRY_BYTES - read)) {
                            throw new IOException("Tệp vượt quá giới hạn kích thước: " + name);
                        }
                        if (totalBytes > (MAX_TOTAL_UNCOMPRESSED_BYTES - entrySize - read)) {
                            throw new IOException("Tổng dung lượng giải nén vượt giới hạn "
                                    + MAX_TOTAL_UNCOMPRESSED_GIB + " GiB");
                        }
                        if (fileOut != null) {
                            fileOut.write(buffer, 0, read);
                        }
                        sha256.update(buffer, 0, read);
                        entrySize += read;
                    }
                    if (fileOut != null) {
                        fileOut.flush();
                        // Durability parity with the restore plan/markers:
                        // without this, a power loss right after a
                        // "successful" restore can leave torn payload
                        // files that recovery treats as committed.
                        if (rawOut != null) {
                            rawOut.getFD().sync();
                        }
                    }
                }

                totalBytes += entrySize;
                observedEntries.put(name, new ManifestEntry(name, entrySize, toHex(sha256.digest())));

                if (progress != null && (entryCount == 1 || entryCount % 25 == 0)) {
                    progress.onProgress(stagingDir == null ? "verify" : "extract", entryCount, 0, totalBytes);
                }
            }
        }

        if (manifestBytes == null) {
            throw new IOException("Tệp này không phải bản sao lưu Ant Container (thiếu backup_manifest.json)");
        }
        BackupManifest manifest = parseManifest(manifestBytes);

        if (manifest.entriesByPath.size() != observedEntries.size()) {
            throw new IOException("Số tệp không khớp manifest (" + observedEntries.size()
                    + " != " + manifest.entriesByPath.size() + ")");
        }
        long verifiedTotal = 0L;
        for (ManifestEntry expected : manifest.entriesByPath.values()) {
            ManifestEntry actual = observedEntries.get(expected.path);
            if (actual == null) {
                throw new IOException("Thiếu tệp trong bản sao lưu: " + expected.path);
            }
            if (actual.size != expected.size) {
                throw new IOException("Sai kích thước tệp: " + expected.path);
            }
            if (!expected.sha256.equalsIgnoreCase(actual.sha256)) {
                throw new IOException("Sai checksum SHA-256 (tệp bị hỏng): " + expected.path);
            }
            verifiedTotal += actual.size;
        }
        if (verifiedTotal != manifest.totalUncompressedBytes) {
            throw new IOException("Tổng dung lượng không khớp manifest");
        }
        if (progress != null) {
            progress.onProgress(
                    stagingDir == null ? "verify" : "extract",
                    observedEntries.size(),
                    observedEntries.size(),
                    verifiedTotal);
        }
        return manifest;
    }

    private static final String[] RESTORE_ROOT_NAMES = {
            "host_prefs", "host_files", "bb_system", "bb_user", "bb_user_de", "bb_ext"
    };

    private static File[] restoreRoots(StorageLayout layout) {
        return new File[]{layout.hostPrefsDir, layout.hostFilesDir, layout.bbSystemDir(),
                layout.bbUserRootDir(), layout.bbUserDeRootDir(), layout.bbExtEmulatedRootDir()};
    }

    private static final class SwapRecord {
        final int root;
        final String name;
        final boolean original;
        final boolean replacement;

        SwapRecord(int root, String name, boolean original, boolean replacement) {
            this.root = root;
            this.name = name;
            this.original = original;
            this.replacement = replacement;
        }
    }

    private static void applyRestore(StorageLayout layout, BackupManifest manifest, File pending, File stage)
            throws IOException {
        File[] roots = restoreRoots(layout);
        String token = UUID.randomUUID().toString();
        List<SwapRecord> records = new ArrayList<>();
        for (int i = 0; i < (manifest.isFullBackup() ? roots.length : 1); i++) {
            File stagedRoot = new File(stage, RESTORE_ROOT_NAMES[i]);
            File liveRoot = roots[i];
            if (liveRoot == null) {
                if (stagedRoot.exists()) {
                    throw new IOException("Không truy cập được dữ liệu đích: " + RESTORE_ROOT_NAMES[i]);
                }
                continue;
            }
            Set<String> names = new TreeSet<>();
            for (File file : listDirectory(liveRoot)) {
                if (matchesLiveRestoreName(i, file.getName(), manifest.scope)
                        && !isSymlink(file) && (i < 3 ? file.isFile() : file.isDirectory())) {
                    names.add(file.getName());
                }
            }
            for (File file : listDirectory(stagedRoot)) {
                if (!matchesRestoreName(i, file.getName(), manifest.scope)
                        || !(i < 3 ? file.isFile() : file.isDirectory())) {
                    throw new IOException("Sai loại dữ liệu trong vùng khôi phục: " + file.getName());
                }
                names.add(file.getName());
            }
            for (String name : names) {
                File live = new File(liveRoot, name);
                boolean exists = existsNoFollow(live);
                if (exists && (isSymlink(live) || !(i < 3 ? live.isFile() : live.isDirectory()))) {
                    throw new IOException("Dữ liệu đích xung đột: " + live);
                }
                records.add(new SwapRecord(i, name, exists, new File(stagedRoot, name).exists()));
            }
        }

        writeRestorePlan(pending, token, records);
        for (SwapRecord record : records) {
            File scratch = restoreScratch(roots[record.root], token);
            if (record.original) {
                ensureDir(new File(scratch, "original"));
            }
            if (record.replacement) {
                File prepared = new File(new File(scratch, "replacement"), record.name);
                ensureDir(prepared.getParentFile());
                File source = new File(new File(stage, RESTORE_ROOT_NAMES[record.root]), record.name);
                if (!source.renameTo(prepared)) {
                    copyRecursively(source, prepared);
                }
            }
        }

        writeMarker(pending, "applying");
        for (SwapRecord record : records) {
            File root = roots[record.root];
            File scratch = restoreScratch(root, token);
            File live = new File(root, record.name);
            if (existsNoFollow(live) != record.original) {
                throw new IOException("Dữ liệu đích thay đổi trong lúc khôi phục: " + live);
            }
            if (record.original) {
                atomicMove(live, new File(new File(scratch, "original"), record.name));
            }
            if (record.replacement) {
                atomicMove(new File(new File(scratch, "replacement"), record.name), live);
            }
        }
        writeMarker(pending, "committed");
    }

    static synchronized void recoverPendingRestoreAtStartup(StorageLayout layout, boolean mainProcess) throws IOException {
        File pending = new File(layout.workRoot, "restore_pending");
        if (!pending.isDirectory() || (!mainProcess && !new File(pending, "quiescing").isFile())) {
            return;
        }
        try (FileChannel channel = openRestoreLock(layout); FileLock ignored = channel.lock()) {
            recoverPendingRestore(layout);
        }
    }

    private static FileChannel openRestoreLock(StorageLayout layout) throws IOException {
        return FileChannel.open(new File(layout.workRoot, "restore.lock").toPath(),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }

    private static void recoverPendingRestore(StorageLayout layout) throws IOException {
        File pending = new File(layout.workRoot, "restore_pending");
        if (!pending.exists()) {
            return;
        }
        File planFile = new File(pending, "plan.json");
        if (!planFile.isFile()) {
            deleteTree(pending);
            return;
        }

        File[] roots = restoreRoots(layout);
        List<SwapRecord> records = new ArrayList<>();
        String token;
        try {
            JSONObject plan = new JSONObject(new String(Files.readAllBytes(planFile.toPath()), StandardCharsets.UTF_8));
            token = plan.getString("token");
            if (!token.matches("[0-9a-f-]{36}")) {
                throw new IOException("Mã khôi phục tạm không hợp lệ");
            }
            JSONArray entries = plan.getJSONArray("entries");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.getJSONObject(i);
                int root = entry.getInt("root");
                String name = entry.getString("name");
                if (root < 0 || root >= roots.length || !matchesLiveRestoreName(root, name, SCOPE_FULL)) {
                    throw new IOException("Đường dẫn nhật ký khôi phục không hợp lệ");
                }
                if (roots[root] == null) {
                    throw new IOException("Chưa truy cập được bộ nhớ cần hoàn nguyên");
                }
                records.add(new SwapRecord(root, name, entry.getBoolean("original"), entry.getBoolean("replacement")));
            }
        } catch (JSONException error) {
            throw new IOException("Không đọc được nhật ký khôi phục", error);
        }

        if (new File(pending, "applying").isFile() && !new File(pending, "committed").isFile()
                && !new File(pending, "rolled_back").isFile()) {
            IOException failure = null;
            for (int i = records.size() - 1; i >= 0; i--) {
                SwapRecord record = records.get(i);
                File root = roots[record.root];
                File scratch = restoreScratch(root, token);
                File original = new File(new File(scratch, "original"), record.name);
                File live = new File(root, record.name);
                try {
                    if (existsNoFollow(original)) {
                        deleteTree(live);
                        atomicMove(original, live);
                    } else if (!record.original && record.replacement
                            && !existsNoFollow(new File(new File(scratch, "replacement"), record.name))) {
                        deleteTree(live);
                    }
                } catch (IOException error) {
                    if (failure == null) {
                        failure = error;
                    } else {
                        failure.addSuppressed(error);
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
            writeMarker(pending, "rolled_back");
        }

        Set<Integer> touchedRoots = new TreeSet<>();
        for (SwapRecord record : records) {
            touchedRoots.add(record.root);
        }
        for (int index : touchedRoots) {
            deleteTree(restoreScratch(roots[index], token));
        }
        // Remove the plan only after all sibling paths have been cleaned. Keep the phase
        // markers until then so a crash during cleanup cannot turn a commit into a rollback.
        Files.delete(planFile.toPath());
        deleteTree(pending);
    }

    private static boolean matchesRestoreName(int root, String name, String scope) {
        switch (root) {
            case 0: return isBackupableHostPrefForScope(name, scope);
            case 1: return isBackupableHostMarkerFile(name);
            case 2: return isAllowedBlackBoxSystemFile(name);
            default: return isValidRegionDirName(name);
        }
    }

    private static boolean matchesLiveRestoreName(int root, String name, String scope) {
        if ((root == 0 || root == 2) && (name.endsWith(".bak") || name.endsWith(".new"))) {
            name = name.substring(0, name.length() - 4);
        }
        return matchesRestoreName(root, name, scope);
    }

    private static File restoreScratch(File root, String token) {
        return new File(root, ".ant-restore-" + token);
    }

    private static void writeRestorePlan(File pending, String token, List<SwapRecord> records) throws IOException {
        JSONArray entries = new JSONArray();
        try {
            for (SwapRecord record : records) {
                entries.put(new JSONObject().put("root", record.root).put("name", record.name)
                        .put("original", record.original).put("replacement", record.replacement));
            }
            JSONObject plan = new JSONObject().put("token", token).put("entries", entries);
            File temp = new File(pending, "plan.tmp");
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(plan.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            atomicMove(temp, new File(pending, "plan.json"));
        } catch (JSONException error) {
            throw new IOException("Không ghi được nhật ký khôi phục", error);
        }
    }

    private static void writeMarker(File pending, String name) throws IOException {
        File marker = new File(pending, name);
        if (marker.isFile()) {
            return;
        }
        File temp = new File(pending, name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.getFD().sync();
        }
        atomicMove(temp, marker);
    }

    private static void atomicMove(File source, File target) throws IOException {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
    }

    private static boolean existsNoFollow(File file) throws IOException {
        if (Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        if (Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        throw new IOException("Không kiểm tra được dữ liệu: " + file);
    }

    private static File[] listDirectory(File dir) throws IOException {
        if (!existsNoFollow(dir)) {
            return new File[0];
        }
        File[] children = dir.listFiles();
        if (children == null || isSymlink(dir)) {
            throw new IOException("Không đọc được thư mục: " + dir);
        }
        return children;
    }

    private static void deleteTree(File file) throws IOException {
        if (!existsNoFollow(file)) {
            return;
        }
        if (file.isDirectory() && !isSymlink(file)) {
            for (File child : listDirectory(file)) {
                deleteTree(child);
            }
        }
        Files.delete(file.toPath());
    }

    private static List<SourceItem> collectExportItems(StorageLayout layout, String scope) throws IOException {
        List<SourceItem> items = new ArrayList<>();

        collectFlatExportItems(layout.hostPrefsDir, PREFIX_HOST_PREFS, 0, scope, items);

        if (SCOPE_FULL.equals(scope)) {
            collectFlatExportItems(layout.hostFilesDir, PREFIX_HOST_FILES, 1, scope, items);
            collectFlatExportItems(layout.bbSystemDir(), PREFIX_BB_SYSTEM, 2, scope, items);
            collectVirtualRegionTree(layout.bbUserRootDir(), PREFIX_BB_USER, items);
            collectVirtualRegionTree(layout.bbUserDeRootDir(), PREFIX_BB_USER_DE, items);
            collectVirtualRegionTree(layout.bbExtEmulatedRootDir(), PREFIX_BB_EXT, items);
        }

        return items;
    }

    private static void collectFlatExportItems(File dir, String prefix, int root, String scope,
                                               List<SourceItem> items) throws IOException {
        if (dir == null) {
            return;
        }
        File[] files = listDirectory(dir);
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File file : files) {
            String name = file.getName();
            if (matchesRestoreName(root, name, scope)) {
                if (!file.isFile() || isSymlink(file)) {
                    throw new IOException("Không đọc được tệp sao lưu: " + prefix + name);
                }
                items.add(new SourceItem(prefix + name, file));
            } else if (matchesLiveRestoreName(root, name, scope)) {
                throw new IOException("Dữ liệu đang ghi dở hoặc cần phục hồi trước khi sao lưu: " + prefix + name);
            }
        }
    }

    private static void collectVirtualRegionTree(File rootDir, String archivePrefix, List<SourceItem> out) throws IOException {
        if (rootDir == null) {
            return;
        }
        File[] regionDirs = listDirectory(rootDir);
        Arrays.sort(regionDirs, Comparator.comparing(File::getName));
        for (File regionDir : regionDirs) {
            if (!regionDir.isDirectory() || isSymlink(regionDir) || !isValidRegionDirName(regionDir.getName())) {
                continue;
            }
            String regionPrefix = archivePrefix + regionDir.getName() + "/";
            collectVirtualSubtree(regionDir, "", regionPrefix, out);
        }
    }

    private static void collectVirtualSubtree(
            File currentDir,
            String relativeWithinRegion,
            String regionArchivePrefix,
            List<SourceItem> out) throws IOException {
        File[] children = listDirectory(currentDir);
        Arrays.sort(children, Comparator.comparing(File::getName));
        for (File child : children) {
            if (isSymlink(child)) {
                continue;
            }
            String name = child.getName();
            if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
                continue;
            }
            String rel = relativeWithinRegion.isEmpty() ? name : (relativeWithinRegion + "/" + name);
            if (child.isDirectory()) {
                if (shouldSkipVirtualRelativePath(rel, true)) {
                    continue;
                }
                collectVirtualSubtree(child, rel, regionArchivePrefix, out);
            } else if (child.isFile()) {
                if (shouldSkipVirtualRelativePath(rel, false)) {
                    continue;
                }
                String fullArchivePath = regionArchivePrefix + rel;
                if (!isSafeArchiveEntryPath(fullArchivePath)) {
                    throw new IOException("Không sao lưu được đường dẫn: " + fullArchivePath);
                }
                out.add(new SourceItem(fullArchivePath, child));
            }
        }
    }

    private static byte[] serializeManifest(
            ExportMetadata metadata,
            List<ManifestEntry> entries,
            long totalUncompressedBytes) throws IOException {
        try {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT_NAME);
            root.put("version", FORMAT_VERSION);
            root.put("scope", metadata.scope);
            root.put("createdAtMs", metadata.createdAtMs);
            root.put("appVersion", metadata.appVersion);
            root.put("deviceModel", metadata.deviceModel);
            root.put("androidSdk", metadata.androidSdk);
            root.put("gamePackage", metadata.gamePackage);

            JSONArray regionArr = new JSONArray();
            for (Integer id : metadata.regionIds) {
                regionArr.put(id);
            }
            root.put("regionIds", regionArr);

            JSONObject namesObj = new JSONObject();
            for (Map.Entry<Integer, String> e : metadata.regionNames.entrySet()) {
                namesObj.put(String.valueOf(e.getKey()), e.getValue());
            }
            root.put("regionNames", namesObj);

            root.put("entryCount", entries.size());
            root.put("totalUncompressedBytes", totalUncompressedBytes);

            JSONArray entriesArr = new JSONArray();
            for (ManifestEntry e : entries) {
                JSONObject item = new JSONObject();
                item.put("path", e.path);
                item.put("size", e.size);
                item.put("sha256", e.sha256);
                entriesArr.put(item);
            }
            root.put("entries", entriesArr);
            return root.toString(2).getBytes(StandardCharsets.UTF_8);
        } catch (JSONException err) {
            throw new IOException("Không tạo được manifest sao lưu: " + err.getMessage(), err);
        }
    }

    private static BackupManifest parseManifest(byte[] rawBytes) throws IOException {
        try {
            String json = new String(rawBytes, StandardCharsets.UTF_8);
            JSONObject root = new JSONObject(json);
            String format = root.optString("format", "");
            if (!FORMAT_NAME.equals(format)) {
                throw new IOException("Định dạng sao lưu không khớp: " + format);
            }
            int version = root.optInt("version", -1);
            if (version != FORMAT_VERSION && version != LEGACY_FORMAT_VERSION) {
                throw new IOException("Phiên bản sao lưu không hỗ trợ: v" + version);
            }
            String scope = root.optString("scope", "");
            if (!SCOPE_FULL.equals(scope) && !SCOPE_CONFIG_ONLY.equals(scope)) {
                throw new IOException("Chế độ sao lưu không hợp lệ: " + scope);
            }
            long createdAtMs = root.optLong("createdAtMs", 0L);
            String appVersion = root.optString("appVersion", "");
            String deviceModel = root.optString("deviceModel", "");
            int androidSdk = root.optInt("androidSdk", 0);
            String gamePackage = root.optString("gamePackage", "");

            List<Integer> regionIds = new ArrayList<>();
            JSONArray rArr = root.optJSONArray("regionIds");
            if (rArr != null) {
                TreeSet<Integer> sorted = new TreeSet<>();
                for (int i = 0; i < rArr.length(); i++) {
                    int id = rArr.optInt(i, -1);
                    if (id > 0) sorted.add(id);
                }
                regionIds.addAll(sorted);
            }

            Map<Integer, String> regionNames = new TreeMap<>();
            JSONObject namesObj = root.optJSONObject("regionNames");
            if (namesObj != null) {
                JSONArray keys = namesObj.names();
                if (keys != null) {
                    for (int i = 0; i < keys.length(); i++) {
                        String k = keys.optString(i, "");
                        if (isValidRegionDirName(k)) {
                            regionNames.put(Integer.parseInt(k), namesObj.optString(k, ""));
                        }
                    }
                }
            }

            int declaredCount = root.optInt("entryCount", -1);
            long declaredBytes = root.optLong("totalUncompressedBytes", -1L);
            JSONArray entriesArr = root.optJSONArray("entries");
            if (declaredBytes < 0L || declaredBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                throw new IOException("Manifest khai báo tổng dung lượng " + declaredBytes
                        + " byte, vượt giới hạn " + MAX_TOTAL_UNCOMPRESSED_GIB + " GiB");
            }
            if (entriesArr == null || declaredCount < 0 || declaredCount > MAX_ENTRY_COUNT
                    || declaredCount != entriesArr.length()) {
                throw new IOException("Manifest sao lưu không hợp lệ hoặc vượt giới hạn");
            }

            Map<String, ManifestEntry> entriesByPath = new LinkedHashMap<>(entriesArr.length());
            long sumSize = 0L;
            for (int i = 0; i < entriesArr.length(); i++) {
                JSONObject item = entriesArr.getJSONObject(i);
                String path = item.optString("path", "");
                long size = item.optLong("size", -1L);
                String sha256 = item.optString("sha256", "");
                if (!isSafeArchiveEntryPath(path) || MANIFEST_ENTRY.equals(path)) {
                    throw new IOException("Manifest chứa đường dẫn không hợp lệ: " + path);
                }
                if (SCOPE_CONFIG_ONLY.equals(scope)
                        && (!path.startsWith(PREFIX_HOST_PREFS)
                        || !isBackupableHostPrefForScope(path.substring(PREFIX_HOST_PREFS.length()), scope))) {
                    throw new IOException("Bản sao lưu cấu hình nhẹ chứa tệp ngoài phạm vi: " + path);
                }
                if (size < 0L || size > MAX_SINGLE_ENTRY_BYTES || size > (MAX_TOTAL_UNCOMPRESSED_BYTES - sumSize)) {
                    throw new IOException("Manifest chứa kích thước tệp không hợp lệ: " + path);
                }
                if (!sha256.matches("(?i)[0-9a-f]{64}")) {
                    throw new IOException("Manifest thiếu checksum SHA-256 hợp lệ: " + path);
                }
                if (entriesByPath.containsKey(path)) {
                    throw new IOException("Manifest chứa đường dẫn trùng lặp: " + path);
                }
                sumSize += size;
                entriesByPath.put(path, new ManifestEntry(path, size, sha256.toLowerCase(Locale.US)));
            }
            if (sumSize != declaredBytes) {
                throw new IOException("Tổng kích thước manifest không nhất quán");
            }

            return new BackupManifest(
                    version,
                    scope,
                    createdAtMs,
                    appVersion,
                    deviceModel,
                    androidSdk,
                    gamePackage,
                    regionIds,
                    regionNames,
                    declaredCount,
                    declaredBytes,
                    entriesByPath);
        } catch (JSONException err) {
            throw new IOException("Lỗi đọc manifest sao lưu: " + err.getMessage(), err);
        }
    }

    private static byte[] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            if (total > maxBytes - read) {
                throw new IOException("backup_manifest.json vượt quá kích thước cho phép");
            }
            out.write(buf, 0, read);
            total += read;
        }
        return out.toByteArray();
    }

    private static void copyRecursively(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            ensureDir(dst);
            for (File child : listDirectory(src)) {
                copyRecursively(child, new File(dst, child.getName()));
            }
            return;
        }
        File parent = dst.getParentFile();
        if (parent != null) {
            ensureDir(parent);
        }
        byte[] buf = new byte[IO_BUFFER_SIZE];
        try (InputStream in = new BufferedInputStream(new FileInputStream(src), IO_BUFFER_SIZE);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), IO_BUFFER_SIZE)) {
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            out.flush();
        }
    }

    private static void ensureDir(File dir) throws IOException {
        if ((!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) || isSymlink(dir)) {
            throw new IOException("Không tạo được thư mục: " + dir.getAbsolutePath());
        }
    }

    private static boolean isSymlink(File file) {
        if (file == null) return false;
        try {
            Path p = file.toPath();
            return Files.isSymbolicLink(p);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static MessageDigest newSha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException err) {
            throw new IOException("SHA-256 unavailable", err);
        }
    }

    private static String toHex(byte[] digest) {
        char[] hex = new char[digest.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < digest.length; i++) {
            int v = digest[i] & 0xFF;
            hex[i * 2] = digits[v >>> 4];
            hex[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(hex);
    }
}
