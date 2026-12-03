package hieu9779.automate.feature.template.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.usecase.DeleteTemplateUseCase
import hieu9779.automate.core.domain.usecase.GetAllTemplatesUseCase
import hieu9779.automate.core.domain.usecase.GetTemplatesByGroupUseCase
import hieu9779.automate.core.domain.usecase.SearchTemplatesUseCase
import hieu9779.automate.core.domain.usecase.UpdateTemplateUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream

/**
 * State for template crop operation.
 */
sealed class CropState {
    /** No crop operation in progress */
    data object Idle : CropState()
    
    /** Loading bitmap from file */
    data class Loading(val template: Template) : CropState()
    
    /** Bitmap loaded and ready for cropping */
    data class Ready(val bitmap: Bitmap, val template: Template) : CropState()
    
    /** Saving cropped bitmap to file */
    data object Saving : CropState()
    
    /** Error occurred during crop operation */
    data class Error(val message: String) : CropState()
}

/**
 * ViewModel for Template Library screen.
 * 
 * Features:
 * - Real-time search with 300ms debounce
 * - Template preview dialog state
 * - Template deletion
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class TemplateLibraryViewModel(
    private val getAllTemplatesUseCase: GetAllTemplatesUseCase,
    private val deleteTemplateUseCase: DeleteTemplateUseCase,
    private val searchTemplatesUseCase: SearchTemplatesUseCase,
    private val updateTemplateUseCase: UpdateTemplateUseCase,
    private val getTemplatesByGroupUseCase: GetTemplatesByGroupUseCase,
    private val macroGroupRepository: MacroGroupRepository
) : ViewModel() {
    
    // Search query state
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    
    // Group filter state - null means "All Templates", "uncategorized" means ungrouped
    private val _selectedGroupFilter = MutableStateFlow<String?>(null)
    val selectedGroupFilter: StateFlow<String?> = _selectedGroupFilter.asStateFlow()
    
    // Available groups for filtering
    private val _groups = MutableStateFlow<List<MacroGroup>>(emptyList())
    val groups: StateFlow<List<MacroGroup>> = _groups.asStateFlow()
    
    // Loading state (for future pull-to-refresh)
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    // Selected template for preview dialog
    private val _selectedTemplate = MutableStateFlow<Template?>(null)
    val selectedTemplate: StateFlow<Template?> = _selectedTemplate.asStateFlow()
    
    // Set of imported group IDs (to filter out imported templates)
    private val _importedGroupIds = MutableStateFlow<Set<String>>(emptySet())
    
    init {
        // Load available groups for filtering (excluding imported groups)
        viewModelScope.launch {
            macroGroupRepository.getAllGroups().collect { groupList ->
                // Filter out imported groups from display
                _groups.value = groupList.filter { !it.isImported }
                // Track imported group IDs for template filtering
                _importedGroupIds.value = groupList.filter { it.isImported }.map { it.id }.toSet()
            }
        }
    }
    
    /**
     * Templates list with debounced search and group filtering.
     * 
     * Flow chain:
     * 1. combine searchQuery, selectedGroupFilter, and importedGroupIds
     * 2. debounce(300ms) waits for user to stop typing/selecting
     * 3. flatMapLatest switches to appropriate flow based on filters
     * 4. Filter out templates from imported groups
     * 5. stateIn converts to StateFlow for UI
     */
    val templates: StateFlow<List<Template>> = combine(
        searchQuery,
        selectedGroupFilter,
        _importedGroupIds
    ) { query, groupFilter, importedIds -> Triple(query, groupFilter, importedIds) }
        .debounce(300) // Wait 300ms after user stops typing
        .flatMapLatest { (query, groupFilter, importedIds) ->
            val baseFlow = when {
                // If search query is active, search takes priority
                query.isNotBlank() -> searchTemplatesUseCase(query)
                // Filter by specific group
                groupFilter != null && groupFilter != "uncategorized" -> 
                    getTemplatesByGroupUseCase(groupFilter)
                // Filter by uncategorized (null groupId)
                groupFilter == "uncategorized" -> 
                    getTemplatesByGroupUseCase(null)
                // No filter - get all
                else -> getAllTemplatesUseCase()
            }
            // Filter out templates from imported groups
            baseFlow.map { templateList ->
                templateList.filter { it.groupId == null || it.groupId !in importedIds }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000), // Keep active for 5s after UI stops collecting
            initialValue = emptyList()
        )
    
    /**
     * Updates search query.
     * 
     * Triggers templates flow to re-emit after 300ms debounce.
     */
    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }
    
    /**
     * Sets the group filter.
     * 
     * @param groupId Group ID to filter by, "uncategorized" for ungrouped, or null for all
     */
    fun onGroupFilterChange(groupId: String?) {
        _selectedGroupFilter.value = groupId
    }
    
    /**
     * Clears the group filter to show all templates.
     */
    fun clearGroupFilter() {
        _selectedGroupFilter.value = null
    }
    
    /**
     * Opens template preview dialog.
     */
    fun onTemplateClick(template: Template) {
        _selectedTemplate.value = template
    }
    
    /**
     * Closes template preview dialog.
     */
    fun dismissPreview() {
        _selectedTemplate.value = null
    }
    
    /**
     * Deletes a template by ID.
     * 
     * This will:
     * 1. Delete image file from storage
     * 2. Remove template from database
     * 3. templates flow will automatically re-emit updated list
     */
    fun deleteTemplate(templateId: String) {
        viewModelScope.launch {
            deleteTemplateUseCase(templateId)
        }
    }
    
    /**
     * Updates a template.
     */
    fun updateTemplate(template: Template) {
        viewModelScope.launch {
            updateTemplateUseCase(template)
            // Update selected template if it's the one being updated
            if (_selectedTemplate.value?.id == template.id) {
                _selectedTemplate.value = template
            }
        }
    }
    
    // ===== Crop State Management =====
    
    private val _cropState = MutableStateFlow<CropState>(CropState.Idle)
    val cropState: StateFlow<CropState> = _cropState.asStateFlow()
    
    /**
     * Load template bitmap for cropping.
     * Transitions: Idle -> Loading -> Ready/Error
     */
    fun loadForCrop(template: Template) {
        viewModelScope.launch {
            _cropState.value = CropState.Loading(template)
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(template.imagePath)
                }
                if (bitmap != null) {
                    _cropState.value = CropState.Ready(bitmap, template)
                    // Dismiss preview dialog to show crop dialog clearly
                    dismissPreview()
                } else {
                    _cropState.value = CropState.Error("Failed to load image")
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to load template image for cropping")
                _cropState.value = CropState.Error("Error loading image: ${e.message}")
            }
        }
    }
    
    /**
     * Save cropped bitmap to file and update template.
     * Transitions: Ready -> Saving -> Idle/Error
     * 
     * @param context Android context for file operations
     * @param newBitmap The cropped bitmap to save
     * @param cropRect The crop rectangle relative to original bitmap
     */
    fun saveCrop(context: Context, newBitmap: Bitmap, cropRect: Rect) {
        val currentState = _cropState.value
        if (currentState !is CropState.Ready) {
            Timber.w("saveCrop called but state is not Ready: $currentState")
            return
        }
        
        val template = currentState.template
        _cropState.value = CropState.Saving
        
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    // Create new file to force cache invalidation (Coil uses path as key)
                    val oldFile = File(template.imagePath)
                    val parentDir = oldFile.parentFile ?: context.filesDir
                    val newFilename = "template_${System.currentTimeMillis()}.png"
                    val newFile = File(parentDir, newFilename)
                    
                    FileOutputStream(newFile).use { out ->
                        newBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    
                    // Delete old file
                    if (oldFile.exists()) {
                        oldFile.delete()
                    }
                    
                    newFile.absolutePath
                }
                
                // Calculate new ROI relative to original screen
                val newRoiX = (template.roiX ?: 0) + cropRect.left
                val newRoiY = (template.roiY ?: 0) + cropRect.top
                
                val updatedTemplate = template.copy(
                    imagePath = result,
                    width = newBitmap.width,
                    height = newBitmap.height,
                    roiX = newRoiX,
                    roiY = newRoiY,
                    roiWidth = cropRect.width(),
                    roiHeight = cropRect.height()
                )
                
                updateTemplateUseCase(updatedTemplate)
                
                // Recycle old bitmap
                currentState.bitmap.recycle()
                
                _cropState.value = CropState.Idle
                Timber.d("Template cropped successfully: ${template.id}")
                
            } catch (e: Exception) {
                Timber.e(e, "Failed to save cropped template")
                _cropState.value = CropState.Error("Failed to save crop: ${e.message}")
            }
        }
    }
    
    /**
     * Dismiss crop dialog and clean up resources.
     */
    fun dismissCrop() {
        val currentState = _cropState.value
        if (currentState is CropState.Ready) {
            currentState.bitmap.recycle()
        }
        _cropState.value = CropState.Idle
    }
}
