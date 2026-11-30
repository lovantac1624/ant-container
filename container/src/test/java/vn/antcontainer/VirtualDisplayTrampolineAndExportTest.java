package vn.antcontainer;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class VirtualDisplayTrampolineAndExportTest {

    @After
    public void tearDown() {
        ContainerApplication.clearPendingVirtualDisplayLaunchesForTest();
    }

    @Test
    public void buildsTrampolineActivityCommandWithAndWithoutWindowingMode() {
        String withMode = ContainerApplication.buildVirtualDisplayTrampolineCommand(
                "vn.antcontainer.experimental", 4, "tok-123", true);
        assertEquals(
                "am start -n 'vn.antcontainer.experimental/vn.antcontainer.VdLaunchTrampolineActivity' --display 4 --windowingMode 1 -f 0x10800000 --es vd_launch_token 'tok-123'",
                withMode);

        String withoutMode = ContainerApplication.buildVirtualDisplayTrampolineCommand(
                "vn.antcontainer.experimental", 7, "tok-456", false);
        assertEquals(
                "am start -n 'vn.antcontainer.experimental/vn.antcontainer.VdLaunchTrampolineActivity' --display 7 -f 0x10800000 --es vd_launch_token 'tok-456'",
                withoutMode);
    }

    @Test
    public void describeThrowableUnwrapsWrapperExceptionsToRootCause() {
        Exception wrapped = new Exception("Oops!", new SecurityException("Activity launch denied"));
        String desc = ContainerApplication.describeThrowable(wrapped);
        assertTrue(desc.contains("Oops!"));
        assertTrue(desc.contains("SecurityException: Activity launch denied"));
    }

    @Test
    public void classifiesAdbStartOutputsAccurately() {
        assertFalse(ContainerApplication.isAdbStartError(""));
        assertFalse(ContainerApplication.isAdbStartError(null));
        assertFalse(ContainerApplication.isAdbStartError(
                "Starting: Intent { flg=0x10800000 cmp=vn.antcontainer.experimental/.MainActivity }"));
        assertFalse(ContainerApplication.isAdbStartError(
                "Warning: Activity not started, intent has been delivered to currently running top-most instance."));

        assertTrue(ContainerApplication.isAdbStartError(
                "java.lang.SecurityException: Permission Denial: starting Intent { ... } not exported"));
        assertTrue(ContainerApplication.isAdbStartError("Error: Activity class does not exist."));
        assertTrue(ContainerApplication.isAdbStartError("Error: Unknown option: --windowingMode"));

        assertTrue(ContainerApplication.isWindowingModeOptionError("Error: Unknown option: --windowingMode"));
        assertFalse(ContainerApplication.isWindowingModeOptionError("Error: Activity not found"));
    }

    @Test
    public void pendingLaunchTokenIsSingleUseAndExpiresAfterTtl() {
        ContainerApplication.PendingVirtualDisplayLaunch entry =
                new ContainerApplication.PendingVirtualDisplayLaunch(null, null, 4, 0, 1, 10_000L);
        String token = ContainerApplication.registerPendingVirtualDisplayLaunch(entry, 10_000L);
        assertNotNull(token);

        assertNull(ContainerApplication.consumePendingVirtualDisplayLaunch("unknown-token", 10_500L));
        assertSame(entry, ContainerApplication.consumePendingVirtualDisplayLaunch(token, 10_500L));
        // Second consumption must fail (single-use).
        assertNull(ContainerApplication.consumePendingVirtualDisplayLaunch(token, 10_600L));

        ContainerApplication.PendingVirtualDisplayLaunch expired =
                new ContainerApplication.PendingVirtualDisplayLaunch(null, null, 5, 1, 2, 20_000L);
        String expiredToken = ContainerApplication.registerPendingVirtualDisplayLaunch(expired, 20_000L);
        assertNull(ContainerApplication.consumePendingVirtualDisplayLaunch(
                expiredToken, 20_000L + ContainerApplication.PENDING_VD_LAUNCH_TTL_MS + 1L));
    }

    @Test
    public void buildsSafeTimestampedTxtExportFileName() {
        String name = LaunchDiagnostics.buildExportFileName(1_700_000_000_000L);
        assertTrue(name.matches("^ant_container_log_[0-9]{8}_[0-9]{6}\\.txt$"));
    }
}
