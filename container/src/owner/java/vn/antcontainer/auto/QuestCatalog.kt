package vn.antcontainer.auto

import org.json.JSONObject

/**
 * The daily-quest catalog (bundled asset `antauto/quests_vn.json`,
 * 35 entries) plus the seq -> quest mapping used by row identification.
 *
 * CATALOG-ORDER FINDING (code review, 2026-12-03): quests_vn.json is a
 * key->entry object whose FILE order is alphabetical (alliance_shop,
 * boost_output, buy_box, challenge_adventure, collect_food, ...). That
 * is NOT the panel order — position 1 in the file is alliance_shop
 * while the panel's first row is upgrade_building. The verified
 * screen-1 panel sequence (live, 2026-12-03) is [VERIFIED_SCREEN1].
 * Per the M2 brief, a catalog-order seq mapping is therefore DISABLED
 * (a warning is logged at load); seqs are mapped only through the
 * independently verified screen-1 prefix (seq 0..8), and rows beyond
 * it report seq-only until a full panel order is verified live.
 *
 * The traversal seq counts only rows WITH an action button (green
 * "Tới" / gold "Nhận" bands) in top-down panel order; the final
 * locked row ("rèn luyện 10 lần", no button) has no band and no seq.
 */
class QuestCatalog private constructor(
    /** Catalog keys in the order they appear in quests_vn.json. */
    val fileOrder: List<String>,
    private val rewards: Map<String, Int>,
    private val handlers: Map<String, String>,
    /** True when the catalog file order matches the verified panel order. */
    val catalogOrderMatchesPanel: Boolean
) {

    /**
     * Quest key for a traversal [seq]: the verified screen-1 prefix
     * first; the catalog file order only when it provably matches the
     * panel (it does not today); otherwise null (seq-only reporting).
     */
    fun questForSeq(seq: Int): String? {
        if (seq in VERIFIED_SCREEN1.indices) return VERIFIED_SCREEN1[seq]
        if (catalogOrderMatchesPanel) return fileOrder.getOrNull(seq)
        return null
    }

    fun rewardFor(key: String): Int? = rewards[key]

    fun handlerFor(key: String): String? = handlers[key]

    companion object {
        /** Screen-1 panel order verified live on region 1 (2026-12-03). */
        val VERIFIED_SCREEN1: List<String> = listOf(
            "upgrade_building", // 1: tăng cấp Kiến Trúc
            "worship",          // 2: quỳ lạy BXH Sức Mạnh Cá Nhân
            "boost_output",     // 3: tăng sản lượng
            "spec_ant",         // 4: tăng cấp Kiến Đặc Chủng x3
            "buy_box",          // 5: Mua bất kỳ Hộp Tiếp Tế (DEFERRED)
            "quiz",             // 6: đáp đúng đề
            "legion_combat",    // 7: Kiến Chúa–Đấu Quân Đoàn x3 (SKIP)
            "hatch",            // 8: ấp trứng Phòng Ấp Trứng x5
            "help_ally"         // 9: giúp đỡ đồng minh x10
        )

        /**
         * The five M2 target quests (catalog keys). worship (seq 1) and
         * hatch (seq 7) are inside the verified prefix; donate_tech,
         * get_supplies and harvest_peanut sit deeper in the list, so
         * until their seqs are verified they can only be reported as
         * unknown-seq rows.
         */
        val M2_TARGETS: Set<String> = setOf(
            "worship", "hatch", "donate_tech", "get_supplies", "harvest_peanut"
        )

        /**
         * Parses the catalog asset text. The file order is recovered
         * with a top-level-key scan (org.json does not preserve order;
         * entries contain no nested objects, so `"key": {` only occurs
         * at depth 1); fields come from a normal JSONObject parse.
         */
        fun parse(text: String, log: (String) -> Unit): QuestCatalog {
            val order = ArrayList<String>()
            val keyRx = Regex(""""([a-z0-9_]+)"\s*:\s*\{""")
            for (m in keyRx.findAll(text)) {
                val key = m.groupValues[1]
                if (key !in order) order.add(key)
            }
            val rewards = HashMap<String, Int>()
            val handlers = HashMap<String, String>()
            try {
                val root = JSONObject(text)
                val names = root.names()
                if (names != null) {
                    for (i in 0 until names.length()) {
                        val key = names.getString(i)
                        val entry = root.optJSONObject(key) ?: continue
                        if (entry.has("reward")) rewards[key] = entry.optInt("reward")
                        if (entry.has("handler")) handlers[key] = entry.optString("handler")
                    }
                }
            } catch (error: Throwable) {
                log("quest catalog: JSONObject parse failed (${error.message}) — fields unavailable")
            }
            val matches = order.size >= VERIFIED_SCREEN1.size &&
                order.subList(0, VERIFIED_SCREEN1.size) == VERIFIED_SCREEN1
            if (matches) {
                log("quest catalog: file order MATCHES the verified screen-1 panel order — catalog-order seq mapping enabled")
            } else {
                log(
                    "quest catalog WARNING: quests_vn.json order does NOT match the verified panel order " +
                        "(file starts ${order.take(3)}, panel starts ${VERIFIED_SCREEN1.take(3)}) — " +
                        "catalog-order seq mapping DISABLED; seqs 0..${VERIFIED_SCREEN1.size - 1} map via the " +
                        "verified screen-1 prefix, deeper rows report seq only"
                )
            }
            log("quest catalog loaded: ${order.size} entries, rewards=${rewards.size}, handlers=${handlers.size}")
            return QuestCatalog(order, rewards, handlers, matches)
        }
    }
}
