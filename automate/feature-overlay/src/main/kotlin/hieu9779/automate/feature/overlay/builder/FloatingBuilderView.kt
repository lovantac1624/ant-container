package hieu9779.automate.feature.overlay.builder

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.feature.overlay.builder.components.BuilderTab
import hieu9779.automate.feature.overlay.builder.components.OverlayTabBar
import hieu9779.automate.feature.overlay.builder.components.OverlayTabRailVertical
import hieu9779.automate.feature.overlay.builder.screens.BuilderScreenRouter
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

enum class ActionType {
    TEMPLATE, FIND_TEMPLATE, FIND_ALL_TEMPLATES, TAP_TEXT, FIND_TEXT_TO_COORD, READ_TEXT, WAIT, TAP_COORDINATE, SWIPE, CUSTOM_SWIPE, BACK, HOME, RECENTS, SET_VARIABLE, PASTE_VARIABLE, SET_COORDINATE, END_MACRO, LOOP_START, LOOP_END, LOOP_TABLE, RUN_MACRO, CLEAR_TABLE, HTTP_REQUEST, LONG_PRESS, DOUBLE_TAP, TYPE_TEXT, PRESS_KEY, LAUNCH_APP, FIND_COLOR, LABEL, GOTO
}

@Composable
fun FloatingBuilderContent(
    viewModel: FloatingBuilderViewModel,
    onCaptureClick: () -> Unit,
    onCloseClick: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onTestAction: (BuilderActionItem) -> Unit,
    onExpandChange: (Boolean) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onCaptureForSwipePath: ((android.graphics.Bitmap?) -> Unit) -> Unit = { it(null) }
) {
    val isPlayingTest by viewModel.isPlayingTest.collectAsState()
    val currentScreen by viewModel.currentScreen.collectAsState()
    
    val context = androidx.compose.ui.platform.LocalContext.current
    
    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    
    var isExpanded by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableStateOf(BuilderTab.ACTIONS) }

    LaunchedEffect(isPlayingTest) {
        if (isPlayingTest) {
            isExpanded = false
        } else {
            isExpanded = true
        }
    }
    
    LaunchedEffect(isExpanded) {
        onExpandChange(isExpanded)
    }

    val displayMetrics = context.resources.displayMetrics
    val screenWidth = (displayMetrics.widthPixels / displayMetrics.density).dp
    val screenHeight = (displayMetrics.heightPixels / displayMetrics.density).dp
    
    val cardBorder = Brush.linearGradient(
        colors = listOf(
            BuilderColors.accent.copy(alpha = 0.5f),
            BuilderColors.accentLight.copy(alpha = 0.3f),
            BuilderColors.accent.copy(alpha = 0.5f)
        )
    )

    // When collapsed during test → mini FAB
    if (isPlayingTest) {
        MiniFab(
            viewModel = viewModel,
            onDrag = onDrag
        )
        return
    }

    // When collapsed (not testing) → mini FAB with step count
    if (!isExpanded) {
        CollapsedMiniFab(
            viewModel = viewModel,
            onExpand = { isExpanded = true },
            onCloseClick = onCloseClick,
            onDrag = onDrag
        )
        return
    }

    // Determine if we should show tabs (only on MAIN screen)
    val showTabs = currentScreen == BuilderScreen.MAIN

    // Detect landscape: screen is wider than it is tall
    val isLandscape = screenWidth > screenHeight

    // In landscape: use more of the width / less of the height to fit small screens
    val cardWidth = if (isLandscape) screenWidth * 0.95f else screenWidth * 0.90f
    val cardMaxHeight = if (isLandscape) screenHeight * 0.98f else screenHeight * 0.90f

    // Expanded → bottom sheet style card
    Card(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
        colors = CardDefaults.cardColors(containerColor = BuilderColors.background),
        modifier = Modifier
            .width(cardWidth)
            .heightIn(max = cardMaxHeight)
            .border(1.dp, cardBorder, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 8.dp, bottomEnd = 8.dp))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            // Drag handle + title + collapse/close
            DragHandle(
                viewModel = viewModel,
                onDrag = onDrag,
                onCollapse = { isExpanded = false },
                onCloseClick = onCloseClick,
                isLandscape = isLandscape
            )

            if (isLandscape && showTabs) {
                // ── Landscape: vertical tab rail on left, content on right ──
                Row(modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                ) {
                    OverlayTabRailVertical(
                        selectedTab = selectedTab,
                        onTabSelected = { selectedTab = it }
                    )
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .fillMaxHeight()
                            .background(BuilderColors.border)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 8.dp)
                    ) {
                        BuilderScreenRouter(
                            currentScreen = currentScreen,
                            viewModel = viewModel,
                            selectedTab = selectedTab,
                            onCaptureClick = onCaptureClick,
                            onFocusChange = onFocusChange,
                            onTestAction = onTestAction,
                            onPickLocation = onPickLocation,
                            onPickRegion = onPickRegion,
                            onCaptureForSwipePath = onCaptureForSwipePath,
                            onCloseClick = onCloseClick
                        )
                    }
                }
            } else {
                // ── Portrait: original vertical layout ──
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    BuilderScreenRouter(
                        currentScreen = currentScreen,
                        viewModel = viewModel,
                        selectedTab = selectedTab,
                        onCaptureClick = onCaptureClick,
                        onFocusChange = onFocusChange,
                        onTestAction = onTestAction,
                        onPickLocation = onPickLocation,
                        onPickRegion = onPickRegion,
                        onCaptureForSwipePath = onCaptureForSwipePath,
                        onCloseClick = onCloseClick
                    )
                }

                // Tab bar (only on MAIN screen)
                if (showTabs) {
                    HorizontalDivider(
                        color = BuilderColors.border,
                        thickness = 0.5.dp
                    )
                    OverlayTabBar(
                        selectedTab = selectedTab,
                        onTabSelected = { selectedTab = it }
                    )
                }
            }
        }
    }
}

