package vn.antcontainer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DiagnosticsExportTest {

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void validatesSafeTxtExportFileNames() {
        assertTrue(DiagnosticsLogProvider.isSafeExportFileName("ant_container_log_20261129_065500.txt"));
        assertTrue(DiagnosticsLogProvider.isSafeExportFileName("log-1.txt"));

        assertFalse(DiagnosticsLogProvider.isSafeExportFileName(null));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName(""));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName("../secret.txt"));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName("a/b.txt"));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName("a\\b.txt"));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName(".hidden.txt"));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName("ant..log.txt"));
        assertFalse(DiagnosticsLogProvider.isSafeExportFileName("payload.apk"));
    }

    @Test
    public void extractsOnlyScopedSharedLogsPathSegments() {
        assertEquals(
                "ant_container_log_20261129_065500.txt",
                DiagnosticsLogProvider.extractFileNameFromPathSegments(
                        Arrays.asList("shared_logs", "ant_container_log_20261129_065500.txt")));

        assertNull(DiagnosticsLogProvider.extractFileNameFromPathSegments(null));
        assertNull(DiagnosticsLogProvider.extractFileNameFromPathSegments(Collections.singletonList("shared_logs")));
        assertNull(DiagnosticsLogProvider.extractFileNameFromPathSegments(
                Arrays.asList("other_dir", "ant_container_log_20261129_065500.txt")));
        assertNull(DiagnosticsLogProvider.extractFileNameFromPathSegments(
                Arrays.asList("shared_logs", "../prefs.xml")));
        assertNull(DiagnosticsLogProvider.extractFileNameFromPathSegments(
                Arrays.asList("shared_logs", "sub", "ant_container_log_20261129_065500.txt")));
    }

    @Test
    public void writesAndPrunesSharedLogsStrictlyInsideCacheDir() throws Exception {
        File cacheDir = tempFolder.newFolder("cache");
        for (int i = 1; i <= 7; i++) {
            String name = "ant_container_log_20261129_00000" + i + ".txt";
            File written = DiagnosticsLogProvider.writeSharedLogFile(
                    cacheDir, name, ("report-" + i).getBytes(StandardCharsets.UTF_8));
            // Give monotonic timestamps so pruning keeps the newest entries deterministically.
            assertTrue(written.setLastModified(1_700_000_000_000L + (i * 1_000L)));
            assertEquals("report-" + i,
                    new String(Files.readAllBytes(written.toPath()), StandardCharsets.UTF_8));
        }

        File sharedDir = new File(cacheDir, DiagnosticsLogProvider.SHARED_LOGS_DIR);
        File[] remaining = sharedDir.listFiles();
        assertNotNull(remaining);
        assertEquals(5, remaining.length);

        File latest = DiagnosticsLogProvider.resolveSharedLogFile(
                cacheDir, "ant_container_log_20261129_000007.txt");
        assertTrue(latest.isFile());
        assertEquals("report-7",
                new String(Files.readAllBytes(latest.toPath()), StandardCharsets.UTF_8));

        try {
            DiagnosticsLogProvider.resolveSharedLogFile(cacheDir, "../escape.txt");
            fail("Expected SecurityException for path traversal");
        } catch (SecurityException expected) {
            // Expected
        }
    }
}
