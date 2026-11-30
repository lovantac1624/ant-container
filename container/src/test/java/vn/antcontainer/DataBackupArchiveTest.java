package vn.antcontainer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DataBackupArchiveTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private DataBackupArchive.StorageLayout createLayout(String name) throws IOException {
        File root = tmp.newFolder(name);
        return new DataBackupArchive.StorageLayout(
                new File(root, "shared_prefs"),
                new File(root, "files"),
                new File(root, "blackbox"),
                new File(root, "ext_blackbox"),
                new File(root, "backup_work"));
    }

    private static void writeText(File file, String text) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot mkdirs " + parent);
        }
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String readText(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void fullBackupAndRestorePreservesAccountsRegionsAndSkipsBloatAndSharedAssets() throws Exception {
        DataBackupArchive.StorageLayout src = createLayout("src_full");

        // Host prefs & markers (backupable + non-backupable)
        writeText(new File(src.hostPrefsDir, "regions_v1.xml"), "<map><string name='game'>com.global.antgameru</string></map>");
        writeText(new File(src.hostPrefsDir, "xepgach_exact_cell_memory_v1.xml"), "<map><string name='k'>v1</string></map>");
        writeText(new File(src.hostPrefsDir, "autoclick_region_33.xml"), "<map><int name='n' value='3'/></map>");
        writeText(new File(src.hostPrefsDir, "unrelated_host.xml"), "do-not-export");
        writeText(new File(src.hostFilesDir, "keep_alive_disabled"), "");
        writeText(new File(src.hostFilesDir, "region_fullscreen_33"), "");
        writeText(new File(src.hostFilesDir, "adb/adbkey"), "device-only-key");
        writeText(new File(src.hostFilesDir, "ant-launch-logs/controller.log"), "disposable-log");

        // BlackBox system (user.conf + accounts.conf MUST export; uid.conf MUST NOT)
        writeText(new File(src.bbSystemDir(), "user.conf"), "USER_CONF_33");
        writeText(new File(src.bbSystemDir(), "accounts.conf"), "ACCOUNTS_CONF_33");
        writeText(new File(src.bbSystemDir(), "uid.conf"), "SRC_UID_CONF");
        writeText(new File(src.bbSystemDir(), "shared-user.conf"), "SRC_SHARED_UID");

        // BlackBox region 33 data + caches that must be excluded
        writeText(new File(src.bbUserRootDir(), "33/com.global.antgameru/shared_prefs/ant_container_identity.xml"), "id=aabbccdd11223344");
        writeText(new File(src.bbUserRootDir(), "33/com.global.antgameru/shared_prefs/RIVERSDK_LOGIN_SP_STORAGE.xml"), "tok=ok");
        writeText(new File(src.bbUserRootDir(), "33/com.global.antgameru/cache/junk.bin"), "cache-skip");
        writeText(new File(src.bbUserRootDir(), "33/com.google.android.gms/databases/auth.db"), "GMS_AUTH_DB");
        writeText(new File(src.bbUserRootDir(), "33/com.google.android.gms/files/fonts/Noto.ttf"), "FONT_SKIP");
        writeText(new File(src.bbUserRootDir(), "33/com.google.android.gms/app_webview_33_gms/cookies"), "WEBVIEW_SKIP");
        assertTrue(DataBackupArchive.shouldSkipVirtualRelativePath("com.google.android.gms/app_webview_33:gms/cookies", false));
        writeText(new File(src.bbUserRootDir(), "33/com.global.antgameru/no_backup/.webview_33:com.global.antgameru:com.global.antgameru/BrowserMetrics-spare.pma"), "PMA_SKIP");
        writeText(new File(src.bbUserDeRootDir(), "33/com.google.android.gms/files/locale_patches/locale_split-1-vi.apk"), "LOCALE_SKIP");
        assertTrue(DataBackupArchive.shouldSkipVirtualRelativePath(
                "com.global.antgameru/no_backup/.webview_33:x/BrowserMetrics-spare.pma", false));
        assertTrue(DataBackupArchive.shouldSkipVirtualRelativePath(
                "com.google.android.gms/files/locale_patches/locale_split-1-vi.apk", false));
        assertFalse(DataBackupArchive.shouldSkipVirtualRelativePath(
                "com.global.antgameru/databases/game.db", false));
        writeText(new File(src.bbUserDeRootDir(), "33/com.google.android.gms/files/state.bin"), "DE_STATE");
        writeText(new File(src.bbUserDeRootDir(), "33/com.google.android.gms/app_chimera/big.apk"), "CHIMERA_SKIP");

        // External region 33 data + river_logs + shared bundles (must NEVER be exported)
        writeText(new File(src.bbExtEmulatedRootDir(), "33/Android/data/com.global.antgameru/files/local/LastGameVersion.bin"), "VER_199");
        writeText(new File(src.bbExtEmulatedRootDir(), "33/Android/data/com.global.antgameru/files/river_logs/big.log"), "LOG_SKIP");
        writeText(new File(src.bbExtEmulatedRootDir(), "shared/Android/data/com.global.antgameru/files/ABAsset/abc.assetbundles"), "SHARED_SRC");

        File zipFile = new File(tmp.getRoot(), "full_backup.zip");
        Map<Integer, String> names = new LinkedHashMap<>();
        names.put(33, "ACC 33");
        DataBackupArchive.ExportMetadata meta = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_FULL,
                1795962000000L,
                "0.120-test",
                "samsung SM-G990W",
                33,
                "com.global.antgameru",
                Collections.singletonList(33),
                names);

        DataBackupArchive.ExportResult exported;
        try (FileOutputStream fos = new FileOutputStream(zipFile)) {
            exported = DataBackupArchive.exportToStream(src, meta, fos, null);
        }
        assertEquals(DataBackupArchive.SCOPE_FULL, exported.scope);
        assertEquals(1, exported.regionCount);

        DataBackupArchive.BackupManifest manifest = DataBackupArchive.inspectAndVerifyArchive(zipFile, null);
        assertEquals(DataBackupArchive.FORMAT_VERSION, manifest.version);
        assertTrue(manifest.isFullBackup());
        assertTrue(manifest.entriesByPath.containsKey("host_prefs/regions_v1.xml"));
        assertTrue(manifest.entriesByPath.containsKey("host_prefs/xepgach_exact_cell_memory_v1.xml"));
        assertTrue(manifest.entriesByPath.containsKey("host_files/keep_alive_disabled"));
        assertTrue(manifest.entriesByPath.containsKey("bb_system/accounts.conf"));
        assertTrue(manifest.entriesByPath.containsKey("bb_system/user.conf"));
        assertTrue(manifest.entriesByPath.containsKey("bb_user/33/com.global.antgameru/shared_prefs/ant_container_identity.xml"));
        assertTrue(manifest.entriesByPath.containsKey("bb_user/33/com.google.android.gms/databases/auth.db"));
        assertTrue(manifest.entriesByPath.containsKey("bb_user_de/33/com.google.android.gms/files/state.bin"));
        assertTrue(manifest.entriesByPath.containsKey("bb_ext/33/Android/data/com.global.antgameru/files/local/LastGameVersion.bin"));

        // Verify skipped items are absent
        assertFalse(manifest.entriesByPath.containsKey("host_prefs/unrelated_host.xml"));
        assertFalse(manifest.entriesByPath.containsKey("bb_system/uid.conf"));
        assertFalse(manifest.entriesByPath.containsKey("bb_system/shared-user.conf"));
        for (String p : manifest.entriesByPath.keySet()) {
            assertFalse("Cache should be skipped: " + p, p.contains("/cache/"));
            assertFalse("Chimera should be skipped: " + p, p.contains("app_chimera"));
            assertFalse("GMS fonts should be skipped: " + p, p.contains("/files/fonts/"));
            assertFalse("WebView cache should be skipped: " + p, p.contains("app_webview"));
            assertFalse("BrowserMetrics should be skipped: " + p, p.contains("BrowserMetrics"));
            assertFalse("GMS locale patches should be skipped: " + p, p.contains("locale_patches"));
            assertFalse("river_logs should be skipped: " + p, p.contains("river_logs"));
            assertFalse("shared assets must never be included: " + p, p.contains("/shared/"));
        }

        // Prepare destination layout with pre-existing host APK, uid.conf, shared assets, and stale region 99
        DataBackupArchive.StorageLayout dst = createLayout("dst_full");
        writeText(new File(dst.bbSystemDir(), "uid.conf"), "DST_KEEP_UID");
        writeText(new File(dst.bbSystemDir(), "accounts.conf"), "OLD_DST_ACCOUNTS");
        writeText(new File(dst.virtualRoot, "data/app/com.global.antgameru/base.apk"), "DST_BASE_APK");
        writeText(new File(dst.bbUserRootDir(), "99/com.global.antgameru/files/old.dat"), "STALE_99");
        writeText(new File(dst.bbExtEmulatedRootDir(), "shared/Android/data/com.global.antgameru/files/ABAsset/bundle.assetbundles"), "DST_SHARED_KEEP");

        DataBackupArchive.RestoreResult restored = DataBackupArchive.restoreFromArchive(zipFile, dst, null);
        assertEquals(exported.fileCount, restored.restoredFileCount);

        // Restored data matches byte-for-byte
        assertEquals("ACCOUNTS_CONF_33", readText(new File(dst.bbSystemDir(), "accounts.conf")));
        assertEquals("USER_CONF_33", readText(new File(dst.bbSystemDir(), "user.conf")));
        assertEquals("id=aabbccdd11223344", readText(new File(dst.bbUserRootDir(), "33/com.global.antgameru/shared_prefs/ant_container_identity.xml")));
        assertEquals("GMS_AUTH_DB", readText(new File(dst.bbUserRootDir(), "33/com.google.android.gms/databases/auth.db")));
        assertEquals("DE_STATE", readText(new File(dst.bbUserDeRootDir(), "33/com.google.android.gms/files/state.bin")));
        assertEquals("VER_199", readText(new File(dst.bbExtEmulatedRootDir(), "33/Android/data/com.global.antgameru/files/local/LastGameVersion.bin")));
        assertTrue(new File(dst.hostFilesDir, "keep_alive_disabled").isFile());

        // Stale region 99 replaced cleanly, while device-local uid.conf, data/app, and shared assets are untouched!
        assertFalse(new File(dst.bbUserRootDir(), "99").exists());
        assertEquals("DST_KEEP_UID", readText(new File(dst.bbSystemDir(), "uid.conf")));
        assertEquals("DST_BASE_APK", readText(new File(dst.virtualRoot, "data/app/com.global.antgameru/base.apk")));
        assertEquals("DST_SHARED_KEEP", readText(new File(dst.bbExtEmulatedRootDir(), "shared/Android/data/com.global.antgameru/files/ABAsset/bundle.assetbundles")));
    }

    @Test
    public void configOnlyBackupNeverTouchesTargetRegionsOrAccounts() throws Exception {
        DataBackupArchive.StorageLayout src = createLayout("src_cfg");
        writeText(new File(src.hostPrefsDir, "regions_v1.xml"), "SRC_REGIONS");
        writeText(new File(src.hostPrefsDir, "xepgach_exact_cell_memory_v1.xml"), "NEW_XEPGACH");
        writeText(new File(src.hostPrefsDir, "ant_autoclick_prefs.xml"), "NEW_AUTOCLICK");
        writeText(new File(src.bbSystemDir(), "accounts.conf"), "SRC_ACCOUNTS");

        File zipFile = new File(tmp.getRoot(), "cfg_backup.zip");
        DataBackupArchive.ExportMetadata meta = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_CONFIG_ONLY,
                1795962000000L,
                "0.120-test",
                "Xiaomi",
                34,
                "com.global.antgameru",
                Arrays.asList(1, 2),
                Collections.emptyMap());
        try (FileOutputStream fos = new FileOutputStream(zipFile)) {
            DataBackupArchive.exportToStream(src, meta, fos, null);
        }

        DataBackupArchive.BackupManifest manifest = DataBackupArchive.inspectAndVerifyArchive(zipFile, null);
        assertFalse(manifest.isFullBackup());
        assertEquals(2, manifest.entryCount);
        assertFalse(manifest.entriesByPath.containsKey("host_prefs/regions_v1.xml"));

        DataBackupArchive.StorageLayout dst = createLayout("dst_cfg");
        writeText(new File(dst.hostPrefsDir, "regions_v1.xml"), "DST_EXISTING_REGIONS");
        writeText(new File(dst.hostPrefsDir, "xepgach_exact_cell_memory_v1.xml"), "OLD_XEPGACH");
        writeText(new File(dst.bbSystemDir(), "accounts.conf"), "DST_EXISTING_ACCOUNTS");
        writeText(new File(dst.bbUserRootDir(), "5/com.global.antgameru/files/save.dat"), "DST_REGION_5");

        DataBackupArchive.restoreFromArchive(zipFile, dst, null);
        assertEquals("NEW_XEPGACH", readText(new File(dst.hostPrefsDir, "xepgach_exact_cell_memory_v1.xml")));
        assertEquals("NEW_AUTOCLICK", readText(new File(dst.hostPrefsDir, "ant_autoclick_prefs.xml")));
        assertEquals("DST_EXISTING_REGIONS", readText(new File(dst.hostPrefsDir, "regions_v1.xml")));
        assertEquals("DST_EXISTING_ACCOUNTS", readText(new File(dst.bbSystemDir(), "accounts.conf")));
        assertEquals("DST_REGION_5", readText(new File(dst.bbUserRootDir(), "5/com.global.antgameru/files/save.dat")));
    }

    @Test
    public void tamperedPayloadFailsSha256WithoutTouchingDestination() throws Exception {
        DataBackupArchive.StorageLayout src = createLayout("src_tamper");
        writeText(new File(src.hostPrefsDir, "xepgach_board_calibration.xml"), "ORIGINAL_CALIB");

        File originalZip = new File(tmp.getRoot(), "orig.zip");
        DataBackupArchive.ExportMetadata meta = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_CONFIG_ONLY, 1000L, "0.120", "dev", 33, "", Collections.emptyList(), Collections.emptyMap());
        try (FileOutputStream fos = new FileOutputStream(originalZip)) {
            DataBackupArchive.exportToStream(src, meta, fos, null);
        }

        // Re-pack zip with modified file bytes while keeping original backup_manifest.json (bad SHA-256)
        File tamperedZip = new File(tmp.getRoot(), "tampered.zip");
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(originalZip.toPath()));
             ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tamperedZip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                zos.putNextEntry(new ZipEntry(e.getName()));
                if ("host_prefs/xepgach_board_calibration.xml".equals(e.getName())) {
                    // Exact same 14-byte length as "ORIGINAL_CALIB" to specifically exercise SHA-256 mismatch
                    zos.write("TAMPERED_CALIB".getBytes(StandardCharsets.UTF_8));
                } else {
                    byte[] buf = new byte[4096];
                    int r;
                    while ((r = zis.read(buf)) != -1) zos.write(buf, 0, r);
                }
                zos.closeEntry();
                zis.closeEntry();
            }
        }

        DataBackupArchive.StorageLayout dst = createLayout("dst_tamper");
        writeText(new File(dst.hostPrefsDir, "xepgach_board_calibration.xml"), "KEEP_EXISTING");

        try {
            DataBackupArchive.restoreFromArchive(tamperedZip, dst, null);
            fail("Expected IOException for SHA-256 mismatch");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("SHA-256"));
        }
        assertEquals("KEEP_EXISTING", readText(new File(dst.hostPrefsDir, "xepgach_board_calibration.xml")));
    }

    @Test
    public void zipSlipAndDisallowedPathsAreRejected() throws Exception {
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("../evil.txt"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("host_prefs/../evil.xml"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("host_prefs/evil.xml"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("bb_system/uid.conf"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("bb_ext/shared/file.bin"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("bb_user/0/pkg/file"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("host_files/adbkey"));
        assertFalse(DataBackupArchive.isSafeArchiveEntryPath("host_prefs\\regions_v1.xml"));
        assertTrue(DataBackupArchive.isSafeArchiveEntryPath("backup_manifest.json"));
        assertTrue(DataBackupArchive.isSafeArchiveEntryPath("bb_user/33/com.global.antgameru/shared_prefs/a.xml"));

        File maliciousZip = new File(tmp.getRoot(), "zipslip.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(maliciousZip))) {
            zos.putNextEntry(new ZipEntry("../escaped.txt"));
            zos.write("boom".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        DataBackupArchive.StorageLayout dst = createLayout("dst_zipslip");
        try {
            DataBackupArchive.restoreFromArchive(maliciousZip, dst, null);
            fail("Expected Zip Slip IOException");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("không hợp lệ"));
        }
        assertFalse(new File(dst.workRoot.getParentFile(), "escaped.txt").exists());
    }

    @Test
    public void exportFailsWhenARequiredFileExceedsTheLimit() throws Exception {
        DataBackupArchive.StorageLayout src = createLayout("src_oversize");
        File save = new File(src.bbUserRootDir(), "33/com.example.game/files/save.db");
        writeText(save, "save");
        try (RandomAccessFile large = new RandomAccessFile(save, "rw")) {
            large.setLength(DataBackupArchive.MAX_SINGLE_ENTRY_BYTES + 1);
        }
        File zip = new File(tmp.getRoot(), "oversize.zip");
        DataBackupArchive.ExportMetadata metadata = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_FULL, System.currentTimeMillis(), "test", "test", 33,
                "com.example.game", Collections.singletonList(33), Collections.emptyMap());
        try (FileOutputStream out = new FileOutputStream(zip)) {
            DataBackupArchive.exportToStream(src, metadata, out, null);
            fail("Export reported success with a missing save");
        } catch (IOException error) {
            assertTrue(error.getMessage().contains("bb_user/33/com.example.game/files/save.db"));
        }
        try {
            DataBackupArchive.inspectAndVerifyArchive(zip, null);
            fail("Partial export passed verification");
        } catch (IOException expected) {
            // The failed export has no valid manifest.
        }
    }

    @Test
    public void exportsAndRestoresMoreThanOneGiB() throws Exception {
        DataBackupArchive.StorageLayout src = createLayout("src_large");
        String regionPath = "33/com.example.game/files/";
        File saves = new File(src.bbUserRootDir(), regionPath);
        assertTrue(saves.mkdirs());
        long segmentSize = 64L * 1024L * 1024L;
        for (int i = 0; i < 16; i++) {
            try (RandomAccessFile save = new RandomAccessFile(new File(saves, "save-" + i), "rw")) {
                save.setLength(segmentSize);
                save.seek(segmentSize - 1);
                save.write(i + 1);
            }
        }
        writeText(new File(saves, "tail"), "x");
        long expectedBytes = 1024L * 1024L * 1024L + 1;
        File zip = new File(tmp.getRoot(), "large.zip");
        DataBackupArchive.ExportMetadata metadata = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_FULL, System.currentTimeMillis(), "test", "test", 33,
                "com.example.game", Collections.singletonList(33), Collections.emptyMap());

        try (FileOutputStream out = new FileOutputStream(zip)) {
            assertEquals(expectedBytes, DataBackupArchive.exportToStream(src, metadata, out, null).uncompressedBytes);
        }
        assertEquals(expectedBytes, DataBackupArchive.inspectAndVerifyArchive(zip, null).totalUncompressedBytes);
        DataBackupArchive.StorageLayout dst = createLayout("dst_large");
        DataBackupArchive.RestoreResult restored = DataBackupArchive.restoreFromArchive(zip, dst, null);
        assertEquals(expectedBytes, restored.restoredBytes);
        assertEquals(17, restored.restoredFileCount);
        assertEquals("x", readText(new File(dst.bbUserRootDir(), regionPath + "tail")));
        try (RandomAccessFile save = new RandomAccessFile(
                new File(dst.bbUserRootDir(), regionPath + "save-15"), "r")) {
            assertEquals(segmentSize, save.length());
            save.seek(segmentSize - 1);
            assertEquals(16, save.read());
        }
    }

    @Test
    public void rejectsTotalOverThreeGiBBeforeWritingZip() throws Exception {
        DataBackupArchive.StorageLayout src = createLayout("src_over_total_limit");
        File saves = new File(src.bbUserRootDir(), "33/com.example.game/files");
        assertTrue(saves.mkdirs());
        for (int i = 0; i < 48; i++) {
            try (RandomAccessFile save = new RandomAccessFile(new File(saves, "save-" + i), "rw")) {
                save.setLength(64L * 1024L * 1024L);
            }
        }
        writeText(new File(saves, "tail"), "x");
        DataBackupArchive.ExportMetadata metadata = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_FULL, System.currentTimeMillis(), "test", "test", 33,
                "com.example.game", Collections.singletonList(33), Collections.emptyMap());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            DataBackupArchive.exportToStream(src, metadata, out, null);
            fail("Export accepted a backup over 3 GiB");
        } catch (IOException error) {
            assertTrue(error.getMessage().contains("3221225473"));
            assertTrue(error.getMessage().contains("3 GiB"));
        }
        assertEquals(0, out.size());
    }

    @Test
    public void restoresLegacyVersionOneArchives() throws Exception {
        DataBackupArchive.StorageLayout source = createLayout("source_v1");
        DataBackupArchive.StorageLayout target = createLayout("target_v1");
        writeText(new File(source.hostPrefsDir, "xepgach_probe.xml"), "legacy config");
        File current = new File(tmp.getRoot(), "backup_v2.zip");
        File legacy = new File(tmp.getRoot(), "backup_v1.zip");
        DataBackupArchive.ExportMetadata metadata = new DataBackupArchive.ExportMetadata(
                DataBackupArchive.SCOPE_CONFIG_ONLY, System.currentTimeMillis(), "test", "test", 33,
                "", Collections.emptyList(), Collections.emptyMap());
        try (FileOutputStream out = new FileOutputStream(current)) {
            DataBackupArchive.exportToStream(source, metadata, out, null);
        }
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(current));
             ZipOutputStream out = new ZipOutputStream(new FileOutputStream(legacy))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                byte[] bytes = in.readAllBytes();
                if (DataBackupArchive.MANIFEST_ENTRY.equals(entry.getName())) {
                    bytes = new JSONObject(new String(bytes, StandardCharsets.UTF_8))
                            .put("version", DataBackupArchive.LEGACY_FORMAT_VERSION)
                            .toString().getBytes(StandardCharsets.UTF_8);
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(bytes);
                out.closeEntry();
            }
        }

        DataBackupArchive.RestoreResult restored = DataBackupArchive.restoreFromArchive(legacy, target, null);

        assertEquals(DataBackupArchive.LEGACY_FORMAT_VERSION, restored.manifest.version);
        assertEquals("legacy config", readText(new File(target.hostPrefsDir, "xepgach_probe.xml")));
    }

    @Test
    public void startupRollsBackAnInterruptedApplyIncludingNewFiles() throws Exception {
        DataBackupArchive.StorageLayout dst = createLayout("dst_interrupted");
        File original = new File(dst.hostPrefsDir, "xepgach_probe.xml");
        File added = new File(dst.hostPrefsDir, "autoclick_probe.xml");
        writeText(original, "replacement");
        writeText(added, "new");
        File journal = new File(dst.workRoot, "restore_pending");
        String token = "0c12dd8f-8594-4581-a4bb-5ddb8b020f19";
        File scratch = new File(dst.hostPrefsDir, ".ant-restore-" + token);
        writeText(new File(scratch, "original/xepgach_probe.xml"), "original");
        writeText(new File(journal, "plan.json"), "{\"token\":\"" + token + "\",\"entries\":["
                + "{\"root\":0,\"name\":\"xepgach_probe.xml\",\"original\":true,\"replacement\":true},"
                + "{\"root\":0,\"name\":\"autoclick_probe.xml\",\"original\":false,\"replacement\":true}]}");
        writeText(new File(journal, "applying"), "");

        DataBackupArchive.recoverPendingRestoreAtStartup(dst, true);
        DataBackupArchive.recoverPendingRestoreAtStartup(dst, true);

        assertEquals("original", readText(original));
        assertFalse(added.exists());
        assertFalse(scratch.exists());
        assertFalse(journal.exists());
    }

    @Test
    public void startupKeepsCommittedDataWhenCleanupWasInterrupted() throws Exception {
        DataBackupArchive.StorageLayout dst = createLayout("dst_committed");
        File live = new File(dst.hostPrefsDir, "xepgach_probe.xml");
        writeText(live, "restored");
        File journal = new File(dst.workRoot, "restore_pending");
        String token = "0c12dd8f-8594-4581-a4bb-5ddb8b020f19";
        File scratch = new File(dst.hostPrefsDir, ".ant-restore-" + token);
        writeText(new File(scratch, "original/xepgach_probe.xml"), "original");
        writeText(new File(journal, "plan.json"), "{\"token\":\"" + token + "\",\"entries\":["
                + "{\"root\":0,\"name\":\"xepgach_probe.xml\",\"original\":true,\"replacement\":true}]}");
        writeText(new File(journal, "applying"), "");
        writeText(new File(journal, "committed"), "");

        DataBackupArchive.recoverPendingRestoreAtStartup(dst, true);

        assertEquals("restored", readText(live));
        assertFalse(scratch.exists());
        assertFalse(journal.exists());
    }

    @Test
    public void defaultFileNameAndSizeFormatting() {
        String full = DataBackupManager.defaultBackupFileName(DataBackupArchive.SCOPE_FULL, 1795962000000L);
        String cfg = DataBackupManager.defaultBackupFileName(DataBackupArchive.SCOPE_CONFIG_ONLY, 1795962000000L);
        assertTrue(full.startsWith("ant_container_backup_full_") && full.endsWith(".zip"));
        assertTrue(cfg.startsWith("ant_container_backup_config_") && cfg.endsWith(".zip"));
        assertEquals("512 B", DataBackupManager.formatByteSize(512L));
        assertEquals("2.0 KB", DataBackupManager.formatByteSize(2048L));
        assertEquals("1.50 MB", DataBackupManager.formatByteSize(1572864L));
    }
}
