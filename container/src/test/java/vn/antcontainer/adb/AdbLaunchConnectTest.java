package vn.antcontainer.adb;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdbLaunchConnectTest {

    private static final class FakeLaunchConnectEnv implements AdbManagerDialog.LaunchConnectEnv {
        boolean mainThread = false;
        boolean connected = false;
        boolean connecting = false;
        boolean pairingRunning = false;
        boolean inFlightResult = false;
        boolean everPaired = false;
        int recentConnectPort = 0;
        String recentConnectHost = null;
        AdbManagerDialog.DiscoveredEndpoint mdnsEndpoint = null;

        final Set<Integer> openPorts = new HashSet<>();
        final Set<Integer> directConnectSuccessPorts = new HashSet<>();
        boolean pairingConnectSuccess = false;

        int awaitInFlightCalls = 0;
        long lastAwaitInFlightTimeout = -1;
        final List<Integer> probedPorts = new ArrayList<>();
        final List<Integer> directConnectPorts = new ArrayList<>();
        int mdnsCalls = 0;
        int pairingConnectCalls = 0;
        int lastPairingPort = -1;
        String lastPairingHost = null;
        int markConnectedCalls = 0;

        @Override
        public boolean isMainThread() {
            return mainThread;
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public boolean isConnecting() {
            return connecting;
        }

        @Override
        public boolean isPairingRunning() {
            return pairingRunning;
        }

        @Override
        public boolean awaitInFlight(long timeoutMs) {
            awaitInFlightCalls++;
            lastAwaitInFlightTimeout = timeoutMs;
            if (inFlightResult) {
                connected = true;
            }
            return inFlightResult;
        }

        @Override
        public boolean isPortOpen(String host, int port, int timeoutMs) {
            probedPorts.add(port);
            return openPorts.contains(port);
        }

        @Override
        public boolean connectDirectAndAwait(String host, int port, long timeoutMs) {
            directConnectPorts.add(port);
            if (directConnectSuccessPorts.contains(port)) {
                connected = true;
                return true;
            }
            return false;
        }

        @Override
        public boolean isEverPaired() {
            return everPaired;
        }

        @Override
        public int getRecentConnectPort() {
            return recentConnectPort;
        }

        @Override
        public String getRecentConnectHost() {
            return recentConnectHost;
        }

        @Override
        public AdbManagerDialog.DiscoveredEndpoint discoverMdnsConnect(long timeoutMs) {
            mdnsCalls++;
            return mdnsEndpoint;
        }

        @Override
        public boolean connectViaPairingAndAwait(int port, String host, long timeoutMs) {
            pairingConnectCalls++;
            lastPairingPort = port;
            lastPairingHost = host;
            if (pairingConnectSuccess) {
                connected = true;
                return true;
            }
            return false;
        }

        @Override
        public void markConnected() {
            markConnectedCalls++;
        }

        @Override
        public void record(String message) {
        }
    }

    @Test
    public void returnsImmediatelyWhenAlreadyConnected() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.connected = true;

        assertTrue(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(1, env.markConnectedCalls);
        assertTrue(env.probedPorts.isEmpty());
        assertEquals(0, env.mdnsCalls);
    }

    @Test
    public void neverBlocksMainThread() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.mainThread = true;
        env.openPorts.add(5555);
        env.directConnectSuccessPorts.add(5555);

        assertFalse(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertTrue(env.probedPorts.isEmpty());
        assertEquals(0, env.markConnectedCalls);
    }

    @Test
    public void awaitsInFlightDirectConnectWithoutDoubleConnecting() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.connecting = true;
        env.inFlightResult = true;

        assertTrue(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(1, env.awaitInFlightCalls);
        assertEquals(AdbManagerDialog.LAUNCH_IN_FLIGHT_CONNECT_WAIT_MS, env.lastAwaitInFlightTimeout);
        assertTrue(env.directConnectPorts.isEmpty());
        assertEquals(1, env.markConnectedCalls);
    }

    @Test
    public void awaitsInFlightPairingWithExtendedBudget() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.pairingRunning = true;
        env.inFlightResult = true;

        assertTrue(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(1, env.awaitInFlightCalls);
        assertEquals(AdbManagerDialog.LAUNCH_IN_FLIGHT_PAIRING_WAIT_MS, env.lastAwaitInFlightTimeout);
        assertEquals(1, env.markConnectedCalls);
    }

    @Test
    public void coldStartShortcutFastConnectsOpenPort5555() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.openPorts.add(5555);
        env.directConnectSuccessPorts.add(5555);

        assertTrue(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(List.of(5555), env.probedPorts);
        assertEquals(List.of(5555), env.directConnectPorts);
        assertEquals(0, env.mdnsCalls);
        assertEquals(1, env.markConnectedCalls);
    }

    @Test
    public void coldStartNeverPairedSkipsMdnsWhen5555Closed() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.everPaired = false;

        assertFalse(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(List.of(5555), env.probedPorts);
        assertEquals(0, env.mdnsCalls);
        assertEquals(0, env.pairingConnectCalls);
        assertEquals(0, env.markConnectedCalls);
    }

    @Test
    public void coldStartEverPairedReconnectsViaMdnsWhen5555Closed() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.everPaired = true;
        env.mdnsEndpoint = new AdbManagerDialog.DiscoveredEndpoint("192.168.1.50", 43099);
        env.pairingConnectSuccess = true;

        assertTrue(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(1, env.mdnsCalls);
        assertEquals(1, env.pairingConnectCalls);
        assertEquals(43099, env.lastPairingPort);
        assertEquals("192.168.1.50", env.lastPairingHost);
        assertEquals(1, env.markConnectedCalls);
    }

    @Test
    public void coldStartEverPairedReturnsFalseCleanlyWhenMdnsTimesOut() {
        FakeLaunchConnectEnv env = new FakeLaunchConnectEnv();
        env.everPaired = true;
        env.mdnsEndpoint = null;

        assertFalse(AdbManagerDialog.ensureConnectedForLaunch(env));
        assertEquals(1, env.mdnsCalls);
        assertEquals(0, env.pairingConnectCalls);
        assertEquals(0, env.markConnectedCalls);
    }
}
