package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;

import top.niunaijun.blackbox.BlackBoxCore;
import vn.antcontainer.FloatingBubbleManager;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.RegionGameHelper;
import vn.antcontainer.RegionGoogleServices;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * Quản lý SurfaceTexture, phiên VirtualDisplay, phóng APK vào màn hình ảo
 * và chu kỳ kết nối cầu cảm ứng 120Hz cho một cửa sổ vùng.
 */
final class VirtualDisplaySessionController {
    private static final String TAG = "VDSessionController";
    private static final java.util.concurrent.ConcurrentHashMap<Integer, Object> sRegionLifecycleLocks =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<Integer, java.util.concurrent.atomic.AtomicLong> sRegionGenerations =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static Object regionLifecycleLock(int regionId) {
        return sRegionLifecycleLocks.computeIfAbsent(regionId, ignored -> new Object());
    }

    private static long nextRegionGeneration(int regionId) {
        return sRegionGenerations
                .computeIfAbsent(regionId, ignored -> new java.util.concurrent.atomic.AtomicLong(0L))
                .incrementAndGet();
    }

    private static long currentRegionGeneration(int regionId) {
        java.util.concurrent.atomic.AtomicLong counter = sRegionGenerations.get(regionId);
        return counter != null ? counter.get() : 0L;
    }

    interface TextureHost {
        void applyCurrentTextureScale();
    }

    private final Context context;
    private final int regionId;
    private final String packageName;
    private final Handler handler;
    private final VirtualDisplayTouchBridge.Client touchBridgeClient;
    private final VdLaunchRecovery launchRecovery = new VdLaunchRecovery(SystemClock::uptimeMillis);

    private VirtualDisplayManager.Session displaySession;
    private SurfaceTexture surfaceTexture;
    private Surface surface;
    private TextureView attachedTextureView;
    private volatile boolean reordering = false;
    private volatile boolean creatingSession = false;
    private volatile boolean released = false;
    private volatile boolean previewPaused = false;

    VirtualDisplaySessionController(Context context, int regionId, String packageName, Handler handler) {
        this.context = context;
        this.regionId = regionId;
        this.packageName = packageName;
        this.handler = handler;
        this.touchBridgeClient = new VirtualDisplayTouchBridge.Client(regionId);
    }

    VirtualDisplayManager.Session getSession() {
        if (displaySession == null || !displaySession.isValid()) {
            displaySession = VirtualDisplayManager.getSession(regionId);
        }
        return displaySession;
    }

    String getPackageName() {
        return packageName;
    }

    VirtualDisplayTouchBridge.Client getTouchBridge() {
        return touchBridgeClient;
    }

    boolean isRunning() {
        return creatingSession || (displaySession != null && displaySession.isValid());
    }

    void setReordering(boolean reordering) {
        this.reordering = reordering;
    }

    void setPreviewPaused(boolean paused) {
        this.previewPaused = paused;
        VirtualDisplayManager.Session session = getSession();
        if (session != null && session.isShellBacked()) {
            session.setPreviewPaused(paused);
        }
    }

    void detach(TextureView textureView) {
        if (displaySession != null && displaySession.isShellBacked()) {
            displaySession.detachPreviewTextureView(textureView);
        }
        if (textureView != null) {
            textureView.setSurfaceTextureListener(null);
        }
        if (attachedTextureView == textureView) {
            attachedTextureView = null;
        }
        touchBridgeClient.close();
        surface = null;
        surfaceTexture = null;
    }

