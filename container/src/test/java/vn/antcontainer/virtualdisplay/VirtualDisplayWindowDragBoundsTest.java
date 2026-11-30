package vn.antcontainer.virtualdisplay;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VirtualDisplayWindowDragBoundsTest {

    @Test
    public void tallPortraitWindowCanDragAcrossEntireScreenHeightAndEdges() {
        // 1080x2400 @ 3.0 density, large 9:20 window (960x2240) with 102px header
        int screenW = 1080;
        int screenH = 2400;
        int winW = 960;
        int winH = 2240;
        int headerH = 102;
        float density = 3.0f;

        // Previously maxY was clamped to 0 when winH > dm.heightPixels (~2140).
        // Now window can drag all the way down while keeping header grabbable.
        int[] bottomDrag = VirtualDisplayWindowState.clampDragPosition(
                0, 2000, screenW, screenH, winW, winH, headerH, density);
        assertEquals(2000, bottomDrag[1]);

        int[] wayPastBottom = VirtualDisplayWindowState.clampDragPosition(
                0, 5000, screenW, screenH, winW, winH, headerH, density);
        assertEquals(screenH - Math.round(44f * density), wayPastBottom[1]);

        // Can drag all the way to top edge (y = 0)
        int[] topDrag = VirtualDisplayWindowState.clampDragPosition(
                0, -500, screenW, screenH, winW, winH, headerH, density);
        assertEquals(0, topDrag[1]);

        // Can drag left/right past edges while keeping 72dp of title bar visible
        int minVisibleW = Math.round(72f * density);
        int[] farLeft = VirtualDisplayWindowState.clampDragPosition(
                -2000, 100, screenW, screenH, winW, winH, headerH, density);
        assertEquals(-(winW - minVisibleW), farLeft[0]);
        assertTrue(farLeft[0] + winW >= minVisibleW);

        int[] farRight = VirtualDisplayWindowState.clampDragPosition(
                2000, 100, screenW, screenH, winW, winH, headerH, density);
        assertEquals(screenW - minVisibleW, farRight[0]);
        assertTrue(screenW - farRight[0] >= minVisibleW);
    }

    @Test
    public void landscapeScreenAllowsDraggingAcrossFullWideDisplay() {
        int screenW = 2400;
        int screenH = 1080;
        int winW = 840;
        int winH = 1968;
        int headerH = 102;
        float density = 3.0f;

        // Drag to right half of landscape screen (x = 1800)
        int[] rightHalf = VirtualDisplayWindowState.clampDragPosition(
                1800, 700, screenW, screenH, winW, winH, headerH, density);
        assertEquals(1800, rightHalf[0]);
        assertEquals(700, rightHalf[1]);
    }
}
