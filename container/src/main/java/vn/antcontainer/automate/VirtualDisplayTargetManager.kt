package vn.antcontainer.automate

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import hieu9779.automate.core.domain.executor.RegionBinding
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vn.antcontainer.virtualdisplay.VirtualDisplayAutoMateAccess
import vn.antcontainer.virtualdisplay.VirtualDisplayManager
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Coordinates which display AutoMate targets: either a live Virtual Display region
 * (`regionId > 0`) or the host Main Display (`null`).
 */
object VirtualDisplayTargetManager {

    data class TargetRegionInfo(
        val regionId: Int,
        val label: String,
        val width: Int,
        val height: Int,
        val displayId: Int,
        val shellBacked: Boolean
    )

    private const val PULSE_IDLE_RELEASE_MS = 5_000L

    private val _selectedRegionId = MutableStateFlow<Int?>(null)
    val selectedRegionId: StateFlow<Int?> = _selectedRegionId.asStateFlow()

    /**
     * Region a pinned AutoMate Studio session is hard-bound to (the
     * in-window Studio installs it for its machine). While a pin is installed it
     * outranks the global [selectedRegionId] for every Studio/legacy
     * resolution: changing the global selection afterwards (another window,
     * another Studio launch) must NOT move the pinned Studio. Per-execution
     * [RegionBinding]s (multi-instance runs) still outrank the pin.
     * Volatile: written by the Studio window, read from engine/overlay
     * threads.
     */
    @Volatile
    private var studioPinnedRegionId: Int? = null

    /** Installs (or clears, with null) the pinned Studio region. */
    fun setStudioPin(regionId: Int?) {
        studioPinnedRegionId = regionId?.takeIf { it > 0 }
    }

    /** The pinned Studio region, or null when no Studio session is pinned. */
    fun studioPinnedRegionId(): Int? = studioPinnedRegionId

    /**
     * Execution lease for the LEGACY (single) engine: the region an
     * in-window ExecutionOverlayService control was started for. The
     * legacy engine is unbound (boundRegionId == null) and its
     * executionScope carries no RegionCoroutineContext, so it resolves
     * its target from this manager's global state at every capture /
     * gesture call. The Studio pin cannot serve that role for in-window
     * runs: a successful embedded start HIDES the Studio, and hiding
     * clears the pin (see VirtualDisplayAutoMateController.
     * hideStudioWindow), while the in-window flow never sets the global
     * selection either — so at Play time all three legacy sources were
     * empty, capture returned null (template scans silently found
     * nothing) and gestures fell back to the host display (taps never
     * reached the game). Field report 2026-12-04: "Có chạy nhưng chạm
     * không vào game, không quét được hình ảnh".
     *
     * The lease is installed by the container from the execution
     * service's host-region hook (see AutoMateHostBridge) when an
     * in-window start intent arrives, and cleared when the service is
     * re-hosted to the system overlay or destroyed. It outranks the
     * Studio pin (which may belong to a different, currently-open
     * Studio) but never a per-execution [RegionBinding].
     */
    @Volatile
    private var legacyRunRegionId: Int? = null

    /** The region the legacy execution lease targets, or null. */
    fun legacyRunRegionId(): Int? = legacyRunRegionId

    /**
     * Installs (or clears, with null) the legacy execution lease and
     * keeps the region's offscreen-capture pin held for the lease's
     * whole lifetime, balanced acquire/release per region.
     */
    fun setLegacyRunRegion(regionId: Int?) {
        val normalized = regionId?.takeIf { it > 0 }
        val old = legacyRunRegionId
        if (old == normalized) return
        legacyRunRegionId = normalized
        if (old != null) {
            releaseCaptureForRegion(old)
        }
        if (normalized != null) {
            acquireCaptureForRegion(normalized)
            val session = sessionForRegion(normalized)
            vn.antcontainer.LaunchDiagnostics.record(
                "AutoMateVD run target lease SET: region=$normalized " +
                    "display=${session?.displayId} shellBacked=${session?.isShellBacked} " +
                    "sessionLive=${session != null}"
            )
        } else {
            vn.antcontainer.LaunchDiagnostics.record(
                "AutoMateVD run target lease CLEARED (was $old)"
            )
        }
    }

    /**
     * Pure region-resolution precedence shared by every AutoMate layer:
     * per-execution binding first, then the legacy execution lease,
     * then the pinned Studio region, then the globally selected region.
     * Kept side-effect free for JVM unit tests.
     */
    fun resolveEffectiveRegionId(
        boundRegionId: Int?,
        pinnedRegionId: Int?,
        selectedRegionId: Int?
    ): Int? = resolveEffectiveRegionId(boundRegionId, null, pinnedRegionId, selectedRegionId)

    fun resolveEffectiveRegionId(
        boundRegionId: Int?,
        leaseRegionId: Int?,
        pinnedRegionId: Int?,
        selectedRegionId: Int?
    ): Int? = boundRegionId ?: leaseRegionId ?: pinnedRegionId ?: selectedRegionId

