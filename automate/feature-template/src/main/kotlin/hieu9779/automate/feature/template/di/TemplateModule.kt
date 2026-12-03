package hieu9779.automate.feature.template.di

import hieu9779.automate.feature.template.library.TemplateLibraryViewModel
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

val templateModule = module {
    // Template Library ViewModel (US-T01, US-1.7 - Group Filter)
    viewModel {
        TemplateLibraryViewModel(
            getAllTemplatesUseCase = get(),
            deleteTemplateUseCase = get(),
            searchTemplatesUseCase = get(),
            updateTemplateUseCase = get(),
            getTemplatesByGroupUseCase = get(),
            macroGroupRepository = get()
        )
    }
}
