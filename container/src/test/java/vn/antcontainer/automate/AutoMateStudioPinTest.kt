package vn.antcontainer.automate

import hieu9779.automate.core.domain.executor.RegionBinding
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Pinning contract for a per-region AutoMate Studio session: once a Studio
 * is pinned to a region, region resolution for that session keeps returning
 * the pinned region even after the global selection moves elsewhere.
 */
class AutoMateStudioPinTest {

    @Before
    fun setUp() {
        RegionBinding.set(null)
        VirtualDisplayTargetManager.setStudioPin(null)
        VirtualDisplayTargetManager.selectRegion(null)
    }

    @After
    fun tearDown() {
        RegionBinding.set(null)
        VirtualDisplayTargetManager.setStudioPin(null)
        VirtualDisplayTargetManager.selectRegion(null)
    }

    @Test
    fun resolve_precedence_boundBeatsPinBeatsSelection() {
        assertEquals(
            9,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = 9, pinnedRegionId = 7, selectedRegionId = 3
            )
        )
        assertEquals(
            7,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, pinnedRegionId = 7, selectedRegionId = 3
            )
        )
        assertEquals(
            3,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, pinnedRegionId = null, selectedRegionId = 3
            )
        )
        assertNull(
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, pinnedRegionId = null, selectedRegionId = null
            )
        )
    }

    @Test
    fun pinnedSession_resolvesPinnedRegionAfterGlobalSelectionChanges() {
        // Studio opened from machine 7's window: pin + select region 7.
        VirtualDisplayTargetManager.setStudioPin(7)
        VirtualDisplayTargetManager.selectRegion(7)
        assertEquals(7, VirtualDisplayTargetManager.effectiveRegionId())

        // Another window / Studio action moves the GLOBAL selection to 3.
        VirtualDisplayTargetManager.selectRegion(3)

        // The pinned session must still resolve region 7 everywhere.
        assertEquals(7, VirtualDisplayTargetManager.studioPinnedRegionId())
        assertEquals(7, VirtualDisplayTargetManager.effectiveRegionId())
        assertEquals(7, VirtualDisplayTargetManager.legacyTargetRegionId())
    }

    @Test
    fun unpinnedSession_followsGlobalSelection() {
        VirtualDisplayTargetManager.selectRegion(3)
        assertEquals(3, VirtualDisplayTargetManager.effectiveRegionId())
        assertEquals(3, VirtualDisplayTargetManager.legacyTargetRegionId())

        VirtualDisplayTargetManager.selectRegion(5)
        assertEquals(5, VirtualDisplayTargetManager.effectiveRegionId())
        assertEquals(5, VirtualDisplayTargetManager.legacyTargetRegionId())
    }

    @Test
    fun clearingPin_returnsResolutionToGlobalSelection() {
        VirtualDisplayTargetManager.setStudioPin(7)
        VirtualDisplayTargetManager.selectRegion(3)
        assertEquals(7, VirtualDisplayTargetManager.effectiveRegionId())

        VirtualDisplayTargetManager.setStudioPin(null)
        assertNull(VirtualDisplayTargetManager.studioPinnedRegionId())
        assertEquals(3, VirtualDisplayTargetManager.effectiveRegionId())
    }

    @Test
    fun executionBinding_stillOutranksStudioPin() {
        VirtualDisplayTargetManager.setStudioPin(7)
        VirtualDisplayTargetManager.selectRegion(7)
        // A multi-instance run bound to region 4 keeps its own region even
        // while a Studio session is pinned to 7.
        RegionBinding.set(4)
        try {
            assertEquals(4, VirtualDisplayTargetManager.effectiveRegionId())
        } finally {
            RegionBinding.set(null)
        }
    }
}
