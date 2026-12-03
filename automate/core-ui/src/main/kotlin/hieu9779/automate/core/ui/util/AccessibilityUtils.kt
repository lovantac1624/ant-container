package hieu9779.automate.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role

/**
 * Accessibility utilities for AutoMate UI components.
 * Provides consistent accessibility support across the app.
 */

// region Semantic Modifiers

/**
 * Modifier to mark an element as a heading for screen readers.
 */
fun Modifier.asHeading(): Modifier = this.semantics { heading() }

/**
 * Modifier to set a custom content description.
 */
fun Modifier.accessibilityDescription(description: String): Modifier = 
    this.semantics { contentDescription = description }

/**
 * Modifier to set state description (e.g., "expanded", "collapsed").
 */
fun Modifier.accessibilityStateDescription(state: String): Modifier = 
    this.semantics { stateDescription = state }

/**
 * Modifier to clear semantics for decorative elements.
 * Use this for icons that are purely decorative and should be ignored by screen readers.
 */
fun Modifier.decorative(): Modifier = this.clearAndSetSemantics { }

/**
 * Modifier to set role for accessibility services.
 */
fun Modifier.accessibilityRole(accessibilityRole: Role): Modifier = 
    this.semantics { role = accessibilityRole }

// endregion

// region Content Description Helpers

/**
 * Common icon content descriptions used throughout the app.
 * Provides consistent accessibility labels for icons.
 */
object IconContentDescriptions {
    // Navigation
    const val BACK = "Go back"
    const val CLOSE = "Close"
    const val MENU = "Open menu"
    const val MORE_OPTIONS = "More options"
    const val SETTINGS = "Settings"
    const val HOME = "Home"
    
    // Actions
    const val ADD = "Add new item"
    const val DELETE = "Delete"
    const val EDIT = "Edit"
    const val SAVE = "Save"
    const val SHARE = "Share"
    const val COPY = "Copy"
    const val SEARCH = "Search"
    const val FILTER = "Filter"
    const val SORT = "Sort"
    const val REFRESH = "Refresh"
    const val DOWNLOAD = "Download"
    const val UPLOAD = "Upload"
    const val PUBLISH = "Publish"
    
    // Playback
    const val PLAY = "Play"
    const val PAUSE = "Pause"
    const val STOP = "Stop"
    const val RECORD = "Start recording"
    const val STOP_RECORDING = "Stop recording"
    
    // Status
    const val INFO = "Information"
    const val WARNING = "Warning"
    const val ERROR = "Error"
    const val SUCCESS = "Success"
    const val LOADING = "Loading"
    
    // Expansion
    const val EXPAND = "Expand"
    const val COLLAPSE = "Collapse"
    const val EXPAND_MORE = "Show more"
    const val EXPAND_LESS = "Show less"
    
    // Selection
    const val CHECKBOX_CHECKED = "Selected"
    const val CHECKBOX_UNCHECKED = "Not selected"
    const val RADIO_SELECTED = "Selected"
    const val RADIO_UNSELECTED = "Not selected"
    
    // Drag & Drop
    const val DRAG_HANDLE = "Drag to reorder"
    const val MOVE_UP = "Move up"
    const val MOVE_DOWN = "Move down"
    
    // Macro specific
    const val RUN_MACRO = "Run macro"
    const val STOP_MACRO = "Stop macro"
    const val SCHEDULE_MACRO = "Schedule macro"
    const val DUPLICATE_MACRO = "Duplicate macro"
    const val MOVE_TO_GROUP = "Move to group"
    const val ADD_TO_GROUP = "Add to group"
    
    // Group specific
    const val CREATE_GROUP = "Create new group"
    const val RENAME_GROUP = "Rename group"
    const val DELETE_GROUP = "Delete group"
    const val EXPAND_GROUP = "Expand group"
    const val COLLAPSE_GROUP = "Collapse group"
    
    // Gallery specific
    const val VIEW_GALLERY = "View gallery"
    const val TEMPLATE = "Template"
    const val CATEGORY = "Category"
    const val PREVIEW = "Preview"
    
    // Settings
    const val THEME = "Theme settings"
    const val NOTIFICATIONS = "Notification settings"
    const val HELP = "Help and support"
    const val ABOUT = "About"
    const val PRIVACY = "Privacy settings"
    const val LANGUAGE = "Language settings"
    
    // Premium
    const val PREMIUM = "Premium feature"
    const val UPGRADE = "Upgrade to premium"
    const val PRO_BADGE = "Pro feature"
}

/**
 * Generates a content description for a macro item.
 */
fun macroContentDescription(
    name: String,
    isEnabled: Boolean,
    actionCount: Int,
    isScheduled: Boolean = false
): String {
    val status = if (isEnabled) "enabled" else "disabled"
    val actions = if (actionCount == 1) "1 action" else "$actionCount actions"
    val scheduled = if (isScheduled) ", scheduled" else ""
    return "Macro: $name, $status, $actions$scheduled"
}

/**
 * Generates a content description for a group.
 */
fun groupContentDescription(
    name: String,
    macroCount: Int,
    isExpanded: Boolean
): String {
    val items = if (macroCount == 1) "1 macro" else "$macroCount macros"
    val state = if (isExpanded) "expanded" else "collapsed"
    return "Group: $name, $items, $state"
}

/**
 * Generates a content description for a template card.
 */
fun templateContentDescription(
    name: String,
    category: String,
    downloadCount: Int,
    rating: Float? = null
): String {
    val downloads = when {
        downloadCount >= 1000000 -> "${downloadCount / 1000000}M downloads"
        downloadCount >= 1000 -> "${downloadCount / 1000}K downloads"
        else -> "$downloadCount downloads"
    }
    val ratingText = rating?.let { ", ${String.format("%.1f", it)} stars" } ?: ""
    return "Template: $name, $category, $downloads$ratingText"
}

/**
 * Generates a content description for action step.
 */
fun actionStepContentDescription(
    stepNumber: Int,
    actionType: String,
    isEnabled: Boolean
): String {
    val status = if (isEnabled) "enabled" else "disabled"
    return "Step $stepNumber: $actionType, $status"
}

/**
 * Generates state description for toggle.
 */
fun toggleStateDescription(isOn: Boolean): String = if (isOn) "On" else "Off"

/**
 * Generates state description for expandable sections.
 */
fun expandedStateDescription(isExpanded: Boolean): String = 
    if (isExpanded) "Expanded" else "Collapsed"

// endregion

// region Accessibility Actions

/**
 * Describes the action of playing/running a macro.
 */
const val ACTION_LABEL_RUN = "Run"

/**
 * Describes the action of stopping execution.
 */
const val ACTION_LABEL_STOP = "Stop"

/**
 * Describes the action of editing an item.
 */
const val ACTION_LABEL_EDIT = "Edit"

/**
 * Describes the action of deleting an item.
 */
const val ACTION_LABEL_DELETE = "Delete"

/**
 * Describes the action of duplicating an item.
 */
const val ACTION_LABEL_DUPLICATE = "Duplicate"

// endregion

// region Minimum Touch Target

/**
 * Minimum touch target size in dp as per accessibility guidelines (48dp).
 */
const val MIN_TOUCH_TARGET_SIZE = 48

// endregion
