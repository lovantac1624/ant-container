package vn.antcontainer;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * Cung cấp Context và WindowManager khóa cứng về màn hình vật lý chính ({@link Display#DEFAULT_DISPLAY}).
 *
 * <p>Trên Android 14 / HyperOS, khi tiến trình host mở trampoline {@link MainActivity} lên một
 * {@code VirtualDisplay}, {@code ApplicationContext.getSystemService(WINDOW_SERVICE)} có thể bị kéo
 * theo display ảo đó, khiến nút nổi, menu hoặc cửa sổ overlay bị vẽ nhầm vào bên trong màn ảo
 * (hoặc lỗi {@code InvalidDisplayException} sau khi đóng màn ảo).
 */
public final class OverlayDisplayContext {

    private static final Object LOCK = new Object();
    // Giữ tham chiếu mạnh tới WindowContext (API 30+) để GC/finalize() không tách WindowTokenClient
    // làm rớt các overlay View đang gắn trên Display 0.
    private static volatile Context sCachedWindowContext;
    // WindowContext tách riêng cho các AlertDialog overlay (ADB, Nhật ký...) để việc dismiss()
    // trên Android 14 / HyperOS không bao giờ ảnh hưởng WindowTokenClient của nút nổi hoặc VD.
    private static volatile Context sCachedDialogWindowContext;
    // Plain DisplayContext gắn với Display 0 (không mang WindowTokenClient TYPE_APPLICATION_OVERLAY)
    // để dùng cho Toast (TYPE_TOAST) mà không bị dính display ảo đã đóng hay xung đột token.
    private static volatile Context sCachedPlainDisplayContext;

    private OverlayDisplayContext() {}

    /**
     * Trả về plain DisplayContext gắn tường minh với {@link Display#DEFAULT_DISPLAY}
     * (phù hợp cho {@link Toast} và các lời gọi cần Display 0 nhưng không dùng token overlay).
     */
    public static Context forDefaultDisplayPlain(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        Context cached = sCachedPlainDisplayContext;
        if (cached != null) {
            return cached;
        }
        synchronized (LOCK) {
            cached = sCachedPlainDisplayContext;
            if (cached != null) {
                return cached;
            }
            Context created = createPlainDefaultDisplayContext(app);
            if (created != null && created != app) {
                sCachedPlainDisplayContext = created;
            }
            return created != null ? created : app;
        }
    }

    /**
     * Hiển thị {@link Toast} luôn gắn với màn hình vật lý chính ({@link Display#DEFAULT_DISPLAY}),
     * tránh crash {@code WindowManager$InvalidDisplayException} trên Android 14 khi
     * {@code ApplicationContext} bị kéo sang VirtualDisplay rồi display ảo bị đóng.
     */
    public static void showToast(Context context, CharSequence text, int duration) {
        if (context == null || text == null) {
            return;
        }
        Context toastCtx = forDefaultDisplayPlain(context);
        if (toastCtx == null) {
            return;
        }
        try {
            Toast.makeText(toastCtx, text, duration).show();
        } catch (Throwable err) {
            LaunchDiagnostics.recordThrottled(
                    "overlay_toast_failed",
                    "Toast show failed on default display: " + err.getClass().getSimpleName(),
                    10_000L);
        }
    }

    /**
     * Trả về Context gắn tường minh với {@link Display#DEFAULT_DISPLAY} (và WindowContext
     * cho {@link WindowManager.LayoutParams#TYPE_APPLICATION_OVERLAY} từ Android 11+).
     */
    public static Context forDefaultDisplay(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Context cached = sCachedWindowContext;
            if (cached != null) {
                return cached;
            }
            synchronized (LOCK) {
                cached = sCachedWindowContext;
                if (cached != null) {
                    return cached;
                }
                Context created = createDefaultDisplayContext(app);
                if (created != null && created != app) {
                    sCachedWindowContext = created;
                }
                return created != null ? created : app;
            }
        }
        return forDefaultDisplayPlain(app);
    }

    /**
     * Trả về WindowContext tách biệt trên {@link Display#DEFAULT_DISPLAY} dành riêng cho
     * {@link android.app.AlertDialog} overlay, tránh dùng chung {@code WindowTokenClient}
     * với nút nổi ({@link FloatingBubbleManager}) trên Android 14 / HyperOS.
     */
    public static Context forDefaultDisplayDialog(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Context cached = sCachedDialogWindowContext;
            if (cached != null) {
                return cached;
            }
            synchronized (LOCK) {
                cached = sCachedDialogWindowContext;
                if (cached != null) {
                    return cached;
                }
                Context created = createDefaultDisplayContext(app);
                if (created != null && created != app) {
                    sCachedDialogWindowContext = created;
                }
                return created != null ? created : app;
            }
        }
        return forDefaultDisplayPlain(app);
    }

    private static Context createPlainDefaultDisplayContext(Context app) {
        try {
            DisplayManager dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
            Display defaultDisplay = (dm != null) ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (defaultDisplay == null) {
                return app;
            }
            return app.createDisplayContext(defaultDisplay);
        } catch (Throwable err) {
            LaunchDiagnostics.recordThrottled(
                    "overlay_display_ctx_fallback",
                    "Overlay DisplayContext fallback to app context: "
                            + err.getClass().getSimpleName(),
                    30_000L);
            return app;
        }
    }

    private static Context createDefaultDisplayContext(Context app) {
        Context displayCtx = createPlainDefaultDisplayContext(app);
        if (displayCtx == app) {
            return app;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return displayCtx.createWindowContext(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            } catch (Throwable err) {
                LaunchDiagnostics.recordThrottled(
                        "overlay_window_ctx_fallback",
                        "Overlay WindowContext fallback to DisplayContext: "
                                + err.getClass().getSimpleName(),
                        30_000L);
            }
        }
        return displayCtx;
    }

    public static WindowManager getWindowManager(Context context) {
        Context overlayCtx = forDefaultDisplay(context);
        if (overlayCtx == null) {
            return null;
        }
        return (WindowManager) overlayCtx.getSystemService(Context.WINDOW_SERVICE);
    }

    public static DisplayMetrics getDisplayMetrics(Context context) {
        Context overlayCtx = forDefaultDisplay(context);
        if (overlayCtx == null) {
            return new DisplayMetrics();
        }
        return overlayCtx.getResources().getDisplayMetrics();
    }

    public static int getDisplayId(Context context) {
        if (context == null) {
            return -1;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Display display = context.getDisplay();
                if (display != null) {
                    return display.getDisplayId();
                }
            }
        } catch (Throwable ignored) {
        }
        return Display.DEFAULT_DISPLAY;
    }
}
