package vn.antcontainer;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FloatingBubbleLifecycleTest {

    @Test
    public void bubbleWindowStateTracksAddAttachAndDetachAccurately() {
        assertFalse(FloatingBubbleManager.isBubbleInWindowManager(false, true, true, true));
        // Immediately after wm.addView() before first frame attach
        assertTrue(FloatingBubbleManager.isBubbleInWindowManager(true, false, false, true));
        // Attached to WindowManager (addPending cleared on onViewAttachedToWindow)
        assertTrue(FloatingBubbleManager.isBubbleInWindowManager(true, true, true, false));
        // Detached by OS/WindowManager (addPending cleared on onViewDetachedFromWindow)
        assertFalse(FloatingBubbleManager.isBubbleInWindowManager(true, false, false, false));
    }

    @Test
    public void overlayDialogContextHandlesNullSafely() {
        assertNull(OverlayDisplayContext.forDefaultDisplayDialog(null));
    }

    @Test
    public void shellVirtualDisplayPrefsDefaultsEnabledAndPersistsToggle() {
        InMemoryPrefsContext ctx = new InMemoryPrefsContext();
        assertTrue(vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.isEnabled(ctx));
        vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.setEnabled(ctx, false);
        assertFalse(vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.isEnabled(ctx));
        vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.setEnabled(ctx, true);
        assertTrue(vn.antcontainer.virtualdisplay.ShellVirtualDisplayPrefs.isEnabled(ctx));
    }
}
