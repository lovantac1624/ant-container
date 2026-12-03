package hieu9779.automate.feature.template.library

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hieu9779.automate.core.ui.capture.CaptureCoordinator
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.util.findActivity
import hieu9779.automate.core.ui.components.navigation.GlassTopBar
import hieu9779.automate.feature.template.library.components.EmptyState
import hieu9779.automate.feature.template.library.components.GroupFilterChips
import hieu9779.automate.feature.template.library.components.NoSearchResults
import hieu9779.automate.feature.template.library.components.SearchBar
import hieu9779.automate.feature.template.library.components.TemplateEditDialog
import hieu9779.automate.feature.template.library.components.TemplateGrid
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import timber.log.Timber

import hieu9779.automate.feature.template.library.components.CropDialog
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.res.stringResource
import hieu9779.automate.feature.template.R

/**
 * Template Library screen displaying all saved templates.
 * 
 * Features:
 * - 3-column grid of template cards
 * - Real-time search with 300ms debounce
 * - Swipe-to-delete with confirmation
 * - Tap to preview with zoom/pan
 * - Empty state with CTA
 * - FAB to navigate to capture
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateLibraryScreen(
    viewModel: TemplateLibraryViewModel = koinViewModel(),
    captureCoordinator: CaptureCoordinator = koinInject(),
    initialGroupFilter: String? = null,
    onNavigateToCapture: () -> Unit,
    embedded: Boolean = false
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    
    // Apply initial group filter if provided (from navigation)
    LaunchedEffect(initialGroupFilter) {
        if (initialGroupFilter != null) {
            viewModel.onGroupFilterChange(initialGroupFilter)
        }
    }
    
    // Collect crop state from ViewModel
    val cropState by viewModel.cropState.collectAsStateWithLifecycle()
    
    // Handle crop errors with Snackbar
    LaunchedEffect(cropState) {
        if (cropState is CropState.Error) {
            snackbarHostState.showSnackbar(
                message = (cropState as CropState.Error).message,
                duration = SnackbarDuration.Short
            )
            viewModel.dismissCrop()
        }
    }
    
    // Register MediaProjection permission launcher. Only when NOT
    // embedded: the in-window (embedded) host has no
    // ActivityResultRegistryOwner in its composition, where
    // rememberLauncherForActivityResult throws during composition, and
    // no Activity to run the MediaProjection consent flow from. Embedded
    // capture goes through onNavigateToCapture instead (see
    // onStartCapture below), so a null launcher is never dereferenced.
    val mediaProjectionLauncher = if (embedded) {
        null
    } else {
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.let { data ->
                // Start screen capture service
                captureCoordinator.startCapture(
                    context,
                    result.resultCode,
                    data
                )

                // Start floating overlay
                captureCoordinator.startOverlay(context)

                // Minimize app to background
                context.findActivity()?.moveTaskToBack(true)

                Timber.d("Screen capture and overlay started")
            }
        } else {
            // Permission denied
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.template_permission_required),
                    duration = SnackbarDuration.Short
                )
            }
            Timber.w("MediaProjection permission denied")
        }
        }
    }

    // Collect state from ViewModel
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedTemplate by viewModel.selectedTemplate.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val selectedGroupFilter by viewModel.selectedGroupFilter.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    
    // Shared capture handler
    val onStartCapture: () -> Unit = {
        if (embedded) {
            // Embedded (in-window) sessions have no Activity and no
            // launcher: the MediaProjection consent flow cannot run.
            // Delegate to the host's capture entry — the Studio content's
            // startCaptureOverlay starts the capture overlay directly
            // against the session's pinned Virtual Display target.
            onNavigateToCapture()
        } else if (captureCoordinator.hasOverlayPermission(context)) {
            // Request MediaProjection permission. Safe unwrap instead of
            // a hard cast: without an Activity in the context chain there
            // is nothing to run the consent flow from.
            val activity = context.findActivity()
            val launcher = mediaProjectionLauncher
            if (activity != null && launcher != null) {
                captureCoordinator.requestCapturePermission(activity, launcher)
            } else {
                Timber.w("Cannot request capture permission: no Activity in context chain")
            }
        } else {
            // Redirect to overlay settings
            captureCoordinator.openOverlaySettings(context)
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.template_overlay_permission_required),
                    duration = SnackbarDuration.Short
                )
            }
        }
    }
    
    Scaffold(
        topBar = {
            GlassTopBar(
                title = stringResource(R.string.template_library_title)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onStartCapture,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    imageVector = Icons.Default.AddAPhoto,
                    contentDescription = stringResource(R.string.template_capture_new)
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                    })
                }
        ) {
            // Search Bar
            SearchBar(
                query = searchQuery,
                onQueryChange = viewModel::onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing.md)
            )
            
            // Group Filter Chips (only show if groups exist)
            if (groups.isNotEmpty()) {
                GroupFilterChips(
                    groups = groups,
                    selectedGroupId = selectedGroupFilter,
                    onGroupSelected = viewModel::onGroupFilterChange,
                    modifier = Modifier.padding(bottom = Dimens.Spacing.xs)
                )
            }
            
            // Content: Grid or Empty State
            when {
                // Empty state: No templates and no search query
                templates.isEmpty() && searchQuery.isBlank() -> {
                    EmptyState(onCaptureClick = onStartCapture)
                }
                
                // No search results: No templates but search query exists
                templates.isEmpty() && searchQuery.isNotBlank() -> {
                    NoSearchResults(query = searchQuery)
                }
                
                // Template grid: Has templates
                else -> {
                    TemplateGrid(
                        templates = templates,
                        onTemplateClick = viewModel::onTemplateClick,
                        onTemplateDelete = { template ->
                            viewModel.deleteTemplate(template.id)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
    
    // Preview Dialog (shown when selectedTemplate != null)
    selectedTemplate?.let { template ->
        TemplateEditDialog(
            template = template,
            onDismiss = viewModel::dismissPreview,
            onSave = viewModel::updateTemplate,
            onDelete = { viewModel.deleteTemplate(template.id) },
            onCrop = {
                // Load bitmap via ViewModel (handles loading state and errors)
                viewModel.loadForCrop(template)
            }
        )
    }
    
    // Crop Dialog (shown when cropState is Ready)
    val currentCropState = cropState
    if (currentCropState is CropState.Ready) {
        CropDialog(
            bitmap = currentCropState.bitmap,
            onDismiss = viewModel::dismissCrop,
            onConfirm = { newBitmap, cropRect ->
                viewModel.saveCrop(context, newBitmap, cropRect)
            }
        )
    }
    
    // Show loading indicator while saving crop
    if (currentCropState is CropState.Saving) {
        // TODO: Show loading overlay if needed
        Timber.d("Saving cropped template...")
    }
}
