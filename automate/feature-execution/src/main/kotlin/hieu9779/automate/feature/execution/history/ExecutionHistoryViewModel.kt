package hieu9779.automate.feature.execution.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hieu9779.automate.core.domain.usecase.DeleteOldExecutionRecordsUseCase
import hieu9779.automate.core.domain.usecase.GetExecutionHistoryUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

class ExecutionHistoryViewModel(
    getExecutionHistoryUseCase: GetExecutionHistoryUseCase,
    private val deleteOldExecutionRecordsUseCase: DeleteOldExecutionRecordsUseCase
) : ViewModel() {
    
    val executionRecords = getExecutionHistoryUseCase()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    
    fun deleteOldRecords() {
        viewModelScope.launch {
            val deletedCount = deleteOldExecutionRecordsUseCase(retentionDays = 30)
            Timber.d("Deleted $deletedCount old execution records")
        }
    }
}
