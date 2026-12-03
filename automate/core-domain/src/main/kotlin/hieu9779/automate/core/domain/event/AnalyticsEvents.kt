package hieu9779.automate.core.domain.event

/**
 * Centralized analytics event names and parameter keys.
 * 
 * Grouped by feature area:
 * - Execution: Macro run lifecycle & performance
 * - Builder: Macro creation & editing
 * - Technical: Detection, accessibility, performance
 * - Engagement: App usage, screens, gallery
 */
object AnalyticsEvents {
    
    // ==================== EXECUTION EVENTS ====================
    
    const val EXECUTION_STARTED = "execution_started"
    const val EXECUTION_COMPLETED = "execution_completed"
    const val EXECUTION_STOPPED = "execution_stopped"
    const val EXECUTION_ERROR = "execution_error"
    const val EXECUTION_PAUSED = "execution_paused"
    const val EXECUTION_RESUMED = "execution_resumed"
    const val TEMPLATE_MATCH_RESULT = "template_match_result"
    const val TEMPLATE_NOT_FOUND = "template_not_found"
    const val SUB_MACRO_EXECUTED = "sub_macro_executed"
    
    // ==================== BUILDER EVENTS ====================
    
    const val MACRO_CREATED = "macro_created"
    const val MACRO_EDITED = "macro_edited"
    const val MACRO_DELETED = "macro_deleted"
    const val ACTION_ADDED = "action_added"
    const val TEMPLATE_CAPTURED = "template_captured"
    const val BUILDER_SESSION = "builder_session"
    const val BUILDER_TEST_ACTION = "builder_test_action"
    const val BUILDER_PLAY_ALL = "builder_play_all"
    
    // ==================== TECHNICAL EVENTS ====================
    
    const val DETECTION_PERFORMANCE = "detection_performance"
    const val ACCESSIBILITY_STATE = "accessibility_state"
    const val SCREENSHOT_CAPTURED = "screenshot_captured"
    const val SYSTEM_INTERRUPT = "system_interrupt"
    
    // ==================== ENGAGEMENT EVENTS ====================
    
    const val APP_OPENED = "app_opened"
    const val SCREEN_VIEWED = "screen_viewed"
    const val GALLERY_VIEWED = "gallery_viewed"
    const val GALLERY_GROUP_IMPORTED = "gallery_group_imported"
    const val GALLERY_GROUP_PUBLISHED = "gallery_group_published"
    const val GALLERY_SEARCH = "gallery_search"
}

/**
 * Centralized analytics parameter keys.
 */
object AnalyticsParams {
    // Common
    const val MACRO_ID = "macro_id"
    const val MACRO_NAME = "macro_name"
    const val ACTION_COUNT = "action_count"
    const val DURATION_MS = "duration_ms"
    const val SUCCESS = "success"
    
    // Execution
    const val LOOP_COUNT = "loop_count"
    const val IS_GROUP_RUN = "is_group_run"
    const val TOTAL_ACTIONS = "total_actions"
    const val SUCCESSFUL_ACTIONS = "successful_actions"
    const val FAILED_ACTIONS = "failed_actions"
    const val LOOPS_COMPLETED = "loops_completed"
    const val STOP_REASON = "stop_reason"
    const val PROGRESS_PERCENT = "progress_percent"
    const val ERROR_TYPE = "error_type"
    const val ACTION_TYPE = "action_type"
    const val ACTION_INDEX = "action_index"
    const val CONFIDENCE = "confidence"
    const val THRESHOLD = "threshold"
    const val ATTEMPTS = "attempts"
    const val PARENT_MACRO_ID = "parent_macro_id"
    const val SUB_MACRO_ID = "sub_macro_id"
    
    // Builder
    const val HAS_VARIABLES = "has_variables"
    const val HAS_LOOPS = "has_loops"
    const val HAS_CONDITIONS = "has_conditions"
    const val VARIABLE_COUNT = "variable_count"
    const val CONDITION_COUNT = "condition_count"
    const val HAS_ROI = "has_roi"
    const val ACTIONS_ADDED = "actions_added"
    const val ACTIONS_EDITED = "actions_edited"
    const val AGE_DAYS = "age_days"
    
    // Technical
    const val METHOD = "method"
    const val CONNECTED = "connected"
    const val INTERRUPT_TYPE = "interrupt_type"
    const val RESOLUTION = "resolution"
    
    // Engagement
    const val SCREEN_NAME = "screen_name"
    const val SESSION_NUMBER = "app_session_number"
    const val DAYS_SINCE_INSTALL = "days_since_install"
    const val CATEGORY = "category"
    const val SEARCH_QUERY = "search_query"
    const val RESULTS_COUNT = "results_count"
    const val GROUP_ID = "group_id"
    const val TEMPLATE_COUNT = "template_count"
    const val RATING = "rating"
}
