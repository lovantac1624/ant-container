package top.niunaijun.blackbox.core.system;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ProcessFingerprintTest {

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static String buildProcStat(int pid, String comm, long startTimeTicks) {
        // After "(comm) ", field[0] is state ('S'), ..., field[19] is starttime.
        StringBuilder sb = new StringBuilder();
        sb.append(pid).append(" (").append(comm).append(") S");
        for (int i = 1; i < 19; i++) {
            sb.append(" 0");
        }
        sb.append(' ').append(startTimeTicks).append(" 0 0\n");
        return sb.toString();
    }

    @Test
    public void parseValidProcStatWithSpacesAndParensInComm() {
        String stat = buildProcStat(4321, "ant:game (worker 1)", 987654L);
        String status = "Name:\tant\nState:\tS (sleeping)\nUid:\t10245\t10245\t10245\t10245\n";

        ProcessFingerprint fp = ProcessFingerprint.parse(4321, stat, status);
        assertNotNull(fp);
        assertEquals(4321, fp.pid);
        assertEquals(10245, fp.uid);
        assertEquals(987654L, fp.started);
    }

    @Test
    public void parseRejectsPidMismatchAndNonPositiveStartTicks() {
        String status = "Uid:\t10245\t10245\t10245\t10245\n";
        assertNull(ProcessFingerprint.parse(4321, buildProcStat(9999, "proc", 100L), status));
        assertNull(ProcessFingerprint.parse(4321, buildProcStat(4321, "proc", 0L), status));
        assertNull(ProcessFingerprint.parse(4321, buildProcStat(4321, "proc", -5L), status));
        assertNull(ProcessFingerprint.parse(4321, "malformed", status));
    }

    @Test
    public void readFromProcDirectoryAndSameComparison() throws Exception {
        File procRoot = tempFolder.newFolder("proc");
        File pidDir = new File(procRoot, "777");
        assertTrue(pidDir.mkdirs());
        Files.write(
                new File(pidDir, "stat").toPath(),
                buildProcStat(777, "com.global.antgameru", 551122L).getBytes(StandardCharsets.UTF_8));
        Files.write(
                new File(pidDir, "status").toPath(),
                "Uid:\t10300\t10300\t10300\t10300\n".getBytes(StandardCharsets.UTF_8));

        ProcessFingerprint fp = ProcessFingerprint.read(procRoot, 777);
        assertNotNull(fp);
        assertTrue(fp.same(new ProcessFingerprint(777, 10300, 551122L)));
        assertFalse(fp.same(new ProcessFingerprint(777, 10300, 551123L)));
        assertFalse(fp.same(new ProcessFingerprint(778, 10300, 551122L)));
        assertFalse(fp.same(null));
        assertNull(ProcessFingerprint.read(procRoot, -1));
        assertNull(ProcessFingerprint.read(procRoot, 888));
    }
}
