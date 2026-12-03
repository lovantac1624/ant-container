package hieu9779.automate.core.domain.model

/**
 * Domain model for Template
 * 
 * Templates can optionally belong to a group for publishing.
 * See: docs/features/GROUP-SHARING-PRD.md Section 2.1 (US-L3)
 */
data class Template(
    val id: String,
    val name: String,
    val imagePath: String,
    val width: Int,
    val height: Int,
    val threshold: Float = 0.8f,
    val roiX: Int? = null,
    val roiY: Int? = null,
    val roiWidth: Int? = null,
    val roiHeight: Int? = null,
    
    // === Group association (for publishing) ===
    val groupId: String? = null,
    
    val createdAt: Long
)
