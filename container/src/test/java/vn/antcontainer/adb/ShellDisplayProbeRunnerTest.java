package vn.antcontainer.adb;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ShellDisplayProbeRunnerTest {

    @Test
    public void buildsAppProcessCommandSafely() {
        String quickCmd = ShellDisplayProbeRunner.buildAppProcessCommand(
                "/data/app/~~abc/vn.antcontainer.experimental/base.apk",
                ShellDisplayProbeRunner.MODE_QUICK);
        assertTrue(quickCmd.contains("id -u"));
        assertTrue(quickCmd.contains("exec su 2000 sh -c "));
        assertTrue(quickCmd.contains("exec sh -c "));
        assertTrue(quickCmd.contains("/data/app/~~abc/vn.antcontainer.experimental/base.apk"));
        assertTrue(quickCmd.contains("app_process /system/bin vn.antcontainer.adb.ShellDisplayProbe quick 2>&1"));

        String sleepCmd = ShellDisplayProbeRunner.buildAppProcessCommand(
                "/data/app/base.apk",
                "/data/app/lib/arm64/libant_shell_exec.so",
                ShellDisplayProbeRunner.MODE_SLEEP);
        assertTrue(sleepCmd.contains("exec '/data/app/lib/arm64/libant_shell_exec.so' sh -c "));
        assertTrue(sleepCmd.contains("ShellDisplayProbe sleep 2>&1"));

        assertEquals("", ShellDisplayProbeRunner.buildAppProcessCommand("   ", ShellDisplayProbeRunner.MODE_QUICK));
    }

    @Test
    public void extractsFirstApkPathFromPmOutput() {
        String pmOut = "package:/data/app/~~xyz/vn.antcontainer.experimental/base.apk\n"
                + "package:/data/app/~~xyz/vn.antcontainer.experimental/split_config.arm64_v8a.apk\n";
        assertEquals(
                "/data/app/~~xyz/vn.antcontainer.experimental/base.apk",
                ShellDisplayProbeRunner.extractApkPathFromPmOutput(pmOut));
        assertNull(ShellDisplayProbeRunner.extractApkPathFromPmOutput(""));
    }

    @Test
    public void summarizesFullSuccessInQuickMode() {
        String perms = "android.permission.ADD_TRUSTED_DISPLAY: granted=true\n"
                + "android.permission.ADD_ALWAYS_UNLOCKED_DISPLAY: granted=true\n";
        String probe = "VD_CREATE_OK combo=TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED displayId=4 groupId=2 state=STATE_ON(2)\n"
                + "POWER_MODE_OFF_CALLED=OK\n"
                + "POWER_MODE_RESTORED=OK\n";

        String summary = ShellDisplayProbeRunner.summarizeReport(
                perms, probe, ShellDisplayProbeRunner.MODE_QUICK);
        assertTrue(summary.contains("ADD_TRUSTED_DISPLAY: ✅ CÓ"));
        assertTrue(summary.contains("ADD_ALWAYS_UNLOCKED_DISPLAY: ✅ CÓ"));
        assertTrue(summary.contains("TRUSTED + OWN_DISPLAY_GROUP + ALWAYS_UNLOCKED"));
        assertTrue(summary.contains("Tắt tấm nền phần cứng kiểu scrcpy"));
        assertTrue(summary.contains("THÀNH CÔNG (màn đã tắt 1,8s"));
    }

    @Test
    public void summarizesSleepModeSurvivalAndFailureDistinctly() {
        String perms = "android.permission.ADD_TRUSTED_DISPLAY: granted=true\n"
                + "android.permission.ADD_ALWAYS_UNLOCKED_DISPLAY: granted=true\n";

        String survivedProbe = "VD_CREATE_OK combo=TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED displayId=5 groupId=3\n"
                + "SLEEP_PROBE_SUMMARY sawSleep=true d0DuringSleep=STATE_OFF(1) vdDuringSleep=STATE_ON(2) "
                + "vdOnDuringSleep=true vdOffDuringSleep=false\n";
        String survivedSummary = ShellDisplayProbeRunner.summarizeReport(
                perms, survivedProbe, ShellDisplayProbeRunner.MODE_SLEEP);
        assertTrue(survivedSummary.contains("VD VẪN STATE_ON khi màn hình chính tắt"));

        String sleptProbe = "VD_CREATE_OK combo=TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED displayId=5 groupId=3\n"
                + "SLEEP_PROBE_SUMMARY sawSleep=true d0DuringSleep=STATE_OFF(1) vdDuringSleep=STATE_OFF(1) "
                + "vdOnDuringSleep=false vdOffDuringSleep=true\n";
        String sleptSummary = ShellDisplayProbeRunner.summarizeReport(
                perms, sleptProbe, ShellDisplayProbeRunner.MODE_SLEEP);
        assertTrue(sleptSummary.contains("ROM vẫn đưa VD về STATE_OFF"));
    }
}
