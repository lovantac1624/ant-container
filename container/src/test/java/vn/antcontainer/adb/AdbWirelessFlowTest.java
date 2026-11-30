package vn.antcontainer.adb;

import org.junit.Test;

import java.util.Arrays;

import vn.antcontainer.AntAutoClickService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AdbWirelessFlowTest {

    @Test
    public void adbPairSuccessParserDistinguishesRealSuccessFromFailure() {
        assertTrue(AdbPairingManager.isAdbPairSuccess(
                "Successfully paired to 127.0.0.1:38411 [guid=adb-1234]"));
        assertTrue(AdbPairingManager.isAdbPairSuccess("Already paired to 127.0.0.1:38411"));
        assertFalse(AdbPairingManager.isAdbPairSuccess("Failed: Unable to start pairing client."));
        assertFalse(AdbPairingManager.isAdbPairSuccess("error: adb command timed out after 12s"));
        assertFalse(AdbPairingManager.isAdbPairSuccess(""));
    }

    @Test
    public void adbConnectSuccessParserRejectsConnectionRefused() {
        assertTrue(AdbPairingManager.isAdbConnectSuccess("connected to 127.0.0.1:43099"));
        assertTrue(AdbPairingManager.isAdbConnectSuccess("already connected to 192.168.2.10:43099"));
        assertFalse(AdbPairingManager.isAdbConnectSuccess("failed to connect to '127.0.0.1:43099': Connection refused"));
        assertFalse(AdbPairingManager.isAdbConnectSuccess("unable to connect to 127.0.0.1:38411"));
        assertFalse(AdbPairingManager.isAdbConnectSuccess("cannot connect to daemon"));
    }

    @Test
    public void mdnsCacheRemembersValidConnectEndpoint() {
        AdbMdnsDiscovery.rememberConnectEndpoint("192.168.2.10", 43099);
        assertEquals(43099, AdbMdnsDiscovery.getRecentConnectPort());
        assertEquals("192.168.2.10", AdbMdnsDiscovery.getRecentConnectHost());
    }

    @Test
    public void accessibilityParserDetectsAlreadyPairedPocoWirelessDebuggingScreen() {
        // Exact text captured from POCO X5 5G Wireless debugging screen
        AntAutoClickService.WirelessDebugSnapshot snap = AntAutoClickService.parseWirelessDebugScreen(
                Arrays.asList(
                        "Wireless debugging",
                        "Device name",
                        "POCO X5 5G",
                        "IP address and port",
                        "192.168.2.10:43099",
                        "Pair device with QR code",
                        "Pair device with pairing code",
                        "Paired devices",
                        "u0_a325@localhost"
                )
        );
        assertTrue(snap.isWirelessDebugScreen);
        assertTrue(snap.showsPairedDevice);
        assertEquals("192.168.2.10", snap.host);
        assertEquals(43099, snap.port);
        assertNull(snap.pairingCode);
    }

    @Test
    public void accessibilityParserExtractsPairingPortAndSixDigitCode() {
        AntAutoClickService.WirelessDebugSnapshot snap = AntAutoClickService.parseWirelessDebugScreen(
                Arrays.asList(
                        "Pair with device",
                        "Wi-Fi pairing code",
                        "482917",
                        "IP address & Port",
                        "192.168.2.10:37845"
                )
        );
        assertEquals("192.168.2.10", snap.host);
        assertEquals(37845, snap.port);
        assertEquals("482917", snap.pairingCode);
    }
}
