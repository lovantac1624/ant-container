package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.TextureView;
import com.xepgach.VirtualDisplayXepGachController;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import top.niunaijun.blackbox.BlackBoxCore;
import vn.antcontainer.FloatingBubbleManager;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.OverlayDisplayContext;
import vn.antcontainer.OverlayRemoval;
import vn.antcontainer.RegionGame;
import vn.antcontainer.RegionGoogleServices;
import vn.antcontainer.adb.LocalAdbClient;
import vn.antcontainer.automate.VirtualDisplayAutoMateController;
import vn.antcontainer.databinding.VirtualDisplayOverlayWindowBinding;

/**
 * Cửa sổ nổi hiển thị Màn hình ảo (VirtualDisplay Overlay Window).
 *
 * - Điều phối vòng đời SurfaceTexture/VirtualDisplay qua {@link VirtualDisplaySessionController}.
 * - Điều phối phóng to toàn màn hình / thu nhỏ ngầm qua {@link VirtualDisplayWindowState}.
 * - Auto-Clicker trong khung màn hình ảo gửi chạm 120Hz trực tiếp vào VirtualDisplay kể cả khi ẩn ngầm.
 */
public class VirtualDisplayOverlayWindow {
    private static final String TAG = "VDOverlayWindow";

    // Chuẩn tỷ lệ 9:20 (20f / 9f = 2.222222f) cho game The Ants và dòng máy Samsung
    public static final float ASPECT_RATIO = 20f / 9f;
    public static final int VIRTUAL_WIDTH = 720;
    public static final int VIRTUAL_HEIGHT = 1600; // 720 * (20 / 9) = 1600 tròn trĩnh
    public static final int VIRTUAL_DPI = 320; // 720px @320dpi = 360dp ngang, khớp logic 1080px @480dpi của màn hình thật

    private static final Map<Integer, VirtualDisplayOverlayWindow> sActiveWindows = new ConcurrentHashMap<>();
    private static volatile int sTopRegionId = -1;

    private final Context context;
    private final Context overlayContext;
    private final int regionId;
    private final WindowManager windowManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;

    private final VirtualDisplayWindowState windowState;
    private final VirtualDisplaySessionController sessionController;

    private FrameLayout rootLayout;
    private GradientDrawable rootBg;
    private LinearLayout headerView;
    private FrameLayout textureContainer;
    private TextureView textureView;
    private FrameLayout autoClickOverlay;
    private FrameLayout xepGachOverlay;
    private TextView titleView;
    private TextView btnMaximize;
    private TextView btnAutoClick;
    private TextView btnAutoMate;
    private TextView btnXepGach;
    private View resizeHandle;

    private VirtualDisplayAutoClicker autoClicker;
    private VirtualDisplayAutoMateController autoMateController;
    private VirtualDisplayXepGachController xepGachController;
    private VirtualDisplayInlineInputBar inlineInputBar;
    private boolean inlineKeyboardActive = false;
    // True while this windowed window holds key focus on loan: windowed
    // windows are created FLAG_NOT_FOCUSABLE (so they never steal keys
    // from other apps), which also made the phone's Back key
    // unreachable for the game. A texture touch grants key focus;
    // losing window focus returns the flag.
    private boolean keyFocusGranted = false;
    // True while the AutoMate variable panel hosted inside this
    // window holds a focus loan: the panel's text fields need a
    // focusable window to open the soft keyboard. A sibling loan to
    // keyFocusGranted, driven by the execution overlay through the
    // AutoMate controller (grant on panel expand, revoke on collapse /
    // run end); the flag is restored on revoke unless another loan
    // (key focus, inline IME) currently owns the window's focus.
    private boolean panelFocusGranted = false;
    private boolean inlineSyncedViaBridge = false;
    private long inlineKeyboardOpenedAtMs = 0L;
    private boolean isReordering = false;
    private boolean reorderPending = false;

    private final VirtualDisplayWindowGestures.Host gestureHost = new VirtualDisplayWindowGestures.Host() {
        @Override public boolean isMaximized() { return windowState.isMaximized; }
        @Override public int getActualHeaderHeight() { return VirtualDisplayOverlayWindow.this.getActualHeaderHeight(); }
        @Override public int getBorderPx() { return windowState.borderPx; }
        @Override public WindowManager getWindowManager() { return windowManager; }
        @Override public WindowManager.LayoutParams getWindowParams() { return windowState.windowParams; }
        @Override public View getRootLayout() { return rootLayout; }
        @Override public VirtualDisplayManager.Session getDisplaySession() { return sessionController.getSession(); }
        @Override public VirtualDisplayTouchBridge.Client getTouchBridgeClient() { return sessionController.getTouchBridge(); }
        @Override public void onWindowMoved(int x, int y) { windowState.onWindowMoved(x, y); }
        @Override public void onWindowResized(int width, int height) { windowState.onWindowResized(width, height); }
        @Override public void bringToFront() { VirtualDisplayOverlayWindow.this.bringToFront(); }
        @Override public void bringToFrontIfNotTop() {
            if (sTopRegionId != regionId) {
                handler.post(VirtualDisplayOverlayWindow.this::bringToFront);
            }
        }
        @Override public View getTextureContainer() { return textureContainer; }
        @Override public boolean onTextureTouchDown() {
            if (inlineKeyboardActive) {
                closeInlineKeyboard();
                return true;
            }
            grantKeyFocus();
            return false;
        }
        @Override public int[] getRealScreenSize() { return windowState.getRealScreenSize(); }
    };

    public static boolean isRunning(int regionId) {
        if (RegionFullscreenActivity.isRunning(regionId)) {
            return true;
        }
        VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
        return win != null && win.sessionController.isRunning();
    }

