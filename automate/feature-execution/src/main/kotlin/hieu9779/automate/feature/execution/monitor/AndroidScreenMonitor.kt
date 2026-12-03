package hieu9779.automate.feature.execution.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import hieu9779.automate.core.domain.monitor.ScreenStateMonitor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import timber.log.Timber

class AndroidScreenMonitor(
    private val context: Context
) : ScreenStateMonitor {
    
    override fun observeScreenState(): Flow<ScreenStateMonitor.ScreenState> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> {
                        Timber.d("Screen turned ON")
                        trySend(ScreenStateMonitor.ScreenState.On)
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        Timber.d("Screen turned OFF")
                        trySend(ScreenStateMonitor.ScreenState.Off)
                    }
                }
            }
        }
        
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        
        context.registerReceiver(receiver, filter)
        
        awaitClose {
            context.unregisterReceiver(receiver)
        }
    }
}
