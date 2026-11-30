package vn.antcontainer.virtualdisplay;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.OverlayDisplayContext;
import vn.antcontainer.RegionAutoClickController;
import vn.antcontainer.adb.AdbManagerDialog;
import vn.antcontainer.adb.LocalAdbClient;

/**
 * VirtualDisplay Auto-Click adapter backed by the shared {@link RegionAutoClickController}.
 */
public final class VirtualDisplayAutoClicker implements RegionAutoClickController.HostAdapter {

    public interface SessionProvider {
        VirtualDisplayManager.Session getSession();
        VirtualDisplayTouchBridge.Client getTouchBridge();
        boolean isMinimized();
    }

    public interface StateListener {
        void onStateChanged(boolean showing, boolean playing);
    }

    private final Context context;
    private final FrameLayout overlay;
    private final int regionId;
    private final float density;
    private final SessionProvider sessionProvider;
    private final StateListener stateListener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final RegionAutoClickController controller;

    public VirtualDisplayAutoClicker(Context context, FrameLayout overlay, int regionId,
            SessionProvider sessionProvider, StateListener stateListener) {
        this.context = context.getApplicationContext();
        this.overlay = overlay;
        this.regionId = regionId;
        this.density = OverlayDisplayContext.getDisplayMetrics(this.context).density;
        this.sessionProvider = sessionProvider;
        this.stateListener = stateListener;
        this.controller = new RegionAutoClickController(this.context, overlay, regionId, this);

        this.overlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int newW = r - l;
            int newH = b - t;
            int oldW = or - ol;
            int oldH = ob - ot;
            if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH)) {
                controller.repositionAll(new Rect(0, 0, newW, newH));
            }
        });
    }

    public boolean isShowing() {
        return controller.isShowing();
    }

    public boolean isPlaying() {
        return controller.isPlaying();
    }

    public void toggle() {
        controller.toggle();
    }

    public void show() {
        controller.show();
    }

    public void hide() {
        controller.hide();
        overlay.setVisibility(View.GONE);
    }

    public void destroy() {
        controller.destroy();
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public Context getUiContext() {
        return context;
    }

    @Override
    public Context getDialogContext() {
        return new ContextThemeWrapper(
                OverlayDisplayContext.forDefaultDisplay(context),
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    @Override
    public boolean useOverlayDialog() {
        return true;
    }

    @Override
    public boolean isMiniToolbar() {
        return false;
    }

    @Override
    public int getMinIntervalMs() {
        return 15;
    }

    @Override
    public Rect getContentBounds() {
        int w = overlay.getWidth();
        int h = overlay.getHeight();
        if (w <= 0 || h <= 0) {
            return new Rect(0, 0, Math.max(1, VirtualDisplayOverlayWindow.VIRTUAL_WIDTH),
                    Math.max(1, VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT));
        }
        return new Rect(0, 0, w, h);
    }

    @Override
    public int calculateMarkerSizePx() {
        int w = overlay.getWidth();
        if (w <= 0) return Math.round(26 * density);
        float dp = Math.max(18f, Math.min(30f, (w / density) * 0.085f));
        return Math.round(dp * density);
    }

    @Override
    public float calculateTextSizeSp(int markerSizePx) {
        return Math.max(8f, (markerSizePx / density) * 0.42f);
    }

    @Override
    public int calculateStrokePx(int markerSizePx) {
        return Math.max(2, Math.round(1.5f * density));
    }

    @Override
    public boolean canStartPlayback() {
        VirtualDisplayManager.Session session = sessionProvider.getSession();
        VirtualDisplayTouchBridge.Client bridge = sessionProvider.getTouchBridge();
        if (!LocalAdbClient.getInstance().isConnected() && (bridge == null || !bridge.isConnected())) {
            if (bridge != null) bridge.connectAsync();
            if (session == null || !session.isValid()) {
                return false;
            }
        }
        LaunchDiagnostics.record("VirtualDisplayAutoClicker play: region=" + regionId);
        return true;
    }

    @Override
    public boolean canContinuePlayback() {
        VirtualDisplayManager.Session session = sessionProvider.getSession();
        return session != null && session.isValid();
    }

    @Override
    public void dispatchTap(float rx, float ry, int tapDurationMs, Runnable onComplete) {
        VirtualDisplayManager.Session session = sessionProvider.getSession();
        if (session == null || !session.isValid()) {
            onComplete.run();
            return;
        }
        VirtualDisplayTouchBridge.Client bridge = sessionProvider.getTouchBridge();
        boolean minimized = sessionProvider.isMinimized();
        boolean adbConnected = LocalAdbClient.getInstance().isConnected();

        // Khi cửa sổ đang hiển thị, ưu tiên TouchBridge 120Hz trực tiếp (tránh độ trễ shell ADB).
        // Khi cửa sổ đã thu nhỏ chạy ngầm (hoặc TouchBridge chưa nối), dùng ADB input -d <displayId>.
        if (!minimized && bridge != null && bridge.isConnected()) {
            bridge.sendTap(rx, ry, tapDurationMs, handler, onComplete);
            return;
        }
        if (adbConnected) {
            int vx = Math.max(0, Math.min(session.width - 1, Math.round(rx * session.width)));
            int vy = Math.max(0, Math.min(session.height - 1, Math.round(ry * session.height)));
            LocalAdbClient.getInstance().tap(session.displayId, vx, vy);
            handler.postDelayed(onComplete, Math.max(15, tapDurationMs));
            return;
        }
        if (bridge != null && bridge.isConnected()) {
            bridge.sendTap(rx, ry, tapDurationMs, handler, onComplete);
            return;
        }
        if (bridge != null) bridge.connectAsync();
        handler.postDelayed(onComplete, Math.max(50, tapDurationMs));
    }

    @Override
    public void onAfterPause() {
        // State callback fires via onStateChanged
    }

    @Override
    public void onStateChanged(boolean showing, boolean playing) {
        if (stateListener != null) {
            stateListener.onStateChanged(showing, playing);
        }
    }

    @Override
    public View buildStopDialogExtraFooter(Context dialogCtx) {
        boolean isAdb = LocalAdbClient.getInstance().isConnected();
        TextView statusTv = new TextView(dialogCtx);
        statusTv.setPadding(0, Math.round(10 * density), 0, 0);
        statusTv.setText(isAdb
                ? "🟢 ADB UID 2000 đang kết nối (Bấm ngầm kể cả khi ẩn)"
                : "⚡ TouchBridge 120Hz trực tiếp (Bật ADB nếu cần ẩn chạy ngầm)");
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusTv.setTextColor(Color.parseColor(isAdb ? "#059669" : "#2563EB"));
        statusTv.setOnClickListener(v -> AdbManagerDialog.show(context));
        return statusTv;
    }
}
