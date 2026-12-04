package hieu9779.automate.feature.execution.di

import hieu9779.automate.core.domain.error.ErrorHandler
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.executor.GestureDispatcher
import hieu9779.automate.core.domain.executor.HttpClient
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.monitor.*
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import hieu9779.automate.core.domain.service.AccessibilityServiceState
import hieu9779.automate.core.domain.service.DebugOverlayController
import hieu9779.automate.core.domain.usecase.ExecuteMacroUseCase
import hieu9779.automate.core.domain.executor.ConditionEvaluator
import hieu9779.automate.feature.execution.engine.ConditionEvaluatorImpl
import hieu9779.automate.feature.execution.engine.ExecutionMonitorCoordinator
import hieu9779.automate.feature.execution.engine.LoopController
import hieu9779.automate.feature.execution.engine.MacroExecutionEngine
import hieu9779.automate.feature.execution.engine.PauseResumeManager
import hieu9779.automate.feature.execution.engine.TableProgressCallback
import hieu9779.automate.feature.execution.engine.TableProgressCallbackImpl
import hieu9779.automate.feature.execution.error.ErrorNotificationManager
import hieu9779.automate.feature.execution.executor.GestureActionExecutor
import hieu9779.automate.feature.execution.executor.OkHttpMacroHttpClient
import hieu9779.automate.feature.execution.executor.RealScreenCaptureClient
import hieu9779.automate.feature.execution.executor.ScreenCaptureClient
import hieu9779.automate.feature.execution.executor.ScreenCaptureScreenshotProvider
import hieu9779.automate.feature.execution.gesture.AccessibilityGestureDispatcher
import hieu9779.automate.feature.execution.history.ExecutionHistoryViewModel
import hieu9779.automate.feature.execution.monitor.*
import hieu9779.automate.feature.execution.service.AccessibilityServiceStateImpl
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

import hieu9779.automate.feature.execution.debug.DebugOverlayHelper
import hieu9779.automate.feature.execution.debug.DebugOverlayControllerImpl

