package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class LoopConfiguration(
    val loopCount: Int = 1, // 1 = no loop, -1 = infinite
    val loopDelayMs: Long = 0L, // Delay between loop iterations (0-60000ms)
    val stopOnError: Boolean = true // Stop entire execution on action failure
) {
    companion object {
        val DEFAULT = LoopConfiguration()
        val INFINITE_LOOP_COUNT = -1
        
        fun isInfinite(loopCount: Int): Boolean = loopCount == INFINITE_LOOP_COUNT
    }
    
    fun isLoopEnabled(): Boolean = loopCount > 1 || loopCount == INFINITE_LOOP_COUNT
}
