package hieu9779.automate.feature.overlay.builder.screens.variables

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.TableRow
import hieu9779.automate.core.domain.model.TableSchema
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.R
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.core.ui.R as CoreUiR

/**
 * Full-screen editor for creating or editing a MacroVariable.
 * Supports all variable types: STRING, NUMBER, BOOLEAN, DROPDOWN.
 */
@Composable
fun VariableEditor(
    variable: MacroVariable?,
    existingGroups: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (MacroVariable) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var name by remember { mutableStateOf(variable?.name ?: "") }
    var type by remember { mutableStateOf(variable?.type ?: VariableType.STRING) }
    var selectedGroup by remember { mutableStateOf(variable?.group) }
    var showNewGroupInput by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    
    // Store values for each type to preserve them when switching
    val valuesByType = remember {
        mutableStateMapOf(
            VariableType.STRING to "",
            VariableType.NUMBER to "",
            VariableType.BOOLEAN to "false",
            VariableType.DROPDOWN to "",
            VariableType.COORDINATE to "EMPTY",
            VariableType.TABLE to "",
            VariableType.OBJECT to ""
        ).apply {
            if (variable != null) {
                put(variable.type, variable.initialValue)
            }
        }
    }
    
    // Dropdown options
    var dropdownOptions by remember { 
        mutableStateOf(variable?.options ?: emptyList()) 
    }
    var newOptionText by remember { mutableStateOf("") }
    
    // TABLE state
    var tableSchema by remember { mutableStateOf(variable?.tableSchema ?: TableSchema()) }
    var tableRows by remember { mutableStateOf(variable?.tableRows ?: emptyList()) }
    var tableNextRow by remember { mutableIntStateOf(variable?.tableNextRow ?: 0) }
    
    // Type colors
    val typeColors = mapOf(
        VariableType.STRING to Color(0xFF3B82F6),
        VariableType.NUMBER to Color(0xFF10B981),
        VariableType.BOOLEAN to Color(0xFF8B5CF6),
        VariableType.DROPDOWN to Color(0xFFF59E0B),
        VariableType.COORDINATE to Color(0xFF06B6D4),
        VariableType.TABLE to Color(0xFFEC4899),
        VariableType.OBJECT to Color(0xFF6366F1)
    )

    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val sectionBackground = Color(0xFF252540)

    Column(modifier = Modifier
        .fillMaxSize()
        .padding(4.dp)
        .pointerInput(Unit) {
            detectTapGestures(onTap = {
                focusManager.clearFocus()
            })
        }
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, 
                    contentDescription = stringResource(CoreUiR.string.action_back),
                    tint = textColor
                )
            }
            Text(
                if (variable == null) stringResource(R.string.variables_add_title) else stringResource(R.string.variables_edit_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(8.dp)
        ) {
            // Variable name
            GlassTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.variables_name_label),
                enabled = variable == null, // Name is ID, cannot change
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            Spacer(Modifier.height(16.dp))
            
            // Type selector label
            Text(
                stringResource(R.string.variables_type_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = subtitleColor
            )
            Spacer(Modifier.height(8.dp))
            
            // Type selector
            TypeSelector(
                selectedType = type,
                onTypeSelected = { type = it },
                typeColors = typeColors,
                textColor = textColor,
                subtitleColor = subtitleColor,
                sectionBackground = sectionBackground
            )
            
            Spacer(Modifier.height(16.dp))

            // Value editor based on type
            val currentValue = valuesByType[type] ?: ""
            
            when (type) {
                VariableType.BOOLEAN -> {
                    BooleanValueEditor(
                        currentValue = currentValue,
                        onValueChange = { valuesByType[type] = it },
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        sectionBackground = sectionBackground
                    )
                }
                
                VariableType.DROPDOWN -> {
                    DropdownValueEditor(
                        dropdownOptions = dropdownOptions,
                        onOptionsChange = { dropdownOptions = it },
                        currentValue = currentValue,
                        onValueChange = { valuesByType[type] = it },
                        newOptionText = newOptionText,
                        onNewOptionTextChange = { newOptionText = it },
                        onFocusChange = onFocusChange,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        sectionBackground = sectionBackground
                    )
                }
                
                VariableType.NUMBER -> {
                    GlassTextField(
                        value = currentValue,
                        onValueChange = { newValue ->
                            // Allow digits, one dot, one minus at start
                            if (newValue.isEmpty() || newValue == "-" || newValue.count { it == '.' } <= 1 && newValue.replace(".", "").replace("-", "").all { it.isDigit() }) {
                                valuesByType[type] = newValue
                            }
                        },
                        label = stringResource(R.string.variables_value_label),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onFocusChange(it.isFocused) }
                    )
                }
                
                VariableType.STRING -> {
                    GlassTextField(
                        value = currentValue,
                        onValueChange = { valuesByType[type] = it },
                        label = stringResource(R.string.variables_value_label),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { onFocusChange(it.isFocused) }
                    )
                }
                
                VariableType.COORDINATE -> {
                    // COORDINATE type - show info, value is always EMPTY initially
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF06B6D4).copy(alpha = 0.1f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Initial Value: EMPTY",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF06B6D4)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Use Find Template action to populate this variable with screen coordinates at runtime.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
                
                VariableType.TABLE -> {
                    // TABLE type - schema and data editor with auto-resume support
                    TableValueEditor(
                        schema = tableSchema,
                        rows = tableRows,
                        tableNextRow = tableNextRow,
                        onSchemaChange = { tableSchema = it },
                        onRowsChange = { tableRows = it },
                        onTableNextRowChange = { tableNextRow = it },
                        onFocusChange = onFocusChange
                    )
                }

                VariableType.OBJECT -> {
                    // OBJECT type — multi-line JSON editor with live validity badge + Format button.
                    val parsed = remember(currentValue) {
                        if (currentValue.isBlank()) Result.success<kotlinx.serialization.json.JsonElement?>(null)
                        else runCatching { kotlinx.serialization.json.Json.parseToJsonElement(currentValue) }
                    }
                    val isValid = parsed.isSuccess
                    val accent = Color(0xFF6366F1)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (currentValue.isBlank())
                                    Color(0x33999999)
                                else if (isValid) Color(0x3322C55E) else Color(0x33EF4444)
                            ) {
                                Text(
                                    text = if (currentValue.isBlank()) "EMPTY"
                                        else if (isValid) "VALID JSON" else "INVALID",
                                    color = if (currentValue.isBlank()) Color(0xFF999999)
                                        else if (isValid) Color(0xFF22C55E) else Color(0xFFEF4444),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = {
                                    parsed.getOrNull()?.let { el ->
                                        valuesByType[type] = kotlinx.serialization.json.Json {
                                            prettyPrint = true
                                        }.encodeToString(
                                            kotlinx.serialization.json.JsonElement.serializer(),
                                            el
                                        )
                                    }
                                },
                                enabled = isValid && currentValue.isNotBlank()
                            ) {
                                Text("Format", color = accent, fontSize = 12.sp)
                            }
                        }
                        GlassTextField(
                            value = currentValue,
                            onValueChange = { valuesByType[type] = it },
                            label = "Initial JSON (object/array/value, or empty)",
                            singleLine = false,
                            placeholder = "{} or [] or null",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 140.dp)
                                .onFocusChanged { onFocusChange(it.isFocused) }
                        )
                    }
                }
            }
            
            Spacer(Modifier.height(16.dp))
            
            // Group selector
            GroupSelector(
                selectedGroup = selectedGroup,
                existingGroups = existingGroups,
                showNewGroupInput = showNewGroupInput,
                newGroupName = newGroupName,
                onGroupSelected = { selectedGroup = it },
                onShowNewGroupInput = { showNewGroupInput = it },
                onNewGroupNameChange = { newGroupName = it },
                onCreateGroup = {
                    if (newGroupName.isNotBlank()) {
                        selectedGroup = newGroupName
                        showNewGroupInput = false
                        newGroupName = ""
                    }
                },
                onFocusChange = onFocusChange,
                subtitleColor = subtitleColor,
                sectionBackground = sectionBackground
            )
            
            Spacer(Modifier.height(20.dp))
            
            // Save button
            GradientActionButton(
                text = stringResource(CoreUiR.string.action_save),
                onClick = {
                    if (name.isNotBlank()) {
                        val options = if (type == VariableType.DROPDOWN) dropdownOptions else emptyList()
                        val schema = if (type == VariableType.TABLE) tableSchema else null
                        val rows = if (type == VariableType.TABLE) tableRows else emptyList()
                        val nextRow = if (type == VariableType.TABLE) tableNextRow else 0
                        onConfirm(MacroVariable(
                            name = name, 
                            type = type, 
                            initialValue = valuesByType[type] ?: "", 
                            options = options, 
                            group = selectedGroup,
                            tableSchema = schema,
                            tableRows = rows,
                            tableNextRow = nextRow
                        ))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Type selector showing all VariableType options with styled radio buttons.
 */
@Composable
private fun TypeSelector(
    selectedType: VariableType,
    onTypeSelected: (VariableType) -> Unit,
    typeColors: Map<VariableType, Color>,
    textColor: Color,
    subtitleColor: Color,
    sectionBackground: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = sectionBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            VariableType.entries.forEach { type ->
                val isSelected = selectedType == type
                val typeColor = typeColors[type] ?: Color.Gray
                
                Surface(
                    onClick = { onTypeSelected(type) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) typeColor.copy(alpha = 0.15f) else Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSelected) Modifier.border(
                                width = 1.dp,
                                color = typeColor.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp)
                            ) else Modifier
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { onTypeSelected(type) },
                            colors = RadioButtonDefaults.colors(selectedColor = typeColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        
                        // Type icon
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(typeColor.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (type) {
                                    VariableType.STRING -> Icons.Default.TextFields
                                    VariableType.NUMBER -> Icons.Default.Tag
                                    VariableType.BOOLEAN -> Icons.Default.ToggleOn
                                    VariableType.DROPDOWN -> Icons.AutoMirrored.Filled.List
                                    VariableType.COORDINATE -> Icons.Default.GpsFixed
                                    VariableType.TABLE -> Icons.Default.GridOn
                                    VariableType.OBJECT -> Icons.Default.DataObject
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = typeColor
                            )
                        }
                        
                        Spacer(Modifier.width(12.dp))
                        
                        Column {
                            Text(
                                text = when (type) {
                                    VariableType.STRING -> "Text"
                                    VariableType.NUMBER -> "Number"
                                    VariableType.BOOLEAN -> "Boolean"
                                    VariableType.DROPDOWN -> "Dropdown"
                                    VariableType.COORDINATE -> "Coordinate"
                                    VariableType.TABLE -> "Table"
                                    VariableType.OBJECT -> "Object (JSON)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) typeColor else textColor
                            )
                            Text(
                                text = when (type) {
                                    VariableType.STRING -> "Any text value"
                                    VariableType.NUMBER -> "Numeric value (integer or decimal)"
                                    VariableType.BOOLEAN -> "True or false"
                                    VariableType.DROPDOWN -> "Select from predefined options"
                                    VariableType.COORDINATE -> "Screen position (x, y) from Find Template"
                                    VariableType.TABLE -> "Structured data with rows and columns"
                                    VariableType.OBJECT -> "Arbitrary JSON value (set via HTTP Request parse rule)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = subtitleColor
                            )
                        }
                    }
                }
                
                if (type != VariableType.entries.last()) {
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/**
 * Boolean value editor with checkbox toggle.
 */
@Composable
private fun BooleanValueEditor(
    currentValue: String,
    onValueChange: (String) -> Unit,
    textColor: Color,
    subtitleColor: Color,
    sectionBackground: Color
) {
    Text(
        "Default Value",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = subtitleColor
    )
    Spacer(Modifier.height(8.dp))
    
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = sectionBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { 
                    onValueChange(if (currentValue.lowercase() == "true") "false" else "true")
                }
                .padding(12.dp)
        ) {
            Checkbox(
                checked = currentValue.lowercase() == "true",
                onCheckedChange = { checked ->
                    onValueChange(if (checked) "true" else "false")
                },
                colors = CheckboxDefaults.colors(
                    checkedColor = Color(0xFF8B5CF6),
                    uncheckedColor = Color.White.copy(alpha = 0.5f)
                )
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (currentValue.lowercase() == "true") "True" else "False",
                color = textColor,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

/**
 * Dropdown value editor with options list management.
 */
@Composable
private fun DropdownValueEditor(
    dropdownOptions: List<String>,
    onOptionsChange: (List<String>) -> Unit,
    currentValue: String,
    onValueChange: (String) -> Unit,
    newOptionText: String,
    onNewOptionTextChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    textColor: Color,
    subtitleColor: Color,
    sectionBackground: Color
) {
    // Options section
    Text(
        "Options",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = subtitleColor
    )
    Spacer(Modifier.height(8.dp))
    
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = sectionBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // List current options
            dropdownOptions.forEachIndexed { index, option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        "${index + 1}.",
                        color = subtitleColor,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(24.dp)
                    )
                    Text(
                        option,
                        color = textColor,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { 
                            val newOptions = dropdownOptions.toMutableList().apply { removeAt(index) }
                            onOptionsChange(newOptions)
                            // Reset value if removed option was selected
                            if (currentValue == option) {
                                onValueChange(newOptions.firstOrNull() ?: "")
                            }
                        },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Remove",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            
            if (dropdownOptions.isNotEmpty()) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.1f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            
            // Add new option
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassTextField(
                    value = newOptionText,
                    onValueChange = onNewOptionTextChange,
                    label = "New option",
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (newOptionText.isNotBlank() && newOptionText !in dropdownOptions) {
                            val newOptions = dropdownOptions + newOptionText
                            onOptionsChange(newOptions)
                            if (newOptions.size == 1) {
                                onValueChange(newOptionText)
                            }
                            onNewOptionTextChange("")
                        }
                    }
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = "Add option",
                        tint = Color(0xFF10B981)
                    )
                }
            }
        }
    }
    
    // Default value selector
    if (dropdownOptions.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text(
            "Default Value",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = subtitleColor
        )
        Spacer(Modifier.height(8.dp))
        
        var expanded by remember { mutableStateOf(false) }
        
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = sectionBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = true }
                        .padding(12.dp)
                ) {
                    Text(
                        currentValue.ifEmpty { "Select default value" },
                        color = if (currentValue.isEmpty()) subtitleColor else textColor,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = subtitleColor
                    )
                }
                
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    dropdownOptions.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                onValueChange(option)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Group selector with option to create new group.
 */
@Composable
private fun GroupSelector(
    selectedGroup: String?,
    existingGroups: List<String>,
    showNewGroupInput: Boolean,
    newGroupName: String,
    onGroupSelected: (String?) -> Unit,
    onShowNewGroupInput: (Boolean) -> Unit,
    onNewGroupNameChange: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    subtitleColor: Color,
    sectionBackground: Color
) {
    val textColor = Color.White.copy(alpha = 0.9f)
    
    Text(
        "Group (Optional)",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = subtitleColor
    )
    Spacer(Modifier.height(8.dp))
    
    if (showNewGroupInput) {
        // New group input
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassTextField(
                value = newGroupName,
                onValueChange = onNewGroupNameChange,
                label = "New Group Name",
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            IconButton(
                onClick = onCreateGroup,
                enabled = newGroupName.isNotBlank()
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Create",
                    tint = if (newGroupName.isNotBlank()) Color(0xFF10B981) else Color.White.copy(alpha = 0.3f)
                )
            }
            IconButton(onClick = { onShowNewGroupInput(false) }) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Cancel",
                    tint = Color.White.copy(alpha = 0.6f)
                )
            }
        }
    } else {
        // Group dropdown
        var expanded by remember { mutableStateOf(false) }
        
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = sectionBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = true }
                        .padding(12.dp)
                ) {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = if (selectedGroup != null) Color(0xFF10B981) else subtitleColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        selectedGroup ?: "No Group (Ungrouped)",
                        color = if (selectedGroup != null) textColor else subtitleColor,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = subtitleColor
                    )
                }
                
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    // Ungrouped option
                    DropdownMenuItem(
                        text = { Text("No Group (Ungrouped)") },
                        onClick = {
                            onGroupSelected(null)
                            expanded = false
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                    
                    // Existing groups
                    existingGroups.forEach { group ->
                        DropdownMenuItem(
                            text = { Text(group) },
                            onClick = {
                                onGroupSelected(group)
                                expanded = false
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                    
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    
                    // Create new group option
                    DropdownMenuItem(
                        text = { Text("Create New Group...", color = Color(0xFF8B5CF6)) },
                        onClick = {
                            expanded = false
                            onShowNewGroupInput(true)
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                tint = Color(0xFF8B5CF6),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}
