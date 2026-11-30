package vn.antcontainer;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RegionMemoryOptimizerTest {

    @Test
    public void computeTargetFps_capsOnlyWhenHiddenAndXepGachIdle() {
        // Cửa sổ đang hiện & màn sáng -> luôn Full FPS (0)
        assertEquals(0, RegionMemoryOptimizer.computeTargetFps(true, false, false, 6));
        // Cửa sổ thu nhỏ & Xếp Gạch không chạy -> bóp theo cấu hình (6 FPS)
        assertEquals(6, RegionMemoryOptimizer.computeTargetFps(true, true, false, 6));
        // Tắt màn hình & Xếp Gạch không chạy -> bóp theo cấu hình
        assertEquals(8, RegionMemoryOptimizer.computeTargetFps(false, false, false, 8));
        // Xếp Gạch đang chạy -> LUÔN giữ Full FPS kể cả khi thu nhỏ hoặc tắt màn hình
        assertEquals(0, RegionMemoryOptimizer.computeTargetFps(false, true, true, 6));
        assertEquals(0, RegionMemoryOptimizer.computeTargetFps(true, true, true, 6));
        // Tính năng tắt (0) -> luôn Full FPS
        assertEquals(0, RegionMemoryOptimizer.computeTargetFps(false, true, false, 0));
    }

    @Test
    public void shouldReapGms_respectsGracePeriodActiveGoogleUiAndCooldown() {
        long t0 = 100_000L;
        long grace = RegionMemoryOptimizer.GMS_IDLE_GRACE_MS;
        long cooldown = RegionMemoryOptimizer.GMS_REAP_COOLDOWN_MS;

        // Tắt tính năng hoặc vùng không chạy -> không dọn
        assertFalse(RegionMemoryOptimizer.shouldReapGms(false, true, 0, t0 + grace + 1, t0, 0L, 0L));
        assertFalse(RegionMemoryOptimizer.shouldReapGms(true, false, 0, t0 + grace + 1, t0, 0L, 0L));
        // Đang mở Google Sign-In -> tuyệt đối không dọn
        assertFalse(RegionMemoryOptimizer.shouldReapGms(true, true, 1, t0 + grace + 10_000L, t0, 0L, 0L));
        // Chưa đủ thời gian chờ an toàn từ khi vào game -> chưa dọn
        assertFalse(RegionMemoryOptimizer.shouldReapGms(true, true, 0, t0 + grace - 1, t0, 0L, 0L));
        // Đủ thời gian chờ sau vào game & không có Google UI -> dọn được
        assertTrue(RegionMemoryOptimizer.shouldReapGms(true, true, 0, t0 + grace, t0, 0L, 0L));
        // Vừa đóng Google UI chưa đủ thời gian chờ -> chưa dọn
        assertFalse(RegionMemoryOptimizer.shouldReapGms(true, true, 0, t0 + grace + 5_000L, t0, t0 + grace, 0L));
        // Đủ thời gian chờ sau khi đóng Google UI -> dọn được
        assertTrue(RegionMemoryOptimizer.shouldReapGms(true, true, 0, t0 + grace * 2, t0, t0 + grace, 0L));
        // Đang trong cooldown 45s sau lần dọn trước -> chưa dọn lại
        long lastReap = t0 + grace;
        assertFalse(RegionMemoryOptimizer.shouldReapGms(true, true, 0, lastReap + cooldown - 1, t0, 0L, lastReap));
        assertTrue(RegionMemoryOptimizer.shouldReapGms(true, true, 0, lastReap + cooldown, t0, 0L, lastReap));
    }

    @Test
    public void pickRotationVictim_prefersOldestMinimizedNonXepGachWindow() {
        List<Integer> running = Arrays.asList(1, 2, 3);
        Map<Integer, Long> focusSeq = new HashMap<>();
        focusSeq.put(1, 10L); // cũ nhất nhưng đang chạy Xếp Gạch
        focusSeq.put(2, 20L); // thu nhỏ, không chạy Xếp Gạch -> ưu tiên đóng nhất
        focusSeq.put(3, 30L); // đang hiện, mới nhất

        Set<Integer> minimized = new HashSet<>(Arrays.asList(1, 2));
        Set<Integer> xepGach = new HashSet<>(Collections.singletonList(1));

        // Chưa đạt giới hạn (limit=4, running=3) -> không đóng ai
        assertEquals(-1, RegionMemoryOptimizer.pickRotationVictim(running, focusSeq, minimized, xepGach, 4, 4));
        // Mở lại vùng đã chạy (region=2) -> không đóng ai
        assertEquals(-1, RegionMemoryOptimizer.pickRotationVictim(running, focusSeq, minimized, xepGach, 2, 3));
        // Đạt giới hạn (limit=3) -> chọn vùng 2 (thu nhỏ & không Xếp Gạch), bảo vệ vùng 1 đang Xếp Gạch
        assertEquals(2, RegionMemoryOptimizer.pickRotationVictim(running, focusSeq, minimized, xepGach, 4, 3));
        // Nếu không ai thu nhỏ -> chọn vùng 3 (không Xếp Gạch) thay vì vùng 1 (đang Xếp Gạch)
        assertEquals(3, RegionMemoryOptimizer.pickRotationVictim(
                Arrays.asList(1, 3), focusSeq, Collections.emptySet(), xepGach, 4, 2));
    }

    @Test
    public void parseProcMeminfo_extractsRamAndZramSummary() {
        String sampleWithSwap = ""
                + "MemTotal:        8388608 kB\n"
                + "MemFree:         1048576 kB\n"
                + "MemAvailable:    3145728 kB\n"
                + "SwapTotal:       4194304 kB\n"
                + "SwapFree:        2097152 kB\n";
        RegionMemoryOptimizer.DeviceMemoryInfo info = RegionMemoryOptimizer.parseProcMeminfo(sampleWithSwap);
        assertEquals(8388608L, info.memTotalKb);
        assertEquals(3145728L, info.memAvailableKb);
        assertEquals(4194304L, info.swapTotalKb);
        assertEquals(2097152L, info.swapFreeKb);
        assertTrue(info.hasZramOrSwap());
        String summary = RegionMemoryOptimizer.formatMemorySummary(info);
        assertTrue(summary.contains("3.0 / 8.0 GB"));
        assertTrue(summary.contains("2.0 / 4.0 GB"));

        String sampleNoSwap = ""
                + "MemTotal:        4194304 kB\n"
                + "MemFree:          524288 kB\n"
                + "Buffers:          262144 kB\n"
                + "Cached:           262144 kB\n"
                + "SwapTotal:             0 kB\n"
                + "SwapFree:              0 kB\n";
        RegionMemoryOptimizer.DeviceMemoryInfo noSwap = RegionMemoryOptimizer.parseProcMeminfo(sampleNoSwap);
        assertEquals(1048576L, noSwap.memAvailableKb);
        assertFalse(noSwap.hasZramOrSwap());
        assertTrue(RegionMemoryOptimizer.formatMemorySummary(noSwap).contains("Chưa bật"));
    }

    @Test
    public void presetCycling_coversAllFpsAndRotationOptions() {
        assertEquals(8, RegionMemoryOptimizer.nextBackgroundFpsPreset(6));
        assertEquals(12, RegionMemoryOptimizer.nextBackgroundFpsPreset(8));
        assertEquals(0, RegionMemoryOptimizer.nextBackgroundFpsPreset(12));
        assertEquals(6, RegionMemoryOptimizer.nextBackgroundFpsPreset(0));
        assertTrue(RegionMemoryOptimizer.formatBackgroundFpsLabel(0).contains("Tắt"));
        assertEquals("6 FPS khi ẩn", RegionMemoryOptimizer.formatBackgroundFpsLabel(6));

        assertEquals(2, RegionMemoryOptimizer.nextMaxConcurrentPreset(0));
        assertEquals(3, RegionMemoryOptimizer.nextMaxConcurrentPreset(2));
        assertEquals(4, RegionMemoryOptimizer.nextMaxConcurrentPreset(3));
        assertEquals(6, RegionMemoryOptimizer.nextMaxConcurrentPreset(4));
        assertEquals(0, RegionMemoryOptimizer.nextMaxConcurrentPreset(6));
        assertEquals("Không giới hạn", RegionMemoryOptimizer.formatMaxConcurrentLabel(0));
        assertEquals("Tối đa 3 cửa sổ", RegionMemoryOptimizer.formatMaxConcurrentLabel(3));
    }

    @Test
    public void policyDispatchAndGuestFilter_deduplicatesFpsAndSkipsAuxiliaryPushProcess() {
        // Không gửi broadcast lặp lại khi FPS không đổi và không yêu cầu trim
        assertFalse(RegionMemoryOptimizer.shouldDispatchPolicy(0, 0, 0));
        assertFalse(RegionMemoryOptimizer.shouldDispatchPolicy(6, 6, 0));
        // Gửi khi FPS thay đổi hoặc có yêu cầu onTrimMemory
        assertTrue(RegionMemoryOptimizer.shouldDispatchPolicy(0, 6, 0));
        assertTrue(RegionMemoryOptimizer.shouldDispatchPolicy(6, 0, 0));
        assertTrue(RegionMemoryOptimizer.shouldDispatchPolicy(6, 6, 40));

        // Tiến trình game chính được nhận cả FPS và trim (nhưng bỏ qua FPS trùng)
        assertTrue(RegionMemoryOptimizer.isMainRenderGuestProcess("com.global.antgameru", "com.global.antgameru"));
        assertFalse(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.global.antgameru", "com.global.antgameru", 0, 0, 0));
        assertTrue(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.global.antgameru", "com.global.antgameru", 0, 6, 0));
        assertTrue(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.global.antgameru", "com.global.antgameru", 6, 6, 40));

        // Tiến trình phụ (:pushservice) không có vòng lặp EGL -> bỏ qua cập nhật FPS, chỉ nhận trim
        assertFalse(RegionMemoryOptimizer.isMainRenderGuestProcess("com.global.antgameru", "com.global.antgameru:pushservice"));
        assertFalse(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.global.antgameru", "com.global.antgameru:pushservice", 0, 6, 0));
        assertTrue(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.global.antgameru", "com.global.antgameru:pushservice", 0, 6, 40));

        // Gói hệ thống / Google luôn bị bỏ qua
        assertFalse(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.google.android.gms", "com.google.android.gms", 0, 6, 40));
        assertFalse(RegionMemoryOptimizer.shouldApplyGuestPolicy("com.android.vending", "com.android.vending", 0, 6, 40));
    }
}
