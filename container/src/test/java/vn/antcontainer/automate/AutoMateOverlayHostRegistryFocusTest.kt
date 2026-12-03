package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The registry's focus-need forwarding: a published need reaches the
 * region's registered window listener, a window that subscribes late
 * (recreated while a run's variable panel is already open) gets the
 * current need replayed, and a removed listener hears nothing more.
 * Each test uses its own region id — the registry is a process-wide
 * singleton shared by the whole suite.
 */
class AutoMateOverlayHostRegistryFocusTest {

    @Test
    fun publishedNeed_reachesRegisteredListener() {
        val region = 9101
        val received = mutableListOf<Boolean>()
        val listener: (Boolean) -> Unit = { received.add(it) }
        AutoMateOverlayHostRegistry.addFocusNeededListener(region, listener)
        // Registration replays the current need (nothing published yet).
        assertEquals(listOf(false), received)

        AutoMateOverlayHostRegistry.onFocusNeededChanged(region, true)
        AutoMateOverlayHostRegistry.onFocusNeededChanged(region, false)
        assertEquals(listOf(false, true, false), received)
        AutoMateOverlayHostRegistry.removeFocusNeededListener(region, listener)
    }

    @Test
    fun lateListener_replaysCurrentNeed() {
        val region = 9102
        AutoMateOverlayHostRegistry.onFocusNeededChanged(region, true)

        val received = mutableListOf<Boolean>()
        val listener: (Boolean) -> Unit = { received.add(it) }
        AutoMateOverlayHostRegistry.addFocusNeededListener(region, listener)
        assertEquals(listOf(true), received)

        AutoMateOverlayHostRegistry.removeFocusNeededListener(region, listener)
        AutoMateOverlayHostRegistry.onFocusNeededChanged(region, false)
    }

    @Test
    fun removedListener_receivesNothingMore() {
        val region = 9103
        val received = mutableListOf<Boolean>()
        val listener: (Boolean) -> Unit = { received.add(it) }
        AutoMateOverlayHostRegistry.addFocusNeededListener(region, listener)
        AutoMateOverlayHostRegistry.removeFocusNeededListener(region, listener)

        AutoMateOverlayHostRegistry.onFocusNeededChanged(region, true)
        assertEquals(listOf(false), received)
        AutoMateOverlayHostRegistry.onFocusNeededChanged(region, false)
    }

    @Test
    fun needIsPerRegion() {
        val regionA = 9104
        val regionB = 9105
        val receivedB = mutableListOf<Boolean>()
        val listenerB: (Boolean) -> Unit = { receivedB.add(it) }
        AutoMateOverlayHostRegistry.addFocusNeededListener(regionB, listenerB)

        AutoMateOverlayHostRegistry.onFocusNeededChanged(regionA, true)
        assertEquals(listOf(false), receivedB)

        AutoMateOverlayHostRegistry.removeFocusNeededListener(regionB, listenerB)
        AutoMateOverlayHostRegistry.onFocusNeededChanged(regionA, false)
    }
}
