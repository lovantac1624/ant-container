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

    /** True while a backup/restore has all regions suspended. */
    public static boolean areRegionsSuspended() {
        return DataBackupManager.areRegionsSuspended();
    }
}
