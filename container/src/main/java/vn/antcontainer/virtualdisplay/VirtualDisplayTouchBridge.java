package vn.antcontainer.virtualdisplay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.service.IInputMethodManagerProxy;
import vn.antcontainer.LaunchDiagnostics;
import vn.antcontainer.ScrcpyTouchHelper;

/**
 * Cầu nối cảm ứng 120Hz trực tiếp giữa cửa sổ hiển thị (:main) và tiến trình
 * game VirtualDisplay (:pN)
 * thông qua UNIX LocalSocket trong bộ nhớ kernel (độ trễ < 0.2ms, hỗ trợ kéo
 * mượt và đa điểm).
 */
public final class VirtualDisplayTouchBridge {
    private static final String TAG = "VDTouchBridge";
    private static final int MAGIC = 0x414E5431; // "ANT1"
    private static final int MAX_POINTERS = 4;
    public static final int ACTION_INJECT_KEY = 1000;
    public static final int ACTION_INJECT_TEXT = 1001;
    public static final int ACTION_INJECT_TEXT_DELTA = 1002;
    public static final String ACTION_TOUCH_TARGET_CHANGED = "vn.antcontainer.action.VD_TOUCH_TARGET_CHANGED";
    public static final String EXTRA_REGION = "extra_region";
    public static final String EXTRA_SOCKET_NAME = "extra_socket_name";

    private VirtualDisplayTouchBridge() {
    }

    static String socketName(int regionId) {
        return "ant_vd_touch_v1_" + regionId;
    }

    static String processSocketName(int regionId, int pid) {
        return "ant_vd_touch_v1_" + regionId + "_p" + pid;
    }

