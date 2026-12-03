package hieu9779.automate.feature.overlay.di

import hieu9779.automate.core.ui.capture.CaptureCoordinator
import hieu9779.automate.feature.overlay.CaptureCoordinatorImpl
import hieu9779.automate.feature.overlay.capture.TemplateCaptureViewModel
import hieu9779.automate.feature.overlay.builder.FloatingBuilderViewModel
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

val overlayModule = module {
    // CaptureCoordinator - provides capture/overlay functionality to other modules
    single<CaptureCoordinator> { CaptureCoordinatorImpl() }
    
    // TemplateCaptureViewModel (US-T04)
    // Includes MacroGroupRepository for group selection when saving templates
    viewModel { 
        TemplateCaptureViewModel(
            saveTemplateUseCase = get(),
            getTemplateCountUseCase = get(),
            settingsRepository = get(),
            macroGroupRepository = get(),
            analyticsTracker = getOrNull()
        ) 
    }
    
    // FloatingBuilderViewModel
    viewModel {
        FloatingBuilderViewModel(
            macroRepository = get(),
            actionExecutor = get(),
            templateRepository = get(),
            macroExecutionEngine = get(),
            settingsRepository = get(),
            macroGroupRepository = get(),
            analyticsTracker = getOrNull()
        )
    }
}
