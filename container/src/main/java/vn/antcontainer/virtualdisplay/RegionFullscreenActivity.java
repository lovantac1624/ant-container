package vn.antcontainer.virtualdisplay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.xepgach.VirtualDisplayXepGachController;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import top.niunaijun.blackbox.BlackBoxCore;
import vn.antcontainer.FloatingBubbleManager;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.RegionGame;
import vn.antcontainer.RegionGoogleServices;
import vn.antcontainer.adb.LocalAdbClient;
import vn.antcontainer.automate.VirtualDisplayAutoMateController;
import vn.antcontainer.databinding.ActivityRegionFullscreenBinding;

/**
 * Activity hiển thị game VirtualDisplay ở chế độ toàn màn hình thực thụ (Opaque Activity).
 * 
 * Lợi thế so với TYPE_APPLICATION_OVERLAY:
 * 1. Ẩn sạch thanh trạng thái hệ thống (SingTel, giờ, pin, sóng) bằng WindowInsetsController/Theme.
 * 2. Giữ nguyên 3 phím điều hướng hệ thống (Back, Home, Đa nhiệm) ở đáy màn hình và bấm bình thường.
 * 3. Che kín hoàn toàn màn hình chính (Launcher) của máy, không bị lộ dock ứng dụng phía dưới.
 * 4. Nút Back vật lý/cảm ứng của điện thoại được chuyển tiếp thẳng vào game qua ADB UID 2000.
 */
