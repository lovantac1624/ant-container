package com.xepgach.engine

/** Pure rules deciding when a newly scanned board/tray needs a confirming frame. */
object ScanValidationPolicy {
    fun isPlausibleBlockTransition(previous: Int, current: Int): Boolean {
        if (previous < 0) return true
        return when (previous) {
            3 -> current == 3 || current == 2
            2 -> current == 2 || current == 1
            1 -> current == 1 || current == 3
            0 -> current == 0 || current == 3
            else -> true
        }
    }

    fun reason(
        ambiguityReason: String?,
        lastStableBlockCount: Int,
        currentBlockCount: Int,
        lastStableBoardHash: String,
        currentBoardHash: String
    ): String? {
        return when {
            ambiguityReason != null -> ambiguityReason
            lastStableBlockCount < 0 ->
                "xác nhận frame đầu tiên trước khi chạy solver"
            currentBlockCount == 0 && lastStableBlockCount > 0 ->
                "số mảnh đổi ${lastStableBlockCount}->0"
            lastStableBlockCount == 0 && currentBlockCount == 3 ->
                "khay nạp bộ 3 mới; chờ animation bàn kết thúc"
            !isPlausibleBlockTransition(lastStableBlockCount, currentBlockCount) ->
                "chuyển số mảnh bất thường ${lastStableBlockCount}->$currentBlockCount"
            lastStableBoardHash.isNotEmpty() &&
                currentBoardHash != lastStableBoardHash ->
                "bàn thay đổi; xác nhận frame ổn định trước khi chạy solver"
            else -> null
        }
    }
}