    public static boolean isFullscreen(int regionId) {
        if (RegionFullscreenActivity.isRunning(regionId)) {
            return true;
        }
        VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
        return win != null && win.windowState.isMaximized;
    }

    public static int getFirstRunningRegion() {
        for (Map.Entry<Integer, VirtualDisplayOverlayWindow> e : sActiveWindows.entrySet()) {
            VirtualDisplayOverlayWindow win = e.getValue();
            if (win != null && win.sessionController.isRunning()) {
                return e.getKey();
            }
        }
        return -1;
    }

    public static void toggleAutoClick(int regionId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.toggleAutoClick(regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                if (win.windowState.isMinimized) {
                    win.doRestore();
                }
                win.toggleAutoClick();
            }
        });
    }

    public static void toggleAutoMate(int regionId) {
        LaunchDiagnostics.record("VirtualDisplayOverlayWindow.toggleAutoMate: region=" + regionId);
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.toggleAutoMate(regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                if (win.windowState.isMinimized) {
                    win.doRestore();
                }
                win.toggleAutoMate();
            } else {
                LaunchDiagnostics.record("toggleAutoMate ignored: no active window for region=" + regionId);
            }
        });
    }

    public static void toggleXepGach(int regionId) {
        LaunchDiagnostics.record("VirtualDisplayOverlayWindow.toggleXepGach: region=" + regionId);
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.toggleXepGach(regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                if (win.windowState.isMinimized) {
                    win.doRestore();
                }
                win.toggleXepGach();
            } else {
                LaunchDiagnostics.record("toggleXepGach ignored: no active window for region=" + regionId);
            }
        });
    }

    public static void showInput(Context context, int regionId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.showInput(context, regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null && !win.windowState.isMinimized && win.rootLayout != null && win.rootLayout.isAttachedToWindow()) {
                win.openInlineKeyboard();
                return;
            }
            LaunchDiagnostics.record("SHOW_INPUT ignored: no visible VD window for region=" + regionId);
        });
    }

    public static void hideInput(int regionId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.hideInput(regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                win.closeInlineKeyboardFromGame();
            }
        });
    }

    public static void applyAdbFullscreen(boolean fullscreen) {
        VirtualDisplayWindowState.applyAdbFullscreen(fullscreen);
    }

    public static void restoreAdbFullscreenIfStale() {
        VirtualDisplayWindowState.restoreAdbFullscreenIfStale();
    }

    public static VirtualDisplayOverlayWindow get(int regionId) {
        return sActiveWindows.get(regionId);
    }

    public static void onImeVisibilityChanged(int regionId, int imeHeight) {
        VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
        if (win != null) {
            win.handleImeInsets(imeHeight);
        }
    }

    public void handleImeInsets(int imeHeight) {
        // Không co/đẩy cửa sổ theo Gboard ở cả chế độ toàn màn hình lẫn cửa sổ nổi
    }

    public static void show(Context context, int regionId, String packageName) {
        show(context, regionId, packageName, false);
    }

    public static void show(Context context, int regionId, String packageName, boolean startFullscreen) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.bringToFront(context, regionId);
                return;
            }
            VirtualDisplayOverlayWindow existing = sActiveWindows.get(regionId);
            if (existing != null) {
                if (existing.windowState.isMinimized) {
                    existing.doRestore();
                }
                if (startFullscreen && !existing.windowState.isMaximized) {
                    existing.toggleMaximize();
                } else if (!startFullscreen && existing.windowState.isMaximized) {
                    existing.toggleMaximize();
                }
                existing.bringToFront();
                return;
            }

            if (!LocalAdbClient.getInstance().isConnected()) {
                LaunchDiagnostics.record(
                        "VirtualDisplay blocked (ADB not connected): region=" + regionId + " -> fullscreen");
                FloatingBubbleManager.openFullscreenWithoutAdb(context, regionId);
                return;
            }

            vn.antcontainer.RegionMemoryOptimizer.enforceWindowRotationBeforeOpen(context, regionId);
            VirtualDisplayOverlayWindow window = new VirtualDisplayOverlayWindow(context, regionId, packageName);
            sActiveWindows.put(regionId, window);
            window.createAndAttach(startFullscreen);
            vn.antcontainer.RegionMemoryOptimizer.onRegionVisible(context, regionId);
        });
    }

    public static void restore(int regionId) {
        VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
        if (win != null) {
            win.doRestore();
            win.bringToFront();
        }
    }

    public static boolean switchRegion(int sourceRegion, int targetRegion) {
        VirtualDisplayOverlayWindow win = sActiveWindows.remove(sourceRegion);
        if (win != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                Context ctx = win.context;
                win.destroy();
                SharedPreferences prefs = ctx.getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
                String targetPkg = RegionGame.get(prefs, targetRegion);
                show(ctx, targetRegion, targetPkg, false);
            });
            return true;
        }
        return false;
    }

    public static void showFullscreen(int regionId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                if (win.windowState.isMinimized) {
                    win.doRestore();
                }
                if (!win.windowState.isMaximized) {
                    win.toggleMaximize();
                }
                win.bringToFront();
            } else if (RegionFullscreenActivity.isRunning(regionId)) {
                Context ctx = top.niunaijun.blackbox.BlackBoxCore.getContext();
                if (ctx != null) {
                    RegionFullscreenActivity.bringToFront(ctx, regionId);
                }
            } else {
                Context ctx = top.niunaijun.blackbox.BlackBoxCore.getContext();
                if (ctx != null) {
                    String pkg = RegionGame.get(ctx.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), regionId);
                    show(ctx, regionId, pkg, true);
                }
            }
        });
    }

    public static void restoreFloating(int regionId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.switchToWindowed(regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                if (win.windowState.isMinimized) win.doRestore();
                if (win.windowState.isMaximized) win.toggleMaximize();
                win.bringToFront();
            }
        });
    }

    public static void minimize(int regionId) {
        if (RegionFullscreenActivity.isRunning(regionId)) {
            RegionFullscreenActivity.minimize(regionId);
            return;
        }
        VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
        if (win != null) {
            win.doMinimize();
        }
    }

    public static void close(int regionId) {
        if (RegionFullscreenActivity.isRunning(regionId)) {
            RegionFullscreenActivity.close(regionId);
        }
        VirtualDisplayOverlayWindow win = sActiveWindows.remove(regionId);
        if (win != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                win.destroy();
            } else {
                new Handler(Looper.getMainLooper()).post(win::destroy);
            }
        }
    }

    public static void closeAndAwait(int regionId) {
        VirtualDisplayOverlayWindow win = sActiveWindows.remove(regionId);
        if (win == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            win.destroy();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                win.destroy();
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static void closeAll() {
        for (Integer id : sActiveWindows.keySet()) {
            close(id);
        }
    }

    private VirtualDisplayOverlayWindow(Context context, int regionId, String packageName) {
        this.context = context.getApplicationContext();
        this.overlayContext = OverlayDisplayContext.forDefaultDisplay(this.context);
        this.regionId = regionId;
        this.windowManager = (WindowManager) this.overlayContext.getSystemService(Context.WINDOW_SERVICE);
        this.density = this.overlayContext.getResources().getDisplayMetrics().density;
        this.windowState = new VirtualDisplayWindowState(this.overlayContext, regionId, windowManager, density);
        this.sessionController = new VirtualDisplaySessionController(this.context, regionId, packageName, handler);
    }

    private int getActualHeaderHeight() {
        return (headerView != null && headerView.getHeight() > 0) ? headerView.getHeight() : windowState.headerHeightPx;
    }

    private void applyTextureScale(int containerW, int containerH) {
        if (textureView == null) return;
        textureView.setScaleX(1f);
        textureView.setScaleY(1f);
        textureView.setTranslationX(0f);
        textureView.setTranslationY(0f);
        textureView.setTransform(null);
    }

    private void createAndAttach(boolean startFullscreen) {
        WindowManager.LayoutParams lp = windowState.createInitialLayoutParams(startFullscreen);
        rootLayout = buildLayout();
        rootLayout.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
            if (!hasFocus) {
                releaseKeyFocus();
            }
        });
        if (startFullscreen) {
            windowState.applyModeChrome(true, rootLayout, rootBg, headerView, btnMaximize, resizeHandle);
        }

        rootLayout.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.post(() -> v.requestFocus());
                if (windowState.isMaximized) {
                    VirtualDisplayWindowGestures.applyFullscreenSystemUi(v, true);
                    v.requestApplyInsets();
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {}
        });

        try {
            windowManager.addView(rootLayout, lp);
            sTopRegionId = regionId;
            if (startFullscreen) {
                VirtualDisplayWindowGestures.applyFullscreenSystemUi(rootLayout, true);
                rootLayout.requestApplyInsets();
            }
            FloatingBubbleManager.bringBubbleToFront(context);
            FloatingBubbleManager.beginRegionLaunch(regionId);
            String name = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                    .getString("name_" + regionId, "ACC " + regionId);
            FloatingBubbleManager.registerWindow(context, regionId, -1, sessionController.getPackageName(), name + " [VD]", false);
            FloatingBubbleManager.activateWindow(context, regionId, -1);
            LaunchDiagnostics.record("VirtualDisplay overlay view attached: region=" + regionId
                    + "; fullscreen=" + startFullscreen);
        } catch (Throwable t) {
            Log.e(TAG, "Lỗi addView cho overlay window region " + regionId, t);
            LaunchDiagnostics.record("Overlay addView error: " + t.getMessage());
            sActiveWindows.remove(regionId);
        }
    }

    private boolean hasOtherVisibleWindows() {
        for (VirtualDisplayOverlayWindow other : sActiveWindows.values()) {
            if (other != null && other != this
                    && !other.windowState.isMinimized
                    && other.rootLayout != null
                    && other.rootLayout.isAttachedToWindow()) {
                return true;
            }
        }
        return false;
    }

    public void bringToFront() {
        if (rootLayout == null || !rootLayout.isAttachedToWindow() || isReordering) return;
        if (sTopRegionId == regionId) return;
        if (!hasOtherVisibleWindows()) {
            sTopRegionId = regionId;
            FloatingBubbleManager.bringBubbleToFront(context);
            return;
        }
        if (reorderPending) return;
        reorderPending = true;
        handler.post(this::performBringToFrontReorder);
    }

    private void performBringToFrontReorder() {
        reorderPending = false;
        if (sActiveWindows.get(regionId) != this
                || rootLayout == null
                || !rootLayout.isAttachedToWindow()
                || sTopRegionId == regionId) {
            return;
        }
        if (!hasOtherVisibleWindows()) {
            sTopRegionId = regionId;
            FloatingBubbleManager.bringBubbleToFront(context);
            return;
        }
        isReordering = true;
        sessionController.setReordering(true);
        try {
            boolean detached = OverlayRemoval.remove(
                    rootLayout,
                    windowManager::removeViewImmediate,
                    View::isAttachedToWindow);
            if (!detached) {
                LaunchDiagnostics.recordThrottled(
                        "vd_bring_to_front_" + regionId,
                        "VD bringToFront deferred (region=" + regionId + "): view still attached",
                        5_000L);
                return;
            }
            windowManager.addView(rootLayout, windowState.windowParams);
            if (windowState.isMaximized) {
                VirtualDisplayWindowGestures.applyFullscreenSystemUi(rootLayout, true);
                rootLayout.requestApplyInsets();
            }
            sTopRegionId = regionId;
            FloatingBubbleManager.bringBubbleToFront(context);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "vd_bring_to_front_" + regionId,
                    "VD bringToFront failed (region=" + regionId + "): " + t.getMessage(),
                    5_000L);
        } finally {
            isReordering = false;
            sessionController.setReordering(false);
        }
    }

    @SuppressWarnings("deprecation")
    private FrameLayout buildLayout() {
        VirtualDisplayOverlayWindowBinding binding =
                VirtualDisplayOverlayWindowBinding.inflate(LayoutInflater.from(overlayContext));
        FrameLayout root = binding.vdRootLayout;
        rootBg = new GradientDrawable();
        rootBg.setColor(Color.parseColor("#0F172A"));
        rootBg.setCornerRadius(1.5f * density);
        rootBg.setStroke(windowState.borderPx, Color.parseColor("#38BDF8"));
        root.setBackground(rootBg);
        root.setPadding(windowState.borderPx, windowState.borderPx, windowState.borderPx, windowState.borderPx);
        root.setClipToOutline(false);
        root.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                // Không đóng IME khi nhận ACTION_OUTSIDE vì chạm vào phím Gboard cũng phát ACTION_OUTSIDE
                // tới cửa sổ nổi; việc đóng khi bấm sang app khác được xử lý qua mất window focus.
                return false;
            }
            if (textureContainer != null && textureContainer.getWidth() > 0 && textureContainer.getHeight() > 0) {
                int[] loc = new int[2];
                textureContainer.getLocationOnScreen(loc);
                float clX = Math.max(0f, Math.min(textureContainer.getWidth() - 1, ev.getRawX() - loc[0]));
                float clY = Math.max(0f, Math.min(textureContainer.getHeight() - 1, ev.getRawY() - loc[1]));
                MotionEvent clamped = MotionEvent.obtain(ev.getDownTime(), ev.getEventTime(), ev.getAction(), clX, clY, ev.getMetaState());
                boolean handled = textureContainer.dispatchTouchEvent(clamped);
                clamped.recycle();
                return handled;
            }
            return false;
        });
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (windowState.isMaximized) {
                v.setPadding(0, 0, 0, 0);
            } else {
                v.setPadding(windowState.borderPx, windowState.borderPx, windowState.borderPx, windowState.borderPx);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlineKeyboardActive && inlineInputBar != null) {
                boolean imeVisible = insets.isVisible(android.view.WindowInsets.Type.ime());
                int imeHeight = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                if (imeVisible && imeHeight <= 0) {
                    try {
                        imeHeight = windowManager.getCurrentWindowMetrics()
                                .getWindowInsets()
                                .getInsets(android.view.WindowInsets.Type.ime()).bottom;
                    } catch (Throwable ignored) {
                    }
                }
                updateInlineBarForImeHeight(imeVisible, imeHeight);
            }
            return insets;
        });

        headerView = binding.vdHeaderView;
        headerView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            if (h > 0 && h != windowState.headerHeightPx && !windowState.isMaximized) {
                windowState.headerHeightPx = h;
                int borderTotal = windowState.borderPx * 2;
                int expectedH = Math.round((windowState.windowWidth - borderTotal) * ASPECT_RATIO) + h + borderTotal;
                if (Math.abs(expectedH - windowState.windowHeight) > 2
                        && windowState.windowParams != null && rootLayout != null) {
                    windowState.windowHeight = expectedH;
                    windowState.windowParams.height = expectedH;
                    rootLayout.post(() -> {
                        try {
                            windowManager.updateViewLayout(rootLayout, windowState.windowParams);
                        } catch (Throwable err) {
                            LaunchDiagnostics.recordThrottled(
                                    "vd_header_relayout_" + regionId,
                                    "VD header height update failed (region=" + regionId + "): " + err.getMessage(),
                                    5_000L);
                        }
                    });
                }
            }
        });

        titleView = binding.vdTitleView;
        String customName = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString("name_" + regionId, "ACC " + regionId);
        titleView.setText(customName);

        btnAutoClick = binding.vdBtnAutoClick;
        btnAutoClick.setOnClickListener(v -> toggleAutoClick());
        btnAutoMate = binding.vdBtnAutoMate;
        btnAutoMate.setOnClickListener(v -> toggleAutoMate());
        // A plain tap toggles the FULL AutoMate Studio as a floating
        // window INSIDE this machine's VD area (pinned to this region);
        // long-press opens the Studio ACTIVITY pinned to this region
        // (full-screen fallback path).
        btnAutoMate.setOnLongClickListener(v -> {
            openAutoMateStudio();
            return true;
        });
        btnAutoMate.setTooltipText("Chạm: mở Studio AutoMate trong máy này · Nhấn giữ: mở Studio toàn màn hình");
        btnXepGach = binding.vdBtnXepGach;
        btnXepGach.setOnClickListener(v -> toggleXepGach());
        binding.vdBtnMinimize.setOnClickListener(v -> doMinimize());
        btnMaximize = binding.vdBtnMaximize;
        btnMaximize.setOnClickListener(v -> toggleMaximize());
        binding.vdBtnClose.setOnClickListener(v -> close(regionId));
        VirtualDisplayWindowGestures.setupWindowDrag(headerView, gestureHost);

        textureContainer = binding.vdTextureContainer;
        textureContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                applyTextureScale(r - l, b - t));

        textureView = binding.vdTextureView;
        // QUAN TRỌNG: opaque=true cho TextureView để Android Hardware Renderer tối ưu lớp quad 120Hz không bị chớp nháy
        textureView.setOpaque(true);
        sessionController.attachTextureView(textureView, () -> {
            if (textureContainer != null) {
                applyTextureScale(textureContainer.getWidth(), textureContainer.getHeight());
            }
            if (windowState != null && windowState.isMaximized) {
                VirtualDisplayWindowState.applyAdbFullscreen(true);
            }
        });
        textureView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        autoClickOverlay = binding.vdAutoClickOverlay;
        xepGachOverlay = binding.vdXepGachOverlay;
        autoClicker = new VirtualDisplayAutoClicker(
                context,
                autoClickOverlay,
                regionId,
                new VirtualDisplayAutoClicker.SessionProvider() {
                    @Override public VirtualDisplayManager.Session getSession() { return sessionController.getSession(); }
                    @Override public VirtualDisplayTouchBridge.Client getTouchBridge() { return sessionController.getTouchBridge(); }
                    @Override public boolean isMinimized() { return windowState.isMinimized; }
                },
                this::updateAutoClickUi);
        autoMateController = new VirtualDisplayAutoMateController(
                context,
                regionId,
                this::updateAutoMateUi,
                this::setAutoMatePanelFocusNeeded);
        autoMateController.setPanelContainer(binding.vdAutoMateOverlay);
        xepGachController = new VirtualDisplayXepGachController(
                context,
                regionId,
                xepGachOverlay,
                textureView,
                VIRTUAL_WIDTH,
                VIRTUAL_HEIGHT,
                () -> sessionController.getTouchBridge(),
                this::updateXepGachUi,
                () -> sessionController.getSession());

        inlineInputBar = new VirtualDisplayInlineInputBar(overlayContext, density, new VirtualDisplayInlineInputBar.Callbacks() {
            @Override
            public void onTextDelta(int deleteBeforeCursor, String insertText) {
                sendInlineDelta(deleteBeforeCursor, insertText);
            }

            @Override
            public void onSubmit(String fullBufferedText) {
                sendInlineSubmit(fullBufferedText);
                closeInlineKeyboard();
            }

            @Override
            public void onDismissRequested() {
                closeInlineKeyboard();
            }
        });
        inlineInputBar.attachTo(textureContainer);

        VirtualDisplayWindowGestures.setupTextureTouch(density, textureContainer, gestureHost);

        root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        root.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    VirtualDisplayTouchBridge.Client bridge = sessionController.getTouchBridge();
                    LaunchDiagnostics.recordThrottled("vd_back_key_" + regionId,
                            "VD back key received: region=" + regionId
                                    + "; bridgeConnected=" + (bridge != null && bridge.isConnected()),
                            5_000L);
                    if (bridge != null && bridge.isConnected()) {
                        bridge.sendKeyEvent(KeyEvent.KEYCODE_BACK);
                    } else {
                        LocalAdbClient.getInstance().keyevent(getDisplayId(), KeyEvent.KEYCODE_BACK);
                    }
                }
                return true;
            }
            VirtualDisplayTouchBridge.Client bridge = sessionController.getTouchBridge();
            if (bridge != null && bridge.isConnected()) {
                bridge.sendKeyEvent(keyCode, event.getAction());
                return true;
            }
            int displayId = getDisplayId();
            if (displayId > 0 && event.getAction() == KeyEvent.ACTION_DOWN) {
                LocalAdbClient.getInstance().keyevent(displayId, keyCode);
                return true;
            }
            return false;
        });

        resizeHandle = VirtualDisplayWindowGestures.createResizeHandle(context, density);
        binding.vdResizeSlot.addView(resizeHandle, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        binding.vdResizeSlot.bringToFront();
        VirtualDisplayWindowGestures.setupWindowResize(context, density, resizeHandle, gestureHost);

        return root;
    }

    public int getDisplayId() {
        VirtualDisplayManager.Session session = sessionController.getSession();
        return (session != null && session.isValid()) ? session.displayId : -1;
    }

    TextureView getCaptureTexture() {
        return textureView;
    }

    public int getRegionId() {
        return regionId;
    }

    public VirtualDisplayTouchBridge.Client getTouchBridge() {
        return sessionController != null ? sessionController.getTouchBridge() : null;
    }

    public boolean isMaximized() {
        return windowState != null && windowState.isMaximized;
    }

    public boolean isMinimized() {
        return windowState != null && windowState.isMinimized;
    }

    public static VirtualDisplayOverlayWindow getTopActiveWindow() {
        if (sTopRegionId > 0) {
            VirtualDisplayOverlayWindow win = sActiveWindows.get(sTopRegionId);
            if (win != null && !win.windowState.isMinimized) {
                return win;
            }
        }
        for (VirtualDisplayOverlayWindow win : sActiveWindows.values()) {
            if (win != null && !win.windowState.isMinimized) {
                return win;
            }
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    public void openInlineKeyboard() {
        if (rootLayout == null || !rootLayout.isAttachedToWindow() || inlineInputBar == null || windowState.isMinimized) {
            return;
        }
        boolean alreadyActive = inlineKeyboardActive;
        // Đóng bàn phím của các cửa sổ nổi khác để tránh tranh chấp IME focus
        for (VirtualDisplayOverlayWindow other : sActiveWindows.values()) {
            if (other != null && other != this && other.inlineKeyboardActive) {
                other.closeInlineKeyboard();
            }
        }
        if (!alreadyActive) {
            // Đưa cửa sổ này lên lớp trên cùng TRƯỚC khi mở Gboard để Android nâng Gboard lên trên mọi overlay
            if (sTopRegionId != regionId && hasOtherVisibleWindows() && !isReordering) {
                performBringToFrontReorder();
            } else {
                sTopRegionId = regionId;
            }
            inlineKeyboardActive = true;
            inlineSyncedViaBridge = false;
            inlineKeyboardOpenedAtMs = android.os.SystemClock.uptimeMillis();
            VirtualDisplayTouchBridge.Client bridge = getTouchBridge();
            if (bridge != null && !bridge.isConnected()) {
                bridge.connectAsync();
            }
        }

        // Nhả focus của rootLayout để chỉ proxyInput giữ IME focus (tránh rootLayout tranh focus ở chế độ toàn màn hình)
        rootLayout.setFocusable(false);
        rootLayout.setFocusableInTouchMode(false);

        WindowManager.LayoutParams lp = windowState.windowParams;
        if (lp != null) {
            lp.flags &= ~(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                    | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
            if (windowState.isMaximized) {
                // Tạm gỡ FLAG_FULLSCREEN / FLAG_LAYOUT_NO_LIMITS / IMMERSIVE_STICKY để Gboard luôn nổi lên trên ở toàn màn hình
                lp.flags &= ~(WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            }
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
            try {
                windowManager.updateViewLayout(rootLayout, lp);
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_inline_ime_open_" + regionId,
                        "VD direct IME focus update failed: " + t.getClass().getSimpleName(),
                        5_000L);
            }
            if (windowState.isMaximized) {
                VirtualDisplayWindowGestures.applyFullscreenSystemUi(rootLayout, false);
            }
        }

        int containerW = (textureContainer != null && textureContainer.getWidth() > 0)
                ? textureContainer.getWidth()
                : (lp != null ? lp.width : 0);
        inlineInputBar.show(containerW);
        if (rootLayout != null) {
            rootLayout.requestApplyInsets();
        }
    }

    // Grants this windowed window key focus so the phone's hardware
    // Back (and other keys) reach the root key listener and are
    // forwarded into the game. Windowed windows start
    // FLAG_NOT_FOCUSABLE on purpose; the grant lasts only while the
    // window keeps window focus (releaseKeyFocus on focus loss), so
    // an untouched floating window never eats keys meant for other
    // apps. Fullscreen windows are focusable already.
    private void grantKeyFocus() {
        if (rootLayout == null || windowState.isMaximized) {
            return;
        }
        WindowManager.LayoutParams lp = windowState.windowParams;
        if (lp == null || !rootLayout.isAttachedToWindow()) {
            return;
        }
        if ((lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) {
            rootLayout.requestFocus();
            return;
        }
        lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try {
            windowManager.updateViewLayout(rootLayout, lp);
            keyFocusGranted = true;
            rootLayout.requestFocus();
            LaunchDiagnostics.recordThrottled("vd_key_focus_" + regionId,
                    "VD key focus granted: region=" + regionId, 10_000L);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled("vd_key_focus_fail_" + regionId,
                    "VD key focus grant failed: region=" + regionId
                            + " (" + t.getClass().getSimpleName() + ")", 10_000L);
        }
    }

    private void releaseKeyFocus() {
        if (!keyFocusGranted || windowState.isMaximized || inlineKeyboardActive
                || panelFocusGranted) {
            return;
        }
        keyFocusGranted = false;
        WindowManager.LayoutParams lp = windowState.windowParams;
        if (lp == null || rootLayout == null || !rootLayout.isAttachedToWindow()) {
            return;
        }
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        try {
            windowManager.updateViewLayout(rootLayout, lp);
            LaunchDiagnostics.recordThrottled("vd_key_focus_rel_" + regionId,
                    "VD key focus released: region=" + regionId, 10_000L);
        } catch (Throwable ignored) {
        }
    }

    // Entry point for the AutoMate controller: the execution overlay
    // hosted inside this window asks for a focusable window while its
    // variable panel (with text fields) is presented, and hands the
    // loan back when the panel collapses or the run's control is
    // dismissed. Same loan pattern as grantKeyFocus/releaseKeyFocus —
    // the windowed window's FLAG_NOT_FOCUSABLE is cleared for the
    // duration and restored on revoke, unless another loan (key focus
    // or the inline IME) owns the window's focus at that moment.
    // Maximized windows are focusable already and stay untouched.
    public void setAutoMatePanelFocusNeeded(boolean needed) {
        if (needed) {
            grantPanelFocus();
        } else {
            revokePanelFocus();
        }
    }

    private void grantPanelFocus() {
        if (panelFocusGranted) {
            return;
        }
        panelFocusGranted = true;
        LaunchDiagnostics.record(
                "AutoMateVD window focus granted for variable panel: region=" + regionId);
        if (windowState.isMaximized || inlineKeyboardActive) {
            return;
        }
        WindowManager.LayoutParams lp = windowState.windowParams;
        if (lp == null) {
            return;
        }
        // Note: rootLayout may still be null / detached here — the
        // controller is created inside buildLayout(), before the
        // window is added, and the registry replays an already-open
        // panel's need at that moment. The params object is the very
        // one createAndAttach passes to addView, so mutating its
        // flags is enough for the window to come up focusable; only
        // the live-update calls below need an attached root.
        boolean attached = rootLayout != null && rootLayout.isAttachedToWindow();
        if ((lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) {
            // Another loan (key focus) already keeps the window
            // focusable; the panel simply shares it.
            if (attached) {
                rootLayout.requestFocus();
            }
            return;
        }
        lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (!attached) {
            return;
        }
        try {
            windowManager.updateViewLayout(rootLayout, lp);
            rootLayout.requestFocus();
        } catch (Throwable t) {
            LaunchDiagnostics.record("AutoMateVD window focus grant failed: region="
                    + regionId + " (" + t.getClass().getSimpleName() + ")");
        }
    }

    private void revokePanelFocus() {
        if (!panelFocusGranted) {
            return;
        }
        panelFocusGranted = false;
        LaunchDiagnostics.record(
                "AutoMateVD window focus revoked for variable panel: region=" + regionId);
        if (windowState.isMaximized || inlineKeyboardActive || keyFocusGranted) {
            // Another loan still owns the window's focus (or the
            // window needs none); the pre-grant flag state is whatever
            // that loan dictates, so there is nothing to restore.
            return;
        }
        WindowManager.LayoutParams lp = windowState.windowParams;
        if (lp == null) {
            return;
        }
        // Restore exactly the pre-grant state: a windowed window sits
        // at FLAG_NOT_FOCUSABLE whenever no loan is active.
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (rootLayout == null || !rootLayout.isAttachedToWindow()) {
            return;
        }
        try {
            windowManager.updateViewLayout(rootLayout, lp);
        } catch (Throwable ignored) {
        }
    }

    public void closeInlineKeyboardFromGame() {
        if (!inlineKeyboardActive) {
            return;
        }
        // Tránh game đóng/mở focus nhấp nháy trong 400ms đầu ngay lúc vừa mở ô nhập
        if (android.os.SystemClock.uptimeMillis() - inlineKeyboardOpenedAtMs < 400L) {
            return;
        }
        closeInlineKeyboard();
    }

    @SuppressWarnings("deprecation")
    public void closeInlineKeyboard() {
        if (!inlineKeyboardActive && (inlineInputBar == null || !inlineInputBar.isVisible())) {
            return;
        }
        inlineKeyboardActive = false;
        inlineSyncedViaBridge = false;
        vn.antcontainer.ContainerApplication.markInputDismissed();
        if (inlineInputBar != null) {
            inlineInputBar.hide();
        }
        if (rootLayout != null) {
            rootLayout.setFocusable(true);
            rootLayout.setFocusableInTouchMode(true);
        }
        WindowManager.LayoutParams lp = windowState.windowParams;
        if (lp != null && rootLayout != null && rootLayout.isAttachedToWindow()) {
            if (!windowState.isMaximized && !panelFocusGranted) {
                lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            }
            lp.flags &= ~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            if (windowState.isMaximized && !windowState.isMinimized) {
                int[] realScreen = windowState.getRealScreenSize();
                lp.x = 0;
                lp.y = 0;
                lp.width = realScreen[0];
                lp.height = realScreen[1];
                lp.flags |= WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                VirtualDisplayWindowState.applyUnrestrictedOverlayInsets(lp);
            }
            try {
                windowManager.updateViewLayout(rootLayout, lp);
                if (windowState.isMaximized && !windowState.isMinimized) {
                    VirtualDisplayWindowGestures.applyFullscreenSystemUi(rootLayout, true);
                    rootLayout.requestFocus();
                }
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_inline_ime_close_" + regionId,
                        "VD direct IME unfocus update failed: " + t.getClass().getSimpleName(),
                        5_000L);
            }
        }
    }

    private void updateInlineBarForImeHeight(boolean imeVisible, int imeHeight) {
        if (inlineInputBar == null || windowState.windowParams == null) return;
        if (imeVisible && imeHeight > 0 && !windowState.isMinimized) {
            int[] realScreen = windowState.getRealScreenSize();
            LaunchDiagnostics.recordThrottled(
                    "vd_ime_insets_" + regionId,
                    "Direct IME insets: region=" + regionId
                            + "; max=" + windowState.isMaximized
                            + "; imeVisible=true; imeH=" + imeHeight
                            + "; screenH=" + realScreen[1],
                    2_000L);
        }

        // Giữ nguyên kích thước và vị trí ở cả chế độ toàn màn hình lẫn cửa sổ nổi; Gboard vẽ đè lên trên
        boolean userCollapsedIme = inlineInputBar.onImeVisibilityChanged(imeVisible);
        if (userCollapsedIme) {
            closeInlineKeyboard();
        }
    }

    private void sendInlineDelta(int deleteBeforeCursor, String insertText) {
        VirtualDisplayTouchBridge.Client bridge = getTouchBridge();
        int len = (insertText != null) ? insertText.length() : 0;
        if (bridge != null && !bridge.isClosed()) {
            boolean queued = bridge.sendTextDelta(deleteBeforeCursor, insertText);
            if (queued) {
                inlineSyncedViaBridge = true;
            }
            LaunchDiagnostics.recordThrottled(
                    "vd_ime_delta_sent_" + regionId,
                    "Direct IME delta sent: region=" + regionId
                            + "; del=" + deleteBeforeCursor
                            + "; len=" + len
                            + "; connected=" + bridge.isConnected(),
                    2_000L);
        } else {
            LaunchDiagnostics.recordThrottled(
                    "vd_ime_delta_dropped_" + regionId,
                    "Direct IME delta dropped (no bridge): region=" + regionId
                            + "; del=" + deleteBeforeCursor + "; len=" + len,
                    2_000L);
        }
    }

    private void sendInlineSubmit(String fullBufferedText) {
        VirtualDisplayTouchBridge.Client bridge = getTouchBridge();
        int displayId = getDisplayId();
        if (bridge != null && bridge.isConnected()) {
            if (!inlineSyncedViaBridge && fullBufferedText != null && !fullBufferedText.isEmpty()) {
                bridge.sendText(fullBufferedText, true);
            } else {
                bridge.sendSubmit();
            }
        } else if (displayId > 0 && LocalAdbClient.getInstance().isConnected()) {
            if (fullBufferedText != null && !fullBufferedText.isEmpty()) {
                LocalAdbClient.getInstance().inputText(displayId, fullBufferedText, true);
            } else {
                LocalAdbClient.getInstance().keyevent(displayId, KeyEvent.KEYCODE_ENTER);
            }
        }
    }

    public void toggleMaximize() {
        closeInlineKeyboard();
        windowState.toggleMaximize(rootLayout, rootBg, headerView, btnMaximize, resizeHandle);
        vn.antcontainer.MainActivity activity = vn.antcontainer.MainActivity.getCurrentActivity();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            if (windowState.isMaximized) {
                activity.applyFullscreenImmersive(true);
            } else {
                activity.applyFullscreenImmersive(false);
            }
        }
    }

    private void toggleAutoClick() {
        if (autoClicker != null) {
            autoClicker.toggle();
        }
    }

    private void toggleAutoMate() {
        if (autoMateController != null) {
            autoMateController.toggleStudioWindow();
        }
    }

    private void openAutoMateStudio() {
        if (autoMateController != null) {
            autoMateController.openStudio();
        }
    }

    /**
     * Opens the AutoMate Studio pinned to {@code regionId} — the fullscreen
     * activity answers when it is the active surface for the region,
     * otherwise the region's windowed overlay does (mirrors toggleAutoMate).
     */
    public static void openAutoMateStudio(int regionId) {
        LaunchDiagnostics.record("VirtualDisplayOverlayWindow.openAutoMateStudio: region=" + regionId);
        new Handler(Looper.getMainLooper()).post(() -> {
            if (RegionFullscreenActivity.isRunning(regionId)) {
                RegionFullscreenActivity.openAutoMateStudio(regionId);
                return;
            }
            VirtualDisplayOverlayWindow win = sActiveWindows.get(regionId);
            if (win != null) {
                if (win.windowState.isMinimized) {
                    win.doRestore();
                }
                win.openAutoMateStudio();
            } else {
                LaunchDiagnostics.record("openAutoMateStudio ignored: no active window for region=" + regionId);
            }
        });
    }

    private void toggleXepGach() {
        if (xepGachController != null) {
            xepGachController.toggle();
        }
    }

    VirtualDisplayAutoMateController getAutoMateController(VirtualDisplayManager.Session session) {
        return sessionController.getSession() == session ? autoMateController : null;
    }

    VirtualDisplayXepGachController getXepGachController(VirtualDisplayManager.Session session) {
        return sessionController.getSession() == session ? xepGachController : null;
    }

    private void updateAutoMateUi(boolean running, boolean queued) {
        if (btnAutoMate != null) {
            String color = running ? "#10B981" : (queued ? "#F59E0B" : "#94A3B8");
            btnAutoMate.setTextColor(Color.parseColor(color));
        }
    }

    private void updateXepGachUi(boolean active, boolean playing) {
        if (btnXepGach != null) {
            String color = playing ? "#10B981" : (active ? "#F59E0B" : "#94A3B8");
            btnXepGach.setTextColor(Color.parseColor(color));
        }
        vn.antcontainer.RegionMemoryOptimizer.onXepGachPlayingChanged(context, regionId, playing);
    }

    private void updateAutoClickUi(boolean showing, boolean playing) {
        if (btnAutoClick != null) {
            String color = playing ? "#34D399" : (showing ? "#FBBF24" : "#38BDF8");
            btnAutoClick.setTextColor(Color.parseColor(color));
        }
    }

    public void doMinimize() {
        closeInlineKeyboard();
        sessionController.setPreviewPaused(true);
        windowState.minimize(rootLayout);
        vn.antcontainer.RegionMemoryOptimizer.onRegionMinimized(context, regionId);
    }

    public void doRestore() {
        if (windowState.restore(rootLayout, this::bringToFront)) {
            sessionController.setPreviewPaused(false);
            sessionController.ensureTouchBridgeConnected();
            vn.antcontainer.RegionMemoryOptimizer.onRegionVisible(context, regionId);
            if (windowState.isMaximized) {
                vn.antcontainer.MainActivity activity = vn.antcontainer.MainActivity.getCurrentActivity();
                if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                    activity.applyFullscreenImmersive(true);
                }
            }
        }
    }

    private boolean isTransitioning = false;

    public void setTransitioning(boolean transitioning) {
        this.isTransitioning = transitioning;
    }

    public void destroy() {
        closeInlineKeyboard();
        if (sTopRegionId == regionId) {
            sTopRegionId = -1;
        }
        if (autoClicker != null) {
            autoClicker.destroy();
        }
        if (autoMateController != null) {
            // Observation only — the runner instance keeps running across
            // window/fullscreen transitions; its watchdog handles real death.
            autoMateController.destroy();
        }
        if (xepGachController != null) {
            xepGachController.destroy();
        }
        handler.removeCallbacksAndMessages(null);

        if (rootLayout != null && rootLayout.isAttachedToWindow()) {
            try {
                windowManager.removeView(rootLayout);
            } catch (Throwable t) {
                LaunchDiagnostics.recordThrottled(
                        "vd_remove_view_" + regionId,
                        "VD removeView failed (region=" + regionId + "): " + t.getMessage(),
                        5_000L);
            }
        }

        if (windowState != null && windowState.isMaximized) {
            VirtualDisplayWindowState.applyAdbFullscreen(false);
        }
        if (isTransitioning) {
            sessionController.detach(textureView);
            LaunchDiagnostics.record("VirtualDisplay overlay window detached for transition: region=" + regionId);
        } else {
            vn.antcontainer.RegionMemoryOptimizer.onRegionClosed(regionId);
            sessionController.release();
            LaunchDiagnostics.record("VirtualDisplay overlay window closed: region=" + regionId);
        }
    }
}
