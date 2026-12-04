package hieu9779.automate.core.domain.executor

/**
 * Launches an app by package name for the LaunchApp action.
 *
 * Two implementations exist:
 * - Standalone (feature-execution): platform launch intent on the main display.
 * - Embedded Ant Container host: when a Virtual Display region is targeted
 *   (region binding / Studio pin / selection), launches the package INSIDE
 *   that region via BlackBox `launchApk(package, regionId, launchOptions)`
 *   with the session's display id, so the app opens on the virtual display,
 *   not on the host's main display.
 */
interface AppLauncher {
    /**
     * Launch [packageName]. [regionId] is the execution's bound region
     * (ExecutionContext.regionId), or null for unbound/main-display runs.
     * @return true when the launch request was accepted.
     */
    suspend fun launchApp(packageName: String, regionId: Int?): Boolean

    /**
     * Whether [packageName] is currently foreground / running for the given
     * target. Used by LaunchApp's wait-for-foreground polling; may return
     * false when the platform cannot answer cheaply.
     */
    suspend fun isAppForeground(packageName: String, regionId: Int?): Boolean
}