val executionModule = module {
    // Accessibility Service State (for :app module to check connection without direct import)
    single<AccessibilityServiceState> { AccessibilityServiceStateImpl() }

    // Debug Overlay
    single { DebugOverlayHelper(androidContext(), debugStateManager = get()) }
    single<DebugOverlayController> { DebugOverlayControllerImpl(androidContext()) }

    single<GestureDispatcher> { AccessibilityGestureDispatcher() }

    single<HttpClient> { OkHttpMacroHttpClient() }

    // Standalone LaunchApp support; the Ant Container host module overrides
    // this with a Virtual-Display-aware AppLauncher.
    single<hieu9779.automate.core.domain.executor.AppLauncher> {
        hieu9779.automate.feature.execution.executor.StandaloneAppLauncher(androidContext())
    }

    single<ScreenCaptureClient> { RealScreenCaptureClient(screenCaptureRegistry = get()) }
    
    single<ScreenshotProvider> { ScreenCaptureScreenshotProvider(screenCaptureClient = get()) }
    
    single<ActionExecutor> {
        GestureActionExecutor(
            context = androidContext(),
            gestureDispatcher = get(),
            templateDetector = get(),
            templateRepository = get(),
            screenCaptureClient = get(),
            debugOverlayHelper = get(),
            visionRepository = get(),
            httpClient = get(),
            appLauncher = get()
        )
    }
    
    // Error Handling & Monitoring
    single { ErrorHandler() }
    single<AccessibilityServiceMonitor> { AndroidAccessibilityMonitor(androidContext()) }
    single<OrientationChangeDetector> { AndroidOrientationMonitor(androidContext()) }
    single<ScreenStateMonitor> { AndroidScreenMonitor(androidContext()) }
    single<MemoryMonitor> { AndroidMemoryMonitor(androidContext()) }
    single { ErrorNotificationManager(androidContext(), get()) }
    
    // Execution Engine Components
    single { LoopController() }
    single { PauseResumeManager() }
    single {
        ExecutionMonitorCoordinator(
            accessibilityServiceMonitor = get(),
            orientationChangeDetector = get(),
            screenStateMonitor = get(),
            memoryMonitor = get(),
            errorHandler = get(),
            errorNotificationManager = get(),
            executionFailureLogger = get(),
            screenshotProvider = get(),
            analyticsTracker = getOrNull()
        )
    }

    single<ConditionEvaluator> { 
        ConditionEvaluatorImpl(
            context = androidContext(),
            screenCaptureClient = get(),
            templateRepository = get(),
            templateDetector = get(),
            debugOverlayHelper = get(),
            visionRepository = get(),
            settingsRepository = get()
        ) 
    }
    
    // Table Progress Callback for auto-resume
    single<TableProgressCallback> { TableProgressCallbackImpl(macroRepository = get()) }
    
    single<MacroEngine> {
        MacroExecutionEngine(
            context = androidContext(),
            actionExecutor = get(),
            macroRepository = get(),
            executionRecordRepository = get(),
            monitorCoordinator = get(),
            conditionEvaluator = get(),
            loopController = get(),
            pauseResumeManager = get(),
            executionFailureLogger = get(),
            screenshotProvider = get(),
            tableProgressCallback = get(),
            analyticsTracker = getOrNull()
        )
    }

    /**
     * Multi-instance engine factory (Ant Container broadcast runs).
     *
     * The legacy [MacroEngine] single above still serves the overlay/Studio
     * single-run UI, whose components intentionally share one engine. A
     * broadcast run instead calls this factory once per region: every call
     * builds a FRESH [MacroExecutionEngine] with its own LoopController,
     * PauseResumeManager and ExecutionMonitorCoordinator (the shared singles
     * hold per-run state and must never be shared between parallel runs),
     * bound to that region via `boundRegionId`. Stateless collaborators
     * (repositories, action executor, condition evaluator) stay shared; the
     * region routing inside them is resolved per-coroutine from the engine's
     * RegionCoroutineContext, not from shared mutable state.
     */
    factory<(Int?) -> MacroExecutionEngine> {
        val appContext = androidContext()
        val actionExecutor: ActionExecutor = get()
        val macroRepository: hieu9779.automate.core.domain.repository.MacroRepository = get()
        val executionRecordRepository: hieu9779.automate.core.domain.repository.ExecutionRecordRepository = get()
        val conditionEvaluator: ConditionEvaluator = get()
        val executionFailureLogger: hieu9779.automate.core.domain.repository.ExecutionFailureLogger = get()
        val screenshotProvider: ScreenshotProvider = get()
        val tableProgressCallback: TableProgressCallback = get()
        val analyticsTracker: AnalyticsTracker? = getOrNull()
        val accessibilityServiceMonitor: AccessibilityServiceMonitor = get()
        val orientationChangeDetector: OrientationChangeDetector = get()
        val screenStateMonitor: ScreenStateMonitor = get()
        val memoryMonitor: MemoryMonitor = get()
        val errorHandler: ErrorHandler = get()
        val errorNotificationManager: ErrorNotificationManager = get()
        val factoryFn: (Int?) -> MacroExecutionEngine = { regionId ->
            MacroExecutionEngine(
                context = appContext,
                actionExecutor = actionExecutor,
                macroRepository = macroRepository,
                executionRecordRepository = executionRecordRepository,
                monitorCoordinator = ExecutionMonitorCoordinator(
                    accessibilityServiceMonitor = accessibilityServiceMonitor,
                    orientationChangeDetector = orientationChangeDetector,
                    screenStateMonitor = screenStateMonitor,
                    memoryMonitor = memoryMonitor,
                    errorHandler = errorHandler,
                    errorNotificationManager = errorNotificationManager,
                    executionFailureLogger = executionFailureLogger,
                    screenshotProvider = screenshotProvider,
                    analyticsTracker = analyticsTracker
                ),
                conditionEvaluator = conditionEvaluator,
                loopController = LoopController(),
                pauseResumeManager = PauseResumeManager(),
                executionFailureLogger = executionFailureLogger,
                screenshotProvider = screenshotProvider,
                tableProgressCallback = tableProgressCallback,
                analyticsTracker = analyticsTracker,
                boundRegionId = regionId
            )
        }
        factoryFn
    }
    
    factory { ExecuteMacroUseCase(get()) }
    
    viewModel { ExecutionHistoryViewModel(get(), get()) }
}
