package hieu9779.automate.feature.macro.di

import hieu9779.automate.feature.macro.list.MacroListViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

/**
 * Koin module for :feature-macro
 * 
 * Note: Use cases are defined in :core-data UseCaseModule for centralized management.
 * This module only contains ViewModel definitions.
 */
val macroModule = module {
    // ViewModels only - use cases are in useCaseModule (:core-data)
    // GalleryRepository is optional (getOrNull) for import indicators
    // Context is needed for auto-migrating old groups with screen dimensions
    viewModel { MacroListViewModel(androidContext(), get(), get(), get(), get(), getOrNull(), getOrNull(), getOrNull(), getOrNull()) }
}
