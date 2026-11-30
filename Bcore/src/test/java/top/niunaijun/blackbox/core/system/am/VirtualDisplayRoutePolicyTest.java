package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VirtualDisplayRoutePolicyTest {

    @Test
    public void proxyPendingActivityForwardsInsideCallerTask() {
        // ProxyPendingActivity$P2 has no ActivityRecord in ActivityStack, passes live resultTo,
        // strips FLAG_ACTIVITY_NEW_TASK, and runs inside a bound guest process (:p2).
        assertTrue(VirtualDisplayRoutePolicy.shouldLaunchInCallerTask(false, true, false, true));

        // If sourceRecord exists, standard startActivityInSourceTask handles it.
        assertFalse(VirtualDisplayRoutePolicy.shouldLaunchInCallerTask(true, true, false, true));
        // If caller requested NEW_TASK or had no resultTo or no appThread, do not reuse caller task.
        assertFalse(VirtualDisplayRoutePolicy.shouldLaunchInCallerTask(false, true, true, true));
        assertFalse(VirtualDisplayRoutePolicy.shouldLaunchInCallerTask(false, false, false, true));
        assertFalse(VirtualDisplayRoutePolicy.shouldLaunchInCallerTask(false, true, false, false));
    }

    @Test
    public void resolveVirtualDisplayKeepsGuestNewTaskOnLiveVdAndResetsOnHostDisplay0Launch() {
        // Explicit VD launch from host
        assertEquals(44, VirtualDisplayRoutePolicy.resolveVirtualDisplayForNewTask(true, true, 44, -1, false));
        // Host direct non-VD launch resets to Display 0
        assertEquals(-1, VirtualDisplayRoutePolicy.resolveVirtualDisplayForNewTask(true, false, -1, 44, true));
        // Guest new-task launch inside live VD inherits display 44
        assertEquals(44, VirtualDisplayRoutePolicy.resolveVirtualDisplayForNewTask(false, false, -1, 44, true));
        // Guest new-task launch after VD has been destroyed falls back to Display 0
        assertEquals(-1, VirtualDisplayRoutePolicy.resolveVirtualDisplayForNewTask(false, false, -1, 44, false));
        assertEquals(-1, VirtualDisplayRoutePolicy.resolveVirtualDisplayForNewTask(false, false, -1, -1, false));
    }
}
