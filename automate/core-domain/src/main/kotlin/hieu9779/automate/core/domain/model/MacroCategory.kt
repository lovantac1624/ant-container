package hieu9779.automate.core.domain.model

/**
 * Category for organizing macros in the gallery
 */
data class MacroCategory(
    val id: String,
    val name: String,
    val description: String? = null,
    val icon: String? = null,
    val sortOrder: Int = 0
)
