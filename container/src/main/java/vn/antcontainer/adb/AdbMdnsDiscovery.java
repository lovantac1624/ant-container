package vn.antcontainer.adb;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.Queue;

import vn.antcontainer.LaunchDiagnostics;

/**
 * Tự động tìm kiếm cổng ADB không dây qua mDNS / NSD (Network Service Discovery).
 * Nhận diện cả dịch vụ kết nối (_adb-tls-connect._tcp) và dịch vụ ghép nối (_adb-tls-pairing._tcp).
 *
 * Giữ WifiManager.MulticastLock (bắt buộc trên Xiaomi/POCO MIUI/HyperOS) và xếp hàng tuần tự
 * các lệnh resolveService để tránh lỗi FAILURE_ALREADY_ACTIVE (3) của Android NsdManager.
 */
public final class AdbMdnsDiscovery {
    private static final String TAG = "AdbMdnsDiscovery";

    public static final String SERVICE_TYPE_CONNECT = "_adb-tls-connect._tcp.";
    public static final String SERVICE_TYPE_PAIRING = "_adb-tls-pairing._tcp.";
    private static final long CONNECT_ENDPOINT_TTL_MS = 10 * 60 * 1000L;

    private static volatile int sLastConnectPort = 0;
    private static volatile String sLastConnectHost = null;
    private static volatile long sLastConnectObservedAtMs = 0L;

    public interface DiscoveryListener {
        void onPortDiscovered(String serviceType, int port, String host);
    }

    private static final class PendingResolve {
        final String expectedType;
        final NsdServiceInfo serviceInfo;
        final int attempt;

        PendingResolve(String expectedType, NsdServiceInfo serviceInfo, int attempt) {
            this.expectedType = expectedType;
            this.serviceInfo = serviceInfo;
            this.attempt = attempt;
        }
    }

    private final Context context;
    private final NsdManager nsdManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object resolveLock = new Object();
    private final Queue<PendingResolve> resolveQueue = new ArrayDeque<>();
    private boolean resolveInFlight = false;

    private DiscoveryListener listener;
    private WifiManager.MulticastLock multicastLock;
    private NsdManager.DiscoveryListener connectListener;
    private NsdManager.DiscoveryListener pairingListener;
    private boolean isDiscovering = false;

    public AdbMdnsDiscovery(Context context) {
        this.context = context.getApplicationContext();
        this.nsdManager = (NsdManager) this.context.getSystemService(Context.NSD_SERVICE);
    }

    public static void rememberConnectEndpoint(String host, int port) {
        if (port <= 0 || port > 65535) return;
        sLastConnectPort = port;
        if (host != null && !host.trim().isEmpty()) {
            sLastConnectHost = host.trim();
        }
        sLastConnectObservedAtMs = System.currentTimeMillis();
    }

    public static int getRecentConnectPort() {
        int port = sLastConnectPort;
        if (port <= 0) return 0;
        if (System.currentTimeMillis() - sLastConnectObservedAtMs > CONNECT_ENDPOINT_TTL_MS) {
            return 0;
        }
        return port;
    }

    public static String getRecentConnectHost() {
        if (getRecentConnectPort() <= 0) return null;
        return sLastConnectHost;
    }

    public synchronized void startDiscovery(DiscoveryListener listener) {
        if (isDiscovering || nsdManager == null)
            return;
        this.listener = listener;
        this.isDiscovering = true;

        acquireMulticastLock();
        LaunchDiagnostics.record("ADB: Bắt đầu dò tìm cổng qua mDNS...");

        connectListener = createListener(SERVICE_TYPE_CONNECT);
        pairingListener = createListener(SERVICE_TYPE_PAIRING);

        try {
            nsdManager.discoverServices(SERVICE_TYPE_CONNECT, NsdManager.PROTOCOL_DNS_SD, connectListener);
        } catch (Throwable t) {
            Log.w(TAG, "Lỗi discover connect: " + t.getMessage());
        }

        try {
            nsdManager.discoverServices(SERVICE_TYPE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pairingListener);
        } catch (Throwable t) {
            Log.w(TAG, "Lỗi discover pairing: " + t.getMessage());
        }
    }

