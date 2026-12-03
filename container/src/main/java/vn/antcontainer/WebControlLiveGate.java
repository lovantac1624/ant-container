package vn.antcontainer;

/**
 * Public bridge into the package-private {@link WebControlSessions} registry,
 * for code in sub-packages (e.g. {@code vn.antcontainer.automate}) that must
 * not start work on a region while a Web Control customer session is live on
 * it. Mirrors the established VirtualDisplayAutoMateAccess bridge pattern.
 */
public final class WebControlLiveGate {

    private WebControlLiveGate() {
    }

    /** True while a Web Control session on this region is not finished. */
    public static boolean isRegionLive(int regionId) {
        return regionId > 0 && WebControlSessions.isLive(regionId);
    }
}
