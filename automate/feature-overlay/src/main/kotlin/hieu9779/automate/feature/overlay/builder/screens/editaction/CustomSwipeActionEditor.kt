package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown
import java.io.File

/**
 * Editor for CustomSwipe action.
 * Allows recording a freeform swipe path on the canvas, setting duration, and optionally
 * anchoring the path to a template location (US3).
 */
@Composable
fun CustomSwipeActionEditor(
    editorState: ActionEditorState,
    templates: List<Template>,
    variables: List<MacroVariable> = emptyList(),
    onFocusChange: (Boolean) -> Unit,
    onChangeTemplate: () -> Unit = {},
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit = {},
    onRecordPath: (() -> Unit)? = null,
    onSearchRegionChange: ((hieu9779.automate.core.domain.model.Region?) -> Unit)? = null,
    onSyncToCondition: (() -> Unit)? = null,
    onPickApproachPoint: (() -> Unit)? = null,
    onPreSwipeEnabledChange: ((Boolean) -> Unit)? = null,
    onCoordVariableChange: ((String?) -> Unit)? = null
) {
    val hasPath = editorState.customSwipeWaypoints.size >= 2
    val accentColor = Color(0xFF8B5CF6)
    val secondaryColor = Color(0xFFF59E0B)
    val itemBackground = Color(0xFF252540)
    val templateGradient = listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))

    Column {
        // Path status card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = if (hasPath)
                            listOf(accentColor.copy(alpha = 0.5f), secondaryColor.copy(alpha = 0.5f))
                        else
                            listOf(Color.White.copy(alpha = 0.1f), Color.White.copy(alpha = 0.1f))
                    ),
                    shape = RoundedCornerShape(12.dp)
                ),
            shape = RoundedCornerShape(12.dp),
            color = itemBackground
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (hasPath) accentColor.copy(alpha = 0.2f)
                            else Color.White.copy(alpha = 0.05f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Timeline,
                        contentDescription = null,
                        tint = if (hasPath) accentColor else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasPath) "Path recorded" else "No path recorded",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasPath) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.5f)
                    )
                    if (hasPath) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${editorState.customSwipeWaypoints.size} waypoints · ${editorState.customSwipeDuration} ms",
                            style = MaterialTheme.typography.bodySmall,
                            color = accentColor.copy(alpha = 0.8f)
                        )
                    } else {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Tap 'Record Path' to draw a swipe gesture",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.35f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Record / Redraw button
        GradientActionButton(
            text = if (hasPath) "Redraw Path" else "Record Path",
            onClick = { if (onRecordPath != null) onRecordPath() else editorState.showSwipePathCanvas = true },
            icon = if (hasPath) Icons.Default.Replay else Icons.Default.Draw,
            gradientColors = listOf(accentColor, Color(0xFF3B82F6)),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

        // Duration field
        Text(
            text = "Duration (ms)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 6.dp)
        )
        GlassTextField(
            value = editorState.customSwipeDuration,
            onValueChange = { value ->
                if (value.all { it.isDigit() }) {
                    editorState.customSwipeDuration = value
                }
            },
            label = "Duration ms (min 50)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )

        // ── Anchor section ────────────────────────────────────────────────
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        Spacer(Modifier.height(12.dp))

        Text(
            text = "Start Point Anchor (optional)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 8.dp)
        )

        val coordVariables = variables.filter { it.type == VariableType.COORDINATE }

        // Mutable local state so tapping a chip sticks even before a template/variable is picked.
        // Re-initialized when underlying editorState fields change (e.g. template picker returned).
        var anchorMode by remember(editorState.customSwipeTemplateId, editorState.customSwipeCoordVariable) {
            mutableStateOf(
                when {
                    editorState.customSwipeTemplateId != null -> 1  // Template
                    editorState.customSwipeCoordVariable != null -> 2  // Coord variable
                    else -> 0  // None
                }
            )
        }

        // Mode selector chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = anchorMode == 0,
                onClick = {
                    anchorMode = 0
                    editorState.customSwipeTemplateId = null
                    editorState.customSwipeSearchRegion = null
                    editorState.customSwipeCoordVariable = null
                    onCoordVariableChange?.invoke(null)
                },
                label = { Text("None") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color.White.copy(alpha = 0.12f),
                    selectedLabelColor = Color.White
                )
            )
            if (templates.isNotEmpty()) {
                FilterChip(
                    selected = anchorMode == 1,
                    onClick = {
                        anchorMode = 1
                        editorState.customSwipeCoordVariable = null
                        onCoordVariableChange?.invoke(null)
                    },
                    label = { Text("Template") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = templateGradient[0].copy(alpha = 0.2f),
                        selectedLabelColor = templateGradient[0]
                    )
                )
            }
            if (coordVariables.isNotEmpty()) {
                FilterChip(
                    selected = anchorMode == 2,
                    onClick = {
                        anchorMode = 2
                        editorState.customSwipeTemplateId = null
                        editorState.customSwipeSearchRegion = null
                        val selectedVar = editorState.customSwipeCoordVariable ?: coordVariables.first().name
                        editorState.customSwipeCoordVariable = selectedVar
                        onCoordVariableChange?.invoke(selectedVar)
                    },
                    label = { Text("Coord Variable") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF10B981).copy(alpha = 0.2f),
                        selectedLabelColor = Color(0xFF10B981)
                    )
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        when (anchorMode) {
            0 -> {
                // No anchor
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(12.dp)
                        ),
                    shape = RoundedCornerShape(12.dp),
                    color = itemBackground
                ) {
                    Text(
                        text = "Path waypoints are used as absolute proportional coordinates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            1 -> {
                // Template anchor
                val selectedTemplate = templates.find { it.id == editorState.customSwipeTemplateId }
                if (selectedTemplate != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(colors = templateGradient.map { it.copy(alpha = 0.3f) }),
                                shape = RoundedCornerShape(12.dp)
                            ),
                        shape = RoundedCornerShape(12.dp),
                        color = itemBackground
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        width = 2.dp,
                                        brush = Brush.linearGradient(colors = templateGradient),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                            ) {
                                AsyncImage(
                                    model = File(selectedTemplate.imagePath),
                                    contentDescription = "Template Thumbnail",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF2A2A45)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedTemplate.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = templateGradient[0].copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "${selectedTemplate.width}x${selectedTemplate.height}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = templateGradient[0],
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = templateGradient[1].copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "${(selectedTemplate.threshold * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = templateGradient[1],
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    editorState.customSwipeTemplateId = null
                                    editorState.customSwipeSearchRegion = null
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove anchor",
                                    tint = Color.White.copy(alpha = 0.5f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    GradientActionButton(
                        text = "Change Template",
                        onClick = onChangeTemplate,
                        icon = Icons.Default.Image,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    SearchRegionPicker(
                        currentRegion = editorState.customSwipeSearchRegion,
                        template = selectedTemplate,
                        defaultPadding = 50,
                        showTemplateAreaOption = selectedTemplate.roiX != null,
                        onRegionChange = { region ->
                            editorState.customSwipeSearchRegion = region
                            onSearchRegionChange?.invoke(region)
                        },
                        onPickRegion = onPickRegion
                    )
                    if (onSyncToCondition != null && editorState.customSwipeSearchRegion != null) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onSyncToCondition,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6))
                        ) {
                            Text("Sync Region to Condition", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    // ── Pre-Swipe Phase ──────────────────────────────────────────
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Pre-Swipe Phase",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                            Text(
                                text = "Drag from template to approach point before main path",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.4f)
                            )
                        }
                        Switch(
                            checked = editorState.customSwipePreSwipeEnabled,
                            onCheckedChange = {
                                editorState.customSwipePreSwipeEnabled = it
                                onPreSwipeEnabledChange?.invoke(it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF8B5CF6),
                                checkedTrackColor = Color(0xFF8B5CF6).copy(alpha = 0.4f)
                            )
                        )
                    }

                    if (editorState.customSwipePreSwipeEnabled) {
                        Spacer(Modifier.height(12.dp))

                        // Approach mode: Hardcoded | Variable
                        val approachCoordVariables = variables.filter { it.type == VariableType.COORDINATE }
                        var approachMode by remember(editorState.customSwipeApproachVariable) {
                            mutableStateOf(if (editorState.customSwipeApproachVariable != null) 1 else 0)
                        }

                        Text(
                            text = "Approach Point",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = approachMode == 0,
                                onClick = {
                                    approachMode = 0
                                    editorState.customSwipeApproachVariable = null
                                },
                                label = { Text("Hardcoded") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF8B5CF6).copy(alpha = 0.2f),
                                    selectedLabelColor = Color(0xFF8B5CF6)
                                )
                            )
                            if (approachCoordVariables.isNotEmpty()) {
                                FilterChip(
                                    selected = approachMode == 1,
                                    onClick = {
                                        approachMode = 1
                                        if (editorState.customSwipeApproachVariable == null) {
                                            editorState.customSwipeApproachVariable = approachCoordVariables.first().name
                                        }
                                    },
                                    label = { Text("Variable") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF10B981).copy(alpha = 0.2f),
                                        selectedLabelColor = Color(0xFF10B981)
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        when (approachMode) {
                            0 -> {
                                // Hardcoded pixel coordinates + picker button
                                val approachX = editorState.customSwipeApproachX
                                val approachY = editorState.customSwipeApproachY
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp)),
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF252540)
                                    ) {
                                        Text(
                                            text = if (approachX != null && approachY != null)
                                                "x: $approachX · y: $approachY"
                                            else
                                                "Not set",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (approachX != null) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.35f),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        )
                                    }
                                    GradientActionButton(
                                        text = "Pick",
                                        onClick = { onPickApproachPoint?.invoke() },
                                        icon = Icons.Default.Timeline,
                                        gradientColors = listOf(Color(0xFF8B5CF6), Color(0xFF3B82F6)),
                                        modifier = Modifier.wrapContentWidth()
                                    )
                                }
                                if (approachX == null || approachY == null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "⚠ Tap 'Pick' to select the approach point on screen",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFF59E0B),
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                            1 -> {
                                // Coordinate variable picker
                                if (approachCoordVariables.isEmpty()) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFFF59E0B).copy(alpha = 0.1f)
                                    ) {
                                        Text(
                                            text = "⚠️ No COORDINATE variables defined.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFF59E0B),
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                } else {
                                    VariableDropdown(
                                        selectedValue = editorState.customSwipeApproachVariable ?: "",
                                        variables = approachCoordVariables,
                                        label = "Approach Coordinate Variable",
                                        onValueChange = { editorState.customSwipeApproachVariable = it }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = "Pre-Swipe Duration (ms)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        GlassTextField(
                            value = editorState.customSwipePreSwipeDuration,
                            onValueChange = { value ->
                                if (value.all { it.isDigit() }) {
                                    editorState.customSwipePreSwipeDuration = value
                                }
                            },
                            label = "Duration ms (min 50)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { onFocusChange(it.isFocused) }
                        )
                    }
                } else {
                    GradientActionButton(
                        text = "Select Anchor Template",
                        onClick = onChangeTemplate,
                        icon = Icons.Default.Image,
                        gradientColors = listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6)),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            2 -> {
                // Coord variable anchor
                if (coordVariables.isEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFF59E0B).copy(alpha = 0.1f)
                    ) {
                        Text(
                            text = "⚠️ No COORDINATE variables defined. Use Find Template or Set Coordinate to create one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFF59E0B),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    VariableDropdown(
                        selectedValue = editorState.customSwipeCoordVariable ?: "",
                        variables = coordVariables,
                        label = "Coordinate Variable",
                        onValueChange = {
                            editorState.customSwipeCoordVariable = it
                            onCoordVariableChange?.invoke(it)
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.1f)
                    ) {
                        Text(
                            text = "ℹ️ The swipe start point will be read from this variable at runtime. Remaining waypoints are applied as relative offsets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    // ── Pre-Swipe Phase ──────────────────────────────────────────
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Pre-Swipe Phase",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                            Text(
                                text = "Drag from variable position to approach point before main path",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.4f)
                            )
                        }
                        Switch(
                            checked = editorState.customSwipePreSwipeEnabled,
                            onCheckedChange = {
                                editorState.customSwipePreSwipeEnabled = it
                                onPreSwipeEnabledChange?.invoke(it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF8B5CF6),
                                checkedTrackColor = Color(0xFF8B5CF6).copy(alpha = 0.4f)
                            )
                        )
                    }

                    if (editorState.customSwipePreSwipeEnabled) {
                        Spacer(Modifier.height(12.dp))

                        val approachCoordVariables = variables.filter { it.type == VariableType.COORDINATE }
                        var approachMode by remember(editorState.customSwipeApproachVariable) {
                            mutableStateOf(if (editorState.customSwipeApproachVariable != null) 1 else 0)
                        }

                        Text(
                            text = "Approach Point",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = approachMode == 0,
                                onClick = {
                                    approachMode = 0
                                    editorState.customSwipeApproachVariable = null
                                },
                                label = { Text("Hardcoded") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF8B5CF6).copy(alpha = 0.2f),
                                    selectedLabelColor = Color(0xFF8B5CF6)
                                )
                            )
                            if (approachCoordVariables.isNotEmpty()) {
                                FilterChip(
                                    selected = approachMode == 1,
                                    onClick = {
                                        approachMode = 1
                                        if (editorState.customSwipeApproachVariable == null) {
                                            editorState.customSwipeApproachVariable = approachCoordVariables.first().name
                                        }
                                    },
                                    label = { Text("Variable") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF10B981).copy(alpha = 0.2f),
                                        selectedLabelColor = Color(0xFF10B981)
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        when (approachMode) {
                            0 -> {
                                val approachX = editorState.customSwipeApproachX
                                val approachY = editorState.customSwipeApproachY
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp)),
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF252540)
                                    ) {
                                        Text(
                                            text = if (approachX != null && approachY != null)
                                                "x: $approachX · y: $approachY"
                                            else
                                                "Not set",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (approachX != null) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.35f),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        )
                                    }
                                    GradientActionButton(
                                        text = "Pick",
                                        onClick = { onPickApproachPoint?.invoke() },
                                        icon = Icons.Default.Timeline,
                                        gradientColors = listOf(Color(0xFF8B5CF6), Color(0xFF3B82F6)),
                                        modifier = Modifier.wrapContentWidth()
                                    )
                                }
                                if (approachX == null || approachY == null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "⚠ Tap 'Pick' to select the approach point on screen",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFF59E0B),
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                            1 -> {
                                if (approachCoordVariables.isEmpty()) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFFF59E0B).copy(alpha = 0.1f)
                                    ) {
                                        Text(
                                            text = "⚠️ No COORDINATE variables defined.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFF59E0B),
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                } else {
                                    VariableDropdown(
                                        selectedValue = editorState.customSwipeApproachVariable ?: "",
                                        variables = approachCoordVariables,
                                        label = "Approach Coordinate Variable",
                                        onValueChange = { editorState.customSwipeApproachVariable = it }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = "Pre-Swipe Duration (ms)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        GlassTextField(
                            value = editorState.customSwipePreSwipeDuration,
                            onValueChange = { value ->
                                if (value.all { it.isDigit() }) {
                                    editorState.customSwipePreSwipeDuration = value
                                }
                            },
                            label = "Duration ms (min 50)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { onFocusChange(it.isFocused) }
                        )
                    }
                }
            }
        }

        // Validation hint
        if (!hasPath) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "⚠ Path must have at least 2 waypoints to save",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF59E0B),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