    public synchronized void stopDiscovery() {
        if (!isDiscovering || nsdManager == null)
            return;
        isDiscovering = false;
        synchronized (resolveLock) {
            resolveQueue.clear();
            resolveInFlight = false;
        }
        try {
            if (connectListener != null)
                nsdManager.stopServiceDiscovery(connectListener);
        } catch (Throwable t) {
            Log.w(TAG, "stopServiceDiscovery(connect) failed: " + t.getMessage());
        }
        try {
            if (pairingListener != null)
                nsdManager.stopServiceDiscovery(pairingListener);
        } catch (Throwable t) {
            Log.w(TAG, "stopServiceDiscovery(pairing) failed: " + t.getMessage());
        }
        connectListener = null;
        pairingListener = null;
        listener = null;
        releaseMulticastLock();
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                multicastLock = wm.createMulticastLock("antcontainer_adb_mdns");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Throwable t) {
            Log.w(TAG, "MulticastLock acquire skipped: " + t.getMessage());
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Throwable t) {
            Log.w(TAG, "MulticastLock release skipped: " + t.getMessage());
        } finally {
            multicastLock = null;
        }
    }

    private void enqueueResolve(String expectedType, NsdServiceInfo serviceInfo, int attempt) {
        synchronized (resolveLock) {
            if (!isDiscovering) return;
            resolveQueue.add(new PendingResolve(expectedType, serviceInfo, attempt));
            if (!resolveInFlight) {
                resolveInFlight = true;
                drainNextResolveLocked();
            }
        }
    }

    @SuppressWarnings("deprecation") // resolveService is required across Android 11-15
    private void drainNextResolveLocked() {
        if (!isDiscovering || nsdManager == null) {
            resolveQueue.clear();
            resolveInFlight = false;
            return;
        }
        final PendingResolve next = resolveQueue.poll();
        if (next == null) {
            resolveInFlight = false;
            return;
        }
        try {
            nsdManager.resolveService(next.serviceInfo, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo si, int errorCode) {
                    Log.w(TAG, "resolveFailed(" + next.expectedType + "): code=" + errorCode
                            + " attempt=" + next.attempt);
                    if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE && next.attempt < 3) {
                        mainHandler.postDelayed(() -> enqueueResolve(next.expectedType, si, next.attempt + 1), 180L);
                    }
                    synchronized (resolveLock) {
                        drainNextResolveLocked();
                    }
                }

                @Override
                public void onServiceResolved(NsdServiceInfo si) {
                    int port = si.getPort();
                    String host = (si.getHost() != null && si.getHost().getHostAddress() != null)
                            ? si.getHost().getHostAddress()
                            : "127.0.0.1";
                    if (SERVICE_TYPE_CONNECT.equals(next.expectedType) && port > 0) {
                        rememberConnectEndpoint(host, port);
                    }
                    LaunchDiagnostics.record("ADB: mDNS tìm thấy dịch vụ " + next.expectedType
                            + " -> " + host + ":" + port);
                    final DiscoveryListener activeListener = listener;
                    if (activeListener != null && port > 0) {
                        mainHandler.post(() -> activeListener.onPortDiscovered(next.expectedType, port, host));
                    }
                    synchronized (resolveLock) {
                        drainNextResolveLocked();
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Lỗi resolve service: " + t.getMessage());
            drainNextResolveLocked();
        }
    }

    private NsdManager.DiscoveryListener createListener(final String expectedType) {
        return new NsdManager.DiscoveryListener() {
            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                Log.w(TAG, "onStartDiscoveryFailed(" + expectedType + "): " + errorCode);
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                Log.w(TAG, "onStopDiscoveryFailed(" + expectedType + "): " + errorCode);
            }

            @Override
            public void onDiscoveryStarted(String serviceType) {
                Log.d(TAG, "onDiscoveryStarted: " + serviceType);
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
                Log.d(TAG, "onDiscoveryStopped: " + serviceType);
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                Log.d(TAG, "onServiceFound: " + serviceInfo.getServiceName()
                        + "; type=" + serviceInfo.getServiceType());
                enqueueResolve(expectedType, serviceInfo, 0);
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
                Log.d(TAG, "onServiceLost: " + serviceInfo.getServiceName());
            }
        };
    }
}
