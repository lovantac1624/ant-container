package vn.antcontainer.adb;

import org.junit.Test;

import java.nio.ByteBuffer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ShellVirtualDisplayProtocolTest {

    @Test
    public void buildsDirectAppProcessCommandAndRejectsInvalidInputs() {
        String cmd = ShellVirtualDisplayProtocol.buildLaunchCommand(
                "/data/app/~~abc/vn.antcontainer.experimental/base.apk",
                2, 720, 1600, 240, "deadbeef01234567", 12345);
        assertTrue(cmd.contains("id -u"));
        assertTrue(cmd.contains("exec su 2000 sh -c "));
        assertTrue(cmd.contains("exec su 2000 -c "));
        assertTrue(cmd.contains("exec sh -c "));
        assertTrue(cmd.contains("/data/app/~~abc/vn.antcontainer.experimental/base.apk"));
        assertTrue(cmd.contains("app_process /system/bin vn.antcontainer.adb.ShellVirtualDisplayDaemon 2 720 1600 240 deadbeef01234567 12345 2>&1"));
        assertFalse(cmd.endsWith("&"));

        // Verify native UID 2000 helper branch takes priority when helper path is supplied
        String helperPath = ShellVirtualDisplayProtocol.resolveHelperExecPath("/data/app/~~abc/lib/arm64/");
        assertEquals("/data/app/~~abc/lib/arm64/libant_shell_exec.so", helperPath);
        assertEquals("", ShellVirtualDisplayProtocol.resolveHelperExecPath("   "));
        String cmdWithHelper = ShellVirtualDisplayProtocol.buildLaunchCommand(
                "/data/app/~~abc/vn.antcontainer.experimental/base.apk",
                helperPath,
                2, 720, 1600, 240, "deadbeef01234567", 12345);
        assertTrue(cmdWithHelper.contains("if [ -x '/data/app/~~abc/lib/arm64/libant_shell_exec.so' ]; then exec '/data/app/~~abc/lib/arm64/libant_shell_exec.so' sh -c "));
        assertTrue(cmdWithHelper.contains("elif su 2000 sh -c "));

        // Empty wrapper input is rejected cleanly
        assertEquals("", ShellVirtualDisplayProtocol.wrapCommandForShellUid("   "));
        assertEquals("", ShellVirtualDisplayProtocol.wrapCommandForShellUid(null));

        // Reject invalid parameters cleanly
        assertEquals("", ShellVirtualDisplayProtocol.buildLaunchCommand("", 1, 720, 1600, 240, "tok", 1));
        assertEquals("", ShellVirtualDisplayProtocol.buildLaunchCommand("/a.apk", 0, 720, 1600, 240, "tok", 1));
        assertEquals("", ShellVirtualDisplayProtocol.buildLaunchCommand("/a.apk", 1, 16, 1600, 240, "tok", 1));
        assertEquals("", ShellVirtualDisplayProtocol.buildLaunchCommand("/a.apk", 1, 720, 1600, 240, "!!!", 1));

        // Verify shared multi-display daemon launch command
        String multiCmd = ShellVirtualDisplayProtocol.buildMultiLaunchCommand(
                "/data/app/~~abc/vn.antcontainer.experimental/base.apk",
                helperPath,
                "sharedtok_99",
                7777);
        assertTrue(multiCmd.contains("libant_shell_exec.so"));
        assertTrue(multiCmd.contains("app_process /system/bin vn.antcontainer.adb.ShellVirtualDisplayDaemon --multi sharedtok_99 7777 2>&1"));
        assertEquals("", ShellVirtualDisplayProtocol.buildMultiLaunchCommand("", helperPath, "tok", 1));
        assertEquals("", ShellVirtualDisplayProtocol.buildMultiLaunchCommand("/a.apk", helperPath, "!!!", 1));
    }

    @Test
    public void roundTripsReadyAndFailLinesAndSkipsArtWarnings() {
        String readyLine = ShellVirtualDisplayProtocol.formatReadyLine(
                "abc123", 41234, 22, 1, 2, "TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED", true, 24004);
        ShellVirtualDisplayProtocol.ReadyInfo parsed = ShellVirtualDisplayProtocol.parseReadyLine(readyLine);
        assertNotNull(parsed);
        assertTrue(parsed.ok);
        assertEquals("abc123", parsed.token);
        assertEquals(41234, parsed.daemonPort);
        assertEquals(22, parsed.displayId);
        assertEquals(1, parsed.groupId);
        assertEquals(2, parsed.state);
        assertEquals("TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED", parsed.combo);
        assertTrue(parsed.independent);
        assertEquals(24004, parsed.pid);

        String multiLine = "WARNING: linker: some rom warning\n"
                + "ART info line\n"
                + readyLine + "\n";
        ShellVirtualDisplayProtocol.ReadyInfo fromMulti = ShellVirtualDisplayProtocol.findReadyLine(multiLine);
        assertNotNull(fromMulti);
        assertTrue(fromMulti.ok);
        assertEquals(41234, fromMulti.daemonPort);
        assertEquals(22, fromMulti.displayId);

        String failLine = ShellVirtualDisplayProtocol.formatFailLine("abc123", "create failed on rom");
        ShellVirtualDisplayProtocol.ReadyInfo failed = ShellVirtualDisplayProtocol.findReadyLine("warn\n" + failLine);
        assertNotNull(failed);
        assertFalse(failed.ok);
        assertEquals("abc123", failed.token);
        assertEquals("create_failed_on_rom", failed.error);

        assertNull(ShellVirtualDisplayProtocol.parseReadyLine("GARBAGE line"));
        assertNull(ShellVirtualDisplayProtocol.parseReadyLine(null));
        assertNull(ShellVirtualDisplayProtocol.findReadyLine("just warnings\nno ready line"));
    }

    @Test
    public void packsContiguousAndPaddedRgbaPlanesCorrectly() {
        int w = 64;
        int h = 64;
        int rowBytes = w * 4;
        int paddedRowStride = rowBytes + 32; // 32 bytes row padding
        byte[] srcPadded = new byte[paddedRowStride * h];
        byte[] expected = new byte[rowBytes * h];

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                byte r = (byte) ((x * 3 + y) & 0xFF);
                byte g = (byte) ((y * 5) & 0xFF);
                byte b = (byte) ((x ^ y) & 0xFF);
                byte a = (byte) 0xFF;

                int sp = y * paddedRowStride + x * 4;
                srcPadded[sp] = r;
                srcPadded[sp + 1] = g;
                srcPadded[sp + 2] = b;
                srcPadded[sp + 3] = a;

                int ep = y * rowBytes + x * 4;
                expected[ep] = r;
                expected[ep + 1] = g;
                expected[ep + 2] = b;
                expected[ep + 3] = a;
            }
        }

        byte[] out = new byte[rowBytes * h];
        assertTrue(ShellVirtualDisplayProtocol.packRgbaImage(
                ByteBuffer.wrap(srcPadded), w, h, 4, paddedRowStride, out));
        assertArrayEquals(expected, out);

        // Contiguous fast path
        byte[] outFast = new byte[rowBytes * h];
        assertTrue(ShellVirtualDisplayProtocol.packRgbaImage(
                ByteBuffer.wrap(expected), w, h, 4, rowBytes, outFast));
        assertArrayEquals(expected, outFast);

        // Reject truncated buffer
        assertFalse(ShellVirtualDisplayProtocol.packRgbaImage(
                ByteBuffer.wrap(new byte[100]), w, h, 4, rowBytes, out));
    }

    @Test
    public void constantTimeEqualsValidatesTokensProperly() {
        assertTrue(ShellVirtualDisplayProtocol.constantTimeEquals("tok_123", "tok_123"));
        assertFalse(ShellVirtualDisplayProtocol.constantTimeEquals("tok_123", "tok_124"));
        assertFalse(ShellVirtualDisplayProtocol.constantTimeEquals("tok_123", null));
        assertFalse(ShellVirtualDisplayProtocol.constantTimeEquals(null, "tok_123"));
    }

    @Test
    public void candidatePackagesForUidMatchesAndroidAppOpsOwnership() {
        assertArrayEquals(
                new String[]{"root", "android", "com.android.shell"},
                ShellVirtualDisplayDaemon.candidatePackagesForUid(0));
        assertArrayEquals(
                new String[]{"android", "com.android.shell"},
                ShellVirtualDisplayDaemon.candidatePackagesForUid(1000));
        assertArrayEquals(
                new String[]{"com.android.shell"},
                ShellVirtualDisplayDaemon.candidatePackagesForUid(2000));
    }
}