    void attachTextureView(TextureView textureView, TextureHost host) {
        attachedTextureView = textureView;
        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                attachedTextureView = textureView;

                // Nếu VirtualDisplay đã chạy sẵn (ví dụ vừa đưa cửa sổ lên trên cùng Z-order
                // hoặc chuyển giữa nổi <-> toàn màn hình), giữ nguyên session, KHÔNG launch lại!
                if (displaySession == null || !displaySession.isValid()) {
                    displaySession = VirtualDisplayManager.getSession(regionId);
                }
                if (displaySession != null && displaySession.isValid()) {
                    if (displaySession.isShellBacked()) {
                        textureView.setTransform(null);
                        host.applyCurrentTextureScale();
                        displaySession.setPreviewPaused(previewPaused);
                        displaySession.attachPreviewTextureView(textureView);
                    } else {
                        st.setDefaultBufferSize(
                                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT);
                        textureView.setTransform(null);
                        host.applyCurrentTextureScale();
                        if (surfaceTexture != st) {
                            surfaceTexture = st;
                            Surface newSurf = new Surface(st);
                            surface = newSurf;
                            displaySession.updateSurface(newSurf);
                        }
                    }
                    ensureTouchBridgeConnected();
                    String name = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                            .getString("name_" + regionId, "ACC " + regionId);
                    FloatingBubbleManager.registerWindow(context, regionId, -1, packageName, name + " [VD]", false);
                    FloatingBubbleManager.activateWindow(context, regionId, -1);
                    return;
                }

                if (creatingSession || released) {
                    return;
                }

                LaunchDiagnostics.record("TextureView surface available: region=" + regionId
                        + "; viewSize=" + width + "x" + height
                        + "; targetVD=" + VirtualDisplayOverlayWindow.VIRTUAL_WIDTH
                        + "x" + VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT);

                boolean useShellVd = ShellVirtualDisplayPrefs.isEnabled(context)
                        && LocalAdbClient.getInstance().isConnected();
                if (useShellVd) {
                    creatingSession = true;
                    textureView.setTransform(null);
                    host.applyCurrentTextureScale();
                    LaunchDiagnostics.runBackground("vd-shell-create-r" + regionId, () -> {
                        VirtualDisplayManager.Session shellSession = VirtualDisplayManager.createShellSession(
                                context,
                                regionId,
                                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT,
                                VirtualDisplayOverlayWindow.VIRTUAL_DPI);
                        handler.post(() -> {
                            creatingSession = false;
                            if (released) {
                                if (shellSession != null) {
                                    VirtualDisplayManager.destroySession(regionId);
                                }
                                return;
                            }
                            if (shellSession != null && shellSession.isValid()) {
                                displaySession = shellSession;
                                shellSession.setPreviewPaused(previewPaused);
                                if (attachedTextureView != null && attachedTextureView.isAvailable()) {
                                    shellSession.attachPreviewTextureView(attachedTextureView);
                                }
                                launchGameOnVirtualDisplay(shellSession.displayId);
                            } else {
                                LaunchDiagnostics.record(
                                        "ShellVD failed -> falling back to classic app VirtualDisplay: region="
                                                + regionId);
                                TextureView activeTv = attachedTextureView;
                                SurfaceTexture fallbackSt = (activeTv != null && activeTv.isAvailable())
                                        ? activeTv.getSurfaceTexture()
                                        : st;
                                if (fallbackSt != null) {
                                    createClassicSessionAndLaunch(fallbackSt, activeTv != null ? activeTv : textureView, host);
                                } else {
                                    LaunchDiagnostics.record("Classic VD fallback skipped (no SurfaceTexture): region=" + regionId);
                                }
                            }
                        });
                    });
                    return;
                }

                createClassicSessionAndLaunch(st, textureView, host);
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
                if (displaySession != null && displaySession.isShellBacked()) {
                    textureView.setTransform(null);
                    host.applyCurrentTextureScale();
                    displaySession.requestPreviewRepaint();
                    return;
                }
                // Giữ nguyên buffer SurfaceTexture ở 720x1600, tuyệt đối không cho TextureView
                // ghi đè kích thước buffer ở chế độ app VD cổ điển
                st.setDefaultBufferSize(
                        VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                        VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT);
                textureView.setTransform(null);
                host.applyCurrentTextureScale();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                if (displaySession != null && displaySession.isShellBacked()) {
                    displaySession.detachPreviewTextureView(textureView);
                    if (attachedTextureView == textureView) {
                        attachedTextureView = null;
                    }
                    if (!reordering) {
                        LaunchDiagnostics.record("ShellVD preview TextureView destroyed: region=" + regionId);
                    }
                    return true;
                }
                if (!reordering) {
                    LaunchDiagnostics.record("TextureView surface destroyed: region=" + regionId);
                }
                return false; // Giữ SurfaceTexture không bị hủy tự động cho app VD cổ điển
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
            }
        });
    }

    private void createClassicSessionAndLaunch(SurfaceTexture st, TextureView textureView, TextureHost host) {
        st.setDefaultBufferSize(
                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT);
        textureView.setTransform(null);
        host.applyCurrentTextureScale();

        surfaceTexture = st;
        surface = new Surface(st);

        displaySession = VirtualDisplayManager.createSession(
                context,
                regionId,
                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT,
                VirtualDisplayOverlayWindow.VIRTUAL_DPI,
                surface);

        if (displaySession != null) {
            launchGameOnVirtualDisplay(displaySession.displayId);
        } else {
            LaunchDiagnostics.record("Failed to create VirtualDisplay for region=" + regionId);
        }
    }

    private void launchGameOnVirtualDisplay(int displayId) {
        launchGameOnVirtualDisplay(displayId, false);
    }

    private void launchGameOnVirtualDisplay(int displayId, boolean recoveryRelaunch) {
        final long launchGen = nextRegionGeneration(regionId);
        FloatingBubbleManager.beginRegionLaunch(regionId);
        String initialName = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString("name_" + regionId, "ACC " + regionId);
        FloatingBubbleManager.registerWindow(context, regionId, -1, packageName, initialName + " [VD]", false);
        FloatingBubbleManager.activateWindow(context, regionId, -1);
        LaunchDiagnostics.runBackground("vd-launch-r" + regionId, () -> {
            synchronized (regionLifecycleLock(regionId)) {
                if (released || currentRegionGeneration(regionId) != launchGen) {
                    return;
                }
                try {
                    BlackBoxCore core = BlackBoxCore.get();
                    if (!core.isInstalled(packageName, regionId)) {
                        core.installPackageAsUser(packageName, regionId);
                    }
                    if (!core.isInstalled(packageName, regionId)) {
                        LaunchDiagnostics.record("Game not installed in region: " + regionId);
                        return;
                    }

                    LaunchDiagnostics.record("Launching APK on VirtualDisplay: region=" + regionId
                            + "; display=" + displayId + "; pkg=" + packageName);

                    // Chuẩn bị môi trường Google Services và Shared Assets trước khi phóng game
                    RegionGameHelper.prepareRegionEnvironment(context, packageName, regionId);

                    if (released || currentRegionGeneration(regionId) != launchGen) {
                        return;
                    }

                    android.os.Bundle launchBundle = VirtualDisplayManager.createLaunchOptions(displayId);
                    boolean success = core.launchApk(packageName, regionId, launchBundle);

                    handler.post(() -> {
                        if (released || currentRegionGeneration(regionId) != launchGen) {
                            return;
                        }
                        if (success) {
                            String name = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                                    .getString("name_" + regionId, "ACC " + regionId);
                            FloatingBubbleManager.registerWindow(context, regionId, -1, packageName, name + " [VD]", false);
                            FloatingBubbleManager.activateWindow(context, regionId, -1);
                            FloatingBubbleManager.bringBubbleToFront(context);
                            ensureTouchBridgeConnected();
                            LaunchDiagnostics.record("VirtualDisplay game launched successfully: region=" + regionId);
                            // launchApk only proves the engine routed the launch;
                            // the guest is started later by the broadcast /
                            // trampoline handoff, which can be lost silently.
                            // Verify the guest actually appeared (its touch
                            // bridge connects) and relaunch if it did not.
                            if (!recoveryRelaunch) {
                                launchRecovery.begin();
                            }
                            scheduleLaunchVerification(displayId, launchGen);
                        } else {
                            LaunchDiagnostics.record("launchApk returned false on VirtualDisplay: region=" + regionId);
                        }
                    });
                } catch (Throwable t) {
                    Log.e(TAG, "Lỗi phóng game vào VirtualDisplay", t);
                    LaunchDiagnostics.record("Launch error on VirtualDisplay: " + t.getMessage());
                }
            }
        });
    }

    /**
     * Hậu kiểm một lần phóng game: sau {@link VdLaunchRecovery#VERIFY_DELAY_MS},
     * nếu cầu cảm ứng chưa kết nối (tiến trình khách chưa hề xuất hiện dù
     * launchApk báo thành công) thì phóng lại theo ngân sách của
     * {@link VdLaunchRecovery}. Chuỗi kiểm tra tự vô hiệu khi cửa sổ bị đóng,
     * phiên bị thay thế (generation đổi) hoặc cầu đã đóng.
     */
    private void scheduleLaunchVerification(int displayId, long launchGen) {
        long delayMs = Math.max(0L, launchRecovery.verifyDueAtMs() - SystemClock.uptimeMillis());
        handler.postDelayed(() -> {
            if (released || currentRegionGeneration(regionId) != launchGen) {
                // Never leave this silent: in the 2026-12-06 MuMu loop run the
                // verification produced no log line at all, so it was impossible
                // to tell a disarmed chain from a superseded one after the fact.
                LaunchDiagnostics.record("VD launch verification skipped (superseded or released): region="
                        + regionId + "; display=" + displayId);
                return;
            }
            if (displaySession == null || !displaySession.isValid() || touchBridgeClient.isClosed()) {
                LaunchDiagnostics.record("VD launch verification skipped (session or bridge gone): region="
                        + regionId + "; display=" + displayId
                        + "; sessionValid=" + (displaySession != null && displaySession.isValid())
                        + "; bridgeClosed=" + touchBridgeClient.isClosed());
                return;
            }
            VdLaunchRecovery.Decision decision = launchRecovery.check(touchBridgeClient.isConnected());
            switch (decision) {
                case RELAUNCH:
                    LaunchDiagnostics.record("VD launch verification: no guest touch bridge after "
                            + (VdLaunchRecovery.VERIFY_DELAY_MS / 1000L) + "s; relaunching ("
                            + launchRecovery.relaunchesUsed() + "/" + VdLaunchRecovery.MAX_RELAUNCHES
                            + "): region=" + regionId + "; display=" + displayId);
                    launchGameOnVirtualDisplay(displayId, true);
                    break;
                case GIVE_UP:
                    LaunchDiagnostics.record("VD launch verification: guest never appeared after "
                            + VdLaunchRecovery.MAX_RELAUNCHES
                            + " relaunches; giving up: region=" + regionId + "; display=" + displayId);
                    break;
                case WAIT:
                    scheduleLaunchVerification(displayId, launchGen);
                    break;
                default:
                    break; // SETTLED / IDLE: nothing more to verify.
            }
        }, delayMs);
    }

    void ensureTouchBridgeConnected() {
        if (!touchBridgeClient.isConnected()) {
            scheduleTouchBridgeConnect(0);
        }
    }

    private void scheduleTouchBridgeConnect(int attempt) {
        if (touchBridgeClient.isClosed() || touchBridgeClient.isConnected()) {
            return;
        }
        touchBridgeClient.connectAsync();
        if (attempt < 30) {
            handler.postDelayed(() -> scheduleTouchBridgeConnect(attempt + 1), 400L);
        }
    }

    void release() {
        final long stopGen = nextRegionGeneration(regionId);
        released = true;
        creatingSession = false;
        launchRecovery.cancel();
        if (displaySession != null && displaySession.isShellBacked()) {
            displaySession.detachPreviewTextureView(attachedTextureView);
        }
        attachedTextureView = null;
        touchBridgeClient.close();
        if (displaySession != null) {
            VirtualDisplayManager.destroySessionIfCurrent(regionId, displaySession);
            displaySession = null;
        } else {
            VirtualDisplayManager.destroySession(regionId);
        }
        if (surfaceTexture != null) {
            try {
                surfaceTexture.release();
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_surface_release_" + regionId,
                        "VD SurfaceTexture release failed (region=" + regionId + "): " + t.getMessage(),
                        5_000L);
            }
            surfaceTexture = null;
        }
        FloatingBubbleManager.unregisterWindow(context, regionId, -1);

        final Context appCtx = context.getApplicationContext();
        final int targetRegion = regionId;
        final String targetPackage = packageName;
        LaunchDiagnostics.runBackground("vd-stop-r" + targetRegion, () -> {
            synchronized (regionLifecycleLock(targetRegion)) {
                if (currentRegionGeneration(targetRegion) != stopGen) {
                    LaunchDiagnostics.record("Skipped stale VD stop (reopened): region=" + targetRegion);
                    return;
                }
                try {
                    BlackBoxCore.get().stopPackage(targetPackage, targetRegion);
                    RegionGoogleServices.stopForRegion(targetRegion);
                    LaunchDiagnostics.record("Stopped VirtualDisplay package: region=" + targetRegion);
                } catch (Throwable t) {
                    LaunchDiagnostics.failure("VD stopPackage failed (region=" + targetRegion + ")", t);
                }

                try {
                    android.app.ActivityManager am = (android.app.ActivityManager) appCtx.getSystemService(Context.ACTIVITY_SERVICE);
                    if (am != null) {
                        for (android.app.ActivityManager.AppTask task : am.getAppTasks()) {
                            android.app.ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                            if (info != null && matchesRegionProxyTask(info.baseIntent, targetRegion)) {
                                task.finishAndRemoveTask();
                            }
                        }
                    }
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "vd_task_cleanup_" + targetRegion,
                            "VD proxy task cleanup skipped (region=" + targetRegion + "): " + t.getClass().getSimpleName(),
                            5_000L);
                }
            }
        });
    }

    static boolean matchesRegionProxyTask(android.content.Intent baseIntent, int targetRegionId) {
        if (baseIntent == null || targetRegionId <= 0) {
            return false;
        }
        android.content.ComponentName comp = baseIntent.getComponent();
        String className = (comp != null) ? comp.getClassName() : null;
        int stubUserId = baseIntent.getIntExtra("_B_|_user_id_", -1);
        int explicitUserId = baseIntent.getIntExtra("userId", -1);
        android.net.Uri uri = baseIntent.getData();
        String uriScheme = (uri != null) ? uri.getScheme() : null;
        String uriHost = (uri != null) ? uri.getHost() : null;
        String uriSegment = (uri != null) ? uri.getLastPathSegment() : null;
        return matchesRegionProxyTaskFields(
                className, stubUserId, explicitUserId, uriScheme, uriHost, uriSegment, targetRegionId);
    }

    static boolean matchesRegionProxyTaskFields(
            String className,
            int stubUserId,
            int explicitUserId,
            String uriScheme,
            String uriHost,
            String uriSegment,
            int targetRegionId
    ) {
        if (targetRegionId <= 0 || className == null || !className.contains("ProxyActivity")) {
            return false;
        }
        if (stubUserId == targetRegionId || explicitUserId == targetRegionId) {
            return true;
        }
        if ("region".equals(uriScheme) && "window".equals(uriHost) && uriSegment != null) {
            try {
                return Integer.parseInt(uriSegment) == targetRegionId;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }
}
