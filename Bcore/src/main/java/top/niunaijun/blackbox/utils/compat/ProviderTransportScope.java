package top.niunaijun.blackbox.utils.compat;

/** Explicit thread scope for a provider's Binder transport; no ART stack inspection. */
public final class ProviderTransportScope implements AutoCloseable {
    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();
    private final boolean previous;
    private boolean closed;
    private ProviderTransportScope() {
        previous = isActive();
        ACTIVE.set(true);
    }
    public static ProviderTransportScope enter() { return new ProviderTransportScope(); }
    public static boolean isActive() { return Boolean.TRUE.equals(ACTIVE.get()); }
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (previous) ACTIVE.set(true); else ACTIVE.remove();
    }
}
