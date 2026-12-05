package top.niunaijun.blackbox.core.system.am;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * In-flight dedupe for VirtualDisplay-routed guest launches.
 *
 * <p>A VD launch leaves the engine as a broadcast, is trampolined onto the display by the
 * host, and only completes when the guest reports the target activity created. If the
 * trampoline-delivered proxy stub is instantiated raw (its in-place conversion did not
 * run), {@code ProxyActivity.onCreate} falls back to re-dispatching the target intent.
 * That re-dispatch is sourceless — the stub was never registered — so without this guard
 * it takes the new-task VD route again and the broadcast/trampoline cycle repeats
 * forever at ADB round-trip speed, never creating the real activity.
 *
 * <p>This guard records one in-flight dispatch per (userId, target component, display).
 * While an entry is in flight, further dispatches for the same key are suppressed. An
 * entry clears when the target activity is created or destroyed (the launch settled),
 * or when the window expires, so a genuine relaunch after a failed or stuck attempt is
 * allowed again. The window mirrors the trampoline's own worst-case completion time
 * (ADB dispatch plus its claimed-launch wait) with margin, and matches the pending-stub
 * TTL order of magnitude.
 */
final class VirtualDisplayLaunchGuard {
    static final long DEFAULT_WINDOW_MS = 10_000L;

    private final ConcurrentHashMap<String, Long> mInFlight = new ConcurrentHashMap<>();
    private final long mWindowMs;
    private final LongSupplier mClockMs;

    VirtualDisplayLaunchGuard(long windowMs, LongSupplier clockMs) {
        if (windowMs <= 0L) {
            throw new IllegalArgumentException("windowMs must be positive");
        }
        if (clockMs == null) {
            throw new IllegalArgumentException("clockMs must not be null");
        }
        mWindowMs = windowMs;
        mClockMs = clockMs;
    }

    private static String key(int userId, String componentKey, int displayId) {
        return userId + "|" + componentKey + "|" + displayId;
    }

    private static String settlePrefix(int userId, String componentKey) {
        return userId + "|" + componentKey + "|";
    }

    /**
     * Marks a dispatch as in flight if none is currently in flight for the same key.
     *
     * @return {@code true} if the caller owns the dispatch and should proceed;
     *         {@code false} if an identical launch is already in flight and this
     *         dispatch must be suppressed.
     */
    boolean tryMarkInFlight(int userId, String componentKey, int displayId) {
        if (componentKey == null) {
            return true;
        }
        long nowMs = mClockMs.getAsLong();
        pruneExpired(nowMs);
        String key = key(userId, componentKey, displayId);
        Long existing = mInFlight.get(key);
        if (existing != null && !isExpired(existing, nowMs)) {
            return false;
        }
        mInFlight.put(key, nowMs);
        return true;
    }

    /**
     * Unconditionally (re)marks a dispatch as in flight, restarting its window. Used by
     * the direct redelivery path, which is itself a fresh dispatch of an already-routed
     * launch.
     */
    void markInFlight(int userId, String componentKey, int displayId) {
        if (componentKey == null) {
            return;
        }
        long nowMs = mClockMs.getAsLong();
        pruneExpired(nowMs);
        mInFlight.put(key(userId, componentKey, displayId), nowMs);
    }

    /**
     * Clears every in-flight entry for the (userId, component) pair, whatever display it
     * targeted: the launch chain settled because the activity was created (or ended), so
     * a later launch of the same activity is a genuine relaunch, not a re-entry.
     */
    void onActivitySettled(int userId, String componentKey) {
        if (componentKey == null) {
            return;
        }
        String prefix = settlePrefix(userId, componentKey);
        Iterator<String> it = mInFlight.keySet().iterator();
        while (it.hasNext()) {
            if (it.next().startsWith(prefix)) {
                it.remove();
            }
        }
    }

    boolean isInFlight(int userId, String componentKey, int displayId) {
        if (componentKey == null) {
            return false;
        }
        Long markedAtMs = mInFlight.get(key(userId, componentKey, displayId));
        return markedAtMs != null && !isExpired(markedAtMs, mClockMs.getAsLong());
    }

    int size() {
        return mInFlight.size();
    }

    private void pruneExpired(long nowMs) {
        Iterator<Map.Entry<String, Long>> it = mInFlight.entrySet().iterator();
        while (it.hasNext()) {
            Long markedAtMs = it.next().getValue();
            if (markedAtMs == null || isExpired(markedAtMs, nowMs)) {
                it.remove();
            }
        }
    }

    private boolean isExpired(long markedAtMs, long nowMs) {
        long ageMs = nowMs - markedAtMs;
        return ageMs < 0L || ageMs > mWindowMs;
    }
}
