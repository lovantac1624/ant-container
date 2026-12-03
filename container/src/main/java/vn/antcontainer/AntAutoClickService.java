package vn.antcontainer;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import vn.antcontainer.adb.AdbMdnsDiscovery;
import vn.antcontainer.adb.AdbPairingManager;
import vn.antcontainer.adb.LocalAdbClient;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AntAutoClickService extends AccessibilityService {
    private static final String TAG = "AntAutoClickService";
    private static volatile AntAutoClickService sInstance;

    private static class TapRequest {
        final float x, y;
        final long durationMs;
        final Runnable onComplete;

        TapRequest(float x, float y, long durationMs, Runnable onComplete) {
            this.x = x;
            this.y = y;
            this.durationMs = durationMs;
            this.onComplete = onComplete;
        }
    }

    private final Queue<TapRequest> mTapQueue = new ArrayDeque<>();
    private boolean mIsDispatching = false;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        hieu9779.automate.feature.execution.service.AccessibilityHostBridge.onServiceConnected(this);
        Log.i(TAG, "AntAutoClickService connected and ready");
        try {
            android.accessibilityservice.AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) {
                info = new android.accessibilityservice.AccessibilityServiceInfo();
            }
            info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
            info.feedbackType = android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_GENERIC;
            info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            setServiceInfo(info);
        } catch (Throwable t) {
            Log.w(TAG, "setServiceInfo error: " + t.getMessage());
        }
    }

    private static final Pattern PATTERN_IP_PORT = Pattern.compile("\\b((?:\\d{1,3}\\.){3}\\d{1,3}):(\\d{2,5})\\b");
    private static final Pattern PATTERN_PAIR_CODE = Pattern.compile("(?<!\\d)(\\d{3})\\s?(\\d{3})(?!\\d)");
    private static String sLastAutoPairedCode = "";
    private static long sLastAutoPairTime = 0;
    private static volatile int sLastDetectedConnectPort = 0;
    private static volatile String sLastDetectedConnectHost = null;
    private static long sLastAutoConnectTime = 0;
    private static int sLastAutoConnectPort = 0;

    public static final class WirelessDebugSnapshot {
        public final String host;
        public final int port;
        public final String pairingCode;
        public final boolean isWirelessDebugScreen;
        public final boolean showsPairedDevice;

        public WirelessDebugSnapshot(String host, int port, String pairingCode,
                boolean isWirelessDebugScreen, boolean showsPairedDevice) {
            this.host = host;
            this.port = port;
            this.pairingCode = pairingCode;
            this.isWirelessDebugScreen = isWirelessDebugScreen;
            this.showsPairedDevice = showsPairedDevice;
        }
    }

    public static WirelessDebugSnapshot parseWirelessDebugScreen(List<String> texts) {
        String detectedHost = null;
        int detectedPort = 0;
        String detectedCode = null;
        boolean wirelessScreen = false;
        boolean pairedVisible = false;

        if (texts == null) {
            return new WirelessDebugSnapshot(null, 0, null, false, false);
        }

        for (String t : texts) {
            if (t == null) continue;
            String lower = t.toLowerCase(Locale.ROOT);
            if (lower.contains("wireless debugging")
                    || lower.contains("gỡ lỗi không dây")
                    || lower.contains("gỡ lỗi wi-fi")
                    || lower.contains("ip address and port")
                    || lower.contains("địa chỉ ip và cổng")
                    || lower.contains("pair device with pairing code")
                    || lower.contains("ghép nối thiết bị bằng mã")) {
                wirelessScreen = true;
            }
            if (lower.contains("@localhost")
                    || lower.contains("antcontainer@")
                    || (lower.contains("u0_a") && lower.contains("@"))) {
                pairedVisible = true;
            }

            Matcher mPort = PATTERN_IP_PORT.matcher(t);
            if (mPort.find()) {
                try {
                    int candidatePort = Integer.parseInt(mPort.group(2));
                    if (candidatePort > 0 && candidatePort <= 65535) {
                        detectedHost = mPort.group(1);
                        detectedPort = candidatePort;
                    }
                } catch (NumberFormatException e) {
                    Log.d(TAG, "Invalid ADB pairing port candidate: " + mPort.group(2));
                }
            }
        }

        for (String t : texts) {
            if (t == null) continue;
            Matcher mCode = PATTERN_PAIR_CODE.matcher(t);
            while (mCode.find()) {
                String part1 = mCode.group(1);
                String part2 = mCode.group(2);
                String candidate = (part1 != null ? part1 : "") + (part2 != null ? part2 : "");
                if (candidate.length() == 6) {
                    if (detectedPort == 0 || !String.valueOf(detectedPort).equals(candidate)) {
                        detectedCode = candidate;
                        break;
                    }
                }
            }
            if (detectedCode != null) break;
        }

        return new WirelessDebugSnapshot(detectedHost, detectedPort, detectedCode, wirelessScreen, pairedVisible);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || !pkg.toString().contains("settings")) return;

        // Nếu ADB đã kết nối thành công, không cần quét nữa
        if (LocalAdbClient.getInstance().isConnected()) return;

        // Debounce nhẹ 1 giây để không bỏ lỡ hộp thoại ghép nối khi mới chuyển màn hình
        long now = System.currentTimeMillis();
        if (now - sLastAutoPairTime < 1000) return;

        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
        } catch (Throwable t) {
            Log.d(TAG, "getRootInActiveWindow unavailable: " + t.getClass().getSimpleName());
        }
        if (root == null) {
            root = event.getSource();
        }
        if (root == null) return;

        try {
            List<String> texts = new ArrayList<>();
            collectNodeTexts(root, texts);
            WirelessDebugSnapshot snap = parseWirelessDebugScreen(texts);

            if (snap.pairingCode != null && snap.port > 0 && !snap.pairingCode.equals(sLastAutoPairedCode)) {
                sLastAutoPairedCode = snap.pairingCode;
                sLastAutoPairTime = now;
                final int finalPairingPort = snap.port;
                final String finalCode = snap.pairingCode;
                int rememberedConnectPort = (sLastDetectedConnectPort > 0 && sLastDetectedConnectPort != finalPairingPort)
                        ? sLastDetectedConnectPort
                        : AdbMdnsDiscovery.getRecentConnectPort();
                if (rememberedConnectPort == finalPairingPort) {
                    rememberedConnectPort = 0;
                }
                final String preferredHost = (snap.host != null) ? snap.host : sLastDetectedConnectHost;

                LaunchDiagnostics.record("Accessibility auto-detected ADB pair: pairPort=" + finalPairingPort
                        + "; connectPort=" + rememberedConnectPort + "; code=" + finalCode);

                AdbPairingManager.pairAndConnect(
                        getApplicationContext(),
                        finalPairingPort,
                        finalCode,
                        rememberedConnectPort,
                        preferredHost,
                        new AdbPairingManager.PairingCallback() {
                            @Override
                            public void onProgress(String message) {
                                LaunchDiagnostics.record("AutoPair: " + message);
                            }

                            @Override
                            public void onSuccess(String message) {
                                LaunchDiagnostics.record("AutoPair SUCCESS: " + message);
                            }

                            @Override
                            public void onError(String error) {
                                LaunchDiagnostics.record("AutoPair ERROR: " + error);
                            }
                        });
            } else if (snap.pairingCode == null && snap.port > 0 && snap.isWirelessDebugScreen) {
                // Đang ở màn hình Wireless Debugging chính: lưu lại cổng kết nối (vd 43099)
                sLastDetectedConnectPort = snap.port;
                sLastDetectedConnectHost = snap.host;
                AdbMdnsDiscovery.rememberConnectEndpoint(snap.host, snap.port);

                boolean alreadyPaired = snap.showsPairedDevice
                        || AdbPairingManager.hasPairedKey(getApplicationContext());
                boolean cooldownElapsed = (snap.port != sLastAutoConnectPort)
                        || (now - sLastAutoConnectTime >= 10_000L);

                if (alreadyPaired && cooldownElapsed && !AdbPairingManager.isOperationRunning()) {
                    sLastAutoConnectPort = snap.port;
                    sLastAutoConnectTime = now;
                    LaunchDiagnostics.record("Accessibility auto-connect paired Wireless ADB: "
                            + snap.host + ":" + snap.port);
                    AdbPairingManager.connectOnly(
                            getApplicationContext(),
                            snap.port,
                            snap.host,
                            new AdbPairingManager.PairingCallback() {
                                @Override
                                public void onProgress(String message) {
                                    LaunchDiagnostics.record("AutoConnect: " + message);
                                }

                                @Override
                                public void onSuccess(String message) {
                                    LaunchDiagnostics.record("AutoConnect SUCCESS: " + message);
                                }

                                @Override
                                public void onError(String error) {
                                    LaunchDiagnostics.record("AutoConnect ERROR: " + error);
                                }
                            });
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "Lỗi quét node accessibility: " + t.getMessage());
        } finally {
            safeRecycleNode(root);
        }
    }

    @SuppressWarnings("deprecation") // AccessibilityNodeInfo.recycle() is required on API < 34
    private static void safeRecycleNode(AccessibilityNodeInfo node) {
        if (node == null) return;
        try {
            node.recycle();
        } catch (Throwable t) {
            Log.d(TAG, "AccessibilityNodeInfo recycle skipped: " + t.getClass().getSimpleName());
        }
    }

    private void collectNodeTexts(AccessibilityNodeInfo node, List<String> list) {
        if (node == null) return;
        CharSequence txt = node.getText();
        if (txt != null && txt.length() > 0) {
            list.add(txt.toString());
        }
        CharSequence desc = node.getContentDescription();
        if (desc != null && desc.length() > 0) {
            list.add(desc.toString());
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectNodeTexts(child, list);
                safeRecycleNode(child);
            }
        }
    }

    @Override
    public void onInterrupt() {
        Log.w(TAG, "AntAutoClickService interrupted");
        synchronized (mTapQueue) {
            mTapQueue.clear();
            mIsDispatching = false;
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        sInstance = null;
        hieu9779.automate.feature.execution.service.AccessibilityHostBridge.onServiceDisconnected(this);
        synchronized (mTapQueue) {
            mTapQueue.clear();
            mIsDispatching = false;
        }
        Log.i(TAG, "AntAutoClickService unbind");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        sInstance = null;
        hieu9779.automate.feature.execution.service.AccessibilityHostBridge.onServiceDisconnected(this);
        synchronized (mTapQueue) {
            mTapQueue.clear();
            mIsDispatching = false;
        }
        Log.i(TAG, "AntAutoClickService destroyed");
        Runnable listener = sExternalInterruptListener;
        if (listener != null) {
            listener.run();
        }
        super.onDestroy();
    }

    private static volatile Runnable sExternalInterruptListener;

    public static void setExternalInterruptListener(Runnable listener) {
        sExternalInterruptListener = listener;
    }

    public static AntAutoClickService getInstance() {
        return sInstance;
    }

    public static boolean isRunning() {
        return sInstance != null;
    }

    public static boolean isServiceRunning(Context context) {
        if (sInstance != null) return true;
        if (context == null) return false;
        try {
            android.view.accessibility.AccessibilityManager am =
                    (android.view.accessibility.AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                java.util.List<android.accessibilityservice.AccessibilityServiceInfo> enabledServices =
                        am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (enabledServices != null) {
                    for (android.accessibilityservice.AccessibilityServiceInfo info : enabledServices) {
                        if (info.getId() != null && info.getId().contains("AntAutoClickService")) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "AccessibilityManager service list query failed: " + t.getClass().getSimpleName());
        }
        try {
            String enabledServices = android.provider.Settings.Secure.getString(
                    context.getContentResolver(),
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabledServices != null && enabledServices.contains("AntAutoClickService")) {
                return true;
            }
        } catch (Throwable t) {
            Log.d(TAG, "Secure Settings accessibility check failed: " + t.getClass().getSimpleName());
        }
        try {
            Context hostContext = top.niunaijun.blackbox.BlackBoxCore.getContext();
            if (hostContext != null && hostContext != context) {
                String enabledServices = android.provider.Settings.Secure.getString(
                        hostContext.getContentResolver(),
                        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                if (enabledServices != null && enabledServices.contains("AntAutoClickService")) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "Host accessibility settings check failed: " + t.getClass().getSimpleName());
        }
        return false;
    }

    /**
     * Queues and dispatches a tap gesture. Thread-safe for multi-window concurrent clicking.
     */
    public boolean performTap(float x, float y, long durationMs, Runnable onComplete) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            if (onComplete != null) onComplete.run();
            return false;
        }

        TapRequest req = new TapRequest(x, y, durationMs, onComplete);
        synchronized (mTapQueue) {
            mTapQueue.add(req);
            if (!mIsDispatching) {
                mIsDispatching = true;
                mMainHandler.post(this::dispatchNext);
            }
        }
        return true;
    }

    private void dispatchNext() {
        final TapRequest req;
        synchronized (mTapQueue) {
            req = mTapQueue.poll();
            if (req == null) {
                mIsDispatching = false;
                return;
            }
        }

        GestureDescription.Builder builder = new GestureDescription.Builder();
        Path path = new Path();
        path.moveTo(req.x, req.y);
        path.lineTo(req.x, req.y);

        long strokeDuration = Math.max(1, req.durationMs);
        builder.addStroke(new GestureDescription.StrokeDescription(path, 0, strokeDuration));

        try {
            boolean accepted = dispatchGesture(builder.build(), new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription gestureDescription) {
                    finishTap(req);
                }

                @Override
                public void onCancelled(GestureDescription gestureDescription) {
                    finishTap(req);
                }
            }, null);

            if (!accepted) {
                finishTap(req);
            }
        } catch (Throwable t) {
            Log.e(TAG, "dispatchGesture failed: " + t.getMessage());
            finishTap(req);
        }
    }

    private void finishTap(TapRequest req) {
        if (req != null && req.onComplete != null) {
            try {
                req.onComplete.run();
            } catch (Throwable t) {
                Log.w(TAG, "AutoClick tap completion callback failed: " + t.getMessage());
            }
        }
        synchronized (mTapQueue) {
            if (!mTapQueue.isEmpty()) {
                mMainHandler.post(this::dispatchNext);
            } else {
                mIsDispatching = false;
            }
        }
    }
}
