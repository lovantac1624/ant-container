package top.niunaijun.blackbox.fake.delegate;

import android.view.PixelCopy;
import android.view.View;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppInstrumentationUnityFixTest {

    private static class FakeBaseUnityPlayer {
        int hideCalls = 0;

        @SuppressWarnings("unused")
        private void hidePreservedContent() {
            hideCalls++;
        }
    }

    private static final class FakeChildUnityPlayer extends FakeBaseUnityPlayer {
        int childHideCalls = 0;

        @SuppressWarnings("unused")
        public void hidePreservedContent() {
            childHideCalls++;
        }
    }

    private static final class FakeNoMethodPlayer {
    }

    private static final class FakePixelCopyOverlay extends View
            implements PixelCopy.OnPixelCopyFinishedListener {
        FakePixelCopyOverlay() {
            super(null);
        }

        @Override
        public void onPixelCopyFinished(int copyResult) {
        }
    }

    private static final class PlainView extends View {
        PlainView() {
            super(null);
        }
    }

    @Test
    public void invokeHidePreservedContentCallsPrivateMethodOnBaseClass() {
        FakeBaseUnityPlayer player = new FakeBaseUnityPlayer();
        assertTrue(AppInstrumentation.invokeHidePreservedContent(player));
        assertEquals(1, player.hideCalls);
    }

    @Test
    public void invokeHidePreservedContentWalksHierarchyToSuperclassImplementation() {
        FakeChildUnityPlayer player = new FakeChildUnityPlayer();
        assertTrue(AppInstrumentation.invokeHidePreservedContent(player));
        assertEquals("Should reach base class hidePreservedContent when walking hierarchy", 1, player.hideCalls);
        assertEquals(0, player.childHideCalls);
    }

    @Test
    public void invokeHidePreservedContentReturnsFalseWhenAbsentOrNull() {
        assertFalse(AppInstrumentation.invokeHidePreservedContent(null));
        assertFalse(AppInstrumentation.invokeHidePreservedContent(new FakeNoMethodPlayer()));
    }

    @Test
    public void pixelCopyOverlayClassMatcherDetectsListenerAndIgnoresNormalViews() {
        assertTrue(AppInstrumentation.isPixelCopyOverlayClass(FakePixelCopyOverlay.class));
        assertFalse(AppInstrumentation.isPixelCopyOverlayClass(PlainView.class));
        assertFalse(AppInstrumentation.isPixelCopyOverlayClass(Object.class));
        assertFalse(AppInstrumentation.isPixelCopyOverlayClass(null));
    }
}
