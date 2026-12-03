package vn.antcontainer.automate

import hieu9779.automate.core.domain.monitor.AccessibilityServiceMonitor
import hieu9779.automate.core.domain.monitor.OrientationChangeDetector
import hieu9779.automate.core.domain.monitor.ScreenStateMonitor
import hieu9779.automate.core.domain.service.AccessibilityServiceState
import hieu9779.automate.feature.execution.monitor.AndroidAccessibilityMonitor
import hieu9779.automate.feature.execution.monitor.AndroidOrientationMonitor
import hieu9779.automate.feature.execution.monitor.AndroidScreenMonitor
import hieu9779.automate.feature.execution.service.AccessibilityServiceStateImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/**
 * Target-aware [AccessibilityServiceMonitor] that validates live Virtual Display sessions
 * when AutoMate targets a Virtual Display, and delegates to [AndroidAccessibilityMonitor] otherwise.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TargetAwareAccessibilityMonitor(
    private val fallback: AndroidAccessibilityMonitor
) : AccessibilityServiceMonitor {

    override fun monitorServiceStatus(intervalMs: Long): Flow<Boolean> {
        val pollMs = intervalMs.coerceAtLeast(300L)
        return VirtualDisplayTargetManager.selectedRegionId.flatMapLatest { regionId ->
            if (regionId == null) {
                fallback.monitorServiceStatus(intervalMs)
            } else {
                flow {
                    while (true) {
                        emit(VirtualDisplayTargetManager.hasLiveVirtualDisplayTarget())
                        delay(pollMs)
                    }
                }.distinctUntilChanged()
            }
        }
    }

    override suspend fun waitForReconnection(timeoutMs: Long): Boolean {
        if (!VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            return fallback.waitForReconnection(timeoutMs)
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (VirtualDisplayTargetManager.hasLiveVirtualDisplayTarget()) {
                return true
            }
            delay(300L)
        }
        return false
    }
}

/**
 * Target-aware [AccessibilityServiceState] reporting connected whenever a live Virtual Display
 * session is targeted, without requiring Android AccessibilityService.
 */
class TargetAwareAccessibilityServiceState(
    private val fallback: AccessibilityServiceStateImpl
) : AccessibilityServiceState {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val combinedState: StateFlow<Boolean> = combine(
        VirtualDisplayTargetManager.selectedRegionId,
        VirtualDisplayTargetManager.activeRegions,
        fallback.getConnectionState()
    ) { selectedId, _, accessibilityConnected ->
        if (selectedId != null) {
            VirtualDisplayTargetManager.hasLiveVirtualDisplayTarget()
        } else {
            accessibilityConnected
        }
    }.stateIn(scope, SharingStarted.Eagerly, fallback.isConnected())

    override fun isConnected(): Boolean {
        return if (VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            VirtualDisplayTargetManager.hasLiveVirtualDisplayTarget()
        } else {
            fallback.isConnected()
        }
    }

    override fun getConnectionState(): StateFlow<Boolean> = combinedState

    override val serviceClassName: String
        get() = fallback.serviceClassName
}

/**
 * Suppresses physical screen-off interruptions while running against a Shell-backed
 * Virtual Display that continues rendering offscreen when the phone display sleeps.
 */
class TargetAwareScreenMonitor(
    private val fallback: AndroidScreenMonitor
) : ScreenStateMonitor {

    override fun observeScreenState(): Flow<ScreenStateMonitor.ScreenState> {
        return fallback.observeScreenState().filter { state ->
            if (state == ScreenStateMonitor.ScreenState.Off) {
                val session = VirtualDisplayTargetManager.getActiveSession()
                !(session != null && session.supportsOffscreenFrameGrab())
            } else {
                true
            }
        }
    }
}

/**
 * Suppresses host phone orientation-change aborts when running against a fixed-resolution
 * Virtual Display.
 */
class TargetAwareOrientationMonitor(
    private val fallback: AndroidOrientationMonitor
) : OrientationChangeDetector {

    override fun observeOrientationChanges(): Flow<Int> {
        return fallback.observeOrientationChanges().filter {
            !VirtualDisplayTargetManager.isTargetingVirtualDisplay()
        }
    }

    override fun getCurrentOrientation(): Int = fallback.getCurrentOrientation()

    override fun isPortrait(): Boolean = fallback.isPortrait()

    override fun isLandscape(): Boolean = fallback.isLandscape()
}
