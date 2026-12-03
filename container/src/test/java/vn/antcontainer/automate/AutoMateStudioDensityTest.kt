package vn.antcontainer.automate

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Contract for the in-window Studio's VD-proportional density: the
 * Studio always lays out on the Virtual Display's own logical canvas
 * (720 px @ 320 dpi = 360 dp wide), scaling uniformly with the window,
 * and falls back to the host density until the ComposeView has a real
 * measured width.
 */
class AutoMateStudioDensityTest {

    // A host density deliberately different from anything the VD math
    // produces, with a non-default fontScale to prove it is carried
    // through untouched.
    private val hostDensity = Density(density = 3.0f, fontScale = 1.3f)

    @Test
    fun logicalWidth_matchesVirtualDisplayConfig() {
        // 720 px @ 320 dpi, dp at 160 dpi: 720 / (320 / 160) = 360.
        assertEquals(360f, VD_LOGICAL_WIDTH_DP, 0.001f)
    }

    @Test
    fun unmeasuredWidth_fallsBackToHostDensity() {
        assertSame(hostDensity, studioVdDensity(0, hostDensity))
        assertSame(hostDensity, studioVdDensity(-120, hostDensity))
    }

    @Test
    fun fullVirtualWidth_givesDensityTwo() {
        val result = studioVdDensity(720, hostDensity)
        assertEquals(2.0f, result.density, 0.001f)
    }

    @Test
    fun logicalWidthInPx_givesDensityOne() {
        val result = studioVdDensity(360, hostDensity)
        assertEquals(1.0f, result.density, 0.001f)
    }

    @Test
    fun padWindowWidth_scalesTo360dpCanvas() {
        // The pad's VD window view is ~658 px wide: the Studio must lay
        // out as if that width were 360 dp.
        val result = studioVdDensity(658, hostDensity)
        assertEquals(658f / 360f, result.density, 0.001f)
    }

    @Test
    fun fontScale_alwaysFromHost() {
        assertEquals(1.3f, studioVdDensity(720, hostDensity).fontScale, 0.001f)
        assertEquals(1.3f, studioVdDensity(360, hostDensity).fontScale, 0.001f)
        val otherHost = Density(density = 2.0f, fontScale = 0.85f)
        assertEquals(0.85f, studioVdDensity(720, otherHost).fontScale, 0.001f)
    }

    @Test
    fun densityFactor_ignoresHostDensityFactor() {
        // Same px width, different host densities: the scale must be
        // identical (it depends only on the window's px width), so the
        // Studio renders the same on any host display.
        val dense = studioVdDensity(540, Density(density = 4.0f, fontScale = 1.0f))
        val sparse = studioVdDensity(540, Density(density = 1.5f, fontScale = 1.0f))
        assertEquals(1.5f, dense.density, 0.001f)
        assertEquals(dense.density, sparse.density, 0.001f)
    }
}
