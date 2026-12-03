package hieu9779.automate.feature.overlay.capture

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hieu9779.automate.core.domain.event.AnalyticsEvents
import hieu9779.automate.core.domain.event.AnalyticsParams
import hieu9779.automate.core.domain.event.AnalyticsTracker
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.usecase.SaveTemplateUseCase
import hieu9779.automate.core.domain.usecase.GetTemplateCountUseCase
import hieu9779.automate.core.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * ViewModel for Template Capture screen.
 * 
 * Manages state for:
 * - Screenshot bitmap
 * - Crop rectangle selection
 * - Template naming dialog
 * - Group selection for template
 * - Template save operation
 */
class TemplateCaptureViewModel(
    private val saveTemplateUseCase: SaveTemplateUseCase,
    private val getTemplateCountUseCase: GetTemplateCountUseCase,
    private val settingsRepository: SettingsRepository,
    private val macroGroupRepository: MacroGroupRepository? = null,
    private val analyticsTracker: AnalyticsTracker? = null
) : ViewModel() {
    
    // Screenshot bitmap from ScreenCaptureService
    private val _screenshot = MutableStateFlow<Bitmap?>(null)
    val screenshot: StateFlow<Bitmap?> = _screenshot.asStateFlow()
    
    // Current crop rectangle (from CropOverlayView)
    private val _cropRect = MutableStateFlow<Rect?>(null)
    val cropRect: StateFlow<Rect?> = _cropRect.asStateFlow()
    
    // Template name dialog visibility
    private val _showNameDialog = MutableStateFlow(false)
    val showNameDialog: StateFlow<Boolean> = _showNameDialog.asStateFlow()
    
    // Template name (auto-generated or user-entered)
    private val _templateName = MutableStateFlow("")
    val templateName: StateFlow<String> = _templateName.asStateFlow()
    
    // Available groups for template association
    private val _groups = MutableStateFlow<List<MacroGroup>>(emptyList())
    val groups: StateFlow<List<MacroGroup>> = _groups.asStateFlow()
    
    // Selected group for template (null = no group)
    private val _selectedGroupId = MutableStateFlow<String?>(null)
    val selectedGroupId: StateFlow<String?> = _selectedGroupId.asStateFlow()
    
    // ID of saved template (for result)
    private val _savedTemplateId = MutableStateFlow<String?>(null)
    val savedTemplateId: StateFlow<String?> = _savedTemplateId.asStateFlow()
    
    // Error message state
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    
    // Quick Capture Mode state
    private val _isQuickCaptureMode = MutableStateFlow(false)
    val isQuickCaptureMode: StateFlow<Boolean> = _isQuickCaptureMode.asStateFlow()

    // Quick Capture Size (default 200px)
    private val _quickCaptureSize = MutableStateFlow(200)
    val quickCaptureSize: StateFlow<Int> = _quickCaptureSize.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.quickCaptureSize.collect { size ->
                _quickCaptureSize.value = size
            }
        }
        
        // Load groups if repository is available
        loadGroups()
    }
    
    private fun loadGroups() {
        macroGroupRepository ?: return
        
        viewModelScope.launch {
            macroGroupRepository.getAllGroups()
                .catch { e -> Timber.e(e, "Failed to load groups") }
                .collect { groups ->
                    _groups.value = groups
                }
        }
    }
    
    /**
     * Select a group for the template
     */
    fun selectGroup(groupId: String?) {
        _selectedGroupId.value = groupId
        Timber.d("Selected group: $groupId")
    }

    /**
     * Sets the screenshot bitmap from ScreenCaptureService.
     */
    fun setScreenshot(bitmap: Bitmap) {
        _screenshot.value = bitmap
        Timber.d("Screenshot set in ViewModel: ${bitmap.width}x${bitmap.height}")
    }
    
    /**
     * Updates crop rectangle from CropOverlayView callback.
     */
    fun updateCropRect(rect: Rect?) {
        _cropRect.value = rect
        Timber.d("Crop rect updated: $rect")
    }
    
    /**
     * Validates if current crop selection meets minimum size requirement.
     * 
     * @return true if crop rect is >= 50x50px, false otherwise
     */
    fun isCropValid(): Boolean {
        val rect = _cropRect.value ?: return false
        val isValid = rect.width() >= 50 && rect.height() >= 50
        Timber.d("Crop valid: $isValid (width=${rect.width()}, height=${rect.height()})")
        return isValid
    }
    
    /**
     * Confirms crop selection and shows template name dialog.
     * 
     * Generates auto name like "Template 1", "Template 2", etc.
     */
    fun confirmCrop() {
        if (!isCropValid()) {
            Timber.w("Crop selection too small, cannot confirm")
            _error.value = "Selection too small (min 50x50)"
            return
        }
        
        // Generate auto name
        viewModelScope.launch {
            val count = getTemplateCountUseCase()
            _templateName.value = "Template ${count + 1}"
            _showNameDialog.value = true
            Timber.d("Crop confirmed, showing name dialog with auto name: ${_templateName.value}")
        }
    }
    
    /**
     * Updates template name from dialog input.
     */
    fun updateTemplateName(name: String) {
        _templateName.value = name
        Timber.d("Template name updated: $name")
    }
    
    /**
     * Dismisses template name dialog.
     */
    fun dismissNameDialog() {
        _showNameDialog.value = false
        Timber.d("Name dialog dismissed")
    }
    
    /**
     * Saves template with cropped bitmap to storage and database.
     * 
     * @param croppedBitmap The cropped screenshot bitmap
     */
    fun saveTemplate(croppedBitmap: Bitmap) {
        viewModelScope.launch {
            try {
                Timber.d("Saving template: name=${_templateName.value}, groupId=${_selectedGroupId.value}, size=${croppedBitmap.width}x${croppedBitmap.height}")
                
                val template = saveTemplateUseCase(
                    name = _templateName.value,
                    bitmap = croppedBitmap,
                    groupId = _selectedGroupId.value
                )
                
                _savedTemplateId.value = template.id
                Timber.d("Template saved successfully: id=${template.id}, groupId=${template.groupId}, threshold=${template.threshold}")
                
                // Track template captured
                analyticsTracker?.logEvent(AnalyticsEvents.TEMPLATE_CAPTURED, mapOf(
                    AnalyticsParams.HAS_ROI to (template.roiX != null)
                ))
            } catch (e: Exception) {
                Timber.e(e, "Failed to save template")
                _error.value = "Failed to save template: ${e.message}"
            }
        }
    }
    
    fun clearError() {
        _error.value = null
    }

    fun toggleCaptureMode() {
        _isQuickCaptureMode.value = !_isQuickCaptureMode.value
    }

    fun setQuickCaptureSize(size: Int) {
        _quickCaptureSize.value = size
    }
}