package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.TextView;

import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * Xử lý giao diện thanh tiêu đề, kéo thả cửa sổ, thay đổi kích thước theo tỷ lệ 9:20,
 * chế độ System UI toàn màn hình và chuyển tiếp cảm ứng (120Hz bridge / ADB fallback)
 * cho VirtualDisplayOverlayWindow.
 */
final class VirtualDisplayWindowGestures {

    interface Host {
        boolean isMaximized();
        int getActualHeaderHeight();
        int getBorderPx();
        WindowManager getWindowManager();
        WindowManager.LayoutParams getWindowParams();
        View getRootLayout();
        VirtualDisplayManager.Session getDisplaySession();
        VirtualDisplayTouchBridge.Client getTouchBridgeClient();
        void onWindowMoved(int x, int y);
        void onWindowResized(int width, int height);
        void bringToFront();
        void bringToFrontIfNotTop();
        View getTextureContainer();
        default boolean onTextureTouchDown() { return false; }
        /**
         * Observe-only tap on the texture touch stream (AutoMate
         * recorder): called for every texture touch with the position
         * normalized to the texture area, BEFORE the touch is forwarded
         * to the guest. Implementations must only READ the values —
         * the touch flow is never altered, consumed or delayed by this
         * hook. Hosts that do not record simply inherit the no-op.
         */
        default void onTextureTouchEvent(int actionMasked, int pointerIndex,
                                         float normX, float normY, long eventTimeMs) {}
        default int[] getRealScreenSize() {
            View root = getRootLayout();
            if (root != null) {
                DisplayMetrics dm = root.getContext().getResources().getDisplayMetrics();
                return new int[] { dm.widthPixels, dm.heightPixels };
            }
            return new int[] { 1080, 2400 };
        }
    }

    private VirtualDisplayWindowGestures() {}

    static View createResizeHandle(Context context, float density) {
        // Khung cảm ứng trong suốt hoàn toàn, không vẽ tam giác xanh đè lên các nút góc của game
        return new View(context);
    }

