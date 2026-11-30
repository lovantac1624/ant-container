package vn.antcontainer.virtualdisplay;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VirtualDisplayTouchBridgeTest {

    @Test
    public void isAuthorizedPeerUid_acceptsHostUidEvenWhenProcessUidSpoofed() {
        assertTrue(VirtualDisplayTouchBridge.isAuthorizedPeerUid(10110, 10110, 10030));
        assertTrue(VirtualDisplayTouchBridge.isAuthorizedPeerUid(10030, 10110, 10030));
        assertFalse(VirtualDisplayTouchBridge.isAuthorizedPeerUid(10999, 10110, 10030));
        assertFalse(VirtualDisplayTouchBridge.isAuthorizedPeerUid(-1, -1, -1));
    }

    @Test
    public void selectTargetWindowIndex_hitsTopmostDialogContainingPoint() {
        VirtualDisplayTouchBridge.WindowCandidate dialog =
                new VirtualDisplayTouchBridge.WindowCandidate(null, 100, 300, 520, 800, true);
        VirtualDisplayTouchBridge.WindowCandidate activity =
                new VirtualDisplayTouchBridge.WindowCandidate(null, 0, 0, 720, 1600, true);
        VirtualDisplayTouchBridge.WindowCandidate[] stack = { dialog, activity };

        assertEquals(0, VirtualDisplayTouchBridge.selectTargetWindowIndex(stack, 360f, 700f));
    }

    @Test
    public void selectTargetWindowIndex_routesOutsideTouchToModalTopDialog() {
        VirtualDisplayTouchBridge.WindowCandidate modalDialog =
                new VirtualDisplayTouchBridge.WindowCandidate(null, 100, 300, 520, 800, true);
        VirtualDisplayTouchBridge.WindowCandidate activity =
                new VirtualDisplayTouchBridge.WindowCandidate(null, 0, 0, 720, 1600, true);
        VirtualDisplayTouchBridge.WindowCandidate[] stack = { modalDialog, activity };

        assertEquals(0, VirtualDisplayTouchBridge.selectTargetWindowIndex(stack, 20f, 20f));
    }

    @Test
    public void selectTargetWindowIndex_passesThroughNonModalWindowBelow() {
        VirtualDisplayTouchBridge.WindowCandidate floatingBanner =
                new VirtualDisplayTouchBridge.WindowCandidate(null, 100, 50, 520, 100, false);
        VirtualDisplayTouchBridge.WindowCandidate activity =
                new VirtualDisplayTouchBridge.WindowCandidate(null, 0, 0, 720, 1600, true);
        VirtualDisplayTouchBridge.WindowCandidate[] stack = { floatingBanner, activity };

        assertEquals(0, VirtualDisplayTouchBridge.selectTargetWindowIndex(stack, 200f, 80f));
        assertEquals(1, VirtualDisplayTouchBridge.selectTargetWindowIndex(stack, 200f, 900f));
    }

    @Test
    public void mapLocalCoord_handlesFullscreenClampingAndDialogOffsets() {
        // Fullscreen window clamps right edge (norm=1.0) inside [0, width - 1]
        assertEquals(719f, VirtualDisplayTouchBridge.mapLocalCoord(1.0f, 720, 0, 720, true), 0.001f);
        assertEquals(0f, VirtualDisplayTouchBridge.mapLocalCoord(0.0f, 720, 0, 720, true), 0.001f);

        // Dialog window translates screen coords into dialog-local coords without clamping outside taps
        assertEquals(260f, VirtualDisplayTouchBridge.mapLocalCoord(0.5f, 720, 100, 520, false), 0.001f);
        assertEquals(-50f, VirtualDisplayTouchBridge.mapLocalCoord(50f / 720f, 720, 100, 520, false), 0.001f);
    }

    @Test
    public void computeDeltaSelectionRange_clampsAndHandlesNoSelection() {
        // Cursor at end of "tiêng" (len 5), delete 3 => replace [2, 5]
        int[] r1 = VirtualDisplayTouchBridge.computeDeltaSelectionRange(5, 5, 5, 3);
        assertEquals(2, r1[0]);
        assertEquals(5, r1[1]);

        // Unset selection (-1, -1) defaults to end of text
        int[] r2 = VirtualDisplayTouchBridge.computeDeltaSelectionRange(4, -1, -1, 1);
        assertEquals(3, r2[0]);
        assertEquals(4, r2[1]);

        // Delete past start clamps cleanly at 0
        int[] r3 = VirtualDisplayTouchBridge.computeDeltaSelectionRange(2, 2, 2, 10);
        assertEquals(0, r3[0]);
        assertEquals(2, r3[1]);

        // Active text selection [1, 4] with deleteBefore=0 replaces selection
        int[] r4 = VirtualDisplayTouchBridge.computeDeltaSelectionRange(6, 4, 1, 0);
        assertEquals(1, r4[0]);
        assertEquals(4, r4[1]);
    }

    @Test
    public void isWithinTapSlop_acceptsSmallTapAndRejectsDragOrNonFinite() {
        assertTrue(VirtualDisplayTouchBridge.isWithinTapSlop(100f, 200f, 115f, 210f, 40f));
        assertTrue(VirtualDisplayTouchBridge.isWithinTapSlop(100f, 200f, 140f, 200f, 40f));
        assertFalse(VirtualDisplayTouchBridge.isWithinTapSlop(100f, 200f, 150f, 200f, 40f));
        assertFalse(VirtualDisplayTouchBridge.isWithinTapSlop(Float.NaN, 200f, 100f, 200f, 40f));
        assertFalse(VirtualDisplayTouchBridge.isWithinTapSlop(100f, 200f, 100f, 200f, -1f));
    }

    @Test
    public void shouldTriggerShowInputAfterTouchUp_handlesFocusChangeRetapAndOutsideButton() {
        // Focus just moved into EditText -> trigger even if click originated on wrapper/icon
        assertTrue(VirtualDisplayTouchBridge.shouldTriggerShowInputAfterTouchUp(
                true, true, true, 50f, 50f, 100, 600, 500, 96));

        // Re-tap inside an already-focused EditText -> trigger (Android 14 repeat tap on et_account)
        assertTrue(VirtualDisplayTouchBridge.shouldTriggerShowInputAfterTouchUp(
                true, false, true, 250f, 640f, 100, 600, 500, 96));

        // Tap on a button outside an already-focused EditText -> do NOT pop up keyboard
        assertFalse(VirtualDisplayTouchBridge.shouldTriggerShowInputAfterTouchUp(
                true, false, true, 350f, 900f, 100, 600, 500, 96));

        // Drag ending over an already-focused EditText (exceeds tap slop) -> do NOT pop up keyboard
        assertFalse(VirtualDisplayTouchBridge.shouldTriggerShowInputAfterTouchUp(
                true, false, false, 250f, 640f, 100, 600, 500, 96));

        // Focused view is not an editable EditText -> never trigger
        assertFalse(VirtualDisplayTouchBridge.shouldTriggerShowInputAfterTouchUp(
                false, true, true, 250f, 640f, 100, 600, 500, 96));
    }

    @Test
    public void displayBoundsResolver_usesFullscreenDecorWithoutCallingWindowManager() {
        VirtualDisplayTouchBridge.DisplayBoundsResolver resolver =
                new VirtualDisplayTouchBridge.DisplayBoundsResolver();
        int[] calls = { 0 };
        VirtualDisplayTouchBridge.DisplayBoundsProvider provider = outWh -> {
            calls[0]++;
            outWh[0] = 1080;
            outWh[1] = 2400;
            return true;
        };

        int[] out = new int[2];
        resolver.resolve(4, 1, 0, 0, 720, 1600, true, 720, 1600, provider, out);
        assertEquals(720, out[0]);
        assertEquals(1600, out[1]);
        assertEquals(0, calls[0]);

        // A floating dialog activity opening afterward on the same VirtualDisplay reuses cached bounds
        resolver.resolve(4, 1, 100, 300, 520, 800, false, 720, 1600, provider, out);
        assertEquals(720, out[0]);
        assertEquals(1600, out[1]);
        assertEquals(0, calls[0]);

        // Fullscreen landscape rotation updates live bounds and cache immediately without IPC
        resolver.resolve(4, 2, 0, 0, 1600, 720, true, 720, 1600, provider, out);
        assertEquals(1600, out[0]);
        assertEquals(720, out[1]);
        assertEquals(0, calls[0]);
    }

    @Test
    public void displayBoundsResolver_cachesWindowManagerQueryPerDisplayAndOrientation() {
        VirtualDisplayTouchBridge.DisplayBoundsResolver resolver =
                new VirtualDisplayTouchBridge.DisplayBoundsResolver();
        int[] calls = { 0 };
        int[] providerW = { 720 };
        int[] providerH = { 1600 };
        VirtualDisplayTouchBridge.DisplayBoundsProvider provider = outWh -> {
            calls[0]++;
            outWh[0] = providerW[0];
            outWh[1] = providerH[0];
            return true;
        };

        int[] out = new int[2];
        // Cold non-fullscreen dialog queries WindowManager once
        resolver.resolve(4, 1, 100, 300, 520, 800, false, 720, 1600, provider, out);
        assertEquals(720, out[0]);
        assertEquals(1600, out[1]);
        assertEquals(1, calls[0]);

        // Repeated 60-120Hz touch frames on the same display & orientation hit cache (0 extra queries)
        for (int i = 0; i < 10; i++) {
            resolver.resolve(4, 1, 100, 300, 520, 800, false, 720, 1600, provider, out);
        }
        assertEquals(720, out[0]);
        assertEquals(1600, out[1]);
        assertEquals(1, calls[0]);

        // Orientation change invalidates cache and queries once for the new orientation
        providerW[0] = 1600;
        providerH[0] = 720;
        resolver.resolve(4, 2, 100, 80, 800, 520, false, 720, 1600, provider, out);
        assertEquals(1600, out[0]);
        assertEquals(720, out[1]);
        assertEquals(2, calls[0]);

        // Different displayId invalidates cache and queries once
        providerW[0] = 1080;
        providerH[0] = 1920;
        resolver.resolve(5, 2, 100, 80, 800, 520, false, 720, 1600, provider, out);
        assertEquals(1080, out[0]);
        assertEquals(1920, out[1]);
        assertEquals(3, calls[0]);
    }

    @Test
    public void displayBoundsResolver_fallsBackToDecorThenVirtualBoundsWhenProviderFails() {
        VirtualDisplayTouchBridge.DisplayBoundsResolver resolver =
                new VirtualDisplayTouchBridge.DisplayBoundsResolver();
        VirtualDisplayTouchBridge.DisplayBoundsProvider failing = outWh -> false;

        int[] out = new int[2];
        // Non-fullscreen decor with positive size used if provider fails
        resolver.resolve(4, 1, 100, 300, 520, 800, false, 720, 1600, failing, out);
        assertEquals(520, out[0]);
        assertEquals(800, out[1]);

        // Zero-size unlaid-out decor falls back to VIRTUAL_WIDTH x VIRTUAL_HEIGHT
        resolver.resolve(4, 1, 0, 0, 0, 0, false, 720, 1600, failing, out);
        assertEquals(720, out[0]);
        assertEquals(1600, out[1]);
    }

    @Test
    public void selectTopmostMatchingWindowIndex_prefersTopDialogOverBackgroundActivity() {
        // candidates[0] is topmost dialog (e.g. SDKLoginActivity), candidates[1] is background Unity Activity
        assertEquals(0, VirtualDisplayTouchBridge.selectTopmostMatchingWindowIndex(new boolean[]{ true, true }));
        assertEquals(1, VirtualDisplayTouchBridge.selectTopmostMatchingWindowIndex(new boolean[]{ false, true }));
        assertEquals(-1, VirtualDisplayTouchBridge.selectTopmostMatchingWindowIndex(new boolean[]{ false, false }));
        assertEquals(-1, VirtualDisplayTouchBridge.selectTopmostMatchingWindowIndex(null));
    }

    @Test
    public void multiProcessSocketValidationAcceptsRegionAndPidSocketsOnly() {
        assertEquals("ant_vd_touch_v1_32", VirtualDisplayTouchBridge.socketName(32));
        assertEquals("ant_vd_touch_v1_32_p32512", VirtualDisplayTouchBridge.processSocketName(32, 32512));

        assertTrue(VirtualDisplayTouchBridge.isValidRegionSocketName(32, "ant_vd_touch_v1_32"));
        assertTrue(VirtualDisplayTouchBridge.isValidRegionSocketName(32, "ant_vd_touch_v1_32_p32512"));
        assertFalse(VirtualDisplayTouchBridge.isValidRegionSocketName(32, "ant_vd_touch_v1_5_p32512"));
        assertFalse(VirtualDisplayTouchBridge.isValidRegionSocketName(32, "ant_vd_touch_v1_32_p"));
        assertFalse(VirtualDisplayTouchBridge.isValidRegionSocketName(32, "ant_vd_touch_v1_32_p12a"));
        assertFalse(VirtualDisplayTouchBridge.isValidRegionSocketName(32, "ant_vd_touch_v1_32/evil"));
        assertFalse(VirtualDisplayTouchBridge.isValidRegionSocketName(0, "ant_vd_touch_v1_0"));
        assertFalse(VirtualDisplayTouchBridge.isValidRegionSocketName(32, null));
    }

    @Test
    public void shouldClaimTouchTargetIgnoresTransientProxyActivities() {
        assertTrue(VirtualDisplayTouchBridge.shouldClaimTouchTarget(
                "com.games37.sdk.AtlasPluginDemoActivity"));
        assertTrue(VirtualDisplayTouchBridge.shouldClaimTouchTarget(
                "com.google.android.gms.auth.uiflows.addaccount.PreAddAccountActivity"));
        assertFalse(VirtualDisplayTouchBridge.shouldClaimTouchTarget(
                "top.niunaijun.blackbox.proxy.ProxyPendingActivity$P1"));
        assertFalse(VirtualDisplayTouchBridge.shouldClaimTouchTarget(
                "top.niunaijun.blackbox.proxy.ProxyActivity$P0"));
        assertFalse(VirtualDisplayTouchBridge.shouldClaimTouchTarget(null));
        assertFalse(VirtualDisplayTouchBridge.shouldClaimTouchTarget(""));
    }

    @Test
    public void textEditorViewStateAcceptsAttachedVisibleNonEditTextEditorOnly() {
        assertTrue(VirtualDisplayTouchBridge.isTextEditorViewState(false, true, true, true, true));
        assertFalse(VirtualDisplayTouchBridge.isTextEditorViewState(true, true, true, true, true));
        assertFalse(VirtualDisplayTouchBridge.isTextEditorViewState(false, true, true, true, false));
        assertFalse(VirtualDisplayTouchBridge.isTextEditorViewState(false, false, true, true, true));
        assertFalse(VirtualDisplayTouchBridge.isTextEditorViewState(false, true, false, true, true));
        assertFalse(VirtualDisplayTouchBridge.isTextEditorViewState(false, true, true, false, true));
    }
}
