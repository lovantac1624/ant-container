package vn.antcontainer.automate

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import hieu9779.automate.core.ui.components.navigation.GlassBottomBar
import hieu9779.automate.core.ui.components.navigation.GlassBottomBarItem
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.feature.execution.history.ExecutionDashboardScreen
import hieu9779.automate.feature.execution.history.ExecutionHistoryScreen
import hieu9779.automate.feature.execution.service.AccessibilityHostBridge
import hieu9779.automate.feature.execution.service.ExecutionOverlayService
import hieu9779.automate.feature.macro.list.MacroListScreen
import hieu9779.automate.feature.overlay.FloatingOverlayService
import hieu9779.automate.feature.overlay.ScreenCaptureManager
import hieu9779.automate.feature.overlay.builder.FullScreenBuilderScreen
import hieu9779.automate.feature.template.library.TemplateLibraryScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Embedded Compose Studio for creating, managing, and running AutoMate macros and
 * image/OCR templates inside Ant Container (supporting both Virtual Display and Main Display).
 */
class AutoMateStudioActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TARGET_REGION_ID = "extra_target_region_id"

        @JvmStatic
        fun startForRegion(context: Context, regionId: Int) {
            val intent = Intent(context, AutoMateStudioActivity::class.java).apply {
                putExtra(EXTRA_TARGET_REGION_ID, regionId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AutoMateHostBridge.initIfMainProcess(application)
        syncTargetFromIntent(intent)
        enableEdgeToEdge()
        setContent {
            AutoMateTheme {
                AutoMateStudioContent(onExitStudio = { finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        syncTargetFromIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        VirtualDisplayTargetManager.refreshActiveRegions(this)
    }

    private fun syncTargetFromIntent(intent: Intent?) {
        VirtualDisplayTargetManager.refreshActiveRegions(this)
        val requested = intent?.getIntExtra(EXTRA_TARGET_REGION_ID, -1) ?: -1
        if (requested > 0) {
            VirtualDisplayTargetManager.selectRegion(requested)
        } else if (VirtualDisplayTargetManager.selectedRegionId.value == null) {
            VirtualDisplayTargetManager.autoSelectPreferredRegion(this)
        }
    }
}

private sealed interface StudioRoute {
    @Serializable
    data object MacroList : StudioRoute

    @Serializable
    data class TemplateLibrary(val groupId: String? = null) : StudioRoute

    @Serializable
    data object ExecutionDashboard : StudioRoute

    @Serializable
    data object ExecutionHistory : StudioRoute

    @Serializable
    data class Builder(val macroId: String? = null) : StudioRoute
}

private data class PendingProjectionAction(
    val macroId: String? = null,
    val groupThreshold: Float? = null,
    val sourceWidth: Int? = null,
    val sourceHeight: Int? = null,
    val extraPostDelay: Long = 0L,
    val startCapture: Boolean = false,
    val startBuilder: Boolean = false,
    val builderMacroId: String? = null
)

@Composable
private fun TargetDisplayBar(
    activeRegions: List<VirtualDisplayTargetManager.TargetRegionInfo>,
    selectedRegionId: Int?,
    onSelectRegion: (Int?) -> Unit,
    onRefresh: () -> Unit
) {
    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Làm mới màn hình ảo",
                    modifier = Modifier.size(18.dp)
                )
            }
            activeRegions.forEach { region ->
                val isSelected = selectedRegionId == region.regionId
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectRegion(region.regionId) },
                    label = {
                        Text(
                            text = "VD ${region.label} (${region.width}×${region.height})",
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Tv,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
            FilterChip(
                selected = selectedRegionId == null,
                onClick = { onSelectRegion(null) },
                label = {
                    Text(
                        text = "Màn hình chính",
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Smartphone,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            )
        }
    }
}

@Composable
private fun AutoMateStudioContent(onExitStudio: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingAction by remember { mutableStateOf<PendingProjectionAction?>(null) }

    val selectedRegionId by VirtualDisplayTargetManager.selectedRegionId.collectAsState()
    val activeRegions by VirtualDisplayTargetManager.activeRegions.collectAsState()

    LaunchedEffect(Unit) {
        VirtualDisplayTargetManager.refreshActiveRegions(context)
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pending = pendingAction
        pendingAction = null
        if (result.resultCode == Activity.RESULT_OK && result.data != null && pending != null) {
            ScreenCaptureManager.startCapture(context, result.resultCode, result.data)
            when {
                pending.macroId != null -> {
                    if (pending.groupThreshold != null || pending.sourceWidth != null || pending.extraPostDelay > 0) {
                        ExecutionOverlayService.startForGroup(
                            context,
                            pending.macroId,
                            pending.groupThreshold,
                            pending.sourceWidth,
                            pending.sourceHeight,
                            pending.extraPostDelay
                        )
                    } else {
                        ExecutionOverlayService.start(context, pending.macroId)
                    }
                    activity?.moveTaskToBack(true)
                }
                pending.startCapture -> {
                    FloatingOverlayService.start(context)
                    activity?.moveTaskToBack(true)
                }
                pending.startBuilder -> {
                    FloatingOverlayService.startBuilder(context, pending.builderMacroId)
                    activity?.moveTaskToBack(true)
                }
            }
        }
    }

    fun checkLiveVirtualDisplayOrWarn(): Boolean {
        if (!VirtualDisplayTargetManager.hasLiveVirtualDisplayTarget()) {
            VirtualDisplayTargetManager.refreshActiveRegions(context)
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = "Màn hình ảo đã đóng — hãy mở lại vùng hoặc chọn màn hình khác",
                    duration = SnackbarDuration.Short
                )
            }
            return false
        }
        return true
    }

    fun launchWithAccessibilityAndProjection(
        macroId: String,
        groupThreshold: Float? = null,
        sourceWidth: Int? = null,
        sourceHeight: Int? = null,
        extraPostDelay: Long = 0L
    ) {
        if (!Settings.canDrawOverlays(context)) {
            AutoMateHostBridge.openOverlaySettings(context)
            return
        }
        if (VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            if (!checkLiveVirtualDisplayOrWarn()) {
                return
            }
            if (groupThreshold != null || sourceWidth != null || extraPostDelay > 0L) {
                ExecutionOverlayService.startForGroup(
                    context, macroId, groupThreshold, sourceWidth, sourceHeight, extraPostDelay
                )
            } else {
                ExecutionOverlayService.start(context, macroId)
            }
            activity?.moveTaskToBack(true)
            return
        }
        if (!AccessibilityHostBridge.isConnected()) {
            scope.launch {
                val res = snackbarHostState.showSnackbar(
                    message = "Hãy bật dịch vụ Hỗ trợ tiếp cận (Ant Auto Click) để chạy macro",
                    actionLabel = "Cài đặt",
                    duration = SnackbarDuration.Long
                )
                if (res == SnackbarResult.ActionPerformed) {
                    AutoMateHostBridge.openAccessibilitySettings(context)
                }
            }
            return
        }
        if (ScreenCaptureManager.isCaptureActive()) {
            if (groupThreshold != null || sourceWidth != null || extraPostDelay > 0L) {
                ExecutionOverlayService.startForGroup(
                    context, macroId, groupThreshold, sourceWidth, sourceHeight, extraPostDelay
                )
            } else {
                ExecutionOverlayService.start(context, macroId)
            }
            activity?.moveTaskToBack(true)
        } else if (activity != null) {
            pendingAction = PendingProjectionAction(
                macroId = macroId,
                groupThreshold = groupThreshold,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                extraPostDelay = extraPostDelay
            )
            ScreenCaptureManager.requestPermission(activity, mediaProjectionLauncher)
        }
    }

    val startCaptureOverlay: () -> Unit = {
        if (!Settings.canDrawOverlays(context)) {
            AutoMateHostBridge.openOverlaySettings(context)
        } else if (VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            if (checkLiveVirtualDisplayOrWarn()) {
                FloatingOverlayService.start(context)
                activity?.moveTaskToBack(true)
            }
        } else if (ScreenCaptureManager.isCaptureActive()) {
            FloatingOverlayService.start(context)
            activity?.moveTaskToBack(true)
        } else if (activity != null) {
            pendingAction = PendingProjectionAction(startCapture = true)
            ScreenCaptureManager.requestPermission(activity, mediaProjectionLauncher)
        }
    }

    val startBuilderOverlay: (String?) -> Unit = { macroId ->
        if (!Settings.canDrawOverlays(context)) {
            AutoMateHostBridge.openOverlaySettings(context)
        } else if (VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            if (checkLiveVirtualDisplayOrWarn()) {
                FloatingOverlayService.startBuilder(context, macroId)
                activity?.moveTaskToBack(true)
            }
        } else if (ScreenCaptureManager.isCaptureActive()) {
            FloatingOverlayService.startBuilder(context, macroId)
            activity?.moveTaskToBack(true)
        } else if (activity != null) {
            pendingAction = PendingProjectionAction(startBuilder = true, builderMacroId = macroId)
            ScreenCaptureManager.requestPermission(activity, mediaProjectionLauncher)
        }
    }

    val offlineToast: (String) -> Unit = { _ ->
        Toast.makeText(context, "Chế độ offline: không dùng thư viện đám mây", Toast.LENGTH_SHORT).show()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val dest = navBackStackEntry?.destination
    val isMainTab = dest == null ||
        dest.hasRoute<StudioRoute.MacroList>() ||
        dest.hasRoute<StudioRoute.TemplateLibrary>() ||
        dest.hasRoute<StudioRoute.ExecutionDashboard>()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (isMainTab) {
                TargetDisplayBar(
                    activeRegions = activeRegions,
                    selectedRegionId = selectedRegionId,
                    onSelectRegion = { VirtualDisplayTargetManager.selectRegion(it) },
                    onRefresh = { VirtualDisplayTargetManager.refreshActiveRegions(context) }
                )
            }
        },
        bottomBar = {
            if (isMainTab) {
                val selectedRoute = when {
                    dest?.hasRoute<StudioRoute.TemplateLibrary>() == true -> "templates"
                    dest?.hasRoute<StudioRoute.ExecutionDashboard>() == true -> "history"
                    else -> "macros"
                }
                GlassBottomBar(
                    items = listOf(
                        GlassBottomBarItem(icon = Icons.Filled.PlayCircle, label = "Macro", route = "macros"),
                        GlassBottomBarItem(icon = Icons.Filled.CropFree, label = "Mẫu ảnh", route = "templates"),
                        GlassBottomBarItem(icon = Icons.Filled.History, label = "Lịch sử", route = "history")
                    ),
                    selectedRoute = selectedRoute,
                    onItemSelected = { route ->
                        navController.popBackStack<StudioRoute.MacroList>(inclusive = false)
                        when (route) {
                            "templates" -> navController.navigate(StudioRoute.TemplateLibrary()) { launchSingleTop = true }
                            "history" -> navController.navigate(StudioRoute.ExecutionDashboard) { launchSingleTop = true }
                        }
                    }
                )
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = StudioRoute.MacroList,
            modifier = Modifier.padding(paddingValues)
        ) {
            composable<StudioRoute.MacroList> {
                MacroListScreen(
                    onNavigateToBuilder = { macroId ->
                        navController.navigate(StudioRoute.Builder(macroId))
                    },
                    onStartFloatingBuilder = { startBuilderOverlay(null) },
                    onNavigateToHistory = { navController.navigate(StudioRoute.ExecutionDashboard) },
                    onRunMacro = { macroId -> launchWithAccessibilityAndProjection(macroId) },
                    onNavigateToPublishGroup = offlineToast,
                    onNavigateToPublishUpdate = offlineToast,
                    onNavigateToTemplates = { groupId ->
                        navController.navigate(StudioRoute.TemplateLibrary(groupId))
                    },
                    onNavigateToGroupDetail = offlineToast,
                    onRunGroup = { macroId, threshold, width, height, extraDelay ->
                        launchWithAccessibilityAndProjection(macroId, threshold, width, height, extraDelay)
                    }
                )
            }

            composable<StudioRoute.TemplateLibrary> { backStackEntry ->
                val args = backStackEntry.toRoute<StudioRoute.TemplateLibrary>()
                TemplateLibraryScreen(
                    initialGroupFilter = args.groupId,
                    onNavigateToCapture = startCaptureOverlay
                )
            }

            composable<StudioRoute.ExecutionDashboard> {
                ExecutionDashboardScreen(
                    onNavigateBack = {
                        if (!navController.popBackStack()) onExitStudio()
                    },
                    onViewHistory = { navController.navigate(StudioRoute.ExecutionHistory) }
                )
            }

            composable<StudioRoute.ExecutionHistory> {
                ExecutionHistoryScreen(
                    onNavigateBack = { navController.navigateUp() }
                )
            }

            composable<StudioRoute.Builder> { backStackEntry ->
                val args = backStackEntry.toRoute<StudioRoute.Builder>()
                FullScreenBuilderScreen(
                    macroId = args.macroId,
                    onNavigateBack = { navController.navigateUp() },
                    onStartOverlay = startCaptureOverlay,
                    onTestAction = { startBuilderOverlay(args.macroId) }
                )
            }
        }
    }
}
