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

public class RegionSwitchLogicTest {

    @Test
    public void resolveActiveRegion_fallsBackToFirstCreatedWhenIdleOrDeleted() {
        List<Integer> created = Arrays.asList(29, 30);
        assertEquals(29, FloatingBubbleManager.resolveActiveRegion(Collections.emptyMap(), -1, created));
        assertEquals(29, FloatingBubbleManager.resolveActiveRegion(Collections.emptyMap(), 1, created));
        assertEquals(30, FloatingBubbleManager.resolveActiveRegion(Collections.emptyMap(), 30, created));
    }

    @Test
    public void resolveActiveRegion_prefersVisibleRunningWindow() {
        Map<Integer, FloatingBubbleManager.WindowEntry> windows = new LinkedHashMap<>();
        windows.put(29, new FloatingBubbleManager.WindowEntry(29, -1, "pkg", "ACC 29", true));
        windows.put(30, new FloatingBubbleManager.WindowEntry(30, -1, "pkg", "ACC 30", false));

        assertEquals(30, FloatingBubbleManager.resolveActiveRegion(windows, -1, Arrays.asList(29, 30)));
        assertEquals(29, FloatingBubbleManager.resolveActiveRegion(windows, 29, Arrays.asList(29, 30)));
    }

    @Test
    public void resolveNextRegion_respectsBoundsAndOrder() {
        List<Integer> created = Arrays.asList(28, 29, 30);
        assertEquals(30, FloatingBubbleManager.resolveNextRegion(created, 28, false));
        assertEquals(29, FloatingBubbleManager.resolveNextRegion(created, 28, true));
        assertEquals(28, FloatingBubbleManager.resolveNextRegion(created, 29, false));
        assertEquals(30, FloatingBubbleManager.resolveNextRegion(created, 29, true));
        assertEquals(29, FloatingBubbleManager.resolveNextRegion(created, 30, false));
        assertEquals(28, FloatingBubbleManager.resolveNextRegion(created, 30, true));
    }

    @Test
    public void resolveSwitchWindowed_preservesVirtualDisplayFullscreenState() {
        // Fullscreen VD must stay fullscreen even though VD task bounds (720x1600) < phone screen (1080x2400)
        assertFalse(FloatingBubbleManager.resolveSwitchWindowed(true, true, 720, 1600, 1080, 2400));
        // Windowed VD stays windowed
        assertTrue(FloatingBubbleManager.resolveSwitchWindowed(true, false, 720, 1600, 1080, 2400));
        // Non-VD freeform mode compares task bounds vs screen bounds
        assertTrue(FloatingBubbleManager.resolveSwitchWindowed(false, false, 600, 1200, 1080, 2400));
        assertFalse(FloatingBubbleManager.resolveSwitchWindowed(false, false, 1080, 2400, 1080, 2400));
    }
}
