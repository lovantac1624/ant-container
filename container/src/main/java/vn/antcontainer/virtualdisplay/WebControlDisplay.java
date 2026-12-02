package vn.antcontainer.virtualdisplay;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.TextureView;

import com.xepgach.VirtualDisplayXepGachController;

import org.webrtc.EglBase;

import vn.antcontainer.LaunchDiagnostics;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSink;

import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Binds capture and input to one live display generation. */
public final class WebControlDisplay {
    // A static scene is re-sent at most this often; identical frames in between are skipped
    // so the capture thread, the color conversion and the encoder all stay idle.
    private static final long STATIC_REFRESH_MS = 1_500;
    private static final int SAMPLE_COLUMNS = 32;
    private static final int SAMPLE_ROWS = 18;

    private final VirtualDisplayManager.Session session;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Bitmap scratch;
    private long lastSequence;
    private long lastShellFrameMs;
    private HandlerThread copyThread;
    private Handler copyHandler;
    private int[] sampleRow;
    private long lastFrameHash;
    private boolean hasFrameHash;
    private long lastDeliveredMs;
    private SurfaceTextureHelper gpuHelper;
    private Surface gpuSurface;
    private long staticSkips;
    private boolean pixelCopyOkLogged;
    private boolean pixelCopyFailLogged;

    public WebControlDisplay(VirtualDisplayManager.Session session) {
        this.session = session;
    }

    public boolean isCurrent() {
        return VirtualDisplayManager.getSession(session.regionId) == session && session.isValid();
    }

