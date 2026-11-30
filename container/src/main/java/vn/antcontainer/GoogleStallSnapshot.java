package vn.antcontainer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Formats a zero-PII snapshot of active or blocked Java threads in a stalled Google process.
 *
 * <p>Emits ONLY thread names, {@link Thread.State}, and {@code className.methodName:lineNumber}
 * frames. Never inspects locals, arguments, messages, or intent extras.</p>
 */
public final class GoogleStallSnapshot {
    static final int MAX_THREADS = 16;
    static final int MAX_FRAMES_PER_THREAD = 14;

    private GoogleStallSnapshot() {
    }

    public static String format(Map<Thread, StackTraceElement[]> allStacks) {
        if (allStacks == null || allStacks.isEmpty()) {
            return "No active/blocked threads captured.";
        }
        List<Map.Entry<Thread, StackTraceElement[]>> entries = new ArrayList<>();
        for (Map.Entry<Thread, StackTraceElement[]> entry : allStacks.entrySet()) {
            Thread thread = entry.getKey();
            StackTraceElement[] stack = entry.getValue();
            if (thread == null || stack == null || stack.length == 0) {
                continue;
            }
            if (isIdleInfrastructureThread(thread.getName(), stack)) {
                continue;
            }
            entries.add(entry);
        }
        if (entries.isEmpty()) {
            return "All threads idle (no active/blocked Java stacks).";
        }
        entries.sort(Comparator.comparingInt((Map.Entry<Thread, StackTraceElement[]> e) -> priorityOf(e.getKey().getName(), e.getValue()))
                .thenComparing(e -> safeName(e.getKey().getName())));

        StringBuilder sb = new StringBuilder();
        int emitted = 0;
        for (Map.Entry<Thread, StackTraceElement[]> entry : entries) {
            if (emitted >= MAX_THREADS) {
                sb.append("... (").append(entries.size() - emitted).append(" more active threads omitted)");
                break;
            }
            Thread thread = entry.getKey();
            StackTraceElement[] stack = entry.getValue();
            if (emitted > 0) {
                sb.append('\n');
            }
            sb.append("thread=").append(safeName(thread.getName()))
                    .append(" state=").append(thread.getState())
                    .append(" frames=[");
            int frameLimit = Math.min(stack.length, MAX_FRAMES_PER_THREAD);
            for (int i = 0; i < frameLimit; i++) {
                if (i > 0) {
                    sb.append(" <- ");
                }
                StackTraceElement el = stack[i];
                sb.append(el.getClassName()).append('.').append(el.getMethodName());
                if (el.getLineNumber() > 0) {
                    sb.append(':').append(el.getLineNumber());
                }
            }
            sb.append(']');
            emitted++;
        }
        return sb.toString();
    }

    static boolean isIdleInfrastructureThread(String threadName, StackTraceElement[] stack) {
        String name = safeName(threadName);
        if (name.startsWith("Finalizer")
                || name.startsWith("ReferenceQueue")
                || name.startsWith("HeapTask")
                || name.startsWith("Signal Catcher")
                || name.startsWith("Profile Saver")
                || name.startsWith("Jit thread")
                || name.startsWith("RenderThread")
                || name.startsWith("hwuiTask")
                || name.startsWith("ant-bg-")) {
            return true;
        }
        StackTraceElement top = stack[0];
        String topClass = top.getClassName();
        String topMethod = top.getMethodName();
        if ("android.os.MessageQueue".equals(topClass) && "nativePollOnce".equals(topMethod)) {
            return true;
        }
        if ("java.lang.ref.ReferenceQueue".equals(topClass) && "remove".equals(topMethod)) {
            return true;
        }
        if ("park".equals(topMethod) && (topClass.endsWith(".Unsafe") || "java.util.concurrent.locks.LockSupport".equals(topClass))) {
            for (StackTraceElement el : stack) {
                String cls = el.getClassName();
                String method = el.getMethodName();
                if ("java.util.concurrent.ThreadPoolExecutor".equals(cls) && "getTask".equals(method)) {
                    return true;
                }
                if (cls.contains("ScheduledThreadPoolExecutor$DelayedWorkQueue") && "take".equals(method)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int priorityOf(String threadName, StackTraceElement[] stack) {
        String name = safeName(threadName);
        if ("main".equals(name)) {
            return 0;
        }
        for (StackTraceElement el : stack) {
            String cls = el.getClassName();
            if (cls.contains("PreAddAccount") || cls.contains("Checkin") || cls.contains("Frp")
                    || cls.contains("BinderProxy") || cls.contains("Socket") || cls.contains("Cronet")) {
                return 1;
            }
            if (cls.startsWith("com.google.android.gms.")) {
                return 2;
            }
        }
        return 3;
    }

    private static String safeName(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "unnamed";
        }
        String cleaned = raw.replace('\r', '_').replace('\n', '_').replace(' ', '_');
        return cleaned.length() > 48 ? cleaned.substring(0, 48) : cleaned;
    }
}
