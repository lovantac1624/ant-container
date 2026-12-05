package hieu9779.automate.feature.overlay.builder

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.ui.components.navigation.LocalTopBarEndInset
import hieu9779.automate.feature.overlay.builder.components.BuilderTab
import hieu9779.automate.feature.overlay.builder.screens.BuilderScreenRouter
import org.koin.androidx.compose.koinViewModel

/**
 * Full-screen in-app builder (C1 — Hybrid Builder Mode).
 *
 * Reuses the same [BuilderScreenRouter] composables as the floating overlay,
 * but renders them in a proper Scaffold with full-screen real estate.
 *
 * The floating overlay is still used for operations that require drawing
 * over other apps: capture template, pick coordinates, test actions.
 *
 * @param macroId The ID of the macro to edit, or null for a new macro.
 * @param onNavigateBack Navigate back to the macro list.
 * @param onStartOverlay Launch the floating overlay for capture/pick operations.
 * @param onTestAction Trigger single-action test via overlay service.
 * @param onPickRegion Host-provided region picker: receives a callback
 *   to invoke with the picked rectangle (in the host's frame
 *   coordinates). When null, "Pick Region" keeps its historical
 *   behaviour in this screen — an empty stub, because the working
 *   picker used to exist only in the floating overlay builder. Hosts
 *   that cannot start that overlay (the VD-embedded Studio) provide
 *   their own picker here instead of letting the tap die silently.
 * @param onQuickTest Host-provided Quick Test route: receives the
 *   macro built from the CURRENT editor buffer (see
 *   [FloatingBuilderViewModel.buildQuickTestMacro]) and runs it with
 *   the host's own presentation. When null, Quick Test keeps its
 *   historical behaviour — the ViewModel executes the buffer directly
 *   on the shared engine, with no floating control and no screen
 *   change. That direct path cannot work in the VD-embedded Studio
 *   (nothing hides the Studio, no execution lease is installed, no
 *   control appears), so the embedded host provides this hook to run
 *   the same buffer through the in-window execution control instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenBuilderScreen(
    macroId: String? = null,
    onNavigateBack: () -> Unit,
    onStartOverlay: () -> Unit,
    onTestAction: (BuilderActionItem) -> Unit,
    onPickRegion: (((android.graphics.Rect) -> Unit) -> Unit)? = null,
    onQuickTest: ((Macro) -> Unit)? = null
) {
    val viewModel: FloatingBuilderViewModel = koinViewModel()
    val context = LocalContext.current

    val currentScreen by viewModel.currentScreen.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val isPlayingTest by viewModel.isPlayingTest.collectAsState()

    var selectedTab by remember { mutableStateOf(BuilderTab.ACTIONS) }

    // Load macro on first composition
    LaunchedEffect(macroId) {
        if (macroId != null) {
            viewModel.loadMacro(macroId)
        }
    }

    // Toast messages
    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    val macroDisplayName = remember(uiState.macroName) {
        uiState.macroName.ifBlank { "New Macro" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(macroDisplayName) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (currentScreen != BuilderScreen.MAIN) {
                            viewModel.setScreen(BuilderScreen.MAIN)
                        } else {
                            onNavigateBack()
                        }
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    // Capture button — launches overlay for template capture
                    IconButton(onClick = onStartOverlay) {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = "Capture Template",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Play / Stop test
                    if (isPlayingTest) {
                        IconButton(onClick = { viewModel.stopTest() }) {
                            Icon(
                                Icons.Default.Stop,
                                contentDescription = "Stop Test",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    } else if (uiState.actions.isNotEmpty()) {
                        IconButton(onClick = {
                            // Host Quick Test route when provided
                            // (embedded Studio); the direct engine
                            // test otherwise.
                            if (onQuickTest != null) {
                                viewModel.buildQuickTestMacro()?.let { testMacro ->
                                    onQuickTest(testMacro)
                                }
                            } else {
                                viewModel.playAllActions()
                            }
                        }) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Play All",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Host-window close-chip reservation: a host that
                    // floats its own affordance over this row's
                    // top-right corner (the in-VD Studio window's ✕
                    // chip, which shares this row) reserves its
                    // footprint via LocalTopBarEndInset so Play/Stop
                    // above never sits under it. Zero in hosts
                    // without such an affordance.
                    Spacer(Modifier.width(LocalTopBarEndInset.current))
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            BuilderScreenRouter(
                currentScreen = currentScreen,
                viewModel = viewModel,
                selectedTab = selectedTab,
                onCaptureClick = onStartOverlay,
                onFocusChange = { /* no-op for full screen */ },
                onTestAction = onTestAction,
                onPickLocation = { /* requires overlay — delegate to service */ },
                onPickRegion = onPickRegion ?: { /* requires overlay — no host picker provided */ },
                onQuickTest = onQuickTest,
                onCloseClick = onNavigateBack
            )
        }
    }
}