public final class RegionFullscreenActivity extends Activity
        implements VirtualDisplaySessionController.TextureHost,
                   VirtualDisplayWindowGestures.Host {

    private static final String EXTRA_REGION_ID = "region_id";
    private static final String EXTRA_PACKAGE_NAME = "package_name";

    private static final Map<Integer, WeakReference<RegionFullscreenActivity>> sActiveActivities =
            new ConcurrentHashMap<>();

    private int regionId;
    private String packageName;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private VirtualDisplaySessionController sessionController;
    private float density;
    private volatile boolean isTransitioningToWindowed = false;

    private ActivityRegionFullscreenBinding binding;
    private FrameLayout textureContainer;
    private TextureView textureView;
    private FrameLayout autoClickOverlay;
    private FrameLayout xepGachOverlay;
    private VirtualDisplayAutoClicker autoClicker;
    private VirtualDisplayAutoMateController autoMateController;
    private VirtualDisplayXepGachController xepGachController;
    private VirtualDisplayInlineInputBar inlineInputBar;
    private boolean inlineSyncedViaBridge = false;
    private long inlineKeyboardOpenedAtMs = 0L;

    public static boolean isRunning(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        return act != null && !act.isFinishing() && !act.isDestroyed();
    }

    static RegionFullscreenActivity getActiveWindow(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity activity = ref == null ? null : ref.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed() ? activity : null;
    }

    TextureView getCaptureTexture() {
        return textureView;
    }

    public static int getDisplayId(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && act.sessionController != null && act.sessionController.getSession() != null) {
            return act.sessionController.getSession().displayId;
        }
        return VirtualDisplayManager.getDisplayId(regionId);
    }

    public static void bringToFront(Context context, int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            Intent intent = new Intent(context, RegionFullscreenActivity.class)
                    .putExtra(EXTRA_REGION_ID, regionId)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        }
    }

    public static void minimize(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.moveTaskToBack(true);
        }
    }

    public static void close(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.remove(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.safeFinishAndRemove();
        }
    }

    public static void closeAndAwait(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.remove(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            act.safeFinishAndRemove();
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (!act.isFinishing() && !act.isDestroyed()) {
                    act.safeFinishAndRemove();
                }
            } finally {
                done.set(true);
            }
        });
        long timeout = System.currentTimeMillis() + 1000;
        while (!done.get() && System.currentTimeMillis() < timeout) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public static boolean switchRegion(int sourceRegion, int targetRegion) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(sourceRegion);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                act.doSwitchToRegion(targetRegion);
            } else {
                act.handler.post(() -> act.doSwitchToRegion(targetRegion));
            }
            return true;
        }
        return false;
    }

    public static void toggleAutoClick(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.toggleAutoClick();
        }
    }

    public static void toggleXepGach(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.toggleXepGach();
        }
    }

    public static void toggleAutoMate(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.toggleAutoMate();
        }
    }

    /** Opens the AutoMate Studio pinned to {@code regionId} from fullscreen. */
    public static void openAutoMateStudio(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.openAutoMateStudio();
        }
    }

    public static void showInput(Context context, int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.handler.post(act::openInlineKeyboard);
            return;
        }
        LaunchDiagnostics.record("Fullscreen SHOW_INPUT ignored: no active activity for region=" + regionId);
    }

    public static void hideInput(int regionId) {
        WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
        RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
        if (act != null && !act.isFinishing() && !act.isDestroyed()) {
            act.handler.post(act::closeInlineKeyboardFromGame);
        }
    }

    public static void launch(Context context, int regionId, String packageName) {
        Intent intent = new Intent(context, RegionFullscreenActivity.class)
                .putExtra(EXTRA_REGION_ID, regionId)
                .putExtra(EXTRA_PACKAGE_NAME, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        context.startActivity(intent);
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        regionId = getIntent().getIntExtra(EXTRA_REGION_ID, -1);
        packageName = getIntent().getStringExtra(EXTRA_PACKAGE_NAME);
        if (regionId <= 0 || packageName == null || packageName.isEmpty()) {
            finish();
            return;
        }

        sActiveActivities.put(regionId, new WeakReference<>(this));
        FloatingBubbleManager.beginRegionLaunch(regionId);
        String name = getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString("name_" + regionId, "ACC " + regionId);
        FloatingBubbleManager.registerWindow(this, regionId, -1, packageName, name + " [VD]", false);
        FloatingBubbleManager.activateWindow(this, regionId, -1);
        density = getResources().getDisplayMetrics().density;
        sessionController = new VirtualDisplaySessionController(this, regionId, packageName, handler);

        binding = ActivityRegionFullscreenBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        applySystemBars();

        textureContainer = binding.rfTextureContainer;
        textureView = binding.rfTextureView;
        textureView.setOpaque(false);
        textureView.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        textureContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                applyCurrentTextureScale());

        sessionController.attachTextureView(textureView, this);

        autoClickOverlay = binding.rfAutoClickOverlay;
        xepGachOverlay = binding.rfXepGachOverlay;
        autoClicker = new VirtualDisplayAutoClicker(
                this,
                autoClickOverlay,
                regionId,
                new VirtualDisplayAutoClicker.SessionProvider() {
                    @Override public VirtualDisplayManager.Session getSession() { return sessionController.getSession(); }
                    @Override public VirtualDisplayTouchBridge.Client getTouchBridge() { return sessionController.getTouchBridge(); }
                    @Override public boolean isMinimized() { return false; }
                },
                this::updateAutoClickUi);
        autoMateController = new VirtualDisplayAutoMateController(
                this,
                regionId,
                this::updateAutoMateUi);
        autoMateController.setPanelContainer(binding.rfAutoMateOverlay);
        xepGachController = new VirtualDisplayXepGachController(
                this,
                regionId,
                xepGachOverlay,
                textureView,
                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT,
                () -> sessionController.getTouchBridge(),
                this::updateXepGachUi,
                () -> sessionController.getSession());

        inlineInputBar = new VirtualDisplayInlineInputBar(this, density, new VirtualDisplayInlineInputBar.Callbacks() {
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

        VirtualDisplayWindowGestures.setupTextureTouch(density, textureContainer, this);

        binding.getRoot().setOnApplyWindowInsetsListener((v, insets) -> {
            int navBottom = 0;
            boolean imeVisible = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                imeVisible = insets.isVisible(WindowInsets.Type.ime());
            }
            // Không co khung game khi Gboard mở; Gboard vẽ trực tiếp lên trên màn hình toàn phần
            v.setPadding(0, 0, 0, Math.max(0, navBottom));
            boolean imeActive = inlineInputBar != null && inlineInputBar.isVisible();
            if (imeActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (inlineInputBar.onImeVisibilityChanged(imeVisible)) {
                    closeInlineKeyboard();
                }
            }
            return insets;
        });

        LaunchDiagnostics.record("RegionFullscreenActivity launched: region=" + regionId + "; pkg=" + packageName);
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int newRegionId = intent.getIntExtra(EXTRA_REGION_ID, -1);
        if (newRegionId > 0 && newRegionId != regionId) {
            doSwitchToRegion(newRegionId);
            return;
        }
        applySystemBars();
        applyCurrentTextureScale();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sessionController != null) {
            sessionController.setPreviewPaused(false);
        }
        applySystemBars();
        applyCurrentTextureScale();
        String name = getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString("name_" + regionId, "ACC " + regionId);
        FloatingBubbleManager.registerWindow(this, regionId, -1, packageName, name + " [VD]", false);
        FloatingBubbleManager.activateWindow(getApplicationContext(), regionId, -1);
        vn.antcontainer.RegionMemoryOptimizer.onRegionVisible(getApplicationContext(), regionId);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sessionController != null) {
            sessionController.setPreviewPaused(true);
        }
        if (!isTransitioningToWindowed && !isFinishing()) {
            vn.antcontainer.RegionMemoryOptimizer.onRegionMinimized(getApplicationContext(), regionId);
        }
    }

    @SuppressWarnings("deprecation")
    private void applySystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().setDecorFitsSystemWindows(false);
                View decor = getWindow().getDecorView();
                WindowInsetsController controller = (decor != null) ? decor.getWindowInsetsController() : null;
                if (controller != null) {
                    controller.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    controller.hide(WindowInsets.Type.statusBars());
                    controller.show(WindowInsets.Type.navigationBars());
                }
            } else {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                if (lp != null) {
                    lp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    getWindow().setAttributes(lp);
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.record("applySystemBars warning: " + t.getMessage());
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && (inlineInputBar == null || !inlineInputBar.isVisible())) {
            applySystemBars();
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        VirtualDisplayTouchBridge.Client bridge = sessionController != null
                ? sessionController.getTouchBridge() : null;
        if (bridge != null && !bridge.isClosed()) {
            bridge.sendKeyEvent(KeyEvent.KEYCODE_BACK);
            LaunchDiagnostics.record("Dispatched BACK via VDTouchBridge (instant): region=" + regionId);
            return;
        }

        VirtualDisplayManager.Session session = sessionController != null
                ? sessionController.getSession() : null;
        int displayId = (session != null && session.isValid()) ? session.displayId : -1;
        if (displayId > 0 && LocalAdbClient.getInstance().isConnected()) {
            LocalAdbClient.getInstance().keyevent(displayId, KeyEvent.KEYCODE_BACK);
            LaunchDiagnostics.record("Dispatched BACK to VirtualDisplay via ADB: display=" + displayId);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (inlineInputBar != null && inlineInputBar.isVisible()) {
            if (super.dispatchKeyEvent(event)) {
                return true;
            }
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                onBackPressed();
            }
            return true;
        }
        VirtualDisplayTouchBridge.Client bridge = (sessionController != null)
                ? sessionController.getTouchBridge() : null;
        if (bridge != null && bridge.isConnected()) {
            bridge.sendKeyEvent(event.getKeyCode(), event.getAction());
            return true;
        }
        VirtualDisplayManager.Session session = (sessionController != null)
                ? sessionController.getSession() : null;
        if (session != null && session.isValid() && event.getAction() == KeyEvent.ACTION_DOWN) {
            LocalAdbClient.getInstance().keyevent(session.displayId, event.getKeyCode());
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void applyCurrentTextureScale() {
        if (textureView == null) return;
        textureView.setScaleX(1f);
        textureView.setScaleY(1f);
        textureView.setTranslationX(0f);
        textureView.setTranslationY(0f);
    }

    @Override
    public boolean isMaximized() {
        return true;
    }

    @Override
    public int getActualHeaderHeight() {
        return 0;
    }

    @Override
    public int getBorderPx() {
        return 0;
    }

    @Override
    public WindowManager.LayoutParams getWindowParams() {
        return getWindow().getAttributes();
    }

    @Override
    public View getRootLayout() {
        return (binding != null) ? binding.getRoot() : null;
    }

    @Override
    public VirtualDisplayManager.Session getDisplaySession() {
        return sessionController != null ? sessionController.getSession() : null;
    }

    @Override
    public VirtualDisplayTouchBridge.Client getTouchBridgeClient() {
        return sessionController != null ? sessionController.getTouchBridge() : null;
    }

    @Override
    public void onWindowMoved(int x, int y) {}

    @Override
    public void onWindowResized(int width, int height) {}

    @Override
    public void bringToFront() {
        bringToFront(this, regionId);
    }

    @Override
    public void bringToFrontIfNotTop() {
        bringToFront(this, regionId);
    }

    @Override
    public View getTextureContainer() {
        return textureContainer;
    }

    @Override
    public void onTextureTouchEvent(int actionMasked, int pointerIndex,
                                    float normX, float normY, long eventTimeMs) {
        // Observe-only AutoMate recorder feed (see the windowed host).
        if (autoMateController == null) return;
        VirtualDisplayManager.Session session = getDisplaySession();
        if (session == null || !session.isValid()) return;
        autoMateController.onTextureTouchObserved(
                actionMasked, pointerIndex, normX, normY, eventTimeMs,
                session.width, session.height);
    }

    public void toggleAutoClick() {
        if (autoClicker != null) autoClicker.toggle();
    }

    public void toggleXepGach() {
        if (xepGachController != null) xepGachController.toggle();
    }

    public void toggleAutoMate() {
        if (autoMateController != null) autoMateController.toggleStudioWindow();
    }

    /** Opens the AutoMate Studio pinned to this activity's region. */
    public void openAutoMateStudio() {
        if (autoMateController != null) autoMateController.openStudio();
    }

    VirtualDisplayXepGachController getXepGachController() {
        return xepGachController;
    }

    public void doSwitchToRegion(int targetRegion) {
        if (targetRegion <= 0 || targetRegion == this.regionId) return;
        LaunchDiagnostics.record("RegionFullscreenActivity switching directly: source=" + regionId + "; target=" + targetRegion);

        int oldRegion = this.regionId;
        String oldPkg = this.packageName;
        sActiveActivities.remove(oldRegion);

        // 1. Dừng bộ điều khiển phiên cũ (tự động dừng tiến trình nền theo khóa từng vùng)
        boolean releasedController = false;
        if (sessionController != null) {
            sessionController.release();
            sessionController = null;
            releasedController = true;
        }
        if (autoClicker != null) {
            autoClicker = null;
        }
        if (xepGachController != null) {
            xepGachController = null;
        }
        if (autoMateController != null) {
            // Observation only — switching region must not stop the old
            // region's runner instance; the watchdog handles real death.
            autoMateController.destroy();
            autoMateController = null;
        }

        // 2. Cập nhật trạng thái dừng vùng cũ (chỉ tự stopPackage nếu không có sessionController)
        if (releasedController) {
            FloatingBubbleManager.regionStopped(getApplicationContext(), oldRegion, -1);
        } else {
            LaunchDiagnostics.runBackground("vd-switch-stop-r" + oldRegion, () -> {
                try {
                    BlackBoxCore.get().stopPackage(oldPkg, oldRegion);
                    RegionGoogleServices.stopForRegion(oldRegion);
                    FloatingBubbleManager.regionStopped(getApplicationContext(), oldRegion, -1);
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "rf_switch_stop_" + oldRegion,
                            "Fullscreen switch stop old region failed: " + t.getClass().getSimpleName(),
                            5_000L);
                }
            });
        }

        // 3. Cập nhật thông tin vùng mới
        this.regionId = targetRegion;
        SharedPreferences prefs = getSharedPreferences("regions_v1", Context.MODE_PRIVATE);
        this.packageName = RegionGame.get(prefs, targetRegion);
        sActiveActivities.put(targetRegion, new WeakReference<>(this));
        FloatingBubbleManager.beginRegionLaunch(targetRegion);
        String targetName = prefs.getString("name_" + targetRegion, "ACC " + targetRegion);
        FloatingBubbleManager.registerWindow(this, targetRegion, -1, packageName, targetName + " [VD]", false);

        // 4. Tạo lại TextureView hoàn toàn mới để tránh xung đột trạng thái EGL cũ
        if (textureContainer != null) {
            if (textureView != null) {
                textureContainer.removeView(textureView);
            }
            textureView = new TextureView(this);
            textureView.setOpaque(false);
            textureView.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            textureContainer.addView(textureView, 0);
        }

        // 5. Khởi tạo phiên điều khiển mới và gắn TextureView
        sessionController = new VirtualDisplaySessionController(this, regionId, packageName, handler);
        sessionController.attachTextureView(textureView, this);

        // 6. Cập nhật auto-clicker và xep-gach controller
        autoClicker = new VirtualDisplayAutoClicker(
                this,
                autoClickOverlay,
                regionId,
                new VirtualDisplayAutoClicker.SessionProvider() {
                    @Override public VirtualDisplayManager.Session getSession() { return sessionController.getSession(); }
                    @Override public VirtualDisplayTouchBridge.Client getTouchBridge() { return sessionController.getTouchBridge(); }
                    @Override public boolean isMinimized() { return false; }
                },
                this::updateAutoClickUi);
        if (autoMateController != null) {
            autoMateController.destroy();
        }
        autoMateController = new VirtualDisplayAutoMateController(
                this,
                regionId,
                this::updateAutoMateUi);
        autoMateController.setPanelContainer(binding.rfAutoMateOverlay);
        xepGachController = new VirtualDisplayXepGachController(
                this,
                regionId,
                xepGachOverlay,
                textureView,
                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT,
                () -> sessionController.getTouchBridge(),
                this::updateXepGachUi,
                () -> sessionController.getSession());

        FloatingBubbleManager.activateWindow(getApplicationContext(), targetRegion, -1);
    }

    public static void switchToWindowed(int regionId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            WeakReference<RegionFullscreenActivity> ref = sActiveActivities.get(regionId);
            RegionFullscreenActivity act = (ref != null) ? ref.get() : null;
            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                act.switchToWindowed();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void safeFinishAndRemove() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            finishAndRemoveTask();
        } else {
            finish();
        }
        overridePendingTransition(0, 0);
        cleanupRecents();
    }

    private void cleanupRecents() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                for (android.app.ActivityManager.AppTask task : am.getAppTasks()) {
                    android.app.ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                    if (info != null && info.baseIntent != null) {
                        android.content.ComponentName comp = info.baseIntent.getComponent();
                        if (comp != null && comp.getClassName().contains("RegionFullscreenActivity")) {
                            task.finishAndRemoveTask();
                        }
                    }
                }
            }
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    "rf_cleanup_recents",
                    "Fullscreen recents cleanup skipped: " + t.getClass().getSimpleName(),
                    5_000L);
        }
    }

    public void switchToWindowed() {
        if (isTransitioningToWindowed) return;
        isTransitioningToWindowed = true;
        sActiveActivities.remove(regionId);
        Context appCtx = getApplicationContext();
        if (sessionController != null) {
            sessionController.detach(textureView);
        }
        safeFinishAndRemove();
        VirtualDisplayOverlayWindow.show(appCtx, regionId, packageName, false);
    }

    private void openInlineKeyboard() {
        if (inlineInputBar == null || isFinishing() || isDestroyed()) return;
        if (!inlineInputBar.isVisible()) {
            inlineSyncedViaBridge = false;
            inlineKeyboardOpenedAtMs = android.os.SystemClock.uptimeMillis();
            VirtualDisplayTouchBridge.Client bridge =
                    (sessionController != null) ? sessionController.getTouchBridge() : null;
            if (bridge != null && !bridge.isConnected()) {
                bridge.connectAsync();
            }
        }
        int w = (textureContainer != null && textureContainer.getWidth() > 0)
                ? textureContainer.getWidth() : getResources().getDisplayMetrics().widthPixels;
        inlineInputBar.show(w);
        if (binding != null) {
            binding.getRoot().requestApplyInsets();
        }
    }

    private void closeInlineKeyboardFromGame() {
        if (inlineInputBar == null || !inlineInputBar.isVisible()) return;
        if (android.os.SystemClock.uptimeMillis() - inlineKeyboardOpenedAtMs < 400L) {
            return;
        }
        closeInlineKeyboard();
    }

    private void closeInlineKeyboard() {
        if (inlineInputBar == null || !inlineInputBar.isVisible()) return;
        inlineSyncedViaBridge = false;
        vn.antcontainer.ContainerApplication.markInputDismissed();
        inlineInputBar.hide();
        if (binding != null) {
            binding.getRoot().requestApplyInsets();
        }
        applySystemBars();
    }

    private void sendInlineDelta(int deleteBeforeCursor, String insertText) {
        VirtualDisplayTouchBridge.Client bridge = (sessionController != null) ? sessionController.getTouchBridge() : null;
        int len = (insertText != null) ? insertText.length() : 0;
        if (bridge != null && !bridge.isClosed()) {
            if (bridge.sendTextDelta(deleteBeforeCursor, insertText)) {
                inlineSyncedViaBridge = true;
            }
            LaunchDiagnostics.recordThrottled(
                    "rf_ime_delta_sent_" + regionId,
                    "Fullscreen Direct IME delta sent: region=" + regionId
                            + "; del=" + deleteBeforeCursor
                            + "; len=" + len
                            + "; connected=" + bridge.isConnected(),
                    2_000L);
        }
    }

    private void sendInlineSubmit(String fullBufferedText) {
        VirtualDisplayTouchBridge.Client bridge = (sessionController != null) ? sessionController.getTouchBridge() : null;
        int displayId = getDisplayId(regionId);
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

    @Override
    public boolean onTextureTouchDown() {
        if (inlineInputBar != null && inlineInputBar.isVisible()) {
            closeInlineKeyboard();
            return true;
        }
        return false;
    }

    private void updateAutoClickUi(boolean showing, boolean playing) {}

    private void updateXepGachUi(boolean active, boolean playing) {
        vn.antcontainer.RegionMemoryOptimizer.onXepGachPlayingChanged(getApplicationContext(), regionId, playing);
    }

    private void updateAutoMateUi(boolean running, boolean queued) {
        // Fullscreen has no AutoMate header button to tint; the windowed
        // overlay window owns the visible state. Nothing to update here.
    }

    @Override
    protected void onDestroy() {
        sActiveActivities.remove(regionId);
        if (autoMateController != null) {
            // Observation only — never stops the runner instance.
            autoMateController.destroy();
            autoMateController = null;
        }
        if (isFinishing() && !isTransitioningToWindowed && sessionController != null) {
            vn.antcontainer.RegionMemoryOptimizer.onRegionClosed(regionId);
            sessionController.release();
        }
        super.onDestroy();
        LaunchDiagnostics.record("RegionFullscreenActivity destroyed: region=" + regionId);
    }
}
