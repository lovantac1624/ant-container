package vn.antcontainer.automate

import android.content.Context
import hieu9779.automate.core.domain.executor.AppLauncher
import hieu9779.automate.feature.execution.executor.StandaloneAppLauncher
import timber.log.Timber
import top.niunaijun.blackbox.BlackBoxCore
import vn.antcontainer.virtualdisplay.VirtualDisplayManager

/**
 * Embedded [AppLauncher] for Ant Container.
 *
 * When the execution targets a Virtual Display region (bound region from
 * [VirtualDisplayTargetManager.effectiveSession] — region binding > Studio
 * pin > selection), the package is launched INSIDE that region: BlackBox
 * user id == region id, with [VirtualDisplayManager.createLaunchOptions]
 * pinning the activity to the session's display id. This is the same launch
 * path VirtualDisplaySessionController uses to start the game on a region.
 * The package must already be installed in that region's BlackBox user
 * (same requirement as the normal game launch).
 *
 * With no VD target it delegates to the standalone launcher (main display).
 */
class VirtualDisplayAppLauncher(
    context: Context
) : AppLauncher {

    private val standalone = StandaloneAppLauncher(context.applicationContext)

    override suspend fun launchApp(packageName: String, regionId: Int?): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession()
        if (session == null) {
            return standalone.launchApp(packageName, regionId)
        }
        return try {
            val core = BlackBoxCore.get()
            if (!core.isInstalled(packageName, session.regionId)) {
                Timber.w("LaunchApp VD: '$packageName' not installed in region ${session.regionId}")
                return false
            }
            val options = VirtualDisplayManager.createLaunchOptions(session.displayId)
            val ok = core.launchApk(packageName, session.regionId, options)
            Timber.i("LaunchApp VD: '$packageName' region=${session.regionId} display=${session.displayId} -> $ok")
            ok
        } catch (e: Exception) {
            Timber.e(e, "LaunchApp VD: launch failed for '$packageName'")
            false
        }
    }

    override suspend fun isAppForeground(packageName: String, regionId: Int?): Boolean {
        val session = VirtualDisplayTargetManager.effectiveSession()
            ?: return standalone.isAppForeground(packageName, regionId)
        return try {
            val processes = BlackBoxCore.getBActivityManager()
                .getRunningAppProcesses(packageName, session.regionId)
            processes != null && !processes.mAppProcessInfoList.isEmpty()
        } catch (e: Exception) {
            Timber.w(e, "LaunchApp VD: foreground check failed for '$packageName'")
            false
        }
    }
}
