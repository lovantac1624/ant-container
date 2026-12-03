package hieu9779.automate.core.detection.di

import hieu9779.automate.core.detection.TemplateMatchingEngine
import hieu9779.automate.core.detection.TextRecognitionEngine
import hieu9779.automate.core.detection.cache.TemplateCache
import hieu9779.automate.core.detection.capture.ScreenCaptureRegistry
import hieu9779.automate.core.detection.capture.ScreenCaptureRegistryImpl
import hieu9779.automate.core.detection.detector.TemplateDetector
import hieu9779.automate.core.detection.repository.VisionRepositoryImpl
import hieu9779.automate.core.detection.util.ImageOptimizer
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.domain.repository.VisionRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val detectionModule = module {
    // Screen Capture Registry (singleton for cross-module screenshot access)
    single<ScreenCaptureRegistry> { ScreenCaptureRegistryImpl() }
    
    // Template Cache with configurable size from settings
    single { 
        val cacheSize = runBlocking { 
            get<SettingsRepository>().templateCacheSize.first() 
        }
        TemplateCache(maxSize = cacheSize) 
    }
    
    // Image Optimizer with configurable max resolution from settings
    single { 
        val maxResolution = runBlocking { 
            get<SettingsRepository>().maxDetectionResolution.first() 
        }
        ImageOptimizer(maxDetectionResolution = maxResolution) 
    }
    
    // Template Matching Engine with density-aware threshold adjustment
    single { 
        TemplateMatchingEngine(
            context = androidContext(),
            templateCache = get(),
            imageOptimizer = get(),
            settingsRepository = get(),
            analyticsTracker = getOrNull()
        ) 
    }
    
    // Text Recognition Engine (OCR via ML Kit)
    single { TextRecognitionEngine(androidContext()) }
    
    // Interface binding for TemplateDetector
    single<TemplateDetector> { get<TemplateMatchingEngine>() }
    
    // VisionRepository implementation (moved from core-data to avoid circular dependency)
    single<VisionRepository> {
        VisionRepositoryImpl(
            templateMatchingEngine = get(),
            textRecognitionEngine = get()
        )
    }
}