/**
 * Drag handle bar with macro name + collapse/close buttons — top of sheet.
 */
@Composable
private fun DragHandle(
    viewModel: FloatingBuilderViewModel,
    onDrag: (Float, Float) -> Unit,
    onCollapse: () -> Unit,
    onCloseClick: () -> Unit,
    isLandscape: Boolean = false
) {
    val uiState by viewModel.uiState.collectAsState()
    val macroName by remember { derivedStateOf { uiState.macroName.ifBlank { "New Macro" } } }

    val topPadding = if (isLandscape) 4.dp else 8.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .padding(top = topPadding, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Visual drag handle bar — hidden in landscape to save vertical space
        if (!isLandscape) {
            Box(
                modifier = Modifier
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(BuilderColors.handle)
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        // Title row + collapse/close
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Macro name
            Text(
                text = macroName,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = BuilderColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp)
            )

            // Collapse
            IconButton(
                onClick = onCollapse,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = "Collapse",
                    tint = BuilderColors.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Close
            IconButton(
                onClick = onCloseClick,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Close",
                    tint = BuilderColors.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Collapsed mini FAB — 48dp circle with tool icon + step count badge.
 */
@Composable
private fun CollapsedMiniFab(
    viewModel: FloatingBuilderViewModel,
    onExpand: () -> Unit,
    onCloseClick: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val actionCount by remember { derivedStateOf { uiState.actions.size } }

    Box(
        modifier = Modifier
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
    ) {
        // Main FAB circle
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(BuilderColors.accent, BuilderColors.accentLight)
                    )
                )
                .clickable { onExpand() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Build,
                contentDescription = "Expand Builder",
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }

        // Step count badge
        if (actionCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEF4444)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (actionCount > 9) "9+" else actionCount.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Color.White
                )
            }
        }
    }
}

/**
 * D3: Mini FAB during test playback — 48dp with stop button.
 */
@Composable
private fun MiniFab(
    viewModel: FloatingBuilderViewModel,
    onDrag: (Float, Float) -> Unit
) {
    Box(
        modifier = Modifier
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.errorContainer)
                .clickable { viewModel.stopTest() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Stop,
                contentDescription = "Stop Test",
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}




