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
            httpClient = get()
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
    
    factory { ExecuteMacroUseCase(get()) }
    
    viewModel { ExecutionHistoryViewModel(get(), get()) }
}
