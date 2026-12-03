package hieu9779.automate.core.data.di

import hieu9779.automate.core.data.manager.DebugStateManagerImpl
import hieu9779.automate.core.data.manager.ExecutionLogManagerImpl
import hieu9779.automate.core.data.repository.AuthRepositoryImpl
import hieu9779.automate.core.data.repository.BillingRepositoryImpl
import hieu9779.automate.core.data.repository.ExecutionRecordRepositoryImpl
import hieu9779.automate.core.data.repository.MacroGroupRepositoryImpl
import hieu9779.automate.core.data.repository.MacroRepositoryImpl
import hieu9779.automate.core.data.repository.TemplateRepositoryImpl
import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.BillingRepository
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.data.repository.SettingsRepositoryImpl
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.debug.DebugStateManager
import hieu9779.automate.core.domain.logging.ExecutionLogManager
import org.koin.dsl.module

val repositoryModule = module {
    
    // DebugStateManager implementation (Singleton)
    single<DebugStateManager> { DebugStateManagerImpl() }
    
    // ExecutionLogManager implementation (Singleton)
    single<ExecutionLogManager> { ExecutionLogManagerImpl() }
    
    // SettingsRepository implementation (Singleton)
    single<SettingsRepository> {
        SettingsRepositoryImpl(
            dataStore = get()
        )
    }

    // MacroRepository implementation (Singleton)
    single<MacroRepository> { 
        MacroRepositoryImpl(
            macroDao = get()
        ) 
    }
    
    // MacroGroupRepository implementation (Singleton)
    single<MacroGroupRepository> {
        MacroGroupRepositoryImpl(
            macroGroupDao = get()
        )
    }
    
    // TemplateRepository implementation (Singleton)
    single<TemplateRepository> { 
        TemplateRepositoryImpl(
            templateDao = get()
        ) 
    }
    
    // ExecutionRecordRepository implementation (Singleton)
    single<ExecutionRecordRepository> {
        ExecutionRecordRepositoryImpl(
            executionRecordDao = get()
        )
    }

    // Offline AuthRepository stub
    single<AuthRepository> { AuthRepositoryImpl() }

    // Offline BillingRepository stub
    single<BillingRepository> { BillingRepositoryImpl() }
}
