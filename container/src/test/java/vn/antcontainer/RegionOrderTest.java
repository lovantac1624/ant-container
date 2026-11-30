package vn.antcontainer;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RegionOrderTest {

    @Test
    public void parseAndSerialize_cleanInvalidDuplicatesAndRoundTrip() {
        assertEquals(Collections.emptyList(), RegionOrder.parse(null));
        assertEquals(Collections.emptyList(), RegionOrder.parse("   "));
        assertEquals(Arrays.asList(33, 2, 7),
                RegionOrder.parse(" 33, abc, -1, 0, 2, 33, , 7, 2 "));
        assertEquals("33,2,7", RegionOrder.serialize(Arrays.asList(33, 0, -4, 2, 33, 7, null)));
        assertEquals("", RegionOrder.serialize(Arrays.asList(0, -1, null)));
    }

    @Test
    public void applyOrder_respectsSavedOrderIgnoresDeletedAndAppendsNewAscending() {
        List<Integer> available = Arrays.asList(1, 3, 5, 10, 33);
        List<Integer> saved = Arrays.asList(33, 99, 5, 1);

        assertEquals(Arrays.asList(33, 5, 1, 3, 10),
                RegionOrder.applyOrder(available, saved));
        assertEquals(Arrays.asList(1, 3, 5, 10, 33),
                RegionOrder.applyOrder(available, Collections.emptyList()));
    }

    @Test
    public void reorderSubset_preservesOtherSectionSlotsWithoutLosingRegions() {
        List<Integer> full = Arrays.asList(1, 2, 3, 4, 5);
        assertEquals(Arrays.asList(5, 2, 1, 4, 3),
                RegionOrder.reorderSubset(full, Arrays.asList(5, 1, 3)));
        assertEquals(Arrays.asList(1, 4, 3, 2, 5),
                RegionOrder.reorderSubset(full, Arrays.asList(4, 2)));
        assertEquals(full, RegionOrder.reorderSubset(full, Collections.singletonList(3)));
        assertEquals(Arrays.asList(1, 4, 3, 2, 5),
                RegionOrder.reorderSubset(full, Arrays.asList(4, 999, 2, 4)));
    }

    @Test
    public void removeRegion_prunesDeletedId() {
        assertEquals(Arrays.asList(33, 1, 5),
                RegionOrder.removeRegion(Arrays.asList(33, 2, 1, 5), 2));
        assertEquals(Collections.emptyList(),
                RegionOrder.removeRegion(Collections.singletonList(2), 2));
    }

    @Test
    public void orderWindowEntries_followsSavedOrderAndAppendsUnlisted() {
        Map<Integer, FloatingBubbleManager.WindowEntry> windows = new LinkedHashMap<>();
        windows.put(1, new FloatingBubbleManager.WindowEntry(1, 10, "pkg", "ACC 1", false));
        windows.put(2, new FloatingBubbleManager.WindowEntry(2, 11, "pkg", "ACC 2", false));
        windows.put(33, new FloatingBubbleManager.WindowEntry(33, 12, "pkg", "ACC 33", false));

        List<FloatingBubbleManager.WindowEntry> ordered =
                RegionSessionCoordinator.orderWindowEntries(windows, Arrays.asList(33, 1));
        assertEquals(3, ordered.size());
        assertEquals(33, ordered.get(0).regionId);
        assertEquals(1, ordered.get(1).regionId);
        assertEquals(2, ordered.get(2).regionId);

        List<FloatingBubbleManager.WindowEntry> fallback =
                RegionSessionCoordinator.orderWindowEntries(windows, Collections.emptyList());
        assertEquals(Arrays.asList(1, 2, 33),
                Arrays.asList(fallback.get(0).regionId, fallback.get(1).regionId, fallback.get(2).regionId));
    }

    @Test
    public void regionGridLayout_computesEqualColumnCellWidth() {
        assertEquals(167, RegionGridLayout.computeCellWidth(340, 2, 6));
        assertEquals(108, RegionGridLayout.computeCellWidth(340, 3, 8));
        assertEquals(88, RegionGridLayout.computeCellWidth(367, 4, 5));
        assertEquals(1, RegionGridLayout.computeCellWidth(0, 2, 6));
        assertEquals(3, RegionGridLayout.computeUnopenedColumns(316));
        assertEquals(4, RegionGridLayout.computeUnopenedColumns(336));
        assertEquals(4, RegionGridLayout.computeUnopenedColumns(460));
    }

    @Test
    public void computeGridTargetIndex_handles2DShiftsHysteresisAndOddTrailingRow() {
        // Lưới 2 cột gồm 5 ô (hàng 0: [0, 1], hàng 1: [2, 3], hàng 2 lẻ: [4] + khoảng trống bên phải)
        // Mỗi ô rộng 160, cao 90, khoảng cách 8px
        float[] lefts =   {0f,   168f, 0f,   168f, 0f};
        float[] tops =    {0f,   0f,   98f,  98f,  196f};
        float[] widths =  {160f, 160f, 160f, 160f, 160f};
        float[] heights = {90f,  90f,  90f,  90f,  90f};

        // Ở trong ô hiện tại (0) -> giữ nguyên
        assertEquals(0, FloatingMenuDragReorderHelper.computeGridTargetIndex(80f, 45f, lefts, tops, widths, heights, 0));
        // Chạm nhẹ mép ô 1 trong vùng inset (168 + 10 < 168 + 16) -> chưa đảo để tránh rung
        assertEquals(0, FloatingMenuDragReorderHelper.computeGridTargetIndex(178f, 45f, lefts, tops, widths, heights, 0));
        // Kéo sang tâm ô 1 -> chuyển sang 1
        assertEquals(1, FloatingMenuDragReorderHelper.computeGridTargetIndex(248f, 45f, lefts, tops, widths, heights, 0));
        // Ngay sau khi sang 1 ở cùng tọa độ -> giữ nguyên 1 (không dao động ngược về 0)
        assertEquals(1, FloatingMenuDragReorderHelper.computeGridTargetIndex(248f, 45f, lefts, tops, widths, heights, 1));
        // Kéo chéo từ ô 0 xuống tâm ô 3 -> chuyển sang 3
        assertEquals(3, FloatingMenuDragReorderHelper.computeGridTargetIndex(248f, 143f, lefts, tops, widths, heights, 0));
        // Kéo từ ô 4 lên góc trên trái ô 0 -> chạm tận vị trí đầu tiên (0)
        assertEquals(0, FloatingMenuDragReorderHelper.computeGridTargetIndex(80f, 45f, lefts, tops, widths, heights, 4));
        // Kéo từ ô 1 thẳng xuống khoảng trống góc phải hàng lẻ cuối -> đưa về vị trí cuối (4)
        assertEquals(4, FloatingMenuDragReorderHelper.computeGridTargetIndex(248f, 241f, lefts, tops, widths, heights, 1));
    }

    @Test
    public void computeAutoScrollVelocity_rampsNearEdgesAndStopsInMiddle() {
        float viewport = 600f;
        float edge = 100f;
        float maxSpeed = 500f;

        assertEquals(0f, FloatingMenuDragReorderHelper.computeAutoScrollVelocity(300f, viewport, edge, maxSpeed), 0.001f);

        float slowUp = FloatingMenuDragReorderHelper.computeAutoScrollVelocity(80f, viewport, edge, maxSpeed);
        float fastUp = FloatingMenuDragReorderHelper.computeAutoScrollVelocity(5f, viewport, edge, maxSpeed);
        assertTrue(slowUp < 0f);
        assertTrue(fastUp < slowUp);
        assertEquals(-maxSpeed, FloatingMenuDragReorderHelper.computeAutoScrollVelocity(0f, viewport, edge, maxSpeed), 0.001f);

        float slowDown = FloatingMenuDragReorderHelper.computeAutoScrollVelocity(520f, viewport, edge, maxSpeed);
        float fastDown = FloatingMenuDragReorderHelper.computeAutoScrollVelocity(595f, viewport, edge, maxSpeed);
        assertTrue(slowDown > 0f);
        assertTrue(fastDown > slowDown);
        assertEquals(maxSpeed, FloatingMenuDragReorderHelper.computeAutoScrollVelocity(600f, viewport, edge, maxSpeed), 0.001f);

        assertEquals(0f, FloatingMenuDragReorderHelper.computeAutoScrollVelocity(10f, 0f, edge, maxSpeed), 0.001f);
    }

    @Test
    public void hasExceededDragThreshold_separatesStillHoldFromDrag() {
        assertFalse(FloatingMenuDragReorderHelper.hasExceededDragThreshold(0f, 0f, 24f));
        assertFalse(FloatingMenuDragReorderHelper.hasExceededDragThreshold(15f, 15f, 24f));
        assertTrue(FloatingMenuDragReorderHelper.hasExceededDragThreshold(24f, 0f, 24f));
        assertTrue(FloatingMenuDragReorderHelper.hasExceededDragThreshold(17f, 17f, 24f));
        assertFalse(FloatingMenuDragReorderHelper.hasExceededDragThreshold(0f, 0f, 0f));
        assertTrue(FloatingMenuDragReorderHelper.hasExceededDragThreshold(1f, 0f, 0f));
    }

    @Test
    public void floatingSettingsDialog_formatsWindowedAndFullscreenLabels() {
        assertTrue(FloatingSettingsDialog.formatWindowedModeSubtitle(true).contains("cửa sổ"));
        assertTrue(FloatingSettingsDialog.formatWindowedModeSubtitle(false).contains("toàn màn hình"));
        assertEquals("CHƯA MỞ (31) · Cửa sổ",
                FloatingSettingsDialog.formatUnopenedSectionHeader(31, true));
        assertEquals("CHƯA MỞ (31) · Toàn màn",
                FloatingSettingsDialog.formatUnopenedSectionHeader(31, false));
        assertEquals("CHƯA MỞ (0) · Toàn màn",
                FloatingSettingsDialog.formatUnopenedSectionHeader(0, false));
    }
}
