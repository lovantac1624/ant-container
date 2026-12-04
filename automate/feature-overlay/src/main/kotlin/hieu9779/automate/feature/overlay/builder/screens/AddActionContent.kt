package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.feature.overlay.R
import hieu9779.automate.feature.overlay.builder.ActionType
import hieu9779.automate.core.ui.R as CoreUiR

/**
 * Action category for grouping related actions.
 */
private enum class ActionCategory(
    val titleResId: Int,
    val icon: ImageVector,
    val accentColor: Color
) {
    TAP(R.string.add_action_category_tap, Icons.Default.TouchApp, Color(0xFF3B82F6)),
    CONTROL(R.string.add_action_category_control, Icons.Default.Tune, Color(0xFF8B5CF6)),
    VARIABLE(R.string.add_action_category_variable, Icons.Default.Edit, Color(0xFFEC4899))
}

@Composable
fun AddActionContent(
    onBack: () -> Unit,
    onActionSelected: (ActionType) -> Unit,
    onTemplatesClick: () -> Unit = {}
) {
    val scrollState = rememberScrollState()
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, 
                    contentDescription = stringResource(CoreUiR.string.action_back),
                    tint = Color.White.copy(alpha = 0.9f)
                )
            }
            Text(
                text = stringResource(R.string.add_action_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.weight(1f)
            )
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Categorized actions with vertical scroll
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Templates quick-access button
            Surface(
                onClick = onTemplatesClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.08f),
                border = ButtonDefaults.outlinedButtonBorder(enabled = true)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Templates",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                        Text(
                            text = "Pre-built action sequences",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // TAP Actions
            ActionCategorySection(
                category = ActionCategory.TAP,
                actions = listOf(
                    ActionGridData(ActionType.TEMPLATE, stringResource(R.string.add_action_template), Icons.Default.Image, listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))),
                    ActionGridData(ActionType.FIND_TEMPLATE, stringResource(R.string.add_action_find_template), Icons.Default.Search, listOf(Color(0xFF8B5CF6), Color(0xFF6366F1))),
                    ActionGridData(ActionType.FIND_ALL_TEMPLATES, stringResource(R.string.add_action_find_all_templates), Icons.Default.GridView, listOf(Color(0xFFEC4899), Color(0xFF8B5CF6))),
                    ActionGridData(ActionType.TAP_TEXT, stringResource(R.string.add_action_tap_text), Icons.Default.TextFormat, listOf(Color(0xFF06B6D4), Color(0xFF3B82F6))),
                    ActionGridData(ActionType.FIND_TEXT_TO_COORD, stringResource(R.string.add_action_find_text), Icons.Default.FindInPage, listOf(Color(0xFF06B6D4), Color(0xFF8B5CF6))),
                    ActionGridData(ActionType.TAP_COORDINATE, stringResource(R.string.add_action_tap), Icons.Default.TouchApp, listOf(Color(0xFF10B981), Color(0xFF059669))),
                    ActionGridData(ActionType.LONG_PRESS, stringResource(R.string.add_action_long_press), Icons.Default.TouchApp, listOf(Color(0xFF10B981), Color(0xFF06B6D4))),
                    ActionGridData(ActionType.DOUBLE_TAP, stringResource(R.string.add_action_double_tap), Icons.Default.TouchApp, listOf(Color(0xFF10B981), Color(0xFF3B82F6))),
                    ActionGridData(ActionType.FIND_COLOR, stringResource(R.string.add_action_find_color), Icons.Default.Colorize, listOf(Color(0xFFF59E0B), Color(0xFFEC4899))),
                    ActionGridData(ActionType.SWIPE, stringResource(R.string.add_action_swipe), Icons.Default.Gesture, listOf(Color(0xFFF59E0B), Color(0xFFEF4444))),
                    ActionGridData(ActionType.CUSTOM_SWIPE, stringResource(R.string.add_action_custom_swipe), Icons.Default.Timeline, listOf(Color(0xFFF59E0B), Color(0xFF8B5CF6)))
                ),
                onActionSelected = onActionSelected
            )
            
            // CONTROL Actions
            ActionCategorySection(
                category = ActionCategory.CONTROL,
                actions = listOf(
                    ActionGridData(ActionType.WAIT, stringResource(R.string.add_action_wait), Icons.Default.HourglassEmpty, listOf(Color(0xFFF59E0B), Color(0xFFEF4444))),
                    ActionGridData(ActionType.BACK, stringResource(R.string.add_action_back), Icons.AutoMirrored.Filled.ArrowBack, listOf(Color(0xFF6B7280), Color(0xFF4B5563))),
                    ActionGridData(ActionType.PRESS_KEY, stringResource(R.string.add_action_press_key), Icons.Default.KeyboardCommandKey, listOf(Color(0xFF6B7280), Color(0xFF6366F1))),
                    ActionGridData(ActionType.LAUNCH_APP, stringResource(R.string.add_action_launch_app), Icons.Default.Launch, listOf(Color(0xFF22C55E), Color(0xFF10B981))),
                    ActionGridData(ActionType.LABEL, stringResource(R.string.add_action_label), Icons.Default.Label, listOf(Color(0xFF8B5CF6), Color(0xFF6366F1))),
                    ActionGridData(ActionType.GOTO, stringResource(R.string.add_action_goto), Icons.Default.Redo, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))),
                    ActionGridData(ActionType.RUN_MACRO, stringResource(R.string.add_action_run_macro), Icons.Default.PlayArrow, listOf(Color(0xFF10B981), Color(0xFF06B6D4))),
                    ActionGridData(ActionType.END_MACRO, stringResource(R.string.add_action_end_macro), Icons.AutoMirrored.Filled.ExitToApp, listOf(Color(0xFFEF4444), Color(0xFFDC2626)))
                ),
                onActionSelected = onActionSelected
            )
            
            // VARIABLE Actions
            ActionCategorySection(
                category = ActionCategory.VARIABLE,
                actions = listOf(
                    ActionGridData(ActionType.SET_VARIABLE, stringResource(R.string.add_action_set_var), Icons.Default.Edit, listOf(Color(0xFFEC4899), Color(0xFFF43F5E))),
                    ActionGridData(ActionType.PASTE_VARIABLE, stringResource(R.string.add_action_paste_variable), Icons.Default.ContentPaste, listOf(Color(0xFFEC4899), Color(0xFFF43F5E))),
                    ActionGridData(ActionType.TYPE_TEXT, stringResource(R.string.add_action_type_text), Icons.Default.Keyboard, listOf(Color(0xFFEC4899), Color(0xFF8B5CF6))),
                    ActionGridData(ActionType.SET_COORDINATE, stringResource(R.string.add_action_set_coord), Icons.Default.PinDrop, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))),
                    ActionGridData(ActionType.READ_TEXT, stringResource(R.string.add_action_read_text), Icons.Default.DocumentScanner, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))),
                    ActionGridData(ActionType.LOOP_START, stringResource(R.string.add_action_loop_start), Icons.Default.Repeat, listOf(Color(0xFF8B5CF6), Color(0xFFA855F7))),
                    ActionGridData(ActionType.LOOP_END, stringResource(R.string.add_action_loop_end), Icons.Default.Update, listOf(Color(0xFFA855F7), Color(0xFF8B5CF6))),
                    ActionGridData(ActionType.LOOP_TABLE, stringResource(R.string.add_action_loop_table), Icons.Default.GridOn, listOf(Color(0xFFEC4899), Color(0xFFA855F7))),
                    ActionGridData(ActionType.CLEAR_TABLE, stringResource(R.string.add_action_clear_table), Icons.Default.DeleteSweep, listOf(Color(0xFFEF4444), Color(0xFFF97316))),
                    ActionGridData(ActionType.HTTP_REQUEST, "HTTP Request", Icons.Default.Cloud, listOf(Color(0xFF06B6D4), Color(0xFF6366F1)))
                ),
                onActionSelected = onActionSelected
            )
            
            // Bottom spacing
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * Section for a category of actions.
 */
