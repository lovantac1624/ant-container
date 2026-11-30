package top.niunaijun.blackbox.core.system;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.Map;

/** Unexpected exits only; the caller supplies a monotonic elapsed clock. */
public final class ProcessCrashGuard {
    public static final long WINDOW_MS = 30_000, COOLDOWN_MS = 20_000;
    private static final int LIMIT = 4, MAX_KEYS = 256;
    private static final class State {
        final ArrayDeque<Long> failures = new ArrayDeque<>();
        long blockedUntil;
    }
    private final LinkedHashMap<String, State> states = new LinkedHashMap<>(16, .75f, true);
    private static String key(int region, String pkg, String process) {
        return region + "\u0000" + pkg + "\u0000" + process;
    }
    public synchronized long remaining(int region, String pkg, String process, long now) {
        State state = states.get(key(region, pkg, process));
        if (state == null) return 0;
        if (state.blockedUntil > now) return state.blockedUntil - now;
        if (state.blockedUntil != 0) states.remove(key(region, pkg, process));
        return 0;
    }
    public synchronized boolean failed(int region, String pkg, String process, long now) {
        String key = key(region, pkg, process);
        if (remaining(region, pkg, process, now) > 0) return false;
        State state = states.computeIfAbsent(key, unused -> new State());
        while (!state.failures.isEmpty() && now - state.failures.peekFirst() > WINDOW_MS) state.failures.removeFirst();
        state.failures.addLast(now);
        boolean tripped = state.failures.size() >= LIMIT;
        if (tripped) { state.blockedUntil = now + COOLDOWN_MS; state.failures.clear(); }
        while (states.size() > MAX_KEYS) states.remove(states.keySet().iterator().next());
        return tripped;
    }
    public synchronized void forgetPackage(int region, String pkg) {
        String suffix = "\u0000" + pkg + "\u0000";
        Iterator<String> keys = states.keySet().iterator();
        while (keys.hasNext()) {
            String key = keys.next();
            if ((region < 0 && key.contains(suffix)) || key.startsWith(region + suffix)) keys.remove();
        }
    }
}