    static boolean isValidRegionSocketName(int regionId, String candidate) {
        if (regionId <= 0 || candidate == null || candidate.isEmpty()) {
            return false;
        }
        String base = socketName(regionId);
        if (base.equals(candidate)) {
            return true;
        }
        String prefix = base + "_p";
        if (!candidate.startsWith(prefix) || candidate.length() <= prefix.length()) {
            return false;
        }
        for (int i = prefix.length(); i < candidate.length(); i++) {
            char c = candidate.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    static boolean shouldClaimTouchTarget(String activityClassName) {
        if (activityClassName == null || activityClassName.isEmpty()) {
            return false;
        }
        return !activityClassName.startsWith("top.niunaijun.blackbox.proxy.");
    }

    static final class WindowCandidate {
        final View view;
        final int left;
        final int top;
        final int width;
        final int height;
        final boolean modal;

        WindowCandidate(View view, int left, int top, int width, int height, boolean modal) {
            this.view = view;
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.modal = modal;
        }
    }

    // ==================== SERVER (TRONG TIẾN TRÌNH GAME / GMS :pN) ====================

    private static final AtomicBoolean sServerStarted = new AtomicBoolean(false);
    private static final AtomicBoolean sProcessServerStarted = new AtomicBoolean(false);
    private static final AtomicBoolean sLoggedFirstDispatch = new AtomicBoolean(false);
    private static final ConcurrentHashMap<Integer, String> sActiveTargetSocketByRegion = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Integer, CopyOnWriteArrayList<Client>> sClientsByRegion =
            new ConcurrentHashMap<>();
    private static final AtomicReference<LocalSocket> sActiveClientSocket = new AtomicReference<>(null);
    private static volatile WeakReference<Activity> sTargetActivity = new WeakReference<>(null);
    private static WeakReference<View> sActiveTargetView = new WeakReference<>(null);
    private static WeakReference<View> sFocusedViewOnDown = new WeakReference<>(null);
    private static WeakReference<EditText> sLastFocusedEditText = new WeakReference<>(null);
    private static float sDownScreenX = Float.NaN;
    private static float sDownScreenY = Float.NaN;
    private static final float EDIT_TEXT_TAP_SLOP_PX = 40f;
    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());
    private static long sServerDownTime = 0L;

    private static volatile boolean sWmgLookupFailed = false;
    private static volatile Object sWmgInstance;
    private static volatile Field sWmgViewsField;
    private static final DisplayBoundsResolver sDisplayBoundsResolver = new DisplayBoundsResolver();

    interface DisplayBoundsProvider {
        boolean queryBounds(int[] outWh);
    }

    static final class DisplayBoundsResolver {
        private int cachedDisplayId = Display.INVALID_DISPLAY;
        private int cachedOrientation = Configuration.ORIENTATION_UNDEFINED;
        private int cachedWidth = 0;
        private int cachedHeight = 0;

        synchronized void reset() {
            cachedDisplayId = Display.INVALID_DISPLAY;
            cachedOrientation = Configuration.ORIENTATION_UNDEFINED;
            cachedWidth = 0;
            cachedHeight = 0;
        }

        synchronized void resolve(
                int displayId,
                int orientation,
                int decorLeft,
                int decorTop,
                int decorWidth,
                int decorHeight,
                boolean decorMatchParent,
                int fallbackWidth,
                int fallbackHeight,
                DisplayBoundsProvider provider,
                int[] outWh) {
            // Fast path: fullscreen MATCH_PARENT decor anchored at (0, 0) already carries the
            // exact live display bounds in memory without WindowManager IPC or vendor ROM hooks.
            if (decorMatchParent && decorLeft == 0 && decorTop == 0 && decorWidth > 0 && decorHeight > 0) {
                if (displayId != Display.INVALID_DISPLAY) {
                    cachedDisplayId = displayId;
                    cachedOrientation = orientation;
                    cachedWidth = decorWidth;
                    cachedHeight = decorHeight;
                }
                outWh[0] = decorWidth;
                outWh[1] = decorHeight;
                return;
            }

            if (displayId != Display.INVALID_DISPLAY
                    && displayId == cachedDisplayId
                    && orientation == cachedOrientation
                    && cachedWidth > 0 && cachedHeight > 0) {
                outWh[0] = cachedWidth;
                outWh[1] = cachedHeight;
                return;
            }

            if (provider != null) {
                int[] queried = new int[2];
                if (provider.queryBounds(queried) && queried[0] > 0 && queried[1] > 0) {
                    if (displayId != Display.INVALID_DISPLAY) {
                        cachedDisplayId = displayId;
                        cachedOrientation = orientation;
                        cachedWidth = queried[0];
                        cachedHeight = queried[1];
                    }
                    outWh[0] = queried[0];
                    outWh[1] = queried[1];
                    return;
                }
            }

            if (decorWidth > 0 && decorHeight > 0) {
                outWh[0] = decorWidth;
                outWh[1] = decorHeight;
                return;
            }
            outWh[0] = fallbackWidth;
            outWh[1] = fallbackHeight;
        }
    }

    public static void setTargetActivity(Activity activity) {
        sTargetActivity = new WeakReference<>(activity);
    }

    public static void activateTarget(Activity activity, int regionId, boolean isPrimaryGameProcess) {
        if (activity == null || regionId <= 0) {
            return;
        }
        if (!shouldClaimTouchTarget(activity.getClass().getName())) {
            return;
        }
        setTargetActivity(activity);
        String procSocket = startServer(regionId, isPrimaryGameProcess);
        if (procSocket == null || procSocket.isEmpty()) {
            return;
        }
        broadcastTarget(regionId, procSocket, activity.getApplicationContext());
    }

    /**
     * Starts the touch server as soon as the game Application exists, without
     * waiting for a game Activity. On degraded launches (e.g. Android 10
     * devices where the VD activity callback arrives late or never) the
     * server otherwise never binds and the host client retries against a
     * name nobody listens on ("Connection refused" forever). Accepted frames
     * dispatch to whatever target Activity is current when they arrive, so
     * starting early is harmless on the normal path.
     */
    public static void startServerForApplication(int regionId, boolean bindLegacyRegionSocket,
            Context anyContext) {
        if (regionId <= 0) {
            return;
        }
        String procSocket = startServer(regionId, bindLegacyRegionSocket);
        if (procSocket == null || procSocket.isEmpty()) {
            return;
        }
        LaunchDiagnostics.record("VDTouchBridge server ensured from application: region="
                + regionId + "; socket=" + procSocket);
        // Only the package's MAIN process may claim the region's touch
        // target (the caller passes bindLegacyRegionSocket=true only for
        // it). A secondary process of the game package (e.g. the Getui
        // ":pushservice" process, started seconds after the game) has no
        // Activity and never will: when it broadcast its socket, the
        // host client switched to it and every packet was dropped there
        // with "target activity null" - the game stayed visible but no
        // tap ever landed. Its server may exist; it must not advertise.
        if (bindLegacyRegionSocket) {
            broadcastTarget(regionId, procSocket, anyContext);
        } else {
            LaunchDiagnostics.record("VDTouchBridge: secondary process server not "
                    + "advertised as touch target: region=" + regionId
                    + "; socket=" + procSocket);
        }
    }

    private static void broadcastTarget(int regionId, String procSocket, Context fallbackContext) {
        try {
            Intent broadcast = new Intent(ACTION_TOUCH_TARGET_CHANGED);
            broadcast.setPackage(BlackBoxCore.getHostPkg());
            broadcast.putExtra(EXTRA_REGION, regionId);
            broadcast.putExtra(EXTRA_SOCKET_NAME, procSocket);
            Context hostCtx = BlackBoxCore.getContext();
            Context senderCtx = (hostCtx != null) ? hostCtx : fallbackContext;
            senderCtx.sendBroadcast(broadcast);
        } catch (Throwable err) {
            LaunchDiagnostics.recordThrottled(
                    "vd_touch_target_broadcast_" + regionId,
                    "VDTouchBridge target broadcast failed: " + err.getClass().getSimpleName(),
                    3_000L);
        }
    }

    public static void startServer(int regionId) {
        startServer(regionId, true);
    }

    public static String startServer(int regionId, boolean bindLegacyRegionSocket) {
        if (regionId <= 0) {
            return "";
        }
        String procName = processSocketName(regionId, android.os.Process.myPid());
        if (sProcessServerStarted.compareAndSet(false, true)) {
            launchSocketAcceptLoop(regionId, procName, sProcessServerStarted);
        }
        if (bindLegacyRegionSocket && sServerStarted.compareAndSet(false, true)) {
            launchSocketAcceptLoop(regionId, socketName(regionId), sServerStarted);
        }
        return procName;
    }

    private static void launchSocketAcceptLoop(int regionId, String name, AtomicBoolean startedFlag) {
        LaunchDiagnostics.runBackground("VDTouchServer-" + name, () -> {
            try (LocalServerSocket server = new LocalServerSocket(name)) {
                LaunchDiagnostics.record("VDTouchBridge server started: " + name);
                while (true) {
                    LocalSocket client = server.accept();
                    LaunchDiagnostics.runBackground("VDTouchClient-" + regionId,
                            () -> handleClient(client, regionId));
                }
            } catch (Throwable t) {
                Log.w(TAG, "VDTouchBridge server stopped (" + name + "): " + t.getMessage());
                LaunchDiagnostics.record("VDTouchBridge server stopped (" + name + "): " + t.getMessage());
                startedFlag.set(false);
            }
        });
    }

    /** Returns the previously active target socket name for the region. */
    public static String onTouchTargetChanged(int regionId, String targetSocketName) {
        if (!isValidRegionSocketName(regionId, targetSocketName)) {
            return null;
        }
        String previous = sActiveTargetSocketByRegion.put(regionId, targetSocketName);
        CopyOnWriteArrayList<Client> clients = sClientsByRegion.get(regionId);
        if (clients != null) {
            for (Client client : clients) {
                if (client != null && !client.isClosed()) {
                    client.switchTargetSocket(targetSocketName);
                }
            }
        }
        return previous;
    }

    /** Pid encoded in a per-process target socket name ("..._p<pid>"), or -1. */
    public static int pidFromTargetSocketName(String name) {
        if (name == null) {
            return -1;
        }
        int idx = name.lastIndexOf("_p");
        if (idx < 0 || idx + 2 >= name.length()) {
            return -1;
        }
        try {
            return Integer.parseInt(name.substring(idx + 2));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static void clearActiveTarget(int regionId) {
        if (regionId > 0) {
            sActiveTargetSocketByRegion.remove(regionId);
        }
    }

    static boolean isAuthorizedPeerUid(int peerUid, int hostUid, int processMyUid) {
        return peerUid >= 0 && (peerUid == hostUid || peerUid == processMyUid);
    }

    private static void handleClient(LocalSocket client, int regionId) {
        try (LocalSocket s = client) {
            android.net.Credentials creds = s.getPeerCredentials();
            int peerUid = (creds != null) ? creds.getUid() : -1;
            int hostUid = (BlackBoxCore.get() != null) ? BlackBoxCore.getHostUid() : -1;
            int myUid = android.os.Process.myUid();
            // Trong tiến trình ảo :pN, Process.myUid() có thể bị hook sang virtual UID,
            // còn peer socket (:main) luôn mang UID Linux thật của host app (hostUid).
            if (!isAuthorizedPeerUid(peerUid, hostUid, myUid)) {
                Log.w(TAG, "Rejected unauthorized VDTouchBridge peer uid=" + peerUid
                        + " (expected hostUid=" + hostUid + ", myUid=" + myUid + ")");
                LaunchDiagnostics.record("VDTouchBridge rejected peer uid=" + peerUid
                        + " (hostUid=" + hostUid + ", myUid=" + myUid + ")");
                return;
            }
            final java.util.concurrent.atomic.AtomicBoolean firstPacketLogged =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            final java.util.concurrent.atomic.AtomicBoolean firstKeyLogged =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            LocalSocket previous = sActiveClientSocket.getAndSet(s);
            if (previous != null && previous != s) {
                LaunchDiagnostics.closeQuietly(previous);
            }
            LaunchDiagnostics.record("VDTouchBridge server accepted client: region=" + regionId);

            try (DataInputStream in = new DataInputStream(s.getInputStream())) {
                while (true) {
                    int magic = in.readInt();
                    if (magic != MAGIC) {
                        continue;
                    }
                    int actionMasked = in.readInt();
                    int actionIndex = in.readInt();
                    int pointerCount = in.readInt();
                    if (actionMasked == ACTION_INJECT_KEY) {
                        final int keyCode = actionIndex;
                        final int keyAction = pointerCount;
                        if (firstKeyLogged.compareAndSet(false, true)) {
                            LaunchDiagnostics.record("VDTouchProbe: server got first key packet: region="
                                    + regionId + "; keyCode=" + keyCode + "; keyAction=" + keyAction);
                        }
                        sMainHandler.post(() -> dispatchKeyToActivity(keyCode, keyAction));
                        continue;
                    }
                    if (actionMasked == ACTION_INJECT_TEXT) {
                        final boolean sendEnter = (actionIndex == 1);
                        int len = in.readInt();
                        if (len < 0 || len > 65536) {
                            Log.w(TAG, "Invalid VDTouchBridge text frame length=" + len + "; closing stream");
                            break;
                        }
                        if (len == 0) {
                            if (sendEnter) {
                                sMainHandler.post(VirtualDisplayTouchBridge::dispatchSubmitToActivity);
                            }
                            continue;
                        }
                        byte[] buf = new byte[len];
                        in.readFully(buf);
                        final String text = new String(buf, java.nio.charset.StandardCharsets.UTF_8);
                        sMainHandler.post(() -> dispatchTextToActivity(text, sendEnter));
                        continue;
                    }
                    if (actionMasked == ACTION_INJECT_TEXT_DELTA) {
                        final int deleteBefore = Math.max(0, Math.min(actionIndex, 4096));
                        int len = in.readInt();
                        if (len < 0 || len > 65536) {
                            Log.w(TAG, "Invalid VDTouchBridge text delta length=" + len + "; closing stream");
                            break;
                        }
                        final String insertText;
                        if (len == 0) {
                            insertText = "";
                        } else {
                            byte[] buf = new byte[len];
                            in.readFully(buf);
                            insertText = new String(buf, java.nio.charset.StandardCharsets.UTF_8);
                        }
                        sMainHandler.post(() -> dispatchTextDeltaToActivity(deleteBefore, insertText));
                        continue;
                    }
                    if (pointerCount <= 0 || pointerCount > MAX_POINTERS) {
                        break;
                    }

                    if (firstPacketLogged.compareAndSet(false, true)) {
                        LaunchDiagnostics.record("VDTouchProbe: server got first packet: region="
                                + regionId + "; action=" + actionMasked);
                    }
                    final int[] ids = new int[pointerCount];
                    final float[] xs = new float[pointerCount];
                    final float[] ys = new float[pointerCount];
                    for (int i = 0; i < pointerCount; i++) {
                        ids[i] = in.readInt();
                        xs[i] = in.readFloat();
                        ys[i] = in.readFloat();
                    }

                    // Phải post theo thứ tự FIFO để ACTION_DOWN luôn chạy trước ACTION_MOVE /
                    // ACTION_UP
                    sMainHandler.post(() -> dispatchToActivity(actionMasked, actionIndex, pointerCount, ids, xs, ys));
                }
            }
        } catch (EOFException e) {
            Log.d(TAG, "VDTouchBridge client closed stream cleanly (region=" + regionId + ")");
        } catch (Throwable t) {
            Log.d(TAG, "VDTouchBridge client disconnected: " + t.getMessage());
        } finally {
            sActiveClientSocket.compareAndSet(client, null);
        }
    }

    static int selectTargetWindowIndex(WindowCandidate[] topToBottom, float screenX, float screenY) {
        if (topToBottom == null || topToBottom.length == 0) {
            return -1;
        }
        for (int i = 0; i < topToBottom.length; i++) {
            WindowCandidate c = topToBottom[i];
            if (c == null)
                continue;
            if (screenX >= c.left && screenX < c.left + c.width
                    && screenY >= c.top && screenY < c.top + c.height) {
                return i;
            }
            if (c.modal) {
                return i;
            }
        }
        return topToBottom.length - 1;
    }

    static float mapLocalCoord(float norm, int displayExtent, int winOrigin, int winExtent, boolean clampInside) {
        float local = (norm * displayExtent) - winOrigin;
        if (clampInside && winExtent > 0) {
            return ScrcpyTouchHelper.clamp(local, 0f, Math.max(0f, winExtent - 1f));
        }
        return local;
    }

    private static List<WindowCandidate> collectWindowCandidates(Activity act) {
        List<WindowCandidate> result = new ArrayList<>();
        if (sWmgLookupFailed) {
            return result;
        }
        try {
            Object wmg = sWmgInstance;
            Field viewsField = sWmgViewsField;
            if (wmg == null || viewsField == null) {
                Class<?> wmgClass = Class.forName("android.view.WindowManagerGlobal");
                Method getInstance = wmgClass.getMethod("getInstance");
                wmg = getInstance.invoke(null);
                viewsField = wmgClass.getDeclaredField("mViews");
                viewsField.setAccessible(true);
                sWmgInstance = wmg;
                sWmgViewsField = viewsField;
            }
            Object rawViews = viewsField.get(wmg);
            List<View> snapshot = new ArrayList<>();
            if (rawViews instanceof List<?>) {
                for (Object item : (List<?>) rawViews) {
                    if (item instanceof View) {
                        snapshot.add((View) item);
                    }
                }
            } else if (rawViews instanceof View[]) {
                for (View v : (View[]) rawViews) {
                    if (v != null) {
                        snapshot.add(v);
                    }
                }
            }

            int actDisplayId = getActivityDisplayId(act);
            int[] loc = new int[2];
            for (int i = snapshot.size() - 1; i >= 0; i--) {
                View v = snapshot.get(i);
                if (v == null || !v.isAttachedToWindow() || v.getVisibility() != View.VISIBLE) {
                    continue;
                }
                int vw = v.getWidth();
                int vh = v.getHeight();
                if (vw <= 0 || vh <= 0) {
                    continue;
                }
                Display vDisplay = v.getDisplay();
                if (actDisplayId != Display.INVALID_DISPLAY && vDisplay != null
                        && vDisplay.getDisplayId() != actDisplayId) {
                    continue;
                }
                boolean modal = true;
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp instanceof WindowManager.LayoutParams) {
                    int flags = ((WindowManager.LayoutParams) lp).flags;
                    if ((flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) {
                        continue;
                    }
                    modal = (flags & WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) == 0;
                }
                v.getLocationOnScreen(loc);
                result.add(new WindowCandidate(v, loc[0], loc[1], vw, vh, modal));
            }
        } catch (Throwable t) {
            sWmgLookupFailed = true;
            Log.w(TAG, "WindowManagerGlobal reflection unavailable, using Activity decor fallback: " + t.getMessage());
        }
        return result;
    }

    @SuppressWarnings("deprecation")
    private static int getActivityDisplayId(Activity act) {
        if (act == null)
            return Display.INVALID_DISPLAY;
        try {
            Display display = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    ? act.getDisplay()
                    : act.getWindowManager().getDefaultDisplay();
            if (display != null) {
                return display.getDisplayId();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to query Activity displayId: " + t.getMessage());
        }
        return Display.INVALID_DISPLAY;
    }

    private static int getActivityOrientation(Activity act) {
        if (act == null) {
            return Configuration.ORIENTATION_UNDEFINED;
        }
        try {
            Resources res = act.getResources();
            if (res != null && res.getConfiguration() != null) {
                return res.getConfiguration().orientation;
            }
        } catch (Throwable ignored) {
        }
        return Configuration.ORIENTATION_UNDEFINED;
    }

    @SuppressWarnings("deprecation")
    private static boolean queryWindowManagerBounds(Activity act, int[] outWh) {
        if (act == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                WindowManager wm = act.getWindowManager();
                if (wm != null) {
                    Rect bounds = wm.getMaximumWindowMetrics().getBounds();
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        outWh[0] = bounds.width();
                        outWh[1] = bounds.height();
                        return true;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to resolve maximum window metrics: " + t.getMessage());
            }
            return false;
        }

        try {
            WindowManager wm = act.getWindowManager();
            Display display = (wm != null) ? wm.getDefaultDisplay() : null;
            if (display != null) {
                Point realSize = new Point();
                display.getRealSize(realSize);
                if (realSize.x > 0 && realSize.y > 0) {
                    outWh[0] = realSize.x;
                    outWh[1] = realSize.y;
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to resolve display real size, falling back to decor/virtual bounds: " + t.getMessage());
        }
        return false;
    }

    private static void resolveDisplayBounds(Activity act, View fallbackDecor, Point outSize) {
        int displayId = getActivityDisplayId(act);
        int orientation = getActivityOrientation(act);
        int decorLeft = 0;
        int decorTop = 0;
        int decorWidth = 0;
        int decorHeight = 0;
        boolean decorMatchParent = false;
        if (fallbackDecor != null) {
            decorWidth = fallbackDecor.getWidth();
            decorHeight = fallbackDecor.getHeight();
            ViewGroup.LayoutParams lp = fallbackDecor.getLayoutParams();
            decorMatchParent = lp != null
                    && lp.width == ViewGroup.LayoutParams.MATCH_PARENT
                    && lp.height == ViewGroup.LayoutParams.MATCH_PARENT;
            if (decorMatchParent && decorWidth > 0 && decorHeight > 0) {
                int[] loc = new int[2];
                fallbackDecor.getLocationOnScreen(loc);
                decorLeft = loc[0];
                decorTop = loc[1];
            }
        }

        int[] resolved = new int[2];
        sDisplayBoundsResolver.resolve(
                displayId,
                orientation,
                decorLeft,
                decorTop,
                decorWidth,
                decorHeight,
                decorMatchParent,
                VirtualDisplayOverlayWindow.VIRTUAL_WIDTH,
                VirtualDisplayOverlayWindow.VIRTUAL_HEIGHT,
                outWh -> queryWindowManagerBounds(act, outWh),
                resolved);
        outSize.x = resolved[0];
        outSize.y = resolved[1];
    }

    private static View resolveTargetView(Activity act, View actDecor, int actionMasked,
            float screenX, float screenY) {
        if (actionMasked != MotionEvent.ACTION_DOWN) {
            View active = sActiveTargetView.get();
            if (active != null && active.isAttachedToWindow()
                    && active.getVisibility() == View.VISIBLE
                    && active.getWidth() > 0 && active.getHeight() > 0) {
                return active;
            }
        }
        List<WindowCandidate> candidates = collectWindowCandidates(act);
        View chosen = null;
        if (!candidates.isEmpty()) {
            WindowCandidate[] arr = candidates.toArray(new WindowCandidate[0]);
            int idx = selectTargetWindowIndex(arr, screenX, screenY);
            if (idx >= 0 && idx < arr.length) {
                chosen = arr[idx].view;
            }
        }
        if (chosen == null) {
            chosen = actDecor;
        }
        if (actionMasked == MotionEvent.ACTION_DOWN) {
            sActiveTargetView = new WeakReference<>(chosen);
        }
        return chosen;
    }

    private static void dispatchKeyToActivity(int keyCode, int keyAction) {
        Activity act = sTargetActivity.get();
        if (act == null || act.isFinishing() || act.isDestroyed()) {
            LaunchDiagnostics.recordThrottled("vd_key_drop",
                    "VDTouchProbe: key dispatch dropped - target "
                            + (act == null ? "null" : act.isFinishing() ? "finishing" : "destroyed")
                            + "; keyCode=" + keyCode,
                    10_000L);
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (keyAction == -1) {
            KeyEvent downEvent = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
            dispatchKeyEventToTarget(act, downEvent);
            sMainHandler.postDelayed(() -> {
                Activity currentAct = sTargetActivity.get();
                if (currentAct != null && !currentAct.isFinishing() && !currentAct.isDestroyed()) {
                    long upTime = SystemClock.uptimeMillis();
                    KeyEvent upEvent = new KeyEvent(now, upTime, KeyEvent.ACTION_UP, keyCode, 0);
                    dispatchKeyEventToTarget(currentAct, upEvent);
                }
            }, 30L);
        } else {
            KeyEvent event = new KeyEvent(now, now, keyAction, keyCode, 0);
            dispatchKeyEventToTarget(act, event);
        }
    }

    @SuppressWarnings("deprecation")
    private static void dispatchKeyEventToTarget(Activity act, KeyEvent event) {
        if (act == null) return;
        View active = sActiveTargetView.get();
        if (active != null && active.isAttachedToWindow() && active.getVisibility() == View.VISIBLE) {
            try {
                if (active.dispatchKeyEvent(event)) {
                    return;
                }
            } catch (Throwable t) {
                Log.w(TAG, "active view dispatchKeyEvent error: " + t.getMessage());
            }
        }
        List<WindowCandidate> candidates = collectWindowCandidates(act);
        // collectWindowCandidates() trả về thứ tự từ trên xuống dưới (index 0 là dialog trên cùng)
        for (int i = 0; i < candidates.size(); i++) {
            View cand = candidates.get(i).view;
            if (cand != null && cand != act.getWindow().peekDecorView()) {
                try {
                    if (cand.dispatchKeyEvent(event)) {
                        return;
                    }
                } catch (Throwable t) {
                    Log.d(TAG, "candidate dispatchKeyEvent skipped: " + t.getClass().getSimpleName());
                }
            }
        }
        if (act.getWindow() != null) {
            try {
                View decor = act.getWindow().peekDecorView();
                if (decor != null && decor.dispatchKeyEvent(event)) {
                    return;
                }
            } catch (Throwable t) {
                Log.w(TAG, "decor dispatchKeyEvent error: " + t.getMessage());
            }
        }
        try {
            if (act.dispatchKeyEvent(event)) {
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "activity dispatchKeyEvent error: " + t.getMessage());
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
            try {
                act.onBackPressed();
            } catch (Throwable t) {
                Log.w(TAG, "onBackPressed fallback error: " + t.getMessage());
            }
        }
    }

    static int selectTopmostMatchingWindowIndex(boolean[] matchTopToBottom) {
        if (matchTopToBottom == null) {
            return -1;
        }
        for (int i = 0; i < matchTopToBottom.length; i++) {
            if (matchTopToBottom[i]) {
                return i;
            }
        }
        return -1;
    }

    private static android.widget.EditText findFocusedEditText(Activity act) {
        List<WindowCandidate> candidates = collectWindowCandidates(act);
        // 1. Ưu tiên EditText đang giữ focus theo đúng thứ tự cửa sổ từ trên xuống dưới (index 0 trên cùng)
        for (int i = 0; i < candidates.size(); i++) {
            View root = candidates.get(i).view;
            if (root != null) {
                View focused = root.findFocus();
                if (focused instanceof android.widget.EditText) {
                    return (android.widget.EditText) focused;
                }
            }
        }
        View current = act.getCurrentFocus();
        if (current instanceof android.widget.EditText) {
            return (android.widget.EditText) current;
        }
        EditText lastFocused = sLastFocusedEditText.get();
        if (isEditableInputView(lastFocused)) {
            return lastFocused;
        }
        View active = sActiveTargetView.get();
        if (active instanceof android.widget.EditText) {
            return (android.widget.EditText) active;
        }
        return null;
    }

    private static android.widget.EditText findFallbackEditTextInWindows(Activity act) {
        List<WindowCandidate> candidates = collectWindowCandidates(act);
        // Fallback: quét tìm EditText đang hiển thị theo thứ tự từ trên xuống dưới (vd. Unity SoftInputDialog)
        for (int i = 0; i < candidates.size(); i++) {
            View root = candidates.get(i).view;
            android.widget.EditText found = findVisibleEditTextInTree(root);
            if (found != null) {
                return found;
            }
        }
        // Fallback cuối: EditText ẩn (INVISIBLE/offscreen) dùng làm cầu IME của Cocos/Unity
        for (int i = 0; i < candidates.size(); i++) {
            View root = candidates.get(i).view;
            android.widget.EditText found = findAnyEditTextInTree(root);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean applyDeltaToEditText(android.widget.EditText editText, int deleteBefore, String safeInsert) {
        if (editText == null) {
            return false;
        }
        try {
            android.text.Editable editable = editText.getText();
            if (editable != null) {
                int[] range = computeDeltaSelectionRange(
                        editable.length(),
                        editText.getSelectionStart(),
                        editText.getSelectionEnd(),
                        deleteBefore);
                editable.replace(range[0], range[1], safeInsert);
                int newCursor = Math.min(editable.length(), range[0] + safeInsert.length());
                if (newCursor >= 0) {
                    editText.setSelection(newCursor);
                }
                LaunchDiagnostics.recordThrottled(
                        "vd_touch_delta_applied",
                        "VDTouchBridge text delta applied: target=" + editText.getClass().getSimpleName()
                                + "; del=" + deleteBefore + "; len=" + safeInsert.length(),
                        2_000L);
                return true;
            }
        } catch (Throwable t) {
            Log.d(TAG, "Direct EditText delta failed, falling back: " + t.getClass().getSimpleName());
        }
        return false;
    }

    private static boolean applyDeltaViaInputConnection(View focusedView, int deleteBefore, String safeInsert) {
        if (focusedView == null || focusedView instanceof android.widget.EditText || !focusedView.isAttachedToWindow()) {
            return false;
        }
        try {
            android.view.inputmethod.EditorInfo outAttrs = new android.view.inputmethod.EditorInfo();
            android.view.inputmethod.InputConnection ic = focusedView.onCreateInputConnection(outAttrs);
            if (ic == null || (outAttrs.inputType == InputType.TYPE_NULL && !focusedView.onCheckIsTextEditor())) {
                return false;
            }
            if (deleteBefore > 0) {
                ic.deleteSurroundingText(deleteBefore, 0);
            }
            if (!safeInsert.isEmpty()) {
                ic.commitText(safeInsert, 1);
            }
            LaunchDiagnostics.recordThrottled(
                    "vd_touch_delta_ic",
                    "VDTouchBridge text delta applied via InputConnection: target="
                            + focusedView.getClass().getSimpleName()
                            + "; del=" + deleteBefore + "; len=" + safeInsert.length(),
                    2_000L);
            return true;
        } catch (Throwable t) {
            Log.d(TAG, "InputConnection delta skipped: " + t.getClass().getSimpleName());
            return false;
        }
    }

    private static android.widget.EditText findVisibleEditTextInTree(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof android.widget.EditText) {
            return (android.widget.EditText) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                android.widget.EditText found = findVisibleEditTextInTree(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static android.widget.EditText findAnyEditTextInTree(View view) {
        if (view == null) return null;
        if (view instanceof android.widget.EditText && view.isEnabled()) {
            return (android.widget.EditText) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                android.widget.EditText found = findAnyEditTextInTree(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /**
     * Tính khoảng {@code [delStart, replaceEnd]} hợp lệ để áp dụng delta (xóa {@code deleteBefore} ký tự
     * trước con trỏ rồi thay thế bằng chuỗi mới) lên văn bản độ dài {@code textLength}.
     */
    static int[] computeDeltaSelectionRange(int textLength, int selStart, int selEnd, int deleteBefore) {
        int safeLen = Math.max(0, textLength);
        int start;
        int end;
        if (selStart < 0 || selEnd < 0) {
            start = safeLen;
            end = safeLen;
        } else {
            start = Math.max(0, Math.min(Math.min(selStart, selEnd), safeLen));
            end = Math.max(start, Math.min(Math.max(selStart, selEnd), safeLen));
        }
        int delStart = Math.max(0, start - Math.max(0, deleteBefore));
        return new int[]{delStart, end};
    }

    private static void dispatchTextDeltaToActivity(int deleteBefore, String insertText) {
        String safeInsert = (insertText != null) ? insertText : "";
        if (deleteBefore <= 0 && safeInsert.isEmpty()) {
            return;
        }
        Activity act = sTargetActivity.get();
        if (act == null || act.isFinishing() || act.isDestroyed()) {
            return;
        }

        android.widget.EditText editText = findFocusedEditText(act);
        if (applyDeltaToEditText(editText, deleteBefore, safeInsert)) {
            return;
        }

        // Hỗ trợ trực tiếp view nhập liệu không phải EditText (vd. WebView HTML <input>)
        View strictFocused = findStrictFocusedView(null, act);
        if (applyDeltaViaInputConnection(strictFocused, deleteBefore, safeInsert)) {
            return;
        }

        // Fallback quét EditText hiển thị / ẩn trong cửa sổ trên cùng (Unity SoftInputDialog / Cocos)
        android.widget.EditText fallbackEdit = findFallbackEditTextInWindows(act);
        if (applyDeltaToEditText(fallbackEdit, deleteBefore, safeInsert)) {
            return;
        }

        LaunchDiagnostics.recordThrottled(
                "vd_touch_delta_key_fallback",
                "VDTouchBridge text delta using key/clipboard fallback: del="
                        + deleteBefore + "; len=" + safeInsert.length(),
                2_000L);

        // Fallback cho game tự vẽ ô nhập bằng OpenGL/native không dùng android.widget.EditText
        int delSteps = Math.min(deleteBefore, 64);
        for (int i = 0; i < delSteps; i++) {
            long now = SystemClock.uptimeMillis();
            dispatchKeyEventToTarget(act, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0));
            dispatchKeyEventToTarget(act, new KeyEvent(now, now + 5, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL, 0));
        }
        if (!safeInsert.isEmpty()) {
            boolean asciiOnly = true;
            for (int i = 0; i < safeInsert.length(); i++) {
                if (safeInsert.charAt(i) > 0x7F) {
                    asciiOnly = false;
                    break;
                }
            }
            if (asciiOnly) {
                try {
                    android.view.KeyCharacterMap kcm = android.view.KeyCharacterMap.load(
                            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD);
                    KeyEvent[] events = kcm.getEvents(safeInsert.toCharArray());
                    if (events != null) {
                        for (KeyEvent e : events) {
                            dispatchKeyEventToTarget(act, e);
                        }
                        return;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Delta KeyCharacterMap fallback error: " + t.getMessage());
                }
            }
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        act.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("ant_input", safeInsert));
                    long now = SystemClock.uptimeMillis();
                    dispatchKeyEventToTarget(act, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PASTE, 0));
                    dispatchKeyEventToTarget(act, new KeyEvent(now, now + 15, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_PASTE, 0));
                }
            } catch (Throwable t) {
                Log.w(TAG, "Delta clipboard paste fallback error: " + t.getMessage());
            }
        }
    }

    private static void dispatchSubmitToActivity() {
        Activity currentAct = sTargetActivity.get();
        if (currentAct == null || currentAct.isFinishing() || currentAct.isDestroyed()) {
            return;
        }
        android.widget.EditText targetEdit = findFocusedEditText(currentAct);
        if (targetEdit == null) {
            targetEdit = findFallbackEditTextInWindows(currentAct);
        }
        if (targetEdit != null && targetEdit.isAttachedToWindow()) {
            try {
                int imeAction = targetEdit.getImeOptions() & android.view.inputmethod.EditorInfo.IME_MASK_ACTION;
                if (imeAction == android.view.inputmethod.EditorInfo.IME_ACTION_NONE
                        || imeAction == android.view.inputmethod.EditorInfo.IME_ACTION_UNSPECIFIED) {
                    imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE;
                }
                targetEdit.onEditorAction(imeAction);
            } catch (Throwable t) {
                Log.d(TAG, "EditText onEditorAction skipped: " + t.getClass().getSimpleName());
            }
        }
        long enterNow = SystemClock.uptimeMillis();
        KeyEvent enterDown = new KeyEvent(enterNow, enterNow, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0);
        KeyEvent enterUp = new KeyEvent(enterNow, enterNow + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0);
        dispatchKeyEventToTarget(currentAct, enterDown);
        dispatchKeyEventToTarget(currentAct, enterUp);
    }

    private static void dispatchTextToActivity(String text, boolean sendEnter) {
        if (text == null || text.isEmpty()) return;
        Activity act = sTargetActivity.get();
        if (act == null || act.isFinishing() || act.isDestroyed()) return;

        // 1. Ưu tiên chèn trực tiếp 1 lần vào EditText đang focus (hỗ trợ chuẩn 100% UTF-8 tiếng Việt, không lặp chữ)
        boolean insertedDirectly = false;
        android.widget.EditText editText = findFocusedEditText(act);
        if (editText == null) {
            editText = findFallbackEditTextInWindows(act);
        }
        if (editText != null) {
            try {
                android.text.Editable editable = editText.getText();
                if (editable != null) {
                    int start = Math.max(0, editText.getSelectionStart());
                    int end = Math.max(0, editText.getSelectionEnd());
                    int min = Math.min(start, end);
                    int max = Math.max(start, end);
                    editable.replace(min, max, text);
                } else {
                    editText.append(text);
                }
                insertedDirectly = true;
            } catch (Throwable t) {
                Log.d(TAG, "Direct EditText insert failed, falling back: " + t.getClass().getSimpleName());
            }
        }

        // 1b. Hỗ trợ trực tiếp view nhập liệu không phải EditText (vd. WebView HTML <input>)
        if (!insertedDirectly) {
            View strictFocused = findStrictFocusedView(null, act);
            if (applyDeltaViaInputConnection(strictFocused, 0, text)) {
                insertedDirectly = true;
            }
        }

        // 2. Fallback chỉ khi game dùng surface custom (không có Android EditText)
        if (!insertedDirectly) {
            boolean pasted = false;
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        act.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("ant_input", text));
                    long now = SystemClock.uptimeMillis();
                    dispatchKeyEventToTarget(act, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PASTE, 0));
                    dispatchKeyEventToTarget(act, new KeyEvent(now, now + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_PASTE, 0));
                    pasted = true;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Clipboard paste fallback error: " + t.getMessage());
            }

            if (!pasted) {
                try {
                    android.view.KeyCharacterMap kcm = android.view.KeyCharacterMap.load(
                            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD);
                    KeyEvent[] events = kcm.getEvents(text.toCharArray());
                    if (events != null) {
                        for (KeyEvent e : events) {
                            dispatchKeyEventToTarget(act, e);
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "KeyCharacterMap fallback error: " + t.getMessage());
                }
            }
        }

        // 3. Gửi phím Enter / EditorAction DONE nếu có yêu cầu
        if (sendEnter) {
            final android.widget.EditText targetEdit = editText;
            sMainHandler.postDelayed(() -> {
                Activity currentAct = sTargetActivity.get();
                if (currentAct == null || currentAct.isFinishing() || currentAct.isDestroyed()) return;
                if (targetEdit != null && targetEdit.isAttachedToWindow()) {
                    try {
                        targetEdit.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                    } catch (Throwable t) {
                        Log.d(TAG, "EditText onEditorAction skipped: " + t.getClass().getSimpleName());
                    }
                }
                long enterNow = SystemClock.uptimeMillis();
                KeyEvent enterDown = new KeyEvent(enterNow, enterNow, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0);
                KeyEvent enterUp = new KeyEvent(enterNow, enterNow + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0);
                dispatchKeyEventToTarget(currentAct, enterDown);
                dispatchKeyEventToTarget(currentAct, enterUp);
            }, 80L);
        }
    }

    static boolean isWithinTapSlop(float downX, float downY, float upX, float upY, float maxSlopPx) {
        if (!Float.isFinite(downX) || !Float.isFinite(downY)
                || !Float.isFinite(upX) || !Float.isFinite(upY)
                || !Float.isFinite(maxSlopPx) || maxSlopPx < 0f) {
            return false;
        }
        float dx = upX - downX;
        float dy = upY - downY;
        return (dx * dx + dy * dy) <= (maxSlopPx * maxSlopPx);
    }

    static boolean shouldTriggerShowInputAfterTouchUp(
            boolean editableFocused,
            boolean focusChangedToTarget,
            boolean isTapWithinSlop,
            float upScreenX,
            float upScreenY,
            int targetLeft,
            int targetTop,
            int targetWidth,
            int targetHeight) {
        if (!editableFocused) {
            return false;
        }
        if (focusChangedToTarget) {
            return true;
        }
        if (!isTapWithinSlop || targetWidth <= 0 || targetHeight <= 0
                || !Float.isFinite(upScreenX) || !Float.isFinite(upScreenY)) {
            return false;
        }
        return upScreenX >= targetLeft && upScreenX < (targetLeft + targetWidth)
                && upScreenY >= targetTop && upScreenY < (targetTop + targetHeight);
    }

    private static View findStrictFocusedView(View target, Activity act) {
        if (target != null) {
            View focused = target.findFocus();
            if (focused != null) {
                return focused;
            }
        }
        if (act != null) {
            View current = act.getCurrentFocus();
            if (current != null) {
                return current;
            }
            List<WindowCandidate> candidates = collectWindowCandidates(act);
            for (int i = 0; i < candidates.size(); i++) {
                View root = candidates.get(i).view;
                if (root != null) {
                    View focused = root.findFocus();
                    if (focused != null) {
                        return focused;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isEditableInputView(View view) {
        if (!(view instanceof EditText)) {
            return false;
        }
        EditText et = (EditText) view;
        if (!et.isAttachedToWindow() || !et.isShown() || !et.isEnabled()) {
            return false;
        }
        if (et.getInputType() == InputType.TYPE_NULL) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && !et.getShowSoftInputOnFocus()) {
            return false;
        }
        return et.isFocusable() || et.isFocusableInTouchMode();
    }

    static boolean isTextEditorViewState(
            boolean isEditText,
            boolean attached,
            boolean shown,
            boolean enabled,
            boolean checkIsTextEditor) {
        return !isEditText && attached && shown && enabled && checkIsTextEditor;
    }

    private static boolean isNonEditTextEditorView(View view) {
        if (view == null) {
            return false;
        }
        return isTextEditorViewState(
                view instanceof EditText,
                view.isAttachedToWindow(),
                view.isShown(),
                view.isEnabled(),
                view.onCheckIsTextEditor());
    }

    private static boolean checkAndNotifyEditTextFocus(
            Activity act,
            View target,
            View focusedOnDown,
            View focusedBeforeUp,
            boolean tapWithinSlop,
            float upScreenX,
            float upScreenY) {
        View focusedAfter = findStrictFocusedView(target, act);
        if (!isEditableInputView(focusedAfter)) {
            return false;
        }
        sLastFocusedEditText = new WeakReference<>((EditText) focusedAfter);
        boolean focusChanged = (focusedAfter != focusedOnDown) || (focusedAfter != focusedBeforeUp);
        int[] etLoc = new int[2];
        focusedAfter.getLocationOnScreen(etLoc);
        if (shouldTriggerShowInputAfterTouchUp(
                true,
                focusChanged,
                tapWithinSlop,
                upScreenX,
                upScreenY,
                etLoc[0],
                etLoc[1],
                focusedAfter.getWidth(),
                focusedAfter.getHeight())) {
            IInputMethodManagerProxy.notifyShowInput();
            LaunchDiagnostics.recordThrottled(
                    "vd_touch_show_input",
                    "VDTouchBridge EditText focus triggered SHOW_INPUT: focusChanged="
                            + focusChanged + "; view=" + focusedAfter.getClass().getSimpleName(),
                    1000L);
            return true;
        }
        return false;
    }

    private static void dispatchToActivity(int actionMasked, int actionIndex, int count,
            int[] ids, float[] xNorms, float[] yNorms) {
        Activity act = sTargetActivity.get();
        if (act == null || act.isFinishing() || act.isDestroyed() || act.getWindow() == null) {
            LaunchDiagnostics.recordThrottled(
                    "vd_touch_probe_drop_target",
                    "VDTouchProbe: dispatch dropped - target activity "
                            + (act == null ? "null"
                                    : act.isFinishing() ? "finishing"
                                            : act.isDestroyed() ? "destroyed" : "window null")
                            + " (" + (act == null ? "none" : act.getClass().getName()) + ")",
                    5_000L);
            return;
        }
        View actDecor = act.getWindow().peekDecorView();
        if (actDecor == null) {
            actDecor = act.getWindow().getDecorView();
        }
        if (actDecor == null) {
            LaunchDiagnostics.recordThrottled(
                    "vd_touch_probe_drop_decor",
                    "VDTouchProbe: dispatch dropped - decor view null",
                    5_000L);
            return;
        }

        Point displaySize = new Point();
        resolveDisplayBounds(act, actDecor, displaySize);
        int displayW = displaySize.x;
        int displayH = displaySize.y;

        float refXNorm = (actionIndex >= 0 && actionIndex < count) ? xNorms[actionIndex] : xNorms[0];
        float refYNorm = (actionIndex >= 0 && actionIndex < count) ? yNorms[actionIndex] : yNorms[0];
        final float refScreenX = refXNorm * displayW;
        final float refScreenY = refYNorm * displayH;
        View target = resolveTargetView(act, actDecor, actionMasked, refScreenX, refScreenY);
        if (target == null) {
            return;
        }

        if (actionMasked == MotionEvent.ACTION_DOWN) {
            sFocusedViewOnDown = new WeakReference<>(findStrictFocusedView(target, act));
            sDownScreenX = refScreenX;
            sDownScreenY = refScreenY;
        }
        final View focusedBeforeUp = (actionMasked == MotionEvent.ACTION_UP)
                ? findStrictFocusedView(target, act)
                : null;

        int winW = target.getWidth();
        int winH = target.getHeight();
        int[] winLoc = new int[2];
        target.getLocationOnScreen(winLoc);
        boolean fullscreenWindow = (winLoc[0] == 0 && winLoc[1] == 0 && winW >= displayW && winH >= displayH);
        if (winW <= 0 || winH <= 0) {
            winW = displayW;
            winH = displayH;
            fullscreenWindow = true;
        }

        long now = SystemClock.uptimeMillis();
        if (actionMasked == MotionEvent.ACTION_DOWN || sServerDownTime <= 0L) {
            sServerDownTime = now;
        }
        long downTime = sServerDownTime;
        if (now < downTime) {
            now = downTime;
        }

        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = ids[i];
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;

            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = mapLocalCoord(xNorms[i], displayW, winLoc[0], winW, fullscreenWindow);
            coords[i].y = mapLocalCoord(yNorms[i], displayH, winLoc[1], winH, fullscreenWindow);
            coords[i].pressure = 1.0f;
            coords[i].size = 1.0f;
        }

        int action = actionMasked;
        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN || actionMasked == MotionEvent.ACTION_POINTER_UP) {
            action = actionMasked | (actionIndex << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        }

        MotionEvent ev = MotionEvent.obtain(
                downTime,
                now,
                action,
                count,
                props,
                coords,
                0,
                0,
                1.0f,
                1.0f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0);
        try {
            boolean handled = target.dispatchTouchEvent(ev);
            if (sLoggedFirstDispatch.compareAndSet(false, true)) {
                LaunchDiagnostics.record("VDTouchBridge first event dispatched: target="
                        + target.getClass().getSimpleName()
                        + "; handled=" + handled
                        + "; win=" + winLoc[0] + "," + winLoc[1] + " " + winW + "x" + winH);
            }
        } catch (Throwable t) {
            Log.w(TAG, "VDTouchBridge dispatchTouchEvent failed: " + t.getMessage());
        } finally {
            ev.recycle();
        }

        // Trên Android 14+, InputMethodManager.showSoftInput() bị hủy ngay tại client
        // (PHASE_CLIENT_VIEW_SERVED) khi chạm trực tiếp vào EditText trên VirtualDisplay.
        // Chủ động kích SHOW_INPUT nếu EditText hợp lệ vừa nhận focus hoặc vừa được chạm đúng vùng.
        if (actionMasked == MotionEvent.ACTION_UP) {
            final View focusedOnDown = sFocusedViewOnDown.get();
            final boolean tapWithinSlop = isWithinTapSlop(
                    sDownScreenX, sDownScreenY, refScreenX, refScreenY, EDIT_TEXT_TAP_SLOP_PX);
            boolean triggered = checkAndNotifyEditTextFocus(
                    act, target, focusedOnDown, focusedBeforeUp, tapWithinSlop, refScreenX, refScreenY);
            if (!triggered && tapWithinSlop) {
                final WeakReference<Activity> actRef = new WeakReference<>(act);
                final WeakReference<View> targetRef = new WeakReference<>(target);
                final WeakReference<View> downFocusRef = new WeakReference<>(focusedOnDown);
                sMainHandler.post(() -> {
                    Activity postAct = actRef.get();
                    if (postAct == null || postAct.isFinishing() || postAct.isDestroyed()) {
                        return;
                    }
                    View postFocused = findStrictFocusedView(targetRef.get(), postAct);
                    if (postFocused != downFocusRef.get() && isEditableInputView(postFocused)) {
                        sLastFocusedEditText = new WeakReference<>((EditText) postFocused);
                        IInputMethodManagerProxy.notifyShowInput();
                        LaunchDiagnostics.recordThrottled(
                                "vd_touch_show_input_post",
                                "VDTouchBridge deferred EditText focus triggered SHOW_INPUT: view="
                                        + postFocused.getClass().getSimpleName(),
                                1000L);
                    }
                });
                // WebView HTML <input> cập nhật trạng thái text editor bất đồng bộ từ tiến trình render (~50-150ms)
                sMainHandler.postDelayed(() -> {
                    Activity postAct = actRef.get();
                    if (postAct == null || postAct.isFinishing() || postAct.isDestroyed()) {
                        return;
                    }
                    View postFocused = findStrictFocusedView(targetRef.get(), postAct);
                    if (isNonEditTextEditorView(postFocused)) {
                        IInputMethodManagerProxy.notifyShowInput();
                        LaunchDiagnostics.recordThrottled(
                                "vd_touch_show_input_editor",
                                "VDTouchBridge deferred TextEditor focus triggered SHOW_INPUT: view="
                                        + postFocused.getClass().getSimpleName(),
                                1000L);
                    }
                }, 160L);
            }
        }

        if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
            sServerDownTime = 0L;
            sActiveTargetView.clear();
            sFocusedViewOnDown.clear();
            sDownScreenX = Float.NaN;
            sDownScreenY = Float.NaN;
        }
    }

    // ==================== CLIENT (TRONG TIẾN TRÌNH HIỂN THỊ :main)
    // ====================

    public static final class Client {

        /** Runs a send task unless the client is already shut
         * down: a send racing close() used to throw
         * RejectedExecutionException onto the caller's thread —
         * for Web Control that is the main thread, crashing the
         * whole app while a buyer is playing. A rejected packet
         * simply goes nowhere. */
        private void executeSend(Runnable task) {
            try {
                sendExecutor.execute(task);
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // Already closed.
            }
        }
        private static final java.util.concurrent.atomic.AtomicBoolean sClientFirstSendLogged =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        private final int regionId;
        private final ExecutorService sendExecutor =
                LaunchDiagnostics.newNamedDaemonExecutor("VDTouchClient-Send", true);
        private volatile LocalSocket socket;
        private volatile DataOutputStream out;
        private volatile String targetSocketName;
        private volatile String connectedSocketName;
        private volatile boolean closed = false;
        private volatile long lastConnectAttemptMs = 0L;
        private volatile long lastFailLogMs = 0L;

        public Client(int regionId) {
            this.regionId = regionId;
            String active = sActiveTargetSocketByRegion.get(regionId);
            this.targetSocketName = isValidRegionSocketName(regionId, active) ? active : socketName(regionId);
            sClientsByRegion.computeIfAbsent(regionId, unused -> new CopyOnWriteArrayList<>()).add(this);
        }

        public void switchTargetSocket(String newSocketName) {
            if (closed || !isValidRegionSocketName(regionId, newSocketName)) {
                return;
            }
            if (newSocketName.equals(targetSocketName) && newSocketName.equals(connectedSocketName) && isConnected()) {
                return;
            }
            targetSocketName = newSocketName;
            LaunchDiagnostics.record("VDTouchBridge switching target: region=" + regionId
                    + "; socket=" + newSocketName);
            executeSend(() -> {
                if (closed) {
                    return;
                }
                closeQuietly();
                ensureConnected(true);
            });
        }

        public boolean isClosed() {
            return closed;
        }

        public boolean isConnected() {
            return !closed && socket != null && out != null && socket.isConnected();
        }

        public void connectAsync() {
            if (closed || (isConnected() && targetSocketName.equals(connectedSocketName)))
                return;
            long now = SystemClock.uptimeMillis();
            if (now - lastConnectAttemptMs < 250L)
                return;
            lastConnectAttemptMs = now;

            executeSend(() -> ensureConnected(false));
        }

        private boolean ensureConnected() {
            return ensureConnected(false);
        }

        private boolean ensureConnected(boolean retryDesired) {
            if (closed)
                return false;
            String desired = targetSocketName;
            if (out != null && socket != null && socket.isConnected() && desired.equals(connectedSocketName)) {
                return true;
            }
            closeQuietly();
            String fallback = socketName(regionId);
            Throwable lastError = null;
            int desiredAttempts = (retryDesired && !desired.equals(fallback)) ? 3 : 1;
            for (int attempt = 0; attempt < desiredAttempts; attempt++) {
                if (closed) {
                    return false;
                }
                try {
                    LocalSocket s = new LocalSocket();
                    s.connect(new LocalSocketAddress(desired));
                    socket = s;
                    out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 1024));
                    connectedSocketName = desired;
                    LaunchDiagnostics.record("VDTouchBridge client connected: region=" + regionId
                            + "; socket=" + desired);
                    return true;
                } catch (Throwable t) {
                    lastError = t;
                    closeQuietly();
                    if (attempt + 1 < desiredAttempts) {
                        SystemClock.sleep(50L);
                    }
                }
            }
            if (!desired.equals(fallback)) {
                try {
                    LocalSocket s = new LocalSocket();
                    s.connect(new LocalSocketAddress(fallback));
                    socket = s;
                    out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 1024));
                    connectedSocketName = fallback;
                    LaunchDiagnostics.record("VDTouchBridge client connected: region=" + regionId
                            + "; socket=" + fallback);
                    return true;
                } catch (Throwable t) {
                    lastError = t;
                    closeQuietly();
                }
            }
            long now = SystemClock.uptimeMillis();
            if (now - lastFailLogMs >= 5000L) {
                lastFailLogMs = now;
                LaunchDiagnostics.record("VDTouchBridge client connect pending (region="
                        + regionId + "; target=" + desired + "): "
                        + (lastError != null ? lastError.getMessage() : "unknown"));
            }
            return false;
        }

        public boolean sendMotionEvent(MotionEvent event, int viewW, int viewH) {
            if (closed || event == null || viewW <= 0 || viewH <= 0)
                return false;

            int pointerCount = Math.min(MAX_POINTERS, event.getPointerCount());
            if (pointerCount <= 0)
                return false;

            int actionMasked = event.getActionMasked();
            int actionIndex = event.getActionIndex();
            if (actionIndex >= pointerCount) {
                actionIndex = 0;
            }

            final int[] ids = new int[pointerCount];
            final float[] xNorms = new float[pointerCount];
            final float[] yNorms = new float[pointerCount];
            for (int i = 0; i < pointerCount; i++) {
                ids[i] = event.getPointerId(i);
                xNorms[i] = Math.max(0f, Math.min(1f, event.getX(i) / (float) viewW));
                yNorms[i] = Math.max(0f, Math.min(1f, event.getY(i) / (float) viewH));
            }

            final int fIndex = actionIndex;
            executeSend(() -> {
                if (closed)
                    return;
                if (!ensureConnected())
                    return;
                try {
                    out.writeInt(MAGIC);
                    out.writeInt(actionMasked);
                    out.writeInt(fIndex);
                    out.writeInt(pointerCount);
                    for (int i = 0; i < pointerCount; i++) {
                        out.writeInt(ids[i]);
                        out.writeFloat(xNorms[i]);
                        out.writeFloat(yNorms[i]);
                    }
                    out.flush();
                    if (sClientFirstSendLogged.compareAndSet(false, true)) {
                        LaunchDiagnostics.record("VDTouchProbe: client sent first packet: region="
                                + regionId + "; socket=" + connectedSocketName);
                    }
                } catch (Throwable t) {
                    LaunchDiagnostics.recordThrottled(
                            "vd_touch_probe_send_fail_" + regionId,
                            "VDTouchProbe: client send failed: region=" + regionId
                                    + "; error=" + t.getClass().getSimpleName(),
                            5_000L);
                    closeQuietly();
                }
            });
            return true;
        }

        public boolean sendTap(float rx, float ry, long durationMs, Handler uiHandler, Runnable onComplete) {
            if (closed)
                return false;
            final float nx = Math.max(0f, Math.min(1f, rx));
            final float ny = Math.max(0f, Math.min(1f, ry));
            final long hold = Math.max(15L, Math.min(durationMs, 100L));

            sendSinglePacket(MotionEvent.ACTION_DOWN, nx, ny);
            uiHandler.postDelayed(() -> {
                if (!closed) {
                    sendSinglePacket(MotionEvent.ACTION_UP, nx, ny);
                }
                if (onComplete != null) {
                    onComplete.run();
                }
            }, hold);
            return true;
        }

        public void sendTouchDown(float rx, float ry) {
            sendNormalizedTouchEvent(MotionEvent.ACTION_DOWN, rx, ry);
        }

        public void sendTouchMove(float rx, float ry) {
            sendNormalizedTouchEvent(MotionEvent.ACTION_MOVE, rx, ry);
        }

        public void sendTouchUp(float rx, float ry) {
            sendNormalizedTouchEvent(MotionEvent.ACTION_UP, rx, ry);
        }

        public void sendTouchCancel(float rx, float ry) {
            sendNormalizedTouchEvent(MotionEvent.ACTION_CANCEL, rx, ry);
        }

        public void sendNormalizedTouchEvent(int actionMasked, float rx, float ry) {
            if (closed || !Float.isFinite(rx) || !Float.isFinite(ry)) {
                return;
            }
            float nx = Math.max(0f, Math.min(1f, rx));
            float ny = Math.max(0f, Math.min(1f, ry));
            sendSinglePacket(actionMasked, nx, ny);
        }

        public boolean sendKeyEvent(int keyCode) {
            return sendKeyEvent(keyCode, -1);
        }

        public boolean sendKeyEvent(int keyCode, int keyAction) {
            if (closed) {
                return false;
            }
            executeSend(() -> {
                if (closed)
                    return;
                if (!ensureConnected())
                    return;
                try {
                    out.writeInt(MAGIC);
                    out.writeInt(ACTION_INJECT_KEY);
                    out.writeInt(keyCode);
                    out.writeInt(keyAction);
                    out.flush();
                } catch (Throwable t) {
                    closeQuietly();
                }
            });
            return true;
        }

        public boolean sendText(String text, boolean sendEnter) {
            if (closed || text == null || text.isEmpty()) {
                if (sendEnter) {
                    return sendSubmit();
                }
                return false;
            }
            final byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            executeSend(() -> {
                if (closed || !ensureConnected()) {
                    return;
                }
                try {
                    out.writeInt(MAGIC);
                    out.writeInt(ACTION_INJECT_TEXT);
                    out.writeInt(sendEnter ? 1 : 0);
                    out.writeInt(0);
                    out.writeInt(bytes.length);
                    out.write(bytes);
                    out.flush();
                } catch (Throwable t) {
                    closeQuietly();
                }
            });
            return true;
        }

        public boolean sendTextDelta(int deleteBefore, String insertText) {
            if (closed) {
                return false;
            }
            final int safeDelete = Math.max(0, Math.min(deleteBefore, 4096));
            final byte[] bytes = (insertText != null && !insertText.isEmpty())
                    ? insertText.getBytes(java.nio.charset.StandardCharsets.UTF_8)
                    : new byte[0];
            if (safeDelete == 0 && bytes.length == 0) {
                return false;
            }
            executeSend(() -> {
                if (closed || !ensureConnected()) {
                    return;
                }
                try {
                    out.writeInt(MAGIC);
                    out.writeInt(ACTION_INJECT_TEXT_DELTA);
                    out.writeInt(safeDelete);
                    out.writeInt(0);
                    out.writeInt(bytes.length);
                    if (bytes.length > 0) {
                        out.write(bytes);
                    }
                    out.flush();
                } catch (Throwable t) {
                    closeQuietly();
                }
            });
            return true;
        }

        public boolean sendSubmit() {
            if (closed) {
                return false;
            }
            executeSend(() -> {
                if (closed || !ensureConnected()) {
                    return;
                }
                try {
                    out.writeInt(MAGIC);
                    out.writeInt(ACTION_INJECT_TEXT);
                    out.writeInt(1);
                    out.writeInt(0);
                    out.writeInt(0);
                    out.flush();
                } catch (Throwable t) {
                    closeQuietly();
                }
            });
            return true;
        }

        private void sendSinglePacket(int actionMasked, float rx, float ry) {
            executeSend(() -> {
                if (closed)
                    return;
                if (!ensureConnected())
                    return;
                try {
                    out.writeInt(MAGIC);
                    out.writeInt(actionMasked);
                    out.writeInt(0);
                    out.writeInt(1);
                    out.writeInt(0);
                    out.writeFloat(rx);
                    out.writeFloat(ry);
                    out.flush();
                } catch (Throwable t) {
                    closeQuietly();
                }
            });
        }

        private void closeQuietly() {
            LaunchDiagnostics.closeQuietly(out);
            LaunchDiagnostics.closeQuietly(socket);
            out = null;
            socket = null;
            connectedSocketName = null;
        }

        public void close() {
            closed = true;
            CopyOnWriteArrayList<Client> clients = sClientsByRegion.get(regionId);
            if (clients != null) {
                clients.remove(this);
            }
            executeSend(() -> {
                closeQuietly();
                sendExecutor.shutdown();
            });
        }
    }
}
