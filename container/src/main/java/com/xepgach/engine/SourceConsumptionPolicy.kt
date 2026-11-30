package com.xepgach.engine

/** Strict physical-slot transition checks used after a drag is released. */
object SourceConsumptionPolicy {
    fun wasConsumed(
        sourceSlot: Int,
        beforeCount: Int,
        beforeSignature: String,
        currentSlots: Set<Int>,
        currentSignature: String,
        strongUnfittedSlots: Set<Int> = emptySet()
    ): Boolean {
        if (sourceSlot !in 0..2 || beforeCount !in 1..3) return false

        val validUnfitted = strongUnfittedSlots.filter { it in 0..2 && it !in currentSlots }.toSet()
        val occupiedSlots = currentSlots + validUnfitted
        val occupiedCount = occupiedSlots.size
        val sourceStillOccupied = sourceSlot in occupiedSlots

        if (beforeCount >= 2) {
            // 3→2 và 2→1 chỉ hợp lệ khi đúng slot nguồn biến mất hoàn toàn (không còn cả
            // bằng chứng pixel mạnh chưa fit) và tổng số slot còn mảnh đúng bằng beforeCount - 1.
            return !sourceStillOccupied && occupiedCount == beforeCount - 1
        }

        // Với mảnh cuối, game có thể để khay trống trong một frame...
        if (!sourceStillOccupied && occupiedCount == 0) return true

        // ...hoặc nạp ngay bộ ba mới. Chỉ chấp nhận khi đủ cả ba slot vật lý đều có mảnh,
        // slot nguồn không ở trạng thái chưa fit (tránh nhận nhầm mảnh cũ đang mờ),
        // và chữ ký các mảnh đã fit đã thay đổi so với trước khi thả.
        return occupiedCount == 3 &&
            occupiedSlots == setOf(0, 1, 2) &&
            sourceSlot !in validUnfitted &&
            currentSignature.isNotEmpty() &&
            currentSignature != beforeSignature
    }
}