@Composable
private fun ActionCategorySection(
    category: ActionCategory,
    actions: List<ActionGridData>,
    onActionSelected: (ActionType) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Category header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = category.accentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(category.titleResId),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = category.accentColor
            )
        }
        
        // Actions in rows of 4
        val chunkedActions = actions.chunked(4)
        chunkedActions.forEach { rowActions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowActions.forEach { action ->
                    GlassActionGridItem(
                        data = action,
                        onClick = { onActionSelected(action.type) },
                        modifier = Modifier.weight(1f)
                    )
                }
                // Fill remaining space if less than 4 items in this row
                repeat(4 - rowActions.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private data class ActionGridData(
    val type: ActionType,
    val label: String,
    val icon: ImageVector,
    val gradientColors: List<Color>
)

/**
 * Compact action item for the grid.
 * Uses 4:3 aspect ratio for better space utilization.
 * Optimized with cached Brush objects to reduce allocations.
 */
@Composable
private fun GlassActionGridItem(
    data: ActionGridData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    // Use graphicsLayer for scale to avoid recomposition during animation
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "scale"
    )
    
    // Cache Brush objects - these are expensive to create
    val borderBrush = remember(data.gradientColors) {
        Brush.linearGradient(colors = data.gradientColors.map { it.copy(alpha = 0.4f) })
    }
    val backgroundBrush = remember(data.gradientColors) {
        Brush.verticalGradient(
            colors = listOf(
                data.gradientColors[0].copy(alpha = 0.1f),
                data.gradientColors[1].copy(alpha = 0.05f)
            )
        )
    }
    val iconBackgroundBrush = remember(data.gradientColors) {
        Brush.linearGradient(colors = data.gradientColors.map { it.copy(alpha = 0.2f) })
    }
    val iconTint = remember(data.gradientColors) { data.gradientColors[0] }
    
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        modifier = modifier
            .aspectRatio(1f)
            .scale(scale)
            .border(
                width = 1.dp,
                brush = borderBrush,
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(brush = backgroundBrush)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
            ) {
                // Icon with gradient background
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(brush = iconBackgroundBrush),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = data.icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = iconTint
                    )
                }
                
                Spacer(Modifier.height(4.dp))
                
                Text(
                    text = data.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Visible,
                    lineHeight = 12.sp
                )
            }
        }
    }
}
