package hieu9779.automate.core.domain.model

/**
 * A user's review and rating of a shared macro
 */
data class MacroReview(
    val id: String,
    val sharedMacroId: String,
    val userId: String,
    val userName: String? = null,
    val rating: Int,  // 1-5 stars
    val review: String? = null,
    val isHelpfulCount: Int = 0,
    val userHasVoted: Boolean = false,
    val isCurrentUser: Boolean = false,  // True if this review belongs to current logged-in user
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    init {
        require(rating in 1..5) { "Rating must be between 1 and 5" }
    }
}

/**
 * Result of toggling helpful vote
 */
data class HelpfulVoteResult(
    val action: HelpfulVoteAction,
    val newCount: Int
)

enum class HelpfulVoteAction {
    ADDED,
    REMOVED
}
