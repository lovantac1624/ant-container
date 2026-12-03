package vn.antcontainer.automate

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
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

    private val _activeRegions = MutableStateFlow<List<TargetRegionInfo>>(emptyList())
    val activeRegions: StateFlow<List<TargetRegionInfo>> = _activeRegions.asStateFlow()

    private val lock = Any()
    private var pinnedRefCount = 0
    private var captureSession: VirtualDisplayManager.Session? = null
    private var pulseReleaseFuture: ScheduledFuture<*>? = null
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "AutoMate-VDCaptureTimer").apply { isDaemon = true }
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
            _selectedRegionId.value = normalized
            val newSession = normalized?.let { VirtualDisplayManager.getSession(it) }?.takeIf { it.isValid }
            if (captureSession != null && captureSession !== newSession) {
                pulseReleaseFuture?.cancel(false)
                pulseReleaseFuture = null
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(captureSession, false)
                captureSession = null
            }
            if (pinnedRefCount > 0 && newSession != null) {
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(newSession, true)
                captureSession = newSession
            }
        }
    }

    fun isTargetingVirtualDisplay(): Boolean = _selectedRegionId.value != null

    fun getActiveSession(): VirtualDisplayManager.Session? {
        val regionId = _selectedRegionId.value ?: return null
        val session = VirtualDisplayManager.getSession(regionId)
        return if (session != null && session.isValid) session else null
    }

    fun hasLiveVirtualDisplayTarget(): Boolean = getActiveSession() != null

    fun acquireOffscreenCapture() {
        synchronized(lock) {
            pinnedRefCount++
            pulseReleaseFuture?.cancel(false)
            pulseReleaseFuture = null
            val session = getActiveSession()
            if (session != null) {
                if (captureSession != null && captureSession !== session) {
                    VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(captureSession, false)
                }
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(session, true)
                captureSession = session
            }
        }
    }

    fun releaseOffscreenCapture() {
        synchronized(lock) {
            if (pinnedRefCount > 0) {
                pinnedRefCount--
            }
            if (pinnedRefCount == 0 && captureSession != null) {
                pulseReleaseFuture?.cancel(false)
                pulseReleaseFuture = null
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(captureSession, false)
                captureSession = null
            }
        }
    }

    fun pulseOffscreenCapture(session: VirtualDisplayManager.Session) {
        synchronized(lock) {
            if (captureSession != null && captureSession !== session) {
                VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(captureSession, false)
            }
            VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(session, true)
            captureSession = session
            pulseReleaseFuture?.cancel(false)
            if (pinnedRefCount == 0) {
                pulseReleaseFuture = scheduler.schedule({
                    synchronized(lock) {
                        if (pinnedRefCount == 0 && captureSession === session) {
                            VirtualDisplayAutoMateAccess.setAutoMateCaptureRequired(session, false)
                            captureSession = null
                        }
                        pulseReleaseFuture = null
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
