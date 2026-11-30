package top.niunaijun.blackbox.core.system.am;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Single-use, TTL-bounded cache for VirtualDisplay proxy-activity stub intents keyed by vpid.
 *
 * <p>Entries are consumed on read, expired after {@link #DEFAULT_TTL_MS}, and cleared whenever a
 * process slot starts, dies, or creates an activity so a recycled process slot can never replay an
 * earlier app's launch intent.
 */
public final class PendingStubIntentStore<T> {
    public static final long DEFAULT_TTL_MS = 15_000L;

    private static final class Entry<T> {
        final T value;
        final long savedAtMs;

        Entry(T value, long savedAtMs) {
            this.value = value;
            this.savedAtMs = savedAtMs;
        }
    }

    private final ConcurrentHashMap<Integer, Entry<T>> mEntries = new ConcurrentHashMap<>();
    private final long mTtlMs;
    private final LongSupplier mClockMs;

    public PendingStubIntentStore(long ttlMs, LongSupplier clockMs) {
        if (ttlMs <= 0L) {
            throw new IllegalArgumentException("ttlMs must be positive");
        }
        if (clockMs == null) {
            throw new IllegalArgumentException("clockMs must not be null");
        }
        mTtlMs = ttlMs;
        mClockMs = clockMs;
    }

    public void save(int vpid, T value) {
        if (vpid < 0 || value == null) {
            return;
        }
        long nowMs = mClockMs.getAsLong();
        pruneExpired(nowMs);
        mEntries.put(vpid, new Entry<>(value, nowMs));
    }

    public T consume(int vpid) {
        if (vpid < 0) {
            return null;
        }
        Entry<T> entry = mEntries.remove(vpid);
        if (entry == null) {
            return null;
        }
        long nowMs = mClockMs.getAsLong();
        if (isExpired(entry, nowMs)) {
            return null;
        }
        return entry.value;
    }

    public void clear(int vpid) {
        if (vpid >= 0) {
            mEntries.remove(vpid);
        }
    }

    public void clearAll() {
        mEntries.clear();
    }

    public int size() {
        return mEntries.size();
    }

    private void pruneExpired(long nowMs) {
        Iterator<Map.Entry<Integer, Entry<T>>> it = mEntries.entrySet().iterator();
        while (it.hasNext()) {
            Entry<T> entry = it.next().getValue();
            if (entry == null || isExpired(entry, nowMs)) {
                it.remove();
            }
        }
    }

    private boolean isExpired(Entry<T> entry, long nowMs) {
        long ageMs = nowMs - entry.savedAtMs;
        return ageMs < 0L || ageMs > mTtlMs;
    }
}
