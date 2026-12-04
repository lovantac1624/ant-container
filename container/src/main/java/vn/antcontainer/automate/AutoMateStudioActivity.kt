package vn.antcontainer.automate

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import hieu9779.automate.core.domain.executor.QuickTestMacroStore
import hieu9779.automate.core.ui.components.navigation.GlassBottomBar
import hieu9779.automate.core.ui.components.navigation.GlassBottomBarItem
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.ThemeMode
import hieu9779.automate.feature.execution.history.ExecutionDashboardScreen
import hieu9779.automate.feature.execution.history.ExecutionHistoryScreen
import hieu9779.automate.feature.execution.service.AccessibilityHostBridge
import hieu9779.automate.feature.execution.service.ExecutionOverlayService
import hieu9779.automate.feature.macro.list.MacroListScreen
import hieu9779.automate.feature.overlay.FloatingOverlayService
import hieu9779.automate.feature.overlay.ScreenCaptureManager
import hieu9779.automate.feature.overlay.builder.FullScreenBuilderScreen
import hieu9779.automate.feature.overlay.capture.CaptureOverlayView
import hieu9779.automate.feature.template.library.TemplateLibraryScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import vn.antcontainer.LaunchDiagnostics
import vn.antcontainer.WebControlLiveGate

/**
 * Embedded Compose Studio for creating, managing, and running AutoMate macros and
 * image/OCR templates inside Ant Container (supporting both Virtual Display and Main Display).
 */
class AutoMateStudioActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TARGET_REGION_ID = "extra_target_region_id"

        /**
         * When present (> 0) the Studio session is PINNED to this region:
         * every Studio operation resolves this region only, the target bar
         * shows a fixed "Máy N" indicator instead of switchable chips, and
         * later changes to the global selection do not move this session.
         */
        const val EXTRA_PINNED_REGION_ID = "extra_pinned_region_id"

        /**
         * Opens the Studio pinned to [regionId] — the entry used by a
         * machine's Virtual Display window (long-press on its 🤖 button) and
         * by the fullscreen/floating-menu equivalents.
         */
        @JvmStatic
        fun startForRegion(context: Context, regionId: Int) {
            val intent = Intent(context, AutoMateStudioActivity::class.java).apply {
                putExtra(EXTRA_TARGET_REGION_ID, regionId)
                putExtra(EXTRA_PINNED_REGION_ID, regionId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /** Region this activity instance is pinned to, or null for the legacy global Studio. */
    private val pinnedRegionState = mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AutoMateHostBridge.initIfMainProcess(application)
        syncTargetFromIntent(intent)
        enableEdgeToEdge()
        setContent {
            // Same always-dark Studio as the in-window host (see
            // AutoMateStudioWindow): background #10101C, surfaces #1A1A2E.
            AutoMateTheme(themeMode = ThemeMode.Dark) {
                val pinnedRegionId by pinnedRegionState
                AutoMateStudioContent(
                    onExitStudio = { finish() },
                    pinnedRegionId = pinnedRegionId
                )
            }
        }
    }

    override fun onDestroy() {
        // The pin belongs to this Studio session: drop it when the session
        // truly ends so a later unpinned launch (or another app component)
        // never inherits a stale pin. Config-change recreations keep it.
        if (isFinishing) {
            VirtualDisplayTargetManager.setStudioPin(null)
        }
        super.onDestroy()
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
        val pinned = intent?.getIntExtra(EXTRA_PINNED_REGION_ID, -1) ?: -1
        if (pinned > 0) {
            // Pinned session: install the pin FIRST so every layer resolves
            // this region even if the global selection moves later; also
            // select it globally for coherence with legacy observers.
            pinnedRegionState.value = pinned
            VirtualDisplayTargetManager.setStudioPin(pinned)
            VirtualDisplayTargetManager.selectRegion(pinned)
            return
        }
        // Unpinned launch: this session follows the global selection, so any
        // pin left over from a previous session must go.
        pinnedRegionState.value = null
        VirtualDisplayTargetManager.setStudioPin(null)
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

/**
 * Fixed target indicator for a PINNED Studio session: the session was opened
 * from one machine's window and works against that machine only, so instead
 * of switchable region chips it shows a single locked "Máy N" label.
 */
@Composable
private fun PinnedTargetBar(
    regionId: Int,
    regionInfo: VirtualDisplayTargetManager.TargetRegionInfo?,
    onRefresh: () -> Unit,
    embedded: Boolean = false
) {
    Surface(
        tonalElevation = 2.dp,
        modifier = if (embedded) {
            // Inside a VD window there is no status bar to inset from.
            Modifier.fillMaxWidth()
        } else {
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
            Icon(
                imageVector = Icons.Filled.Tv,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (regionInfo != null) {
                    "Máy $regionId — ${regionInfo.label} " +
                        "(${regionInfo.width}×${regionInfo.height}) · đã ghim"
                } else {
                    "Máy $regionId · đã ghim"
                },
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/**
 * Parallel-run bar (per-region macros): shows the macro assigned to the
 * selected region with an assign action, a "Chạy tất cả máy" action that
 * starts every region's OWN assigned macro in parallel (see
 * [AutoMateMultiRunner]), per-region status chips and stop affordances.
 * Shown only while a Virtual Display target is selected; Main Display runs
 * are unaffected.
 */
@Composable
private fun MultiInstanceBar(
    statuses: Map<Int, AutoMateInstanceRegistry.Status>,
    selectedRegionId: Int?,
    assignedMacroName: String?,
    onAssign: () -> Unit,
    onRunRegion: () -> Unit,
    onRunAll: () -> Unit,
    onStopAll: () -> Unit,
    onStopRegion: (Int) -> Unit,
    onPauseRegion: (Int) -> Unit,
    onResumeRegion: (Int) -> Unit,
    pinnedRegionId: Int? = null
) {
    // In a pinned session the bar speaks for the pinned machine only: the
    // run-all/stop-all row and other machines' status chips are hidden.
    val visibleStatuses = if (pinnedRegionId != null) {
        statuses.filterKeys { it == pinnedRegionId }
    } else {
        statuses
    }
    Surface(tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            if (selectedRegionId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Máy $selectedRegionId: ${assignedMacroName ?: "Chưa gán macro"}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    TextButton(onClick = onAssign) {
                        Text("Gán macro")
                    }
                    if (assignedMacroName != null) {
                        TextButton(onClick = onRunRegion) {
                            Text("Chạy máy này")
                        }
                    }
                    // Pause/resume for THIS machine's live instance: they
                    // act on the region's MultiRunner instance directly.
                    // (This bar renders in the activity session only; the
                    // embedded Studio hides it — its run controls are the
                    // macro's native floating control.)
                    val selectedStatus = statuses[selectedRegionId]
                    if (selectedStatus?.state == AutoMateInstanceRegistry.State.RUNNING) {
                        TextButton(onClick = { onPauseRegion(selectedRegionId) }) {
                            Text("⏸ Tạm dừng")
                        }
                    }
                    if (selectedStatus?.state == AutoMateInstanceRegistry.State.PAUSED) {
                        TextButton(onClick = { onResumeRegion(selectedRegionId) }) {
                            Text("▶ Tiếp tục")
                        }
                    }
                }
            }
            if (pinnedRegionId == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRunAll) {
                        Text("Chạy tất cả máy")
                    }
                    if (statuses.values.any {
                            it.state == AutoMateInstanceRegistry.State.RUNNING ||
                                it.state == AutoMateInstanceRegistry.State.QUEUED ||
                                it.state == AutoMateInstanceRegistry.State.PAUSED
                        }
                    ) {
                        TextButton(onClick = onStopAll) {
                            Text("Dừng tất cả")
                        }
                    }
                }
            }
            if (visibleStatuses.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    visibleStatuses.entries.sortedBy { it.key }.forEach { (regionId, status) ->
                        val active = status.state == AutoMateInstanceRegistry.State.RUNNING ||
                            status.state == AutoMateInstanceRegistry.State.QUEUED ||
                            status.state == AutoMateInstanceRegistry.State.PAUSED
                        FilterChip(
                            selected = status.state == AutoMateInstanceRegistry.State.RUNNING,
                            onClick = { if (active) onStopRegion(regionId) },
                            label = {
                                Text(
                                    text = "Máy $regionId: ${status.state.name}" +
                                        if (active) " (chạm để dừng)" else "",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * The full Studio UI. Rendered full-screen by [AutoMateStudioActivity],
 * and — with [embedded] = true — inside a machine's Virtual Display
 * window by [AutoMateStudioWindow]. Embedded sessions are always pinned
 * to their window's region and differ from the activity session in these
 * ways: (1) there is no ActivityResultRegistryOwner in the window hosts,
 * so the media-projection launcher is not registered (embedded flows
 * always resolve the VD target directly and never need it); (2) Run goes
 * through the legacy [ExecutionOverlayService] — the macro's own native
 * floating control, exactly like the standalone app, but hosted INSIDE
 * this machine's VD window at the VD-proportional scale — gated by a
 * live VD target and the Web Control interlock (see
 * [AutoMateEmbeddedRunPolicy]); no draw-overlays permission is involved,
 * the control never touches the system overlay; the Studio window hides
 * on a successful start so the machine and the floating control are
 * visible; (3) neither the pinned-target bar nor the multi-instance bar
 * is shown — the machine is implicit (this window IS that machine's
 * Studio), assignments and per-region runner controls belong to the
 * activity session, and run controls live on the floating control;
 * (4) the host surface is never moved to back.
 */
@Composable
internal fun AutoMateStudioContent(
    onExitStudio: () -> Unit,
    pinnedRegionId: Int? = null,
    embedded: Boolean = false
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val navController = rememberNavController()
    // A macro just saved by this region's touch recorder opens straight
    // in the Builder: the recorder publishes (regionId, macroId) to the
    // hub after its insert lands and re-shows this Studio; the effect
    // fires when the (previously hidden) composition resumes and sees
    // the replayed value. Embedded-only — the recorder exists only
    // inside VD windows (see AutoMateRecorderHub's standalone note).
    val savedRecorderMacro by AutoMateRecorderHub.savedMacro.collectAsState()
    LaunchedEffect(savedRecorderMacro) {
        val saved = savedRecorderMacro ?: return@LaunchedEffect
        if (embedded && pinnedRegionId != null && saved.first == pinnedRegionId) {
            AutoMateRecorderHub.consumeSavedMacro(saved.first, saved.second)
            navController.navigate(StudioRoute.Builder(saved.second))
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingAction by remember { mutableStateOf<PendingProjectionAction?>(null) }

    val globalSelectedRegionId by VirtualDisplayTargetManager.selectedRegionId.collectAsState()
    // In a pinned session EVERYTHING in this content resolves the pinned
    // region; the global selection is only the fallback for unpinned Studio.
    val selectedRegionId = pinnedRegionId ?: globalSelectedRegionId
    val activeRegions by VirtualDisplayTargetManager.activeRegions.collectAsState()
    val multiStatuses by AutoMateMultiRunner.statuses.collectAsState()
    var showAssignPicker by remember { mutableStateOf(false) }
    var showRecordModeChooser by remember { mutableStateOf(false) }
    // In-window region picker state (embedded sessions only — see
    // AutoMateEmbeddedRunPolicy.regionPickerRoute and
    // startInWindowRegionPick below): the pinned region's captured VD
    // frame awaiting a drag selection, plus the Builder callback the
    // selection must be delivered to. Both stay null in the activity
    // session, which never receives the picker hook.
    var regionPickFrame by remember { mutableStateOf<Bitmap?>(null) }
    var regionPickCallback by remember { mutableStateOf<((Rect) -> Unit)?>(null) }
    var regionPickBusy by remember { mutableStateOf(false) }
    val regionCaptureProvider = remember { VirtualDisplayScreenCaptureProvider() }
    var allMacros by remember {
        mutableStateOf<List<hieu9779.automate.core.domain.model.Macro>>(emptyList())
    }
    // Region -> macro assignments (persisted in SharedPreferences).
    var assignmentSnapshot by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(selectedRegionId, showAssignPicker) {
        assignmentSnapshot = AutoMateRegionAssignments.shared(context).snapshot()
    }

    fun loadMacros() {
        scope.launch {
            try {
                val repo = org.koin.core.context.GlobalContext.get()
                    .get<hieu9779.automate.core.domain.repository.MacroRepository>()
                allMacros = repo.getAllMacros().first()
            } catch (t: Throwable) {
                allMacros = emptyList()
            }
        }
    }

    LaunchedEffect(Unit) {
        VirtualDisplayTargetManager.refreshActiveRegions(context)
        loadMacros()
    }

    fun handleProjectionResult(resultCode: Int, data: Intent?) {
        val pending = pendingAction
        pendingAction = null
        if (resultCode == Activity.RESULT_OK && data != null && pending != null) {
            ScreenCaptureManager.startCapture(context, resultCode, data)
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

    // The launcher can only be registered when an
    // ActivityResultRegistryOwner exists — true for the activity session,
    // false for the in-window (embedded) hosts (a WindowManager overlay /
    // a plain Activity), where rememberLauncherForActivityResult would
    // throw during composition. `embedded` is constant for the lifetime
    // of a given composition, so the conditional call is stable. Embedded
    // sessions are pinned to a Virtual Display and never reach the
    // projection flow (their runs resolve the VD target directly); every
    // use below is additionally guarded so a null launcher is never
    // dereferenced.
    val mediaProjectionLauncher = if (embedded) {
        null
    } else {
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            handleProjectionResult(result.resultCode, result.data)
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

    /**
     * Web Control interlock for Studio-initiated runs (single-run, builder
     * test, capture overlay): the same rule as the per-window 🤖 toggle and
     * the multi-runner — a region is blocked only while a customer is
     * ACTUALLY connected to it (WebControlLiveGate.isRegionViewerActive).
     * The region checked is the session's effective target: the pinned
     * region in a pinned session, the selected region otherwise.
     */
    fun checkWebControlInterlockOrWarn(): Boolean {
        val regionId = VirtualDisplayTargetManager.legacyTargetRegionId() ?: return true
        if (WebControlLiveGate.isRegionViewerActive(regionId)) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = "Máy $regionId đang có khách Web Control — không chạy AutoMate được",
                    duration = SnackbarDuration.Short
                )
            }
            return false
        }
        return true
    }

    /**
     * Embedded (in-window) run: starts [macroId] through the ORIGINAL
     * [ExecutionOverlayService], so the macro's own native floating
     * control appears (floating button → Run Macro Variables/Configuration
     * panel → pause/resume/stop while running), exactly like the
     * standalone AutoMate app — except the control is hosted INSIDE this
     * machine's VD window at the VD-proportional scale, via the
     * startInWindow entries: the region is bound into the start intent,
     * so the control attaches to THIS window even if the Studio pin
     * later moves to another machine, and nothing is added to the
     * system WindowManager. Hosting in-app needs no draw-overlays
     * permission, so there is no permission gate here. NOT the
     * MultiRunner: the legacy engine is a single global instance, but its
     * capture/gesture layers resolve
     * [VirtualDisplayTargetManager.effectiveRegionId], and the service's
     * host-region report installs the target manager's execution lease
     * for THIS window's region for the control's whole lifetime — the
     * Studio pin alone could not carry the run, because the successful
     * start below hides the Studio (onExitStudio) and hiding clears the
     * pin, which used to leave the run targetless: taps fell back to
     * the host display and template scans captured nothing (field
     * failure 2026-12-04).
     *
     * Gates (see [AutoMateEmbeddedRunPolicy.startGate], first failure
     * wins): a macro already executing through the legacy engine blocks
     * a second start (the single engine's overlay would otherwise be
     * re-targeted mid-run); then the same live-VD and Web Control
     * interlock checks as every other start path. Group-run overrides
     * are forwarded to [ExecutionOverlayService.startForGroupInWindow].
     * On a successful start the Studio window hides (via onExitStudio)
     * so the machine and the floating control are visible.
     */
    /**
     * Evaluates the embedded start gates (see
     * [AutoMateEmbeddedRunPolicy.startGate], first failure wins),
     * rendering the established warning for the failing gate. Returns
     * true when the start may proceed. Shared by the list run and the
     * Builder Quick Test: both start through the same
     * ExecutionOverlayService, so both honour the same busy-engine /
     * live-VD / Web Control interlock rules.
     */
    fun embeddedStartGateOrWarn(): Boolean {
        val gate = AutoMateEmbeddedRunPolicy.startGate(
            legacyAlreadyExecuting = ExecutionOverlayService.isExecuting,
            hasLiveVdTarget = VirtualDisplayTargetManager.hasLiveVirtualDisplayTarget(),
            viewerActive = VirtualDisplayTargetManager.legacyTargetRegionId()
                ?.let { WebControlLiveGate.isRegionViewerActive(it) } ?: false
        )
        return when (gate) {
            AutoMateEmbeddedRunPolicy.StartGate.LEGACY_ALREADY_EXECUTING -> {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = "Đang có macro chạy bằng nút nổi AutoMate — hãy dừng macro đó trước",
                        duration = SnackbarDuration.Short
                    )
                }
                false
            }
            AutoMateEmbeddedRunPolicy.StartGate.VD_NOT_LIVE -> {
                // Renders the established "VD closed" warning.
                checkLiveVirtualDisplayOrWarn()
                false
            }
            AutoMateEmbeddedRunPolicy.StartGate.VIEWER_ACTIVE -> {
                // Renders the established Web Control interlock warning.
                checkWebControlInterlockOrWarn()
                false
            }
            AutoMateEmbeddedRunPolicy.StartGate.START -> true
        }
    }

    fun launchEmbeddedLegacyRun(
        macroId: String,
        groupThreshold: Float? = null,
        sourceWidth: Int? = null,
        sourceHeight: Int? = null,
        extraPostDelay: Long = 0L
    ) {
        // Embedded sessions are always pinned; without a pin there is no
        // machine to run on.
        val regionId = pinnedRegionId ?: return
        if (!embeddedStartGateOrWarn()) return
        // A list run takes the screen on its own terms — the user
        // reopens the Studio by hand afterwards, there is no automatic
        // restore — so it supersedes any pending Quick Test restore
        // for this region (see AutoMateQuickTestHub): the mark must
        // not resurrect the Studio when THIS run's control detaches.
        AutoMateQuickTestHub.clear(regionId)
        when (AutoMateEmbeddedRunPolicy.serviceEntry(groupThreshold, sourceWidth, extraPostDelay)) {
            AutoMateEmbeddedRunPolicy.ServiceEntry.GROUP ->
                ExecutionOverlayService.startForGroupInWindow(
                    context, macroId, regionId, groupThreshold, sourceWidth, sourceHeight, extraPostDelay
                )
            AutoMateEmbeddedRunPolicy.ServiceEntry.PLAIN ->
                ExecutionOverlayService.startInWindow(context, macroId, regionId)
        }
        onExitStudio()
    }

    /**
     * Embedded Builder Quick Test: runs the macro the Builder built
     * from its CURRENT editor buffer (unsaved changes included)
     * through the same in-window ExecutionOverlayService as a list
     * run — but as a quick-test session (see
     * [ExecutionOverlayService.EXTRA_QUICK_TEST]): the buffer is
     * staged in [QuickTestMacroStore] (never persisted — the saved
     * list must not gain a phantom "Test Macro"), the service executes
     * it immediately with the editor's variable values and no
     * variable panel, and when the run ends the service dismisses its
     * control, whose detach makes this window's controller restore
     * the Studio on the Builder (see [AutoMateQuickTestHub]).
     *
     * The historical Quick Test executed the buffer directly on the
     * shared engine from the Builder's ViewModel: no Studio hide, no
     * target lease, no floating control — inside a machine the test
     * ran invisibly behind the still-open Studio (field report
     * 2026-12-04). The standalone Studio keeps that direct path (see
     * [AutoMateEmbeddedRunPolicy.quickTestRoute]).
     */
    fun launchEmbeddedQuickTest(macro: hieu9779.automate.core.domain.model.Macro) {
        // Embedded sessions are always pinned; without a pin there is no
        // machine to run on.
        val regionId = pinnedRegionId ?: return
        LaunchDiagnostics.record(
            "AutoMateVD quick test tapped: region=$regionId " +
                "route=${AutoMateEmbeddedRunPolicy.quickTestRoute(embedded)} " +
                "actions=${macro.actions.size}"
        )
        if (!embeddedStartGateOrWarn()) {
            LaunchDiagnostics.record(
                "AutoMateVD quick test REFUSED: region=$regionId reason=start-gate-blocked"
            )
            return
        }
        QuickTestMacroStore.stage(macro)
        AutoMateQuickTestHub.markStarted(regionId)
        ExecutionOverlayService.startQuickTestInWindow(context, macro.id, regionId)
        onExitStudio()
    }

    fun launchWithAccessibilityAndProjection(
        macroId: String,
        groupThreshold: Float? = null,
        sourceWidth: Int? = null,
        sourceHeight: Int? = null,
        extraPostDelay: Long = 0L
    ) {
        if (AutoMateEmbeddedRunPolicy.runPath(embedded) ==
            AutoMateEmbeddedRunPolicy.RunPath.EMBEDDED_LEGACY_SERVICE
        ) {
            launchEmbeddedLegacyRun(macroId, groupThreshold, sourceWidth, sourceHeight, extraPostDelay)
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            AutoMateHostBridge.openOverlaySettings(context)
            return
        }
        if (VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            if (!checkLiveVirtualDisplayOrWarn()) {
                return
            }
            if (!checkWebControlInterlockOrWarn()) {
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
        } else if (activity != null && mediaProjectionLauncher != null) {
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
            if (checkLiveVirtualDisplayOrWarn() && checkWebControlInterlockOrWarn()) {
                FloatingOverlayService.start(context)
                if (!embedded) activity?.moveTaskToBack(true)
            }
        } else if (ScreenCaptureManager.isCaptureActive()) {
            FloatingOverlayService.start(context)
            if (!embedded) activity?.moveTaskToBack(true)
        } else if (activity != null && mediaProjectionLauncher != null) {
            pendingAction = PendingProjectionAction(startCapture = true)
            ScreenCaptureManager.requestPermission(activity, mediaProjectionLauncher)
        }
    }

    val startBuilderOverlay: (String?) -> Unit = { macroId ->
        if (!Settings.canDrawOverlays(context)) {
            AutoMateHostBridge.openOverlaySettings(context)
        } else if (VirtualDisplayTargetManager.isTargetingVirtualDisplay()) {
            if (checkLiveVirtualDisplayOrWarn() && checkWebControlInterlockOrWarn()) {
                FloatingOverlayService.startBuilder(context, macroId)
                if (!embedded) activity?.moveTaskToBack(true)
            }
        } else if (ScreenCaptureManager.isCaptureActive()) {
            FloatingOverlayService.startBuilder(context, macroId)
            if (!embedded) activity?.moveTaskToBack(true)
        } else if (activity != null && mediaProjectionLauncher != null) {
            pendingAction = PendingProjectionAction(startBuilder = true, builderMacroId = macroId)
            ScreenCaptureManager.requestPermission(activity, mediaProjectionLauncher)
        }
    }

    val offlineToast: (String) -> Unit = { _ ->
        Toast.makeText(context, "Chế độ offline: không dùng thư viện đám mây", Toast.LENGTH_SHORT).show()
    }

    fun launchAllAssigned() {
        // Runner instances are headless: the overlay-permission gate only
        // applies to the activity session (whose single-run path uses the
        // overlay execution service).
        if (!embedded && !Settings.canDrawOverlays(context)) {
            AutoMateHostBridge.openOverlaySettings(context)
            return
        }
        val started = AutoMateMultiRunner.startAll()
        scope.launch {
            snackbarHostState.showSnackbar(
                message = if (started > 0) {
                    "Đã bắt đầu chạy $started máy, mỗi máy macro riêng của nó " +
                        "(tối đa ${AutoMateMultiRunner.MAX_INSTANCES} máy cùng lúc)"
                } else {
                    "Không máy nào sẵn sàng — kiểm tra máy đã gán macro chưa"
                },
                duration = SnackbarDuration.Short
            )
        }
        if (started > 0 && !embedded) {
            activity?.moveTaskToBack(true)
        }
    }

    // Recorder mode chooser: coordinate mode replays the recorded
    // points; image mode captures a template crop at each tap and the
    // step becomes TapOnTemplate (see AutoMateRecorderController).
    //
    // Presentation is host-dependent (see
    // [AutoMateEmbeddedRunPolicy.recordChooserPresentation]): EMBEDDED
    // sessions render the chooser as an INLINE expanding section in
    // the top bar, under the recorder row (see the topBar below) —
    // NOT as a dialog. The dialog form used to be emitted here, at
    // the content root BEFORE the Scaffold: an in-composition dialog
    // emitted there is drawn and hit-tested UNDER the opaque Scaffold
    // composed after it, so in both embedded hosts it was invisible
    // and unclickable and the recorder could not be started at all
    // (field failure 2026-12-04, build 3c4c884: "không bấm vào chế độ
    // hình ảnh được", zero recorder lines in the log). Only the
    // standalone Activity session — where this state can be reached
    // from a pinned session — keeps the platform dialog below, whose
    // own window is unaffected by composition order.
    val startRecordingWithMode: (RecorderMode) -> Unit = { recordMode ->
        val recordRegion = pinnedRegionId
        showRecordModeChooser = false
        LaunchDiagnostics.record(
            "AutoMateVD recorder mode selected: region=$recordRegion mode=$recordMode"
        )
        if (recordRegion == null) {
            LaunchDiagnostics.record(
                "AutoMateVD recorder start REFUSED: no pinned region (mode=$recordMode)"
            )
        } else if (!checkWebControlInterlockOrWarn()) {
            LaunchDiagnostics.record(
                "AutoMateVD recorder start REFUSED: region=$recordRegion " +
                    "reason=web-control-viewer-active"
            )
        } else {
            LaunchDiagnostics.record(
                "AutoMateVD recorder start requested: region=$recordRegion mode=$recordMode"
            )
            val started = AutoMateRecorderHub
                .controllerFor(recordRegion)
                ?.startRecording(recordMode) == true
            if (started) {
                onExitStudio()
            } else {
                LaunchDiagnostics.record(
                    "AutoMateVD recorder start REFUSED: region=$recordRegion " +
                        "reason=controller-missing-or-already-recording"
                )
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = "Không bắt đầu ghi được — máy $recordRegion đang ghi hoặc cửa sổ của máy chưa sẵn sàng",
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }
    if (showRecordModeChooser && pinnedRegionId != null &&
        AutoMateEmbeddedRunPolicy.recordChooserPresentation(embedded) ==
        AutoMateEmbeddedRunPolicy.RecordChooserPresentation.PLATFORM_DIALOG
    ) {
        HostedAlertDialog(
            onDismissRequest = { showRecordModeChooser = false },
            title = { Text("Ghi thao tác — chọn kiểu") },
            text = {
                Column {
                    TextButton(onClick = { startRecordingWithMode(RecorderMode.COORDINATE) }) {
                        Text("Theo tọa độ — chạy lại đúng điểm đã chạm")
                    }
                    TextButton(onClick = { startRecordingWithMode(RecorderMode.IMAGE) }) {
                        Text("Theo hình ảnh — chụp hình tại chỗ chạm, chạy theo hình (nút di chuyển vẫn bấm được)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRecordModeChooser = false }) { Text("Đóng") }
            }
        )
    }

    /**
     * In-window region picker for the embedded Studio's Builder
     * ("Pick Region" in the condition / action editors). The
     * Studio-hosted Builder (FullScreenBuilderScreen) historically
     * received an EMPTY onPickRegion stub — the working picker exists
     * only in the FloatingOverlayService builder, which an embedded
     * session must never start (it would draw on the HOST display) —
     * so the tap silently did nothing (field report 2026-12-04).
     * Here the picker stays inside the machine's window: capture the
     * pinned region's CURRENT VD frame, then show the shared
     * CaptureOverlayView drag-select over it as an in-composition
     * overlay on top of the Studio (rendered after the Scaffold at
     * the end of this content — the 73f2645 z-order lesson). The
     * Builder composition underneath is never navigated away, so the
     * editor is still open when the rect is delivered; CaptureOverlay
     * returns the selection in bitmap pixels, which ARE frame pixels
     * (the capture is produced at the session's frame size), and
     * [AutoMateEmbeddedRunPolicy.mapPickedRectToFrame] keeps that
     * guarantee explicit. Only wired into the Builder when
     * [AutoMateEmbeddedRunPolicy.regionPickerRoute] says IN_WINDOW;
     * the activity session keeps its existing (stub) behaviour.
     */
    val startInWindowRegionPick: ((Rect) -> Unit) -> Unit = { onPicked ->
        val regionId = pinnedRegionId
        when {
            AutoMateEmbeddedRunPolicy.regionPickerRoute(embedded) !=
                AutoMateEmbeddedRunPolicy.RegionPickerRoute.IN_WINDOW || regionId == null -> {
                LaunchDiagnostics.record(
                    "AutoMateVD region picker REFUSED: region=$regionId " +
                        "reason=not-embedded-or-unpinned"
                )
            }
            regionPickBusy || regionPickFrame != null -> {
                LaunchDiagnostics.record(
                    "AutoMateVD region picker REFUSED: region=$regionId reason=already-open"
                )
            }
            else -> {
                LaunchDiagnostics.record(
                    "AutoMateVD region picker opened: region=$regionId presentation=IN_WINDOW"
                )
                regionPickBusy = true
                regionCaptureProvider.captureForRegion(regionId) { bitmap ->
                    regionPickBusy = false
                    if (bitmap == null) {
                        LaunchDiagnostics.record(
                            "AutoMateVD region picker REFUSED: region=$regionId " +
                                "reason=frame-capture-failed"
                        )
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = "Không chụp được khung hình máy $regionId — hãy mở lại máy rồi thử lại",
                                duration = SnackbarDuration.Short
                            )
                        }
                    } else {
                        regionPickCallback = onPicked
                        regionPickFrame = bitmap
                    }
                }
            }
        }
    }

    val assignRegionCandidate = selectedRegionId
    if (showAssignPicker && assignRegionCandidate != null) {
        val assignRegion = assignRegionCandidate
        HostedAlertDialog(
            onDismissRequest = { showAssignPicker = false },
            title = { Text("Gán macro cho máy $assignRegion") },
            text = {
                Column {
                    Text("Máy này sẽ chạy macro được gán mỗi khi bấm Chạy tất cả máy:")
                    allMacros.filter { it.isEnabled }.forEach { macro ->
                        TextButton(onClick = {
                            AutoMateRegionAssignments.shared(context).assign(assignRegion, macro.id)
                            assignmentSnapshot =
                                AutoMateRegionAssignments.shared(context).snapshot()
                            showAssignPicker = false
                        }) {
                            Text(macro.name)
                        }
                    }
                    if (allMacros.none { it.isEnabled }) {
                        Text("Chưa có macro nào")
                    }
                    if (assignmentSnapshot[assignRegion] != null) {
                        TextButton(onClick = {
                            AutoMateRegionAssignments.shared(context).clear(assignRegion)
                            assignmentSnapshot =
                                AutoMateRegionAssignments.shared(context).snapshot()
                            showAssignPicker = false
                        }) {
                            Text("Bỏ gán")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAssignPicker = false }) { Text("Đóng") }
            }
        )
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
            // Embedded (in-window) Studio shows NEITHER bar: the pinned
            // bar is redundant (this window is that machine's Studio) and
            // the multi-instance bar's assignment/run controls belong to
            // the activity session — embedded run controls live on the
            // macro's native floating control instead. The one embedded
            // exception is the recorder row below.
            if (isMainTab && embedded && pinnedRegionId != null) {
                // Touch recorder entry: embedded VD windows are the
                // only place recording exists (the app owns that touch
                // stream; standalone has no observe-only touch path —
                // see AutoMateRecorderHub). Starting hides the Studio
                // (onExitStudio) so the user touches the game itself;
                // the recorder's own floating control (Stop / naming)
                // lives in the window's overlay container meanwhile.
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = {
                                val opening = !showRecordModeChooser
                                LaunchDiagnostics.record(
                                    "AutoMateVD recorder entry tapped: " +
                                        "region=$pinnedRegionId chooserOpen=$opening"
                                )
                                showRecordModeChooser = opening
                                if (opening) {
                                    LaunchDiagnostics.record(
                                        "AutoMateVD recorder chooser shown: " +
                                            "region=$pinnedRegionId presentation=INLINE_SECTION"
                                    )
                                }
                            }) {
                                Text("⏺ Ghi thao tác")
                            }
                            Text(
                                text = "Ghi lại thao tác chạm trên máy này thành macro mới",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        // Inline mode chooser (embedded only — see
                        // AutoMateEmbeddedRunPolicy
                        // .recordChooserPresentation): expanding this
                        // section inside the Scaffold's top bar keeps
                        // the options visible and clickable in both
                        // embedded hosts; the previous dialog form was
                        // composed before the Scaffold and rendered
                        // underneath it.
                        if (showRecordModeChooser) {
                            HorizontalDivider()
                            TextButton(
                                onClick = { startRecordingWithMode(RecorderMode.COORDINATE) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Theo tọa độ — chạy lại đúng điểm đã chạm")
                            }
                            TextButton(
                                onClick = { startRecordingWithMode(RecorderMode.IMAGE) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Theo hình ảnh — chụp hình tại chỗ chạm, chạy theo hình (nút di chuyển vẫn bấm được)")
                            }
                            TextButton(
                                onClick = { showRecordModeChooser = false },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Đóng")
                            }
                        }
                    }
                }
            }
            if (isMainTab && !embedded) {
                Column {
                    if (pinnedRegionId != null) {
                        PinnedTargetBar(
                            regionId = pinnedRegionId,
                            regionInfo = activeRegions.firstOrNull {
                                it.regionId == pinnedRegionId
                            },
                            onRefresh = {
                                VirtualDisplayTargetManager.refreshActiveRegions(context)
                            },
                            embedded = embedded
                        )
                    } else {
                        TargetDisplayBar(
                            activeRegions = activeRegions,
                            selectedRegionId = selectedRegionId,
                            onSelectRegion = { VirtualDisplayTargetManager.selectRegion(it) },
                            onRefresh = { VirtualDisplayTargetManager.refreshActiveRegions(context) }
                        )
                    }
                    val selectedRegion = selectedRegionId
                    if (selectedRegion != null) {
                        val assignedId = assignmentSnapshot[selectedRegion]
                        MultiInstanceBar(
                            statuses = multiStatuses,
                            selectedRegionId = selectedRegion,
                            assignedMacroName = allMacros.firstOrNull { it.id == assignedId }?.name
                                ?: assignedId,
                            onAssign = {
                                loadMacros()
                                showAssignPicker = true
                            },
                            onRunRegion = {
                                AutoMateMultiRunner.start(selectedRegion)
                            },
                            onRunAll = { launchAllAssigned() },
                            onStopAll = { AutoMateMultiRunner.stopAll() },
                            onStopRegion = { AutoMateMultiRunner.stop(it) },
                            onPauseRegion = { AutoMateMultiRunner.pause(it) },
                            onResumeRegion = { AutoMateMultiRunner.resume(it) },
                            pinnedRegionId = pinnedRegionId
                        )
                    }
                }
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
                    onStartFloatingBuilder = {
                        // Embedded (in-window) Studio: the Builder must
                        // open INSIDE this machine's window via the
                        // Studio's own navigation — the floating overlay
                        // builder would cover the HOST display (field
                        // report 2026-12-04: "không nằm trong máy ảo").
                        // Standalone keeps the floating builder.
                        when (AutoMateEmbeddedRunPolicy.builderOpenRoute(embedded)) {
                            AutoMateEmbeddedRunPolicy.BuilderOpenRoute.IN_WINDOW_NAVIGATION ->
                                navController.navigate(StudioRoute.Builder(null))
                            AutoMateEmbeddedRunPolicy.BuilderOpenRoute.FLOATING_OVERLAY_SERVICE ->
                                startBuilderOverlay(null)
                        }
                    },
                    onNavigateToHistory = { navController.navigate(StudioRoute.ExecutionDashboard) },
                    onRunMacro = { macroId -> launchWithAccessibilityAndProjection(macroId) },
                    onNavigateToPublishGroup = offlineToast,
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
                    onNavigateToCapture = startCaptureOverlay,
                    embedded = embedded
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
                    // Embedded: Pick Region opens the in-window picker
                    // over this machine's VD frame (see
                    // startInWindowRegionPick). Activity: no hook —
                    // the Builder keeps its existing stub behaviour.
                    onPickRegion = when (
                        AutoMateEmbeddedRunPolicy.regionPickerRoute(embedded)
                    ) {
                        AutoMateEmbeddedRunPolicy.RegionPickerRoute.IN_WINDOW ->
                            startInWindowRegionPick
                        AutoMateEmbeddedRunPolicy.RegionPickerRoute.HOST_EXISTING -> null
                    },
                    // Embedded: Quick Test runs the editor buffer
                    // through the in-window execution control (see
                    // launchEmbeddedQuickTest). Activity: no hook —
                    // the Builder keeps its direct engine test.
                    onQuickTest = when (
                        AutoMateEmbeddedRunPolicy.quickTestRoute(embedded)
                    ) {
                        AutoMateEmbeddedRunPolicy.QuickTestRoute.IN_WINDOW_SERVICE ->
                            { testMacro: hieu9779.automate.core.domain.model.Macro ->
                                launchEmbeddedQuickTest(testMacro)
                            }
                        AutoMateEmbeddedRunPolicy.QuickTestRoute.DIRECT_ENGINE -> null
                    },
                    onTestAction = {
                        // Single-action test is implemented by the
                        // floating overlay builder (it must see/touch
                        // the live target screen). Embedded, that
                        // service would escape onto the host display —
                        // so it stays unstarted here and the user is
                        // told to run the macro from its Run control
                        // instead. Standalone behavior unchanged.
                        when (AutoMateEmbeddedRunPolicy.builderOpenRoute(embedded)) {
                            AutoMateEmbeddedRunPolicy.BuilderOpenRoute.IN_WINDOW_NAVIGATION ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = "Test từng action chưa hỗ trợ trong Studio trong máy — hãy chạy macro bằng nút Run của nó",
                                        duration = SnackbarDuration.Short
                                    )
                                }
                            AutoMateEmbeddedRunPolicy.BuilderOpenRoute.FLOATING_OVERLAY_SERVICE ->
                                startBuilderOverlay(args.macroId)
                        }
                    }
                )
            }
        }
    }

    // In-window region picker overlay (embedded only — the state is
    // set solely by startInWindowRegionPick, which the activity
    // session never receives). Emitted AFTER the Scaffold so it draws
    // and hit-tests ON TOP of the whole Studio: an in-composition
    // overlay emitted before the Scaffold renders underneath it (the
    // 73f2645 recorder-chooser failure). The Builder editor stays
    // composed underneath; confirming delivers the rect to its
    // callback and the editor reappears with the region set.
    val pickFrame = regionPickFrame
    if (pickFrame != null) {
        val pickRegionId = pinnedRegionId
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            CaptureOverlayView(
                screenshot = pickFrame,
                onConfirm = { cropped, rect ->
                    // The cropped bitmap is the template-capture
                    // flow's product; region picking only needs the
                    // rect, so release it instead of leaking it.
                    cropped.recycle()
                    val session = pickRegionId?.let {
                        VirtualDisplayTargetManager.sessionForRegion(it)
                    }
                    val frameRect = if (session != null) {
                        AutoMateEmbeddedRunPolicy.mapPickedRectToFrame(
                            left = rect.left,
                            top = rect.top,
                            right = rect.right,
                            bottom = rect.bottom,
                            bitmapWidth = pickFrame.width,
                            bitmapHeight = pickFrame.height,
                            frameWidth = session.width,
                            frameHeight = session.height
                        )
                    } else {
                        null
                    }
                    val callback = regionPickCallback
                    regionPickFrame = null
                    regionPickCallback = null
                    if (frameRect != null && callback != null) {
                        LaunchDiagnostics.record(
                            "AutoMateVD region picker confirmed: region=$pickRegionId " +
                                "rect=(${frameRect.left},${frameRect.top})-" +
                                "(${frameRect.right},${frameRect.bottom}) " +
                                "${frameRect.width}x${frameRect.height}"
                        )
                        callback(
                            Rect(
                                frameRect.left,
                                frameRect.top,
                                frameRect.right,
                                frameRect.bottom
                            )
                        )
                    } else {
                        LaunchDiagnostics.record(
                            "AutoMateVD region picker REFUSED: region=$pickRegionId " +
                                "reason=invalid-selection"
                        )
                    }
                },
                onCancel = {
                    regionPickFrame = null
                    regionPickCallback = null
                    LaunchDiagnostics.record(
                        "AutoMateVD region picker cancelled: region=$pickRegionId"
                    )
                }
            )
        }
    }
}
