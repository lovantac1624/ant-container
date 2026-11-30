package vn.antcontainer.virtualdisplay;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VirtualDisplaySessionControllerTaskMatchTest {

    @Test
    public void matchesOnlyTargetRegionProxyTaskAndNeverOtherRegions() {
        String proxyClass = "top.niunaijun.blackbox.proxy.ProxyActivity$P1";

        assertTrue(VirtualDisplaySessionController.matchesRegionProxyTaskFields(
                proxyClass, 2, -1, null, null, null, 2));
        assertTrue(VirtualDisplaySessionController.matchesRegionProxyTaskFields(
                proxyClass, -1, 2, null, null, null, 2));
        assertTrue(VirtualDisplaySessionController.matchesRegionProxyTaskFields(
                proxyClass, -1, -1, "region", "window", "2", 2));

        // Different region must never match
        assertFalse(VirtualDisplaySessionController.matchesRegionProxyTaskFields(
                proxyClass, 1, 1, "region", "window", "1", 2));
        // Unlabeled ProxyActivity must not blindly kill sibling regions
        assertFalse(VirtualDisplaySessionController.matchesRegionProxyTaskFields(
                proxyClass, -1, -1, null, null, null, 2));
        // Non-proxy activity must never match
        assertFalse(VirtualDisplaySessionController.matchesRegionProxyTaskFields(
                "vn.antcontainer.MainActivity", 2, 2, "region", "window", "2", 2));
    }
}
