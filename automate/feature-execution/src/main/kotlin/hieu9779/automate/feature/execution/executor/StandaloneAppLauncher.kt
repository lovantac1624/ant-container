package hieu9779.automate.feature.execution.executor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import hieu9779.automate.core.domain.executor.AppLauncher
import timber.log.Timber

/**
 * Standalone [AppLauncher]: launches on the device's main display via the
 * platform launch intent. The Ant Container host overrides this binding
 * with a Virtual-Display-aware implementation (see AutoMateHostBridge),
 * which is why this class must stay region-agnostic: [regionId] is ignored
 * here because there is no virtual display in standalone mode.
 */
class StandaloneAppLauncher(
    private val context: Context
) : AppLauncher {

    override suspend fun launchApp(packageName: String, regionId: Int?): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            Timber.w("LaunchApp: no launch intent for '$packageName'")
            return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Timber.e(e, "LaunchApp: startActivity failed for '$packageName'")
            false
        }
    }

    override suspend fun isAppForeground(packageName: String, regionId: Int?): Boolean {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        return try {
            activityManager.runningAppProcesses?.any { process ->
                process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
                    process.processName == packageName
            } ?: false
        } catch (e: Exception) {
            Timber.w(e, "LaunchApp: foreground check failed for '$packageName'")
            false
        }
    }
}
