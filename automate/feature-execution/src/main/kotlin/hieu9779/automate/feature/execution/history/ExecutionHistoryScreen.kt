package hieu9779.automate.feature.execution.history

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.feature.execution.R
import org.koin.androidx.compose.koinViewModel
import java.text.SimpleDateFormat
import java.util.*

import hieu9779.automate.core.ui.components.navigation.GlassTopBar
import hieu9779.automate.core.ui.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExecutionHistoryScreen(
    onNavigateBack: () -> Unit,
    viewModel: ExecutionHistoryViewModel = koinViewModel()
) {
    val records by viewModel.executionRecords.collectAsStateWithLifecycle()
    var selectedRecord by remember { mutableStateOf<ExecutionRecord?>(null) }
    
    Scaffold(
        topBar = {
            GlassTopBar(
                title = stringResource(R.string.history_title),
                navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
                onNavigationClick = onNavigateBack,
                actions = {
                    IconButton(onClick = { viewModel.deleteOldRecords() }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.history_clean_records))
                    }
                }
            )
        }
    ) { paddingValues ->
        if (records.isEmpty()) {
            EmptyHistoryState(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(Dimens.Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.md)
            ) {
                items(
                    items = records,
                    key = { it.id }
                ) { record ->
                    ExecutionRecordItem(
                        record = record,
                        onClick = { selectedRecord = record }
                    )
                }
            }
        }
    }
    
    // Execution Detail Dialog
    selectedRecord?.let { record ->
        ExecutionDetailDialog(
            record = record,
            onDismiss = { selectedRecord = null }
        )
    }
}

@Composable
private fun ExecutionRecordItem(
    record: ExecutionRecord,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (record.success) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (record.success) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (record.success) Color.Green else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(32.dp)
            )
            
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.macroName,
                    style = MaterialTheme.typography.titleMedium
                )
                
                Text(
                    text = formatTimestamp(record.timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                Text(
                    text = stringResource(R.string.history_actions_format, record.executedActions, record.totalActions, record.executionTimeMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                val errorMsg = record.errorMessage
                if (!record.success && errorMsg != null) {
                    Text(
                        text = stringResource(R.string.history_error_prefix, errorMsg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHistoryState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.History,
            contentDescription = null,
            modifier = Modifier.size(80.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Text(
            text = stringResource(R.string.history_empty_title),
            style = MaterialTheme.typography.titleMedium
        )
        
        Text(
            text = stringResource(R.string.history_empty_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ExecutionDetailDialog(
    record: ExecutionRecord,
    onDismiss: () -> Unit
) {
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(record.macroName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.history_detail_status, if (record.success) stringResource(R.string.history_detail_success) else stringResource(R.string.history_detail_failed)))
                Text(stringResource(R.string.history_detail_time, formatTimestamp(record.timestamp)))
                Text(stringResource(R.string.history_detail_duration, record.executionTimeMs))
                Text(stringResource(R.string.history_detail_actions, record.executedActions, record.totalActions))
                
                val errorMsg = record.errorMessage
                if (!record.success && errorMsg != null) {
                    HorizontalDivider()
                    Text(stringResource(R.string.history_detail_error_label), style = MaterialTheme.typography.labelMedium)
                    Text(errorMsg, color = MaterialTheme.colorScheme.error)
                }
                
                record.deviceModel?.let {
                    HorizontalDivider()
                    Text(stringResource(R.string.history_detail_device, it, record.androidVersion ?: ""))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(hieu9779.automate.core.ui.R.string.action_close))
            }
        }
    )
}

private fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestamp))
}