    public boolean isShellBacked() {
        return session.isShellBacked();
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

    /**
     * Zero-copy GPU capture for WebRTC: the virtual display renders straight into a
     * {@link SurfaceTextureHelper} texture that shares the encoder factory's EGL context,
     * so frames reach the encoder as GPU textures — no readback, no bitmap, no YUV
     * conversion on the CPU. While active, the in-app preview freezes (the display has a
     * single output surface); {@link #stopGpuCapture()} hands the surface back.
     * Returns false when this display cannot feed textures; callers fall back to
     * {@link #capture(ByteBuffer)}.
     */
    public boolean startGpuCapture(EglBase.Context eglContext, VideoSink sink) {
        if (session.isShellBacked() || session.virtualDisplay == null || gpuHelper != null) return false;
        SurfaceTextureHelper helper = SurfaceTextureHelper.create("AntWebGpuCapture", eglContext);
        if (helper == null) {
            LaunchDiagnostics.record("WebControl: GPU capture unavailable (no EGL helper), CPU fallback");
            return false;
        }
        try {
            helper.setTextureSize(captureWidth(), captureHeight());
            Surface surface = new Surface(helper.getSurfaceTexture());
            helper.startListening(sink);
            gpuHelper = helper;
            gpuSurface = surface;
            session.updateSurface(surface);
            if (session.surface == surface) {
                LaunchDiagnostics.record("WebControl: GPU capture started "
                        + captureWidth() + "x" + captureHeight());
                return true;
            }
            LaunchDiagnostics.record("WebControl: GPU capture failed (surface not adopted), CPU fallback");
        } catch (RuntimeException error) {
            LaunchDiagnostics.record("WebControl: GPU capture failed ("
                    + error.getClass().getSimpleName() + "), CPU fallback");
        }
        gpuHelper = null;
        gpuSurface = null;
        helper.stopListening();
        helper.dispose();
        return false;
    }

    /** True while the display still renders into the GPU capture surface. */
    public boolean isGpuCaptureActive() {
        return gpuHelper != null && session.surface == gpuSurface;
    }

    /** Restores the preview surface (when a preview exists) and releases the helper. */
    public void stopGpuCapture() {
        SurfaceTextureHelper helper = gpuHelper;
        if (helper == null) return;
        Surface gpu = gpuSurface;
        gpuHelper = null;
        gpuSurface = null;
        boolean restored = false;
        try {
            if (isCurrent()) {
                FutureTask<Boolean> restore = new FutureTask<>(() -> {
                    TextureView texture = texture();
                    if (texture == null || !texture.isAvailable()) return false;
                    SurfaceTexture previewTexture = texture.getSurfaceTexture();
                    if (previewTexture == null) return false;
                    session.updateSurface(new Surface(previewTexture));
                    return session.surface != gpu;
                });
                if (main.post(restore)) {
                    try {
                        restored = Boolean.TRUE.equals(restore.get(700, TimeUnit.MILLISECONDS));
                    } catch (ExecutionException | TimeoutException error) {
                        restore.cancel(false);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        restore.cancel(false);
                    }
                }
            }
        } finally {
            helper.stopListening();
            helper.dispose();
            LaunchDiagnostics.record("WebControl: GPU capture stopped, preview restored=" + restored);
        }
    }

    public boolean capture(ByteBuffer rgba) throws InterruptedException {
        if (!isCurrent()) return false;
        if (session.isShellBacked()) return session.grabLatestRgbaFrame(rgba);
        Bitmap frame = capturePreviewFrame();
        if (frame == null || isStaticFrame(frame)) return false;
        rgba.clear();
        frame.copyPixelsToBuffer(rgba);
        rgba.flip();
        return true;
    }

    /**
     * Reads the latest preview frame into the scratch bitmap. Prefers {@link PixelCopy},
     * which copies asynchronously off the main thread; {@code TextureView.getBitmap()}
     * performs a synchronous readback on the main thread and is kept only as a fallback.
     * Returns {@code null} when no frame is available right now.
     */
    private Bitmap capturePreviewFrame() throws InterruptedException {
        FutureTask<TextureView> prepare = new FutureTask<>(() -> {
            if (!isCurrent()) return null;
            TextureView texture = texture();
            if (texture == null || !texture.isAvailable() || !texture.isShown()) return null;
            if (scratch == null) {
                scratch = Bitmap.createBitmap(captureWidth(), captureHeight(), Bitmap.Config.ARGB_8888);
            }
            if (scratch.getRowBytes() != captureWidth() * 4) {
                throw new IllegalStateException("Định dạng ảnh màn ảo không được hỗ trợ");
            }
            return texture;
        });
        if (!main.post(prepare)) return null;
        TextureView texture;
        try {
            texture = prepare.get(700, TimeUnit.MILLISECONDS);
        } catch (ExecutionException error) {
            throw new IllegalStateException("Không đọc được khung hình màn ảo", error.getCause());
        } catch (TimeoutException error) {
            return slowFrame();
        } finally {
            prepare.cancel(false);
        }
        if (texture == null) return null;

        // PixelCopy is only trusted when no scaling is involved: at the display's native
        // size its result is unambiguous, while getBitmap() defines the scaled result.
        Surface surface = session.surface;
        if (captureWidth() == session.width && captureHeight() == session.height
                && surface != null && surface.isValid() && copyWithPixelCopy(surface)) {
            slowFrameStreak = 0;
            return scratch;
        }

        FutureTask<Boolean> copy = new FutureTask<>(() ->
                isCurrent() && texture.getBitmap(scratch) != null);
        if (!main.post(copy)) return null;
        try {
            boolean copied = copy.get(700, TimeUnit.MILLISECONDS);
            if (copied) slowFrameStreak = 0;
            return copied ? scratch : null;
        } catch (ExecutionException error) {
            throw new IllegalStateException("Không đọc được khung hình màn ảo", error.getCause());
        } catch (TimeoutException error) {
            return slowFrame();
        } finally {
            copy.cancel(false);
        }
    }

    // A busy main thread (GC, a heavy game moment, a weak phone) is
    // not a dead display: a capture timeout used to throw and kill
    // the whole streaming attempt, so the buyer saw a disconnect
    // on a healthy network. A timeout now just skips this frame;
    // only a long unbroken streak of them — a genuinely wedged
    // main thread — ends the attempt as before.
    private int slowFrameStreak;

    private Bitmap slowFrame() {
        if (++slowFrameStreak >= 15) {
            slowFrameStreak = 0;
            throw new IllegalStateException("Màn ảo phản hồi quá chậm");
        }
        return null;
    }

    private boolean copyWithPixelCopy(Surface surface) throws InterruptedException {
        if (copyThread == null) {
            copyThread = new HandlerThread("AntWebPixelCopy");
            copyThread.start();
            copyHandler = new Handler(copyThread.getLooper());
        }
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger result = new AtomicInteger(PixelCopy.ERROR_UNKNOWN);
        try {
            PixelCopy.request(surface, scratch, copyResult -> {
                result.set(copyResult);
                done.countDown();
            }, copyHandler);
        } catch (IllegalArgumentException | IllegalStateException error) {
            return false;
        }
        if (!done.await(700, TimeUnit.MILLISECONDS)) return false;
        int code = result.get();
        if (code == PixelCopy.SUCCESS) {
            if (!pixelCopyOkLogged) {
                pixelCopyOkLogged = true;
                LaunchDiagnostics.record("WebControl: PixelCopy capture active");
            }
            return true;
        }
        if (!pixelCopyFailLogged) {
            pixelCopyFailLogged = true;
            LaunchDiagnostics.record("WebControl: PixelCopy failed (code " + code + "), getBitmap fallback");
        }
        return false;
    }

    /** Cheap sampled hash: true when the frame matches the last delivered one. */
    private boolean isStaticFrame(Bitmap frame) {
        int width = frame.getWidth(), height = frame.getHeight();
        if (sampleRow == null || sampleRow.length != width) sampleRow = new int[width];
        long hash = 0xcbf29ce484222325L;
        for (int row = 0; row < SAMPLE_ROWS; row++) {
            int y = (int) ((row + 0.5f) * height / SAMPLE_ROWS);
            frame.getPixels(sampleRow, 0, width, 0, Math.min(y, height - 1), width, 1);
            for (int column = 0; column < SAMPLE_COLUMNS; column++) {
                int x = (int) ((column + 0.5f) * width / SAMPLE_COLUMNS);
                hash ^= sampleRow[Math.min(x, width - 1)] & 0xffffffffL;
                hash *= 0x100000001b3L;
            }
        }
        long now = SystemClock.elapsedRealtime();
        if (hasFrameHash && hash == lastFrameHash && now - lastDeliveredMs < STATIC_REFRESH_MS) {
            staticSkips++;
            LaunchDiagnostics.recordThrottled("webcontrol-static-skip",
                    "WebControl: static frames skipped, total=" + staticSkips, 60_000);
            return true;
        }
        lastFrameHash = hash;
        hasFrameHash = true;
        lastDeliveredMs = now;
        return false;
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
        stopGpuCapture();
        if (copyThread != null) {
            copyThread.quitSafely();
            copyThread = null;
            copyHandler = null;
        }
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
