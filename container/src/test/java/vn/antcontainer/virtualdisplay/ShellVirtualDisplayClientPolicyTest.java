package vn.antcontainer.virtualdisplay;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ShellVirtualDisplayClientPolicyTest {

    @Test
    public void handshakeTimeoutAllowsColdAppProcessBootOnAndroid14() {
        assertTrue(
                "Cold app_process startup on Android 14 HyperOS needs >= 10s headroom",
                ShellVirtualDisplayClient.HANDSHAKE_TIMEOUT_MS >= 10_000);
        assertTrue(ShellVirtualDisplayClient.HANDSHAKE_MAX_ATTEMPTS >= 2);
    }

    @Test
    public void shouldRetryHandshakeOnlyOnPrematureEmptyStreamClose() {
        assertTrue(ShellVirtualDisplayClient.shouldRetryHandshake(0, 2, true, ""));
        assertTrue(ShellVirtualDisplayClient.shouldRetryHandshake(0, 2, true, "   "));
        assertTrue(ShellVirtualDisplayClient.shouldRetryHandshake(0, 2, true, null));

        // Do not retry if the full timeout already elapsed without stream closing.
        assertFalse(ShellVirtualDisplayClient.shouldRetryHandshake(0, 2, false, ""));
        // Do not retry if daemon already emitted diagnostic/error output.
        assertFalse(ShellVirtualDisplayClient.shouldRetryHandshake(0, 2, true, "FAIL error=perm"));
        // Do not retry on the final attempt or invalid negative attempt index.
        assertFalse(ShellVirtualDisplayClient.shouldRetryHandshake(1, 2, true, ""));
        assertFalse(ShellVirtualDisplayClient.shouldRetryHandshake(-1, 2, true, ""));
    }

    @Test
    public void shouldReleasePreviewBuffersOnlyAfterHiddenGraceElapsed() {
        long grace = ShellVirtualDisplayClient.PREVIEW_RELEASE_GRACE_MS;
        assertFalse(ShellVirtualDisplayClient.shouldReleasePreviewBuffers(true, 1_000L, 10_000L, grace));
        assertFalse(ShellVirtualDisplayClient.shouldReleasePreviewBuffers(false, 0L, 10_000L, grace));
        assertFalse(ShellVirtualDisplayClient.shouldReleasePreviewBuffers(false, 1_000L, 1_000L + grace - 1L, grace));
        assertTrue(ShellVirtualDisplayClient.shouldReleasePreviewBuffers(false, 1_000L, 1_000L + grace, grace));
    }
}
