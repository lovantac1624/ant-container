package hieu9779.automate.core.domain.executor

import kotlinx.coroutines.ThreadContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Multi-instance region binding.
 *
 * When Ant Container runs the same macro on several Virtual Display regions in
 * parallel, every instance is bound to ONE fixed regionId for its whole run.
 * The binding travels with the instance's coroutines via [RegionCoroutineContext]
 * (a [ThreadContextElement]), so the capture / gesture / monitor layers can read
 * "which region does THIS execution belong to" from [RegionBinding.current]
 * instead of consulting a single global "selected region". When no binding is
 * present (Main Display runs, single-region Studio runs) callers fall back to
 * the legacy globally-selected target, preserving the old behaviour.
 */
object RegionBinding {
    private val local = ThreadLocal<Int?>()

    /** Region bound to the calling thread's current execution, or null. */
    fun current(): Int? = local.get()

    fun set(regionId: Int?) {
        if (regionId == null) local.remove() else local.set(regionId)
    }
}

/**
 * Coroutine context element that installs [regionId] as the [RegionBinding]
 * on whatever thread the coroutine is resumed on, and restores the previous
 * value when it suspends. Two instances bound to different regions can share
 * thread pools safely: each resume re-installs its own region.
 */
class RegionCoroutineContext(val regionId: Int) : ThreadContextElement<Int?> {
    companion object Key : CoroutineContext.Key<RegionCoroutineContext>

    override val key: CoroutineContext.Key<RegionCoroutineContext> get() = Key

    override fun updateThreadContext(context: CoroutineContext): Int? {
        val old = RegionBinding.current()
        RegionBinding.set(regionId)
        return old
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: Int?) {
        RegionBinding.set(oldState)
    }
}
