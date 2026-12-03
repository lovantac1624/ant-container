package hieu9779.automate.feature.execution.monitor

import android.content.Context
import android.content.res.Configuration
import android.view.OrientationEventListener
import hieu9779.automate.core.domain.monitor.OrientationChangeDetector
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import timber.log.Timber

class AndroidOrientationMonitor(
    private val context: Context
) : OrientationChangeDetector {
    
    override fun observeOrientationChanges(): Flow<Int> = callbackFlow {
        val orientationListener = object : OrientationEventListener(context) {
            private var lastOrientation = context.resources.configuration.orientation
            
            override fun onOrientationChanged(orientation: Int) {
                val currentOrientation = context.resources.configuration.orientation
                
                if (currentOrientation != lastOrientation) {
                    Timber.d("Orientation changed: $lastOrientation -> $currentOrientation")
                    trySend(currentOrientation)
                    lastOrientation = currentOrientation
                }
            }
        }
        
        if (orientationListener.canDetectOrientation()) {
            orientationListener.enable()
        }
        
        awaitClose {
            orientationListener.disable()
        }
    }
    
    override fun getCurrentOrientation(): Int {
        return context.resources.configuration.orientation
    }
    
    override fun isPortrait(): Boolean {
        return getCurrentOrientation() == Configuration.ORIENTATION_PORTRAIT
    }
    
    override fun isLandscape(): Boolean {
        return getCurrentOrientation() == Configuration.ORIENTATION_LANDSCAPE
    }
}
