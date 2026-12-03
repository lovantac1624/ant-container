package hieu9779.automate.feature.execution.monitor

import android.app.ActivityManager
import android.content.Context
import hieu9779.automate.core.domain.monitor.MemoryMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import timber.log.Timber

class AndroidMemoryMonitor(
    private val context: Context
) : MemoryMonitor {
    
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    
    override fun monitorMemory(intervalMs: Long): Flow<MemoryMonitor.MemoryStatus> = flow {
        while (true) {
            val status = getMemoryStatus()
            emit(status)
            
            if (status.isLowMemory) {
                Timber.w("Low memory detected: ${status.availableMemoryMB}MB available")
            }
            
            delay(intervalMs)
        }
    }
    
    private fun getMemoryStatus(): MemoryMonitor.MemoryStatus {
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        
        val availableMB = memoryInfo.availMem / (1024 * 1024)
        val totalMB = memoryInfo.totalMem / (1024 * 1024)
        val threshold = memoryInfo.threshold / (1024f * 1024f)
        
        return MemoryMonitor.MemoryStatus(
            availableMemoryMB = availableMB,
            totalMemoryMB = totalMB,
            isLowMemory = memoryInfo.lowMemory,
            threshold = threshold
        )
    }
    
    override fun isLowMemory(): Boolean {
        return getMemoryStatus().isLowMemory
    }
}
