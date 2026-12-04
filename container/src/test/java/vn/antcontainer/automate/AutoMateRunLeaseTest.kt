package vn.antcontainer.automate

import hieu9779.automate.core.domain.executor.RegionBinding
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Execution-lease contract for the legacy (single) engine: an in-window
 * run's region is held by the lease installed from the execution
 * service's host region, so the run keeps its VD target after the
 * Studio that started it hides and clears its pin (the 2026-12-04
 * field failure: macro ran, taps fell back to the host display and
 * template scans captured nothing).
 */
class AutoMateRunLeaseTest {

    @Before
    fun setUp() {
        RegionBinding.set(null)
        VirtualDisplayTargetManager.setLegacyRunRegion(null)
        VirtualDisplayTargetManager.setStudioPin(null)
        VirtualDisplayTargetManager.selectRegion(null)
    }

    @After
    fun tearDown() {
        RegionBinding.set(null)
        VirtualDisplayTargetManager.setLegacyRunRegion(null)
        VirtualDisplayTargetManager.setStudioPin(null)
        VirtualDisplayTargetManager.selectRegion(null)
    }

    @Test
    fun resolve_precedence_boundBeatsLeaseBeatsPinBeatsSelection() {
        assertEquals(
            9,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = 9, leaseRegionId = 8, pinnedRegionId = 7, selectedRegionId = 3
            )
        )
        assertEquals(
            8,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, leaseRegionId = 8, pinnedRegionId = 7, selectedRegionId = 3
            )
        )
        assertEquals(
            7,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, leaseRegionId = null, pinnedRegionId = 7, selectedRegionId = 3
            )
        )
        assertEquals(
            3,
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, leaseRegionId = null, pinnedRegionId = null, selectedRegionId = 3
            )
        )
        assertNull(
            VirtualDisplayTargetManager.resolveEffectiveRegionId(
                boundRegionId = null, leaseRegionId = null, pinnedRegionId = null, selectedRegionId = null
            )
        )
    }

    @Test
    fun lease_survivesStudioPinClearingOnHide() {
        // Studio opened in machine 1's window: pin installed.
        VirtualDisplayTargetManager.setStudioPin(1)
        assertEquals(1, VirtualDisplayTargetManager.effectiveRegionId())

        // Embedded start: the execution service reports host region 1,
        // installing the lease; the Studio then hides, clearing the pin.
        VirtualDisplayTargetManager.setLegacyRunRegion(1)
        VirtualDisplayTargetManager.setStudioPin(null)

        // The run must still resolve machine 1 — this is the exact state
        // that used to leave the legacy engine targetless.
        assertNull(VirtualDisplayTargetManager.studioPinnedRegionId())
        assertEquals(1, VirtualDisplayTargetManager.legacyRunRegionId())
        assertEquals(1, VirtualDisplayTargetManager.effectiveRegionId())
    }

    @Test
    fun lease_outranksAnotherStudiosPin() {
        // A run's control lives in machine 1's window; meanwhile a
        // Studio opens in machine 2's window and takes the pin.
        VirtualDisplayTargetManager.setLegacyRunRegion(1)
        VirtualDisplayTargetManager.setStudioPin(2)
        assertEquals(1, VirtualDisplayTargetManager.effectiveRegionId())
    }

    @Test
    fun clearingLease_returnsResolutionToPinThenSelection() {
        VirtualDisplayTargetManager.setLegacyRunRegion(1)
        VirtualDisplayTargetManager.setStudioPin(2)
        VirtualDisplayTargetManager.selectRegion(3)
        assertEquals(1, VirtualDisplayTargetManager.effectiveRegionId())

        VirtualDisplayTargetManager.setLegacyRunRegion(null)
        assertNull(VirtualDisplayTargetManager.legacyRunRegionId())
        assertEquals(2, VirtualDisplayTargetManager.effectiveRegionId())
    }

    @Test
    fun executionBinding_stillOutranksLease() {
        VirtualDisplayTargetManager.setLegacyRunRegion(1)
        RegionBinding.set(4)
        try {
            assertEquals(4, VirtualDisplayTargetManager.effectiveRegionId())
        } finally {
            RegionBinding.set(null)
        }
    }

    @Test
    fun invalidLeaseRegion_normalizesToNull() {
        VirtualDisplayTargetManager.setLegacyRunRegion(0)
        assertNull(VirtualDisplayTargetManager.legacyRunRegionId())
        VirtualDisplayTargetManager.setLegacyRunRegion(-3)
        assertNull(VirtualDisplayTargetManager.legacyRunRegionId())
    }
}
