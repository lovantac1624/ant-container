package vn.antcontainer.virtualdisplay;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VirtualDisplayInlineInputBarTest {

    @Test
    public void computeTextDelta_handlesVietnameseTelexCompositionAndBackspace() {
        VirtualDisplayInlineInputBar.TextDelta d1 =
                VirtualDisplayInlineInputBar.computeTextDelta("tie", "tiê");
        assertEquals(1, d1.deleteBeforeCursor);
        assertEquals("ê", d1.insertText);

        VirtualDisplayInlineInputBar.TextDelta d2 =
                VirtualDisplayInlineInputBar.computeTextDelta("tiêng", "tiếng");
        assertEquals(3, d2.deleteBeforeCursor);
        assertEquals("ếng", d2.insertText);

        VirtualDisplayInlineInputBar.TextDelta d3 =
                VirtualDisplayInlineInputBar.computeTextDelta("tiếng", "tiến");
        assertEquals(1, d3.deleteBeforeCursor);
        assertEquals("", d3.insertText);

        VirtualDisplayInlineInputBar.TextDelta d4 =
                VirtualDisplayInlineInputBar.computeTextDelta("alo ", "alo chào bro");
        assertEquals(0, d4.deleteBeforeCursor);
        assertEquals("chào bro", d4.insertText);
    }

    @Test
    public void computeTextDelta_preservesEmojiSurrogatePairs() {
        // 😀 = \uD83D\uDE00, 😁 = \uD83D\uDE01 (chung high surrogate \uD83D)
        VirtualDisplayInlineInputBar.TextDelta delta =
                VirtualDisplayInlineInputBar.computeTextDelta("a\uD83D\uDE00", "a\uD83D\uDE01");
        assertEquals(2, delta.deleteBeforeCursor);
        assertEquals("\uD83D\uDE01", delta.insertText);
    }

    @Test
    public void computeWindowBoundsAboveIme_liftsSmallWindowAndShrinksTallWindow() {
        // Screen 2400px, Gboard 900px => available 1500px
        // Small window y=800, h=1000 (bottom 1800 > 1500) => lift to y=500, keep h=1000
        assertArrayEquals(
                new int[]{500, 1000},
                VirtualDisplayInlineInputBar.computeWindowBoundsAboveIme(800, 1000, 2400, 900, 480));

        // Already above Gboard (y=100, h=1000 => bottom 1100 <= 1500) => unchanged
        assertArrayEquals(
                new int[]{100, 1000},
                VirtualDisplayInlineInputBar.computeWindowBoundsAboveIme(100, 1000, 2400, 900, 480));

        // Tall window y=200, h=1900 (> available 1500) => lift to y=0, shrink to h=1500
        assertArrayEquals(
                new int[]{0, 1500},
                VirtualDisplayInlineInputBar.computeWindowBoundsAboveIme(200, 1900, 2400, 900, 480));

        // Tiny remaining space clamps to minVisibleHeight without collapsing
        int[] tiny = VirtualDisplayInlineInputBar.computeWindowBoundsAboveIme(200, 1200, 1000, 800, 480);
        assertEquals(0, tiny[0]);
        assertTrue(tiny[1] >= 480);
    }

    @Test
    public void shouldDismissOnImeTransition_onlyDismissesAfterImeWasActuallyVisible() {
        assertTrue(!VirtualDisplayInlineInputBar.shouldDismissOnImeTransition(true, false, false));
        assertTrue(!VirtualDisplayInlineInputBar.shouldDismissOnImeTransition(true, true, true));
        assertTrue(VirtualDisplayInlineInputBar.shouldDismissOnImeTransition(true, true, false));
        assertTrue(!VirtualDisplayInlineInputBar.shouldDismissOnImeTransition(false, true, false));
    }

    @Test
    public void shouldRetryImeBind_rebindsAfterFocusEvenWhenImeAlreadyVisible() {
        // Window focus not yet granted after async updateViewLayout -> wait, do not bind yet
        assertTrue(!VirtualDisplayInlineInputBar.shouldRetryImeBind(true, false, false, false));
        assertTrue(!VirtualDisplayInlineInputBar.shouldRetryImeBind(true, false, true, false));

        // Window focus granted, IME visible but InputMethodManager not yet active for proxyInput -> MUST rebind!
        assertTrue(VirtualDisplayInlineInputBar.shouldRetryImeBind(true, true, true, false));
        // Window focus granted, IME not yet visible -> MUST bind!
        assertTrue(VirtualDisplayInlineInputBar.shouldRetryImeBind(true, true, false, false));
        assertTrue(VirtualDisplayInlineInputBar.shouldRetryImeBind(true, true, false, true));

        // Already focused, IME visible and InputMethodManager active for proxyInput -> no redundant rebind
        assertTrue(!VirtualDisplayInlineInputBar.shouldRetryImeBind(true, true, true, true));
        // Inactive bar -> never bind
        assertTrue(!VirtualDisplayInlineInputBar.shouldRetryImeBind(false, true, false, false));
    }

    @Test
    public void shouldDismissOnWindowFocusLost_onlyDismissesAfterFocusWasGranted() {
        // Before async window focus arrives, losing/not having focus must NOT dismiss
        assertTrue(!VirtualDisplayInlineInputBar.shouldDismissOnWindowFocusLost(true, false, false));
        // While focused (including when tapping Gboard, which is FLAG_NOT_FOCUSABLE), keep open
        assertTrue(!VirtualDisplayInlineInputBar.shouldDismissOnWindowFocusLost(true, true, true));
        // After focus was granted, tapping another focusable app/launcher loses window focus -> dismiss
        assertTrue(VirtualDisplayInlineInputBar.shouldDismissOnWindowFocusLost(true, true, false));
        assertTrue(!VirtualDisplayInlineInputBar.shouldDismissOnWindowFocusLost(false, true, false));
    }
}
