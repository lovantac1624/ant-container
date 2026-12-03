package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import java.io.File

enum class ViewMode { LIST, GRID }
enum class SortOption { NAME, DATE, SIZE, THRESHOLD }
enum class FilterOption { ALL, HAS_ROI, NO_ROI }

@Composable
fun EnhancedTemplateSelectionContent(
    templates: List<Template>,
    onBack: () -> Unit,
    onTemplateSelected: (Template) -> Unit,
    onCaptureNew: () -> Unit
) {
    val gradientColors = listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val itemBackground = Color(0xFF252540)
    val cardBackground = Color(0xFF1E1E35)
    
    var viewMode by remember { mutableStateOf(ViewMode.LIST) }
    var sortOption by remember { mutableStateOf(SortOption.NAME) }
    var sortAscending by remember { mutableStateOf(true) }
    var filterOption by remember { mutableStateOf(FilterOption.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showSortMenu by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }
    
    // Filter and sort templates
    val filteredTemplates = remember(templates, searchQuery, filterOption, sortOption, sortAscending) {
        templates
            .filter { template ->
                // Search filter
                val matchesSearch = searchQuery.isEmpty() || 
                    template.name.contains(searchQuery, ignoreCase = true)
                
                // ROI filter
                val matchesFilter = when (filterOption) {
                    FilterOption.ALL -> true
                    FilterOption.HAS_ROI -> template.roiX != null
                    FilterOption.NO_ROI -> template.roiX == null
                }
                
                matchesSearch && matchesFilter
            }
            .let { list ->
                // Sort
                val sorted = when (sortOption) {
                    SortOption.NAME -> list.sortedBy { it.name.lowercase() }
                    SortOption.DATE -> list.sortedByDescending { it.createdAt }
                    SortOption.SIZE -> list.sortedByDescending { it.width * it.height }
                    SortOption.THRESHOLD -> list.sortedByDescending { it.threshold }
                }
                if (sortAscending) sorted else sorted.reversed()
            }
    }
    
    Column(modifier = Modifier.fillMaxSize().padding(4.dp)) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, 
                    contentDescription = "Back",
                    tint = textColor
                )
            }
            Text(
                "Select Template",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                modifier = Modifier.weight(1f)
            )
            
            // View mode toggle
            IconButton(onClick = { viewMode = if (viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST }) {
                Icon(
                    if (viewMode == ViewMode.LIST) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                    contentDescription = "Toggle view",
                    tint = gradientColors[0]
                )
            }
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Capture New Button
        GradientActionButton(
            text = "Capture New",
            onClick = onCaptureNew,
            icon = Icons.Default.CameraAlt,
            modifier = Modifier.fillMaxWidth()
        )
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Search bar
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = itemBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = subtitleColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = textColor),
                    modifier = Modifier.weight(1f),
                    decorationBox = { innerTextField ->
                        if (searchQuery.isEmpty()) {
                            Text(
                                "Search templates...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = subtitleColor
                            )
                        }
                        innerTextField()
                    }
                )
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.size(20.dp)
                    ) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear", tint = subtitleColor, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Sort & Filter row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Sort button
            Box {
                Surface(
                    onClick = { showSortMenu = true },
                    shape = RoundedCornerShape(8.dp),
                    color = cardBackground,
                    modifier = Modifier.border(
                        1.dp,
                        gradientColors[0].copy(alpha = 0.3f),
                        RoundedCornerShape(8.dp)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Sort,
                            contentDescription = null,
                            tint = gradientColors[0],
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            sortOption.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelMedium,
                            color = textColor
                        )
                        val rotation by animateFloatAsState(if (sortAscending) 0f else 180f, label = "sort")
                        Icon(
                            Icons.Default.ArrowUpward,
                            contentDescription = null,
                            tint = gradientColors[0],
                            modifier = Modifier.size(14.dp).rotate(rotation)
                        )
                    }
                }
                
                SortDropdownMenu(
                    expanded = showSortMenu,
                    currentSort = sortOption,
                    isAscending = sortAscending,
                    onSortSelected = { sort, asc ->
                        sortOption = sort
                        sortAscending = asc
                        showSortMenu = false
                    },
                    onDismiss = { showSortMenu = false }
                )
            }
            
            // Filter button
            Box {
                Surface(
                    onClick = { showFilterMenu = true },
                    shape = RoundedCornerShape(8.dp),
                    color = if (filterOption != FilterOption.ALL) gradientColors[1].copy(alpha = 0.2f) else cardBackground,
                    modifier = Modifier.border(
                        1.dp,
                        if (filterOption != FilterOption.ALL) gradientColors[1] else gradientColors[1].copy(alpha = 0.3f),
                        RoundedCornerShape(8.dp)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.FilterList,
                            contentDescription = null,
                            tint = gradientColors[1],
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            when (filterOption) {
                                FilterOption.ALL -> "All"
                                FilterOption.HAS_ROI -> "Has ROI"
                                FilterOption.NO_ROI -> "No ROI"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = textColor
                        )
                    }
                }
                
                FilterDropdownMenu(
                    expanded = showFilterMenu,
                    currentFilter = filterOption,
                    onFilterSelected = { filter ->
                        filterOption = filter
                        showFilterMenu = false
                    },
                    onDismiss = { showFilterMenu = false }
                )
            }
            
            Spacer(modifier = Modifier.weight(1f))
            
            // Count badge
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = gradientColors[0].copy(alpha = 0.15f)
            ) {
                Text(
                    "${filteredTemplates.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = gradientColors[0],
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        // Template list/grid
        if (filteredTemplates.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.ImageNotSupported,
                        contentDescription = null,
                        tint = subtitleColor,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (templates.isEmpty()) "No templates yet" else "No matching templates",
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                    if (searchQuery.isNotEmpty() || filterOption != FilterOption.ALL) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { 
                            searchQuery = ""
                            filterOption = FilterOption.ALL
                        }) {
                            Text("Clear filters")
                        }
                    }
                }
            }
        } else {
            when (viewMode) {
                ViewMode.LIST -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredTemplates, key = { it.id }) { template ->
                            TemplateListItem(
                                template = template,
                                gradientColors = gradientColors,
                                textColor = textColor,
                                itemBackground = itemBackground,
                                onClick = { onTemplateSelected(template) }
                            )
                        }
                    }
                }
                ViewMode.GRID -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredTemplates, key = { it.id }) { template ->
                            TemplateGridItem(
                                template = template,
                                gradientColors = gradientColors,
                                textColor = textColor,
                                subtitleColor = subtitleColor,
                                itemBackground = itemBackground,
                                onClick = { onTemplateSelected(template) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateListItem(
    template: Template,
    gradientColors: List<Color>,
    textColor: Color,
    itemBackground: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = itemBackground,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.2f) }),
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Thumbnail
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(colors = gradientColors),
                        shape = RoundedCornerShape(6.dp)
                    )
            ) {
                AsyncImage(
                    model = File(template.imagePath),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF2A2A45)),
                    contentScale = ContentScale.Crop
                )
            }
            
            Spacer(Modifier.width(10.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = template.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BadgeChip(
                        text = "${template.width}×${template.height}",
                        color = gradientColors[0]
                    )
                    BadgeChip(
                        text = "${(template.threshold * 100).toInt()}%",
                        color = gradientColors[1]
                    )
                    if (template.roiX != null) {
                        BadgeChip(
                            text = "ROI",
                            color = Color(0xFF10B981)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateGridItem(
    template: Template,
    gradientColors: List<Color>,
    textColor: Color,
    subtitleColor: Color,
    itemBackground: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = itemBackground,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.85f)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.2f) }),
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Column(modifier = Modifier.padding(6.dp)) {
            // Thumbnail
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(colors = gradientColors),
                        shape = RoundedCornerShape(6.dp)
                    )
            ) {
                AsyncImage(
                    model = File(template.imagePath),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF2A2A45)),
                    contentScale = ContentScale.Crop
                )
                
                // ROI badge overlay
                if (template.roiX != null) {
                    Surface(
                        shape = RoundedCornerShape(bottomStart = 6.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.9f),
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Text(
                            "ROI",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(4.dp))
            
            Text(
                text = template.name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            
            Text(
                text = "${(template.threshold * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = subtitleColor
            )
        }
    }
}