    /**
     * Region targeted by the legacy single-target flows (Studio UI state,
     * overlay builder/capture, single-run capture pin): the pinned Studio
     * region when a pinned session is active, otherwise the global selection.
     */
    fun legacyTargetRegionId(): Int? = studioPinnedRegionId ?: _selectedRegionId.value

    private val _activeRegions = MutableStateFlow<List<TargetRegionInfo>>(emptyList())
    val activeRegions: StateFlow<List<TargetRegionInfo>> = _activeRegions.asStateFlow()

    private val lock = Any()

    /**
     * Per-region offscreen-capture pinning (multi-instance): each running
     * instance pins ONLY its own region's session, so one instance finishing
     * can never switch off another region's capture. The legacy single-run
     * path uses the same map, keyed by the selected region.
     */
    private class CapturePin {
        var refCount = 0
        var session: VirtualDisplayManager.Session? = null
        var pulseReleaseFuture: ScheduledFuture<*>? = null
    }

    private val capturePins = mutableMapOf<Int, CapturePin>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "AutoMate-VDCaptureTimer").apply { isDaemon = true }
    }

    private fun pinFor(regionId: Int): CapturePin = capturePins.getOrPut(regionId) { CapturePin() }

    private fun unpinLocked(pin: CapturePin) {
        pin.pulseReleaseFuture?.cancel(false)
        pin.pulseReleaseFuture = null
        pin.session?.let { VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(it, false) }
        pin.session = null
    }

    fun refreshActiveRegions(context: Context): List<TargetRegionInfo> {
        val prefs = context.applicationContext.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
        val regions = VirtualDisplayManager.getActiveRegionIds()
            .mapNotNull { regionId ->
                val session = VirtualDisplayManager.getSession(regionId)
                if (session == null || !session.isValid) {
                    null
                } else {
                    val label = prefs.getString("name_$regionId", "ACC $regionId")
                        ?.takeIf { it.isNotBlank() }
                        ?: "ACC $regionId"
                    TargetRegionInfo(
                        regionId = regionId,
                        label = label,
                        width = session.width,
                        height = session.height,
                        displayId = session.displayId,
                        shellBacked = session.isShellBacked
                    )
                }
            }
        _activeRegions.value = regions
        return regions
    }

    fun autoSelectPreferredRegion(context: Context): Int? {
        refreshActiveRegions(context)
        val preferred = VirtualDisplayAutoMateAccess.getPreferredActiveRegionId()
        return if (preferred > 0 && VirtualDisplayManager.hasSession(preferred)) {
            selectRegion(preferred)
            preferred
        } else {
            null
        }
    }

    fun selectRegion(regionId: Int?) {
        val normalized = regionId?.takeIf { it > 0 }
        synchronized(lock) {
            if (_selectedRegionId.value == normalized) {
                return
            }
            val oldRegionId = _selectedRegionId.value
            _selectedRegionId.value = normalized
            // If the previously selected region was pinned only by the legacy
            // single-run selection (refCount carried over), move its pin to the
            // new selection. Per-instance pins (multi-runner) are keyed by
            // their own region and are NOT touched here.
            if (oldRegionId != null && oldRegionId != normalized) {
                val oldPin = capturePins[oldRegionId]
                if (oldPin != null && oldPin.refCount > 0 && oldPin.session != null) {
                    val carried = oldPin.refCount
                    unpinLocked(oldPin)
                    oldPin.refCount = 0
                    if (normalized != null) {
                        val newSession = sessionForRegion(normalized)
                        if (newSession != null) {
                            val newPin = pinFor(normalized)
                            newPin.refCount += carried
                            VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(newSession, true)
                            newPin.session = newSession
                        }
                    }
                }
            }
        }
    }

    fun isTargetingVirtualDisplay(): Boolean = legacyTargetRegionId() != null

    fun getActiveSession(): VirtualDisplayManager.Session? {
        val regionId = legacyTargetRegionId() ?: return null
        return sessionForRegion(regionId)
    }

    /** Live session for an explicit region, or null if closed/invalid. */
    fun sessionForRegion(regionId: Int): VirtualDisplayManager.Session? {
        if (regionId <= 0) return null
        val session = VirtualDisplayManager.getSession(regionId)
        return if (session != null && session.isValid) session else null
    }

    fun hasLiveSession(regionId: Int): Boolean = sessionForRegion(regionId) != null

    /**
     * Region the calling execution belongs to: the per-instance binding when
     * present (multi-instance runs), otherwise the legacy execution lease
     * (an in-window execution control's region), otherwise the pinned Studio
     * region when a pinned Studio session is active, otherwise the Studio's
     * globally selected region.
     */
    fun effectiveRegionId(): Int? = resolveEffectiveRegionId(
        RegionBinding.current(),
        legacyRunRegionId,
        studioPinnedRegionId,
        _selectedRegionId.value
    )

    /** Session for [effectiveRegionId]; capture/gesture layers must use this. */
    fun effectiveSession(): VirtualDisplayManager.Session? {
        val regionId = effectiveRegionId() ?: return null
        return sessionForRegion(regionId)
    }

    fun hasLiveVirtualDisplayTarget(): Boolean = getActiveSession() != null

    fun hasLiveEffectiveTarget(): Boolean = effectiveSession() != null

    /** Legacy single-run pin: pins the legacy target (pinned Studio region, else selection). */
    fun acquireOffscreenCapture() {
        val regionId = legacyTargetRegionId() ?: return
        acquireCaptureForRegion(regionId)
    }

    fun releaseOffscreenCapture() {
        val regionId = legacyTargetRegionId() ?: return
        releaseCaptureForRegion(regionId)
    }

    /** Per-region pin used by multi-instance runs. */
    fun acquireCaptureForRegion(regionId: Int) {
        synchronized(lock) {
            val pin = pinFor(regionId)
            pin.pulseReleaseFuture?.cancel(false)
            pin.pulseReleaseFuture = null
            pin.refCount++
            val session = sessionForRegion(regionId)
            if (session != null) {
                if (pin.session != null && pin.session !== session) {
                    VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(pin.session, false)
                }
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(session, true)
                pin.session = session
            }
        }
    }

    fun releaseCaptureForRegion(regionId: Int) {
        synchronized(lock) {
            val pin = capturePins[regionId] ?: return
            if (pin.refCount > 0) {
                pin.refCount--
            }
            if (pin.refCount == 0) {
                unpinLocked(pin)
            }
        }
    }

    fun pulseOffscreenCapture(session: VirtualDisplayManager.Session) {
        synchronized(lock) {
            val pin = pinFor(session.regionId)
            if (pin.session != null && pin.session !== session) {
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(pin.session, false)
            }
            VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(session, true)
            pin.session = session
            pin.pulseReleaseFuture?.cancel(false)
            pin.pulseReleaseFuture = null
            if (pin.refCount == 0) {
                pin.pulseReleaseFuture = scheduler.schedule({
                    synchronized(lock) {
                        if (pin.refCount == 0 && pin.session === session) {
                            VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(session, false)
                            pin.session = null
                        }
                        pin.pulseReleaseFuture = null
                    }
                }, PULSE_IDLE_RELEASE_MS, TimeUnit.MILLISECONDS)
            }
        }
    }

    fun mapHostPointToTarget(x: Int, y: Int, context: Context): Pair<Int, Int> {
        val session = getActiveSession() ?: return Pair(x, y)
        val hostSize = getHostRealScreenSize(context)
        val texture = VirtualDisplayAutoMateAccess.getCaptureTexture(session.regionId)
        var texLeft = 0
        var texTop = 0
        var texWidth = 0
        var texHeight = 0
        if (texture != null && texture.isAttachedToWindow && texture.width > 0 && texture.height > 0) {
            val loc = IntArray(2)
            texture.getLocationOnScreen(loc)
            texLeft = loc[0]
            texTop = loc[1]
            texWidth = texture.width
            texHeight = texture.height
        }
        return mapOverlayPointToVirtualDisplay(
            x = x,
            y = y,
            textureLeft = texLeft,
            textureTop = texTop,
            textureWidth = texWidth,
            textureHeight = texHeight,
            hostWidth = hostSize.x,
            hostHeight = hostSize.y,
            vdWidth = session.width,
            vdHeight = session.height
        )
    }

    @JvmStatic
    fun mapOverlayPointToVirtualDisplay(
        x: Int,
        y: Int,
        textureLeft: Int,
        textureTop: Int,
        textureWidth: Int,
        textureHeight: Int,
        hostWidth: Int,
        hostHeight: Int,
        vdWidth: Int,
        vdHeight: Int
    ): Pair<Int, Int> {
        if (vdWidth <= 0 || vdHeight <= 0) {
            return Pair(x, y)
        }
        val mappedX: Int
        val mappedY: Int
        if (textureWidth > 0 && textureHeight > 0) {
            mappedX = (((x - textureLeft).toFloat() * vdWidth) / textureWidth).toInt()
            mappedY = (((y - textureTop).toFloat() * vdHeight) / textureHeight).toInt()
        } else {
            val safeHostW = hostWidth.coerceAtLeast(1)
            val safeHostH = hostHeight.coerceAtLeast(1)
            mappedX = ((x.toFloat() * vdWidth) / safeHostW).toInt()
            mappedY = ((y.toFloat() * vdHeight) / safeHostH).toInt()
        }
        return Pair(
            mappedX.coerceIn(0, vdWidth - 1),
            mappedY.coerceIn(0, vdHeight - 1)
        )
    }

    @Suppress("DEPRECATION")
    private fun getHostRealScreenSize(context: Context): Point {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Point(bounds.width(), bounds.height())
        } else {
            val metrics = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(metrics)
            Point(metrics.widthPixels, metrics.heightPixels)
        }
    }
}
