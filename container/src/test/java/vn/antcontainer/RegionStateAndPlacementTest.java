package vn.antcontainer;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RegionStateAndPlacementTest {

    @Test
    public void windowPlacementFitClampsAndShrinksToScreen() {
        assertArrayEquals(new int[]{100, 200, 400, 800},
                WindowPlacementGeometry.fit(100, 200, 400, 800, 1080, 2400));

        assertArrayEquals(new int[]{0, 0, 400, 800},
                WindowPlacementGeometry.fit(-50, -30, 400, 800, 1080, 2400));

        assertArrayEquals(new int[]{680, 1600, 400, 800},
                WindowPlacementGeometry.fit(900, 2000, 400, 800, 1080, 2400));

        assertArrayEquals(new int[]{0, 0, 1080, 2400},
                WindowPlacementGeometry.fit(50, 50, 1500, 3000, 1080, 2400));

        assertNull(WindowPlacementGeometry.fit(0, 0, 0, 500, 1080, 2400));
        assertNull(WindowPlacementGeometry.fit(0, 0, 400, -1, 1080, 2400));
        assertNull(WindowPlacementGeometry.fit(0, 0, 400, 500, 0, 2400));
    }

    @Test
    public void regionWindowStateTracksOpenCloseAndRetiredTasks() {
        RegionWindowState state = new RegionWindowState();
        long start = 1_000L;

        state.beginOpen(1, start);
        long rev = state.revision(1);
        assertFalse(state.canRemove(1, rev, start + 9_999L));
        assertTrue(state.canRemove(1, rev, start + 10_000L));
        assertTrue(state.accept(1, 50));

        state.registered(1, 50);
        assertFalse(state.canRemove(1, rev, start + 20_000L));
        assertTrue(state.canRemove(1, state.revision(1), start + 20_000L));

        state.close(1, 50);
        assertFalse(state.accept(1, 50));
        assertFalse(state.accept(1, 51));

        state.cancelClose(1, 50);
        assertTrue(state.accept(1, 50));

        // Opening again clears closed flag while retired old task remains rejected
        state.close(1, 77);
        state.beginOpen(1, start + 30_000L);
        assertFalse(state.accept(1, 77));
        assertTrue(state.accept(1, 88));
    }

    @Test
    public void menuGestureStateConsumesDismissedTapOnce() {
        MenuGestureState gestures = new MenuGestureState();
        gestures.outsideDismissed(12345L);

        assertFalse(gestures.consumeDismissedTap(99999L));

        gestures.outsideDismissed(12345L);
        assertTrue(gestures.consumeDismissedTap(12345L));
        assertFalse(gestures.consumeDismissedTap(12345L));
    }
}
