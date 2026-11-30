package top.niunaijun.blackbox.utils.compat;

/** Exception classes and code locations only; no messages, file paths, or Bundle contents. */
public final class SafeFailureTrace {
    private SafeFailureTrace() { }
    public static String format(Throwable error) {
        StringBuilder out = new StringBuilder();
        java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int causes = 0; error != null && causes < 4 && seen.add(error); causes++, error = error.getCause()) {
            out.append(causes == 0 ? "errorType=" : "causedBy=").append(error.getClass().getName()).append('\n');
            StackTraceElement[] frames = error.getStackTrace();
            for (int i = 0; i < Math.min(8, frames.length); i++) {
                out.append("at ").append(frames[i].getClassName()).append('.').append(frames[i].getMethodName())
                        .append(':').append(frames[i].getLineNumber()).append('\n');
            }
        }
        return out.toString();
    }
}
