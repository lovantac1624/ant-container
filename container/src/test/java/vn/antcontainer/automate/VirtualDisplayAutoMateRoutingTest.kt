package vn.antcontainer.automate

import android.graphics.Point
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualDisplayAutoMateRoutingTest {

    @After
    fun tearDown() {
        ScreenSizeUtils.screenSizeOverride = null
        ScreenSizeUtils.overlayPointToTarget = null
        VirtualDisplayTargetManager.selectRegion(null)
    }

    @Test
    fun mapOverlayPointToVirtualDisplay_windowedTexture_mapsCenterAndClampsCorners() {
        val center = VirtualDisplayTargetManager.mapOverlayPointToVirtualDisplay(
            x = 280,
            y = 600,
            textureLeft = 100,
            textureTop = 200,
            textureWidth = 360,
            textureHeight = 800,
            hostWidth = 1080,
            hostHeight = 2400,
            vdWidth = 720,
            vdHeight = 1600
        )
        assertEquals(Pair(360, 800), center)

        val outsideTopLeft = VirtualDisplayTargetManager.mapOverlayPointToVirtualDisplay(
            x = 20,
            y = 50,
            textureLeft = 100,
            textureTop = 200,
            textureWidth = 360,
            textureHeight = 800,
            hostWidth = 1080,
            hostHeight = 2400,
            vdWidth = 720,
            vdHeight = 1600
        )
        assertEquals(Pair(0, 0), outsideTopLeft)

        val outsideBottomRight = VirtualDisplayTargetManager.mapOverlayPointToVirtualDisplay(
            x = 900,
            y = 1500,
            textureLeft = 100,
            textureTop = 200,
            textureWidth = 360,
            textureHeight = 800,
            hostWidth = 1080,
            hostHeight = 2400,
            vdWidth = 720,
            vdHeight = 1600
        )
        assertEquals(Pair(719, 1599), outsideBottomRight)
    }

    @Test
    fun mapOverlayPointToVirtualDisplay_minimizedTexture_usesProportionalHostFallback() {
        val mapped = VirtualDisplayTargetManager.mapOverlayPointToVirtualDisplay(
            x = 540,
            y = 1200,
            textureLeft = 0,
            textureTop = 0,
            textureWidth = 0,
            textureHeight = 0,
            hostWidth = 1080,
            hostHeight = 2400,
            vdWidth = 720,
            vdHeight = 1600
        )
        assertEquals(Pair(360, 800), mapped)
    }

    @Test
    fun interpolateWaypoints_straightAndMultiPoint_preservesEndpointsAndProgression() {
        val straight = VirtualDisplayGestureDispatcher.interpolateWaypoints(
            waypoints = listOf(100 to 200, 500 to 1000),
            durationMs = 320L,
            stepMs = 16L
        )
        assertTrue(straight.size >= 3)
        assertEquals(100f, straight.first().first, 0.01f)
        assertEquals(200f, straight.first().second, 0.01f)
        assertEquals(500f, straight.last().first, 0.01f)
        assertEquals(1000f, straight.last().second, 0.01f)
        for (i in 1 until straight.size) {
            assertTrue(straight[i].first >= straight[i - 1].first)
            assertTrue(straight[i].second >= straight[i - 1].second)
        }

        val multi = VirtualDisplayGestureDispatcher.interpolateWaypoints(
            waypoints = listOf(0 to 0, 300 to 0, 300 to 600),
            durationMs = 400L,
            stepMs = 20L
        )
        assertTrue(multi.size >= 3)
        assertEquals(0f, multi.first().first, 0.01f)
        assertEquals(0f, multi.first().second, 0.01f)
        assertEquals(300f, multi.last().first, 0.01f)
        assertEquals(600f, multi.last().second, 0.01f)
        assertTrue(multi.any { it.first > 100f && it.second < 10f })

        assertTrue(
            VirtualDisplayGestureDispatcher.interpolateWaypoints(
                waypoints = listOf(10 to 20),
                durationMs = 200L
            ).isEmpty()
        )
        assertTrue(
            VirtualDisplayGestureDispatcher.interpolateWaypoints(
                waypoints = emptyList(),
                durationMs = 200L
            ).isEmpty()
        )
    }

    @Test
    fun screenSizeUtils_overridesWorkAndFallbackCleanly() {
        val fakeCtx = object : android.content.ContextWrapper(null) {}
        ScreenSizeUtils.screenSizeOverride = {
            Point().apply {
                x = 720
                y = 1600
            }
        }
        val size = ScreenSizeUtils.getRealScreenSize(fakeCtx)
        assertEquals(720, size.x)
        assertEquals(1600, size.y)

        assertEquals(Pair(123, 456), ScreenSizeUtils.mapOverlayPointToTarget(123, 456, fakeCtx))

        ScreenSizeUtils.overlayPointToTarget = { x, y, _ -> Pair(x / 2, y / 2) }
        assertEquals(Pair(100, 200), ScreenSizeUtils.mapOverlayPointToTarget(200, 400, fakeCtx))
    }
}
