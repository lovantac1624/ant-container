package vn.antcontainer.automate

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.net.Uri
import android.provider.Settings
import android.util.Log
import hieu9779.automate.core.data.di.dataModule
import hieu9779.automate.core.data.di.repositoryModule
import hieu9779.automate.core.data.di.useCaseModule
import hieu9779.automate.core.detection.OpenCVManager
import hieu9779.automate.core.detection.di.detectionModule
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.executor.GestureDispatcher
import hieu9779.automate.core.domain.logging.ExecutionLogManager
import hieu9779.automate.core.domain.monitor.AccessibilityServiceMonitor
import hieu9779.automate.core.domain.monitor.OrientationChangeDetector
import hieu9779.automate.core.domain.monitor.ScreenStateMonitor
import hieu9779.automate.core.domain.service.AccessibilityServiceState
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import hieu9779.automate.core.ui.window.OverlayDiagnostics
import hieu9779.automate.core.ui.window.OverlayHosts
import hieu9779.automate.feature.execution.di.executionModule
import hieu9779.automate.feature.execution.gesture.AccessibilityGestureDispatcher
import hieu9779.automate.feature.execution.monitor.AndroidAccessibilityMonitor
import hieu9779.automate.feature.execution.monitor.AndroidOrientationMonitor
import hieu9779.automate.feature.execution.monitor.AndroidScreenMonitor
import hieu9779.automate.feature.execution.service.AccessibilityServiceStateImpl
import hieu9779.automate.feature.execution.service.ExecutionOverlayService
import hieu9779.automate.feature.macro.di.macroModule
import hieu9779.automate.feature.overlay.FloatingOverlayService
import hieu9779.automate.feature.overlay.OverlayPermissionHelper
import hieu9779.automate.feature.overlay.ScreenCaptureManager
import hieu9779.automate.feature.overlay.di.overlayModule
import hieu9779.automate.feature.template.di.templateModule
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import org.koin.dsl.module
import timber.log.Timber
import vn.antcontainer.virtualdisplay.VirtualDisplayManager

/**
 * Main-process initializer for the embedded AutoMate subsystem (vision, Koin, Room,
 * Timber, overlay permission callbacks, and direct Virtual Display routing).
 * Never invoked in BlackBox guest processes.
 */
object AutoMateHostBridge {

    @Volatile
    private var initialized = false

    private object NoOpAnalyticsTracker : AnalyticsTracker {
        override fun logEvent(event: String, params: Map<String, Any>) = Unit
        override fun setUserProperty(key: String, value: String) = Unit
        override fun setUserId(userId: String?) = Unit
    }

    private val automateHostModule = module {
        single<AnalyticsTracker> { NoOpAnalyticsTracker }
        single { AccessibilityGestureDispatcher() }
        single { VirtualDisplayGestureDispatcher(androidContext()) }
        single<GestureDispatcher> { RoutableGestureDispatcher(fallback = get(), vdDispatcher = get()) }
        // Overrides the standalone AppLauncher from executionModule:
        // launches inside the targeted Virtual Display region when one is bound.
        single<hieu9779.automate.core.domain.executor.AppLauncher> { VirtualDisplayAppLauncher(androidContext()) }
        single { AndroidAccessibilityMonitor(androidContext()) }
        single<AccessibilityServiceMonitor> { TargetAwareAccessibilityMonitor(fallback = get()) }
        single { AccessibilityServiceStateImpl() }
        single<AccessibilityServiceState> { TargetAwareAccessibilityServiceState(fallback = get()) }
        single { AndroidScreenMonitor(androidContext()) }
        single<ScreenStateMonitor> { TargetAwareScreenMonitor(fallback = get()) }
        single { AndroidOrientationMonitor(androidContext()) }
        single<OrientationChangeDetector> { TargetAwareOrientationMonitor(fallback = get()) }
    }

    @JvmStatic
    fun initIfMainProcess(app: Application) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            OpenCVManager.initialize(app)
            if (GlobalContext.getOrNull() == null) {
                startKoin {
                    allowOverride(true)
                    androidLogger(Level.ERROR)
                    androidContext(app)
                    modules(
                        dataModule,
                        repositoryModule,
                        useCaseModule,
                        detectionModule,
                        executionModule,
                        automateHostModule,
                        overlayModule,
                        macroModule,
                        templateModule
                    )
                }
            }
            val executionLogManager = GlobalContext.get().get<ExecutionLogManager>()
            if (Timber.forest().none { it is HostLogTree }) {
                Timber.plant(HostLogTree(executionLogManager))
            }
            OverlayPermissionHelper.initialize(
                hasOverlayPermission = { ctx -> Settings.canDrawOverlays(ctx) },
                openOverlaySettings = { ctx -> openOverlaySettings(ctx) },
                startOverlay = { ctx -> FloatingOverlayService.start(ctx) }
            )

            ScreenCaptureManager.ensureRegistered()
            ScreenCaptureManager.overrideProvider = VirtualDisplayScreenCaptureProvider()
            ScreenSizeUtils.screenSizeOverride = {
                VirtualDisplayTargetManager.effectiveSession()?.let { Point(it.width, it.height) }
            }
            ScreenSizeUtils.overlayPointToTarget = { x, y, ctx ->
                VirtualDisplayTargetManager.mapHostPointToTarget(x, y, ctx)
            }
            ExecutionOverlayService.onServiceLifecycleChanged = { running ->
                if (running) {
                    VirtualDisplayTargetManager.acquireOffscreenCapture()
                } else {
                    VirtualDisplayTargetManager.releaseOffscreenCapture()
                }
            }
            // Bind the legacy engine's EXECUTION to the region an
            // in-window execution control was started for: the service
            // reports its host region here, and the target manager
            // holds it as an execution lease for the control's whole
            // lifetime — the Studio pin that used to (not) carry the
            // run is cleared the moment the Studio hides on start.
            ExecutionOverlayService.onHostRegionChanged = { regionId ->
                VirtualDisplayTargetManager.setLegacyRunRegion(regionId)
            }
            // In-app overlay hosts: runs started from a machine's
            // embedded Studio host their floating control inside that
            // region's VD window (fed by the per-window controllers).
            OverlayHosts.provider = AutoMateOverlayHostRegistry
            // Overlay events (attach / taps / variable panel / focus
            // need) into the app diagnostics log: Timber alone goes to
            // the AutoMate execution-log store, which the uploaded
            // diagnostics log never includes.
            OverlayDiagnostics.reporter = { message ->
                vn.antcontainer.LaunchDiagnostics.record(message)
            }
            // Detection outcomes (template/text/color found-or-missed)
            // into the same uploaded diagnostics log, for the same
            // reason: capture lines alone cannot prove recognition.
            hieu9779.automate.core.domain.logging.DetectionDiagnostics.reporter = { message ->
                vn.antcontainer.LaunchDiagnostics.record(message)
            }
            VirtualDisplayManager.addSessionListener { _ ->
                VirtualDisplayTargetManager.refreshActiveRegions(app)
            }
            VirtualDisplayTargetManager.refreshActiveRegions(app)
            AutoMateMultiRunner.bind(app)

            initialized = true
        }
    }

    @JvmStatic
    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    @JvmStatic
    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private class HostLogTree(
        private val executionLogManager: ExecutionLogManager
    ) : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            executionLogManager.addLog(
                priority = priority,
                tag = tag ?: "AutoMate",
                message = message,
                throwable = t
            )
            if (priority >= Log.INFO) {
                Log.println(priority, tag ?: "AutoMate", message)
            }
        }
    }
}