@Composable
private fun BadgeChip(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = color.copy(alpha = 0.15f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    currentSort: SortOption,
    isAscending: Boolean,
    onSortSelected: (SortOption, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val menuBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    val accentColor = Color(0xFF3B82F6)
    
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            surface = menuBackground,
            surfaceContainer = menuBackground
        )
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            SortOption.entries.forEach { option ->
                val isSelected = currentSort == option
                DropdownMenuItem(
                    text = {
                        Text(
                            option.name.lowercase().replaceFirstChar { it.uppercase() },
                            color = if (isSelected) accentColor else textColor
                        )
                    },
                    onClick = {
                        if (isSelected) {
                            // Toggle direction
                            onSortSelected(option, !isAscending)
                        } else {
                            onSortSelected(option, true)
                        }
                    },
                    trailingIcon = {
                        if (isSelected) {
                            Icon(
                                if (isAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun FilterDropdownMenu(
    expanded: Boolean,
    currentFilter: FilterOption,
    onFilterSelected: (FilterOption) -> Unit,
    onDismiss: () -> Unit
) {
    val menuBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    val accentColor = Color(0xFF8B5CF6)
    
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            surface = menuBackground,
            surfaceContainer = menuBackground
        )
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            FilterOption.entries.forEach { option ->
                val isSelected = currentFilter == option
                DropdownMenuItem(
                    text = {
                        Text(
                            when (option) {
                                FilterOption.ALL -> "All Templates"
                                FilterOption.HAS_ROI -> "With ROI"
                                FilterOption.NO_ROI -> "Without ROI"
                            },
                            color = if (isSelected) accentColor else textColor
                        )
                    },
                    onClick = { onFilterSelected(option) },
                    leadingIcon = {
                        if (isSelected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                )
            }
        }
    }
}
