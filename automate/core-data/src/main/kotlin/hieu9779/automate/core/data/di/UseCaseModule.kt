package hieu9779.automate.core.data.di

import hieu9779.automate.core.data.usecase.SaveTemplateUseCaseImpl
import hieu9779.automate.core.domain.usecase.ConvertOwnImportedGroupsUseCase
import hieu9779.automate.core.domain.usecase.CreateMacroUseCase
import hieu9779.automate.core.domain.usecase.DeleteMacroUseCase
import hieu9779.automate.core.domain.usecase.DeleteOldExecutionRecordsUseCase
import hieu9779.automate.core.domain.usecase.DuplicateMacroUseCase
import hieu9779.automate.core.domain.usecase.DeleteTemplateUseCase
import hieu9779.automate.core.domain.usecase.GetAllMacrosUseCase
import hieu9779.automate.core.domain.usecase.GetAllTemplatesUseCase
import hieu9779.automate.core.domain.usecase.GetExecutionByIdUseCase
import hieu9779.automate.core.domain.usecase.GetExecutionHistoryUseCase
import hieu9779.automate.core.domain.usecase.GetMacroByIdUseCase
import hieu9779.automate.core.domain.usecase.GetTemplateByIdUseCase
import hieu9779.automate.core.domain.usecase.GetTemplateCountUseCase
import hieu9779.automate.core.domain.usecase.LimitCheckerUseCase
import hieu9779.automate.core.domain.usecase.SaveTemplateUseCase
import hieu9779.automate.core.domain.usecase.SearchTemplatesUseCase
import hieu9779.automate.core.domain.usecase.GetTemplatesByGroupUseCase
import hieu9779.automate.core.domain.usecase.UpdateMacroUseCase
import hieu9779.automate.core.domain.usecase.UpdateTemplateUseCase
import hieu9779.automate.core.domain.usecase.auth.ChangePasswordUseCase
import hieu9779.automate.core.domain.usecase.auth.CheckAuthUseCase
import hieu9779.automate.core.domain.usecase.auth.ForgotPasswordUseCase
import hieu9779.automate.core.domain.usecase.auth.GetDevicesUseCase
import hieu9779.automate.core.domain.usecase.auth.GoogleSignInUseCase
import hieu9779.automate.core.domain.usecase.auth.LoginUseCase
import hieu9779.automate.core.domain.usecase.auth.LogoutUseCase
import hieu9779.automate.core.domain.usecase.auth.RegisterUseCase
import hieu9779.automate.core.domain.usecase.auth.RemoveDeviceUseCase
import hieu9779.automate.core.domain.usecase.RunGroupUseCase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val useCaseModule = module {
    // Template Use Cases (US-T01, US-T04)
    factory { GetAllTemplatesUseCase(get()) }
    factory { GetTemplateByIdUseCase(get()) }
    factory { SearchTemplatesUseCase(get()) }
    factory { GetTemplatesByGroupUseCase(get()) }
    factory { DeleteTemplateUseCase(get()) }
    factory<SaveTemplateUseCase> { SaveTemplateUseCaseImpl(get(), get(), androidContext()) }
    factory { GetTemplateCountUseCase(get()) }
    factory { UpdateTemplateUseCase(get()) }

    // Macro Use Cases (US-M01)
    factory { GetAllMacrosUseCase(get()) }
    factory { GetMacroByIdUseCase(get()) }
    factory { CreateMacroUseCase(get()) }
    factory { UpdateMacroUseCase(get()) }
    factory { DeleteMacroUseCase(get()) }
    factory { DuplicateMacroUseCase(get(), get()) }

    // Execution History Use Cases (US-E04)
    factory { GetExecutionHistoryUseCase(get()) }
    factory { GetExecutionByIdUseCase(get()) }
    factory { DeleteOldExecutionRecordsUseCase(get()) }

    // Auth Use Cases
    factory { LoginUseCase(get()) }
    factory { RegisterUseCase(get()) }
    factory { LogoutUseCase(get()) }
    factory { CheckAuthUseCase(get()) }
    factory { GetDevicesUseCase(get()) }
    factory { RemoveDeviceUseCase(get()) }

    // Sprint 2 - Auth Use Cases
    factory { GoogleSignInUseCase(get()) }
    factory { ForgotPasswordUseCase(get()) }
    factory { ChangePasswordUseCase(get()) }

    // Limit Checker Use Case
    factory { LimitCheckerUseCase(get(), get(), get()) }

    // Gallery - Offline group runner & local imported-group converter
    factory { RunGroupUseCase(get(), get()) }
    factory { ConvertOwnImportedGroupsUseCase(get(), get()) }
}
