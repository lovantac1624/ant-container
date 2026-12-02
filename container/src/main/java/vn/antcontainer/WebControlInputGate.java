package vn.antcontainer;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// Regions currently driven from the web. While a region is in
// this set, the phone-side inline keyboard must stay down: the
// web viewer injects text straight into the game, and the VD
// window's automatic keyboard popup — fired by the guest's own
// IME request whenever a text field is tapped — would cover the
// very game the buyer is playing. WebControlSession flips this
// with its input gate; ContainerApplication checks it before
// honouring a SHOW_INPUT broadcast.
public final class WebControlInputGate {
    private static final Set<Integer> WEB_DRIVEN = ConcurrentHashMap.newKeySet();

    private WebControlInputGate() {
    }

    public static void setWebDriven(int regionId, boolean driven) {
        if (driven) {
            WEB_DRIVEN.add(regionId);
        } else {
            WEB_DRIVEN.remove(regionId);
        }
    }

    public static boolean isWebDriven(int regionId) {
        return WEB_DRIVEN.contains(regionId);
    }
}