    static void setupWindowDrag(View dragHandle, Host host) {
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float touchX, touchY;
            private boolean isMoving = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (host.isMaximized()) return false;
                WindowManager.LayoutParams lp = host.getWindowParams();
                View root = host.getRootLayout();
                WindowManager wm = host.getWindowManager();
                if (lp == null || root == null || wm == null) return false;

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        host.onTextureTouchDown();
                        initialX = lp.x;
                        initialY = lp.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        isMoving = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - touchX);
                        int dy = Math.round(event.getRawY() - touchY);
                        if (Math.abs(dx) > 3 || Math.abs(dy) > 3 || isMoving) {
                            isMoving = true;
                            int[] realScreen = host.getRealScreenSize();
                            int curW = (lp.width > 0) ? lp.width : root.getWidth();
                            int curH = (lp.height > 0) ? lp.height : root.getHeight();
                            float density = v.getContext().getResources().getDisplayMetrics().density;
                            int[] clamped = VirtualDisplayWindowState.clampDragPosition(
                                    initialX + dx,
                                    initialY + dy,
                                    realScreen[0],
                                    realScreen[1],
                                    curW,
                                    curH,
                                    host.getActualHeaderHeight(),
                                    density);
                            lp.x = clamped[0];
                            lp.y = clamped[1];
                            host.onWindowMoved(lp.x, lp.y);
                            try {
                                wm.updateViewLayout(root, lp);
                            } catch (Throwable error) {
                                LaunchDiagnostics.record("VD drag update skipped: " + error.getClass().getSimpleName());
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        host.bringToFront();
                        return true;
                }
                return false;
            }
        });
    }

    static void setupWindowResize(Context context, float density, View handle, Host host) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private int initialW;
            private float touchX, touchY;
            private long lastUpdate = 0;
            private boolean isDragging = false;
            private final float cornerHitSize = 8f * density;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (host.isMaximized()) return false;
                WindowManager.LayoutParams lp = host.getWindowParams();
                View root = host.getRootLayout();
                WindowManager wm = host.getWindowManager();
                if (lp == null || root == null || wm == null) return false;

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        float x = event.getX();
                        float y = event.getY();
                        float w = v.getWidth();
                        float h = v.getHeight();
                        // Nếu chạm ngoài tam giác góc (w - x) + (h - y) > 16dp, trả về false để Android chuyển cho TextureContainer bên dưới
                        if (w > 0 && h > 0 && ((w - x) + (h - y) > cornerHitSize)) {
                            return false;
                        }
                        if (v.getParent() != null) {
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        initialW = (lp.width > 0) ? lp.width : root.getWidth();
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        lastUpdate = System.currentTimeMillis();
                        isDragging = false;
                        return true;
                    }

                    case MotionEvent.ACTION_MOVE: {
                        float rawDx = event.getRawX() - touchX;
                        float rawDy = event.getRawY() - touchY;
                        if (!isDragging && (Math.abs(rawDx) > 6f * density || Math.abs(rawDy) > 6f * density)) {
                            isDragging = true;
                        }
                        if (!isDragging) {
                            return true;
                        }

                        if (v.getParent() != null) {
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        float dx = rawDx;
                        float dy = rawDy;

                        float dwFromY = dy * (9f / 20f);
                        float effectiveDw = (Math.abs(dx) * 20f >= Math.abs(dy) * 9f) ? dx : dwFromY;

                        int minW = Math.round(180 * density);
                        int[] realScreen = host.getRealScreenSize();
                        int maxW = Math.round(Math.min(realScreen[0], realScreen[1]) * 0.95f);
                        int newW = Math.max(minW, Math.min(maxW, Math.round(initialW + effectiveDw)));

                        int hdrH = host.getActualHeaderHeight();
                        int borderTotal = host.getBorderPx() * 2;
                        int newH = Math.round((newW - borderTotal) * VirtualDisplayOverlayWindow.ASPECT_RATIO)
                                + hdrH + borderTotal;
                        lp.width = newW;
                        lp.height = newH;
                        host.onWindowResized(newW, newH);

                        long now = System.currentTimeMillis();
                        if (now - lastUpdate >= 30) {
                            lastUpdate = now;
                            try {
                                wm.updateViewLayout(root, lp);
                            } catch (Throwable err) {
                                LaunchDiagnostics.recordThrottled(
                                        "vd_resize_drag",
                                        "VD resize layout update skipped: " + err.getClass().getSimpleName(),
                                        5_000L);
                            }
                        }
                        return true;
                    }

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (isDragging) {
                            try {
                                wm.updateViewLayout(root, lp);
                            } catch (Throwable error) {
                                LaunchDiagnostics.record("VD resize commit skipped: " + error.getClass().getSimpleName());
                            }
                            host.bringToFront();
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            // Chạm nhưng không kéo -> Chuyển tiếp cú chạm (tap) thẳng vào game
                            dispatchTapToGame(event.getRawX(), event.getRawY(), host);
                            host.bringToFrontIfNotTop();
                        }
                        isDragging = false;
                        return true;
                    }
                }
                return false;
            }
        });
    }

    private static void dispatchTapToGame(float rawX, float rawY, Host host) {
        View tc = host.getTextureContainer();
        VirtualDisplayManager.Session session = host.getDisplaySession();
        if (tc == null || session == null || !session.isValid()) return;

        int[] loc = new int[2];
        tc.getLocationOnScreen(loc);
        float localX = rawX - loc[0];
        float localY = rawY - loc[1];
        int w = tc.getWidth();
        int h = tc.getHeight();
        if (w <= 0 || h <= 0) return;

        float normX = Math.max(0f, Math.min(1f, localX / (float) w));
        float normY = Math.max(0f, Math.min(1f, localY / (float) h));

        VirtualDisplayTouchBridge.Client bridge = host.getTouchBridgeClient();
        if (bridge != null && bridge.isConnected()) {
            bridge.sendNormalizedTouchEvent(MotionEvent.ACTION_DOWN, normX, normY);
            tc.postDelayed(() -> {
                if (bridge.isConnected()) {
                    bridge.sendNormalizedTouchEvent(MotionEvent.ACTION_UP, normX, normY);
                }
            }, 40L);
        } else if (LocalAdbClient.getInstance().isConnected()) {
            int ix = Math.max(0, Math.min(session.width - 1, Math.round(normX * session.width)));
            int iy = Math.max(0, Math.min(session.height - 1, Math.round(normY * session.height)));
            LocalAdbClient.getInstance().tap(session.displayId, ix, iy);
        }
    }

    static void setupTextureTouch(float density, View touchTarget, Host host) {
        touchTarget.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private long downTime;
            private boolean isMoved = false;
            private boolean usingDirectBridge = false;
            private boolean consumedByDown = false;
            private int probeDowns = 0;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                VirtualDisplayManager.Session session = host.getDisplaySession();
                if (session == null || !session.isValid()) return false;

                int viewW = touchTarget.getWidth();
                int viewH = touchTarget.getHeight();
                if (viewW <= 0 || viewH <= 0) return false;

                VirtualDisplayTouchBridge.Client bridge = host.getTouchBridgeClient();
                int actionMasked = event.getActionMasked();
                // Observe-only recorder hook: reads the primary
                // pointer's normalized position and passes it on. It
                // runs before every forwarding path (bridge, ADB
                // fallback, consumed-by-down) and never changes what
                // the touch does.
                if (event.getPointerCount() > 0) {
                    int observedIndex = (actionMasked == MotionEvent.ACTION_POINTER_DOWN
                            || actionMasked == MotionEvent.ACTION_POINTER_UP)
                            ? event.getActionIndex() : 0;
                    if (observedIndex < event.getPointerCount()) {
                        float normX = Math.max(0f, Math.min(1f, event.getX(observedIndex) / (float) viewW));
                        float normY = Math.max(0f, Math.min(1f, event.getY(observedIndex) / (float) viewH));
                        host.onTextureTouchEvent(actionMasked, observedIndex, normX, normY, event.getEventTime());
                    }
                }
                if (actionMasked == MotionEvent.ACTION_DOWN && probeDowns < 3) {
                    probeDowns++;
                    LaunchDiagnostics.record("VDTouchProbe: overlay DOWN #"
                            + probeDowns
                            + "; sessionValid=" + (session != null && session.isValid())
                            + "; bridgeNull=" + (bridge == null)
                            + "; bridgeClosed=" + (bridge != null && bridge.isClosed())
                            + "; bridgeConnected=" + (bridge != null && bridge.isConnected())
                            + "; adbConnected="
                            + LocalAdbClient.getInstance().isConnected());
                }
                if (actionMasked == MotionEvent.ACTION_DOWN) {
                    consumedByDown = false;
                    if (host.onTextureTouchDown()) {
                        usingDirectBridge = false;
                        consumedByDown = true;
                        return true;
                    }
                    View root = host.getRootLayout();
                    if (root != null) {
                        root.requestFocus();
                    }
                    if (bridge != null && !bridge.isConnected()) {
                        bridge.connectAsync();
                    }
                    usingDirectBridge = bridge != null && !bridge.isClosed()
                            && (bridge.isConnected() || !LocalAdbClient.getInstance().isConnected());
                } else if (consumedByDown) {
                    if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                        consumedByDown = false;
                    }
                    return true;
                }

                if (usingDirectBridge && bridge != null) {
                    bridge.sendMotionEvent(event, viewW, viewH);
                    if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                        usingDirectBridge = false;
                        host.bringToFrontIfNotTop();
                    }
                    return true;
                }

                float x = event.getX();
                float y = event.getY();

                switch (actionMasked) {
                    case MotionEvent.ACTION_DOWN:
                        downX = x;
                        downY = y;
                        downTime = System.currentTimeMillis();
                        isMoved = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = Math.abs(x - downX);
                        float dy = Math.abs(y - downY);
                        if (dx > 16 * density || dy > 16 * density) {
                            isMoved = true;
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                        long duration = System.currentTimeMillis() - downTime;
                        int ixDown = Math.max(0, Math.min(session.width - 1,
                                Math.round((downX / (float) viewW) * session.width)));
                        int iyDown = Math.max(0, Math.min(session.height - 1,
                                Math.round((downY / (float) viewH) * session.height)));
                        int ixUp = Math.max(0, Math.min(session.width - 1,
                                Math.round((x / (float) viewW) * session.width)));
                        int iyUp = Math.max(0, Math.min(session.height - 1,
                                Math.round((y / (float) viewH) * session.height)));

                        if (!isMoved && duration < 800) {
                            if (LocalAdbClient.getInstance().isConnected()) {
                                LaunchDiagnostics.recordThrottled(
                                        "vd_touch_probe_adb_tap",
                                        "VDTouchProbe: fallback ADB tap display="
                                                + session.displayId,
                                        10_000L);
                                LocalAdbClient.getInstance().tap(session.displayId, ixDown, iyDown);
                            }
                        } else {
                            if (LocalAdbClient.getInstance().isConnected()) {
                                int swipeDuration = Math.max(60, (int) Math.min(duration, 250));
                                LocalAdbClient.getInstance().swipe(
                                        session.displayId, ixDown, iyDown, ixUp, iyUp, swipeDuration);
                            }
                        }
                        host.bringToFrontIfNotTop();
                        return true;
                }
                return true;
            }
        });
    }

    @SuppressWarnings("deprecation")
    static void applyFullscreenSystemUi(View rootLayout, boolean fullscreen) {
        if (rootLayout == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController wic = rootLayout.getWindowInsetsController();
                if (wic != null) {
                    if (fullscreen) {
                        wic.setSystemBarsBehavior(
                                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                        wic.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    } else {
                        wic.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    }
                }
            }
            if (fullscreen) {
                rootLayout.setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                rootLayout.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
        } catch (Throwable error) {
            LaunchDiagnostics.record("System UI visibility update failed: " + error.getClass().getSimpleName());
        }
    }
}
