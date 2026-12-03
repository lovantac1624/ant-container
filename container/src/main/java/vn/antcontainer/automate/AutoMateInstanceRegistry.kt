package vn.antcontainer.automate

/**
 * Pure bookkeeping for multi-instance AutoMate runs: which region runs which
 * macro, in which state, and how many instances may run at once.
 *
 * Deliberately free of Android/coroutine dependencies so the isolation rules
 * (one instance per region, stop is per-region, cap + queue) are unit-testable
 * on the JVM. [AutoMateMultiRunner] drives real engines on top of this.
 */
class AutoMateInstanceRegistry(
    val maxInstances: Int
) {
    enum class State { QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, STOPPED, SKIPPED }

    data class Status(
        val regionId: Int,
        val macroId: String,
        val state: State,
        val detail: String = "",
        val startedAtMs: Long = 0L
    )

    enum class StartDecision { STARTED, QUEUED, REJECTED_DUPLICATE }

    private val lock = Any()
    private val statuses = LinkedHashMap<Int, Status>()
    private val queue = ArrayDeque<Int>()

    fun snapshot(): Map<Int, Status> = synchronized(lock) { LinkedHashMap(statuses) }

    fun statusOf(regionId: Int): Status? = synchronized(lock) { statuses[regionId] }

    /**
     * Instances occupying a run slot: RUNNING plus PAUSED (a paused
     * instance still holds its engine and its slot — it must keep counting
     * against the cap, or a queued region could be promoted on top of it).
     */
    fun runningCount(): Int = synchronized(lock) {
        statuses.values.count { it.state == State.RUNNING || it.state == State.PAUSED }
    }

    /**
     * Registers an instance for [regionId]. A region that already has a
     * QUEUED/RUNNING/PAUSED instance is rejected (one instance per region,
     * max). Beyond [maxInstances] running, the instance is QUEUED and
     * promoted by [promoteNextQueued] when a running instance finishes.
     */
    fun tryStart(regionId: Int, macroId: String, nowMs: Long = System.currentTimeMillis()): StartDecision {
        synchronized(lock) {
            val existing = statuses[regionId]
            if (existing != null && (existing.state == State.RUNNING ||
                    existing.state == State.QUEUED || existing.state == State.PAUSED)
            ) {
                return StartDecision.REJECTED_DUPLICATE
            }
            return if (runningCountLocked() < maxInstances) {
                statuses[regionId] = Status(regionId, macroId, State.RUNNING, startedAtMs = nowMs)
                StartDecision.STARTED
            } else {
                statuses[regionId] = Status(regionId, macroId, State.QUEUED, detail = "Chờ slot trống")
                if (!queue.contains(regionId)) queue.addLast(regionId)
                StartDecision.QUEUED
            }
        }
    }

    /** Marks a region terminal/skipped without touching any other region. */
    fun finish(regionId: Int, state: State, detail: String = "") {
        synchronized(lock) {
            val existing = statuses[regionId] ?: return
            if (existing.state == State.RUNNING || existing.state == State.QUEUED ||
                existing.state == State.PAUSED
            ) {
                statuses[regionId] = existing.copy(state = state, detail = detail)
            }
            queue.remove(regionId)
        }
    }

    /**
     * RUNNING -> PAUSED (the engine confirmed it reached a pause
     * checkpoint). Returns false when the region was not RUNNING — a late
     * pause signal for an already finished/stopped run must not resurrect
     * it as paused.
     */
    fun markPaused(regionId: Int): Boolean {
        synchronized(lock) {
            val existing = statuses[regionId] ?: return false
            if (existing.state != State.RUNNING) return false
            statuses[regionId] = existing.copy(state = State.PAUSED, detail = "Đã tạm dừng")
            return true
        }
    }

    /** PAUSED -> RUNNING (the engine left its pause checkpoint). */
    fun markResumed(regionId: Int): Boolean {
        synchronized(lock) {
            val existing = statuses[regionId] ?: return false
            if (existing.state != State.PAUSED) return false
            statuses[regionId] = existing.copy(state = State.RUNNING, detail = "")
            return true
        }
    }

    fun markSkipped(regionId: Int, macroId: String, detail: String) {
        synchronized(lock) {
            statuses[regionId] = Status(regionId, macroId, State.SKIPPED, detail = detail)
        }
    }

    /**
     * Requests a stop for ONE region. Returns the state the instance was in
     * (RUNNING/QUEUED/PAUSED), or null if there was nothing stoppable —
     * other regions are never affected.
     */
    fun requestStop(regionId: Int): State? {
        synchronized(lock) {
            val existing = statuses[regionId] ?: return null
            if (existing.state != State.RUNNING && existing.state != State.QUEUED &&
                existing.state != State.PAUSED
            ) {
                return null
            }
            val was = existing.state
            statuses[regionId] = existing.copy(state = State.STOPPED, detail = "Đã dừng")
            queue.remove(regionId)
            return was
        }
    }

    /**
     * If a slot is free, promotes the oldest QUEUED instance to RUNNING and
     * returns its regionId; null when the queue is empty or the cap is hit.
     */
    fun promoteNextQueued(nowMs: Long = System.currentTimeMillis()): Int? {
        synchronized(lock) {
            if (runningCountLocked() >= maxInstances) return null
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                val existing = statuses[next]
                if (existing != null && existing.state == State.QUEUED) {
                    statuses[next] = existing.copy(
                        state = State.RUNNING,
                        detail = "",
                        startedAtMs = nowMs
                    )
                    return next
                }
            }
            return null
        }
    }

    /** Regions with a stoppable (RUNNING/QUEUED/PAUSED) instance. */
    fun activeRegionIds(): List<Int> = synchronized(lock) {
        statuses.values
            .filter {
                it.state == State.RUNNING || it.state == State.QUEUED || it.state == State.PAUSED
            }
            .map { it.regionId }
    }

    private fun runningCountLocked(): Int =
        statuses.values.count { it.state == State.RUNNING || it.state == State.PAUSED }
}
