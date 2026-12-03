package hieu9779.automate.core.data.di

import androidx.room.Room
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import hieu9779.automate.core.data.local.AutoMateDatabase
import hieu9779.automate.core.data.repository.ExecutionLogRepository
import hieu9779.automate.core.domain.repository.ExecutionFailureLogger
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

val dataModule = module {
    
    // DataStore (Singleton)
    single {
        PreferenceDataStoreFactory.create(
            produceFile = { androidContext().preferencesDataStoreFile("settings") }
        )
    }

    // Room Database (Singleton)
    single {
        Room.databaseBuilder(
            androidContext(),
            AutoMateDatabase::class.java,
            "automate.db"
        )
            .addMigrations(
                hieu9779.automate.core.data.local.MIGRATION_4_5,
                hieu9779.automate.core.data.local.MIGRATION_5_6,
                hieu9779.automate.core.data.local.MIGRATION_6_7,
                hieu9779.automate.core.data.local.MIGRATION_7_8,
                hieu9779.automate.core.data.local.MIGRATION_8_9,
                hieu9779.automate.core.data.local.MIGRATION_9_10,
                hieu9779.automate.core.data.local.MIGRATION_10_11,
                hieu9779.automate.core.data.local.MIGRATION_11_12,
                hieu9779.automate.core.data.local.MIGRATION_12_13,
                hieu9779.automate.core.data.local.MIGRATION_13_14,
                hieu9779.automate.core.data.local.MIGRATION_14_15,
                hieu9779.automate.core.data.local.MIGRATION_15_16
            )
            // WARNING: NEVER use fallbackToDestructiveMigration() in production!
            // It will DELETE ALL USER DATA if migration fails
            // .fallbackToDestructiveMigration()
            .build()
    }
    
    // DAOs (Singleton)
    single { get<AutoMateDatabase>().macroDao() }
    single { get<AutoMateDatabase>().templateDao() }
    single { get<AutoMateDatabase>().executionRecordDao() }
    single { get<AutoMateDatabase>().macroGroupDao() }
    single { get<AutoMateDatabase>().executionLogDao() }
    
    // ExecutionLogRepository (Singleton) - also binds to ExecutionFailureLogger interface
    single {
        val packageInfo = androidContext().packageManager.getPackageInfo(
            androidContext().packageName, 
            0
        )
        val appVersion = packageInfo.versionName ?: "unknown"
        
        ExecutionLogRepository(
            context = androidContext(),
            executionLogDao = get(),
            appVersion = appVersion
        )
    } bind ExecutionFailureLogger::class
}
