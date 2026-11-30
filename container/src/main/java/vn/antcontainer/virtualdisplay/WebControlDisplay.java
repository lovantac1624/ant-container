package vn.antcontainer.virtualdisplay;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.TextureView;

import com.xepgach.VirtualDisplayXepGachController;

import java.nio.ByteBuffer;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Binds capture and input to one live display generation. */
public final class WebControlDisplay {
    private final VirtualDisplayManager.Session session;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Bitmap scratch;
    private long lastSequence;
    private long lastShellFrameMs;

    public WebControlDisplay(VirtualDisplayManager.Session session) {
        this.session = session;
    }

    public boolean isCurrent() {
        return VirtualDisplayManager.getSession(session.regionId) == session && session.isValid();
    }

    public int captureWidth() {
        return session.isShellBacked() ? session.width : previewDimension(session.width);
    }

    public int captureHeight() {
        return session.isShellBacked() ? session.height : previewDimension(session.height);
    }

    private int previewDimension(int value) {
        double scale = Math.min(1, 960.0 / Math.max(session.width, session.height));
        return Math.max(2, (int) Math.round(value * scale) & ~1);
    }

    public void setCaptureActive(boolean active) {
        if (session.shellClient != null) {
            session.shellClient.setRemoteCaptureRequired(active);
        }
    }

    public boolean capture(ByteBuffer rgba) throws InterruptedException {
        if (!isCurrent()) return false;
        if (session.isShellBacked()) return session.grabLatestRgbaFrame(rgba);
        FutureTask<Boolean> copy = new FutureTask<>(() -> {
            if (!isCurrent()) return false;
            TextureView texture = texture();
            if (texture == null || !texture.isAvailable() || !texture.isShown()) return false;
            if (scratch == null) {
                scratch = Bitmap.createBitmap(captureWidth(), captureHeight(), Bitmap.Config.ARGB_8888);
            }
            if (scratch.getRowBytes() != captureWidth() * 4) {
                throw new IllegalStateException("Định dạng ảnh màn ảo không được hỗ trợ");
            }
            if (texture.getBitmap(scratch) == null) return false;
            rgba.clear();
            scratch.copyPixelsToBuffer(rgba);
            rgba.flip();
            return true;
        });
        if (!main.post(copy)) return false;
        try {
            return copy.get(700, TimeUnit.MILLISECONDS);
        } catch (ExecutionException error) {
            throw new IllegalStateException("Không đọc được khung hình màn ảo", error.getCause());
        } catch (TimeoutException error) {
            throw new IllegalStateException("Màn ảo phản hồi quá chậm", error);
        } finally {
            copy.cancel(false);
        }
    }

    public boolean captureForStream(ByteBuffer rgba) throws InterruptedException {
        if (!session.isShellBacked()) return capture(rgba);
        if (!isCurrent()) return false;
        long now = SystemClock.elapsedRealtime();
        // Refresh periodically even if a static game scene produces no new buffers.
        long previous = now - lastShellFrameMs >= 1_500 ? 0L : lastSequence;
        long sequence = session.shellClient.grabRgbaFrame(rgba, previous, 25);
        if (sequence < 0) return false;
        lastSequence = sequence;
        lastShellFrameMs = now;
        return true;
    }

    public void release() {
        setCaptureActive(false);
        main.post(() -> {
            if (scratch != null) {
                scratch.recycle();
                scratch = null;
            }
        });
    }

    public VirtualDisplayTouchBridge.Client input() {
        if (!isCurrent()) return null;
        RegionFullscreenActivity full = RegionFullscreenActivity.getActiveWindow(session.regionId);
        if (full != null && full.getDisplaySession() == session) return full.getTouchBridgeClient();
        VirtualDisplayOverlayWindow overlay = VirtualDisplayOverlayWindow.get(session.regionId);
        return overlay != null && overlay.getDisplayId() == session.displayId ? overlay.getTouchBridge() : null;
    }

    /** Called on the main looper for the same live region used by capture and touch. */
    public String xepGachState(Boolean enabled) {
        if (!isCurrent()) return "unavailable";
        RegionFullscreenActivity full = RegionFullscreenActivity.getActiveWindow(session.regionId);
        VirtualDisplayOverlayWindow overlay = VirtualDisplayOverlayWindow.get(session.regionId);
        VirtualDisplayXepGachController controller = full != null && full.getDisplaySession() == session
                ? full.getXepGachController() : overlay == null ? null : overlay.getXepGachController(session);
        if (controller == null) return "unavailable";
        if (enabled != null) controller.setAutoPlaying(enabled);
        if (controller.isAutoPlaying()) return "on";
        return controller.canControlAuto() ? "off" : "unavailable";
    }

    private TextureView texture() {
        RegionFullscreenActivity full = RegionFullscreenActivity.getActiveWindow(session.regionId);
        if (full != null && full.getDisplaySession() == session) return full.getCaptureTexture();
        VirtualDisplayOverlayWindow overlay = VirtualDisplayOverlayWindow.get(session.regionId);
        return overlay != null && overlay.getDisplayId() == session.displayId ? overlay.getCaptureTexture() : null;
    }
}
