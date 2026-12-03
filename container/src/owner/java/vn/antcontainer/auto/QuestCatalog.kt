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
 * while the panel's first row is upgrade_building. A catalog-order seq
 * mapping is therefore DISABLED (a warning is logged at load) and kept
 * only as a never-matching fallback.
 *
 * SEQ -> QUEST MAPPING (M2 phase C): the seq in row identification is
 * the index of the harvested row-title TEMPLATE FILE
 * (rowtitles/rt_<seq>.png), and [TEMPLATE_SEQ_QUEST] is the verified
 * template-file mapping from
 * ~/workspace/blackbox-auto/VIDEO_FINDINGS.md — frame-checked against
 * Joshua's own manual-run videos on Machine 1 (2026-12-03) and the
 * harvest traversal. rt_27/rt_28 are duplicate captures of the
 * rt_21/rt_23 titles (a same-size-NCC dedup miss in the first
 * harvest) and map to the same quests. The template seqs are NOT
 * pristine panel positions: that harvest's long fling scroll skipped
 * the consume_ap and donate_tech rows entirely, so e.g.
 * challenge_adventure is rt_9 although it sits at panel position 11.
 * donate_tech therefore has NO template yet; the improved harvest
 * (short scrolls, dedup seeded with the existing library and tolerant
 * of a ±8 px vertical offset) gives genuinely new titles fresh seqs
 * >= 31, which stay unmapped (seq-only) until verified and added here.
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
     * Quest key for a row-title template [seq]: the verified
     * template-file mapping ([TEMPLATE_SEQ_QUEST]) first; the catalog
     * file order only when it provably matches the panel (it does not
     * today); otherwise null (seq-only reporting).
     */
    fun questForSeq(seq: Int): String? {
        TEMPLATE_SEQ_QUEST[seq]?.let { return it }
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
         * Verified template-file seq -> catalog quest mapping
         * (VIDEO_FINDINGS.md, M2 phase C). Keys are the rt_<seq>.png
         * indices written by harvest v2 — NOT pristine panel
         * positions (see the class doc). rt_27/rt_28 duplicate
         * rt_21/rt_23 and map to the same quests. Panel-order names
         * from the videos resolve to catalog keys as: adventure ->
         * challenge_adventure, train_swift -> train_haste,
         * train_carrier -> train_mover, supplies -> get_supplies,
         * enhance_gear -> upgrade_gear, enhance_gene -> upgrade_gene,
         * duel_special -> specialized_duel, gather_* -> collect_*.
         */
        val TEMPLATE_SEQ_QUEST: Map<Int, String> = mapOf(
            0 to "upgrade_building",
            1 to "worship",
            2 to "boost_output",
            3 to "spec_ant",
            4 to "buy_box",
            5 to "quiz",
            6 to "legion_combat",
            7 to "hatch",
            8 to "help_ally",
            9 to "challenge_adventure",
            10 to "train_melee",
            11 to "train_haste",
            12 to "train_ranged",
            13 to "train_mover",
            14 to "get_supplies",
            15 to "upgrade_tech",
            16 to "upgrade_gear",
            17 to "upgrade_gene",
            18 to "consume_stamina",
            19 to "specialized_duel",
            20 to "predator_nest",
            21 to "harvest_peanut",
            22 to "collect_food",
            23 to "collect_leaf",
            24 to "collect_water",
            25 to "collect_fungus",
            26 to "dark_shop",
            27 to "harvest_peanut", // duplicate capture of rt_21 (dedup miss)
            28 to "collect_leaf",    // duplicate capture of rt_23 (dedup miss)
            29 to "dark_cavern",
            30 to "get_egg"
        )

        /**
         * The five M2 target quests (catalog keys) with their verified
         * row-title template seqs: worship rt_1, hatch rt_7,
         * get_supplies rt_14, harvest_peanut rt_21. donate_tech has NO
         * template yet (the first harvest's fling scroll skipped its
         * row); it becomes identifiable once the improved harvest
         * captures it under a fresh seq >= 31 and that seq is verified
         * and added to [TEMPLATE_SEQ_QUEST].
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
                        "catalog-order seq mapping DISABLED; seqs map via the verified template-file " +
                        "mapping (TEMPLATE_SEQ_QUEST, ${TEMPLATE_SEQ_QUEST.size} entries), unmapped seqs report seq only"
                )
            }
            log("quest catalog loaded: ${order.size} entries, rewards=${rewards.size}, handlers=${handlers.size}")
            return QuestCatalog(order, rewards, handlers, matches)
        }
    }
}
