package vn.antcontainer;

/**
 * Owner-build-only bridge to the package-private safety guards of the main
 * source set ({@link WebControlSessions} and {@link DataBackupManager} are
 * package-private in {@code vn.antcontainer}, so the auto code in
 * {@code vn.antcontainer.auto} cannot call them directly). This class lives
 * in the owner source set only — the customer build never contains it, and
 * it changes no behavior of the main source set.
 */
public final class AutoOwnerGate {

    private AutoOwnerGate() {}

    /** True while a Web Control session (a buyer) is live on the region. */
    public static boolean isRegionLive(int regionId) {
        return WebControlSessions.isLive(regionId);
    }

    /**
     * True while a customer is actually attached to the region's Web
     * Control session and able to send input. This — not mere session
     * existence — is the auto interlock: standing sessions are always
     * published on host machines, so gating on existence would block the
     * auto forever, while a region with a buyer attached must never be
     * touched.
     */
    public static boolean isCustomerConnected(int regionId) {
        WebControlSession session = WebControlSessions.get(regionId);
        return session != null && !session.finished && session.isControllerAttached();
    }

    /** True while a backup/restore has all regions suspended. */
    public static boolean areRegionsSuspended() {
        return DataBackupManager.areRegionsSuspended();
    }
}
