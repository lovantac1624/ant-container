package vn.antcontainer

import org.json.JSONObject

/**
 * Protocol host <-> guest cho Ant Auto (MVP, Option D).
 *
 * - Transport: LocalSocket abstract, 1 dong JSON UTF-8 = 1 message (JSON-lines).
 * - Guest mo server `ant_auto_v1_<region>` (+ `_p<pid>`); host la client.
 * - Moi message co `id`; 1 lenh tai 1 thoi diem/vung; timeout mac dinh 30s.
 * - Auth: token ngau nhien moi lan guest khoi dong, host hoc qua broadcast
 *   [GuestAutoAgent.ACTION_AUTO_TARGET_CHANGED]; peer con bi chan boi UID
 *   (giong VirtualDisplayTouchBridge). File nay KHONG dung API Android
 *   (chi org.json) de unit test chay duoc tren JVM.
 */
object GuestAutoProtocol {

    const val SOCKET_PREFIX = "ant_auto_v1_"
    const val PROTOCOL_VERSION = 1

    /** Gioi han 1 message: du cho goi (102,1) ~73KB + JSON. */
    const val MAX_MESSAGE_BYTES = 1024 * 1024

    /** Timeout mac dinh moi lenh Lua (khop timeout Python run_lua). */
    const val DEFAULT_TIMEOUT_MS = 30_000

    /** Cho readback sau send (102,1): doi model ActiveRewardData cap nhat. */
    const val DAILY_READBACK_WAIT_MS = 2_000L

    /**
     * Poll readback sau send (102,1) (2026-12-09, thay sleep co dinh 2s):
     * doc baseline truoc send, roi poll moi DAILY_READBACK_POLL_MS cho toi
     * khi ket qua doi so voi baseline hoac het DAILY_READBACK_MAX_WAIT_MS.
     * Du lieu (102,1) thuong KHONG doi giua 2 lan query lien tiep (live
     * 10 lan deu totalScore=2900 tasks=34) nen maxWait la gioi han cung
     * bat buoc — het maxWait thi dung ket qua poll cuoi (server gan nhu
     * chac chan da tra loi trong 1500ms, gap ~3,4 lan RTT max 0,44s).
     */
    const val DAILY_READBACK_POLL_MS = 100L
    const val DAILY_READBACK_MAX_WAIT_MS = 1_500L

    /**
     * Poll tin hieu RX sau send (102,1) (2026-12-09): op `rx` chi doc
     * counter native (khong chay Lua, khong gui lenh game) nen re hon
     * poll readback rat nhieu — poll moi 50ms thay vi 100ms. Dung
     * counter lam tin hieu chinh (tranh lech dong ho host/guest); `msAgo`
     * trong RxStatus chi de chan doan, khong dung de quyet dinh dung.
     */
    const val RX_POLL_MS = 50L

    /** Timeout rieng cho op `rx` (chi doc counter): 2s, khong dung timeout exec 30s. */
    const val RX_TIMEOUT_MS = 2_000

    // --- Kind `lua` / `exec_rx` qua relay (GuestSocketTransport, 2026-12-09) --
    // User chot mo kind `lua` 13:27: relay duoc cho Lua tuy y; bien phap
    // giam thieu bat buoc: log moi snippet vao LaunchDiagnostics (hash +
    // do dai + 500 ky tu dau, khong log room code/token).

    /** Gioi han do dai snippet Lua qua relay: 60KB (trong cap 64KB cua relay). Tinh theo byte UTF-8. */
    const val MAX_LUA_BYTES = 60 * 1024

    /**
     * Timeout mac dinh cho doi RX sau send o kind `exec_rx`: 8s, giong
     * `query_rx(timeout=8)` cua Python (`lua_send.py`). Du de cho RTT
     * 8085 (~0,26–0,34s/lenh) + xu ly server, van nam trong timeout lenh
     * relay (toi da 30s) khi cong them thoi gian exec send.
     */
    const val DEFAULT_RX_TIMEOUT_MS = 8_000

    /** Clamp cho `rxTimeoutMs`: duoi 500ms vo nghia (chua kip RTT), tren 30s vuot timeout lenh relay. */
    const val RX_TIMEOUT_MIN_MS = 500
    const val RX_TIMEOUT_MAX_MS = 30_000

    /** Poll counter RX trong app o kind `exec_rx`: moi 100ms (ngu hon 50ms cua (102,1) vi doi toi 8s). */
    const val EXEC_RX_POLL_MS = 100L

    /** Clamp an toan cho config poll (tranh config sai gay cho qua lau / spam exec). */
    const val DAILY_READBACK_POLL_MIN_MS = 50L
    const val DAILY_READBACK_MAX_WAIT_MIN_MS = 500L
    const val DAILY_READBACK_MAX_WAIT_MAX_MS = 5_000L

    fun socketName(regionId: Int): String = SOCKET_PREFIX + regionId

    fun processSocketName(regionId: Int, pid: Int): String =
        SOCKET_PREFIX + regionId + "_p" + pid

    fun isValidSocketName(regionId: Int, candidate: String?): Boolean {
        if (candidate.isNullOrEmpty()) return false
        val base = socketName(regionId)
        if (candidate == base) return true
        if (!candidate.startsWith(base + "_p")) return false
        val pidPart = candidate.substring(base.length + 2)
        if (pidPart.isEmpty()) return false
        for (c in pidPart) if (!c.isDigit()) return false
        return pidPart.toIntOrNull() != null && pidPart.toInt() > 0
    }

    /** Cau hinh poll readback da resolve (pollMs + maxWaitMs, da clamp). */
    data class ReadbackPollConfig(val pollMs: Long, val maxWaitMs: Long)

    /**
     * Resolve cau hinh poll readback tu 1 lenh trong snippets.json.
     * Thu tu uu tien maxWait: readbackMaxWaitMs -> readbackWaitMs (cu, giu
     * lam fallback cho file cu) -> DAILY_READBACK_MAX_WAIT_MS.
     * Poll: readbackPollMs -> DAILY_READBACK_POLL_MS.
     * Clamp: pollMs >= 50ms; maxWait trong [500ms, 5000ms].
     */
    fun resolveReadbackPollConfig(cmd: JSONObject): ReadbackPollConfig {
        val pollRaw = if (cmd.has("readbackPollMs")) cmd.optLong("readbackPollMs", DAILY_READBACK_POLL_MS)
            else DAILY_READBACK_POLL_MS
        val maxRaw = when {
            cmd.has("readbackMaxWaitMs") -> cmd.optLong("readbackMaxWaitMs", DAILY_READBACK_MAX_WAIT_MS)
            cmd.has("readbackWaitMs") -> cmd.optLong("readbackWaitMs", DAILY_READBACK_WAIT_MS)
            else -> DAILY_READBACK_MAX_WAIT_MS
        }
        val pollMs = if (pollRaw < DAILY_READBACK_POLL_MIN_MS) DAILY_READBACK_POLL_MIN_MS else pollRaw
        val maxWaitMs = when {
            maxRaw < DAILY_READBACK_MAX_WAIT_MIN_MS -> DAILY_READBACK_MAX_WAIT_MIN_MS
            maxRaw > DAILY_READBACK_MAX_WAIT_MAX_MS -> DAILY_READBACK_MAX_WAIT_MAX_MS
            else -> maxRaw
        }
        return ReadbackPollConfig(pollMs, maxWaitMs)
    }

    /**
     * Readback da doi so voi baseline chua? baseline==null (doc baseline
     * loi) hoac current==null -> khong so sanh duoc -> false. Chuoi ket qua
     * la toan bo model ActiveRewardData nen bat ky thay doi nao
     * (score/totalScore/castleLevel/tasks) deu dung poll.
     */
    fun readbackChanged(baseline: String?, current: String?): Boolean {
        if (baseline == null || current == null) return false
        return current != baseline
    }

    /**
     * Poll dung khi: baseline==null (lan dau co ket qua la du — khong so
     * sanh duoc, dung ngay thay vi cho het maxWait) hoac ket qua doi so voi
     * baseline. current==null (poll loi) thi khong dung, thu lai lan sau.
     */
    fun readbackPollShouldStop(baseline: String?, current: String?): Boolean {
        if (current == null) return false
        if (baseline == null) return true
        return current != baseline
    }

    /** Tom tat chuoi DAILY_READBACK_LUA: score/totalScore/castleLevel/tasks=N. */
    fun summarizeDailyReadback(text: String): String {
        var score: String? = null
        var total: String? = null
        var castle: String? = null
        var tasks = 0
        for (line in text.split("\n")) {
            when {
                line.startsWith("score=") -> score = line.substringAfter("=")
                line.startsWith("totalScore=") -> total = line.substringAfter("=")
                line.startsWith("castleLevel=") -> castle = line.substringAfter("=")
                line.startsWith("TASK\t") -> tasks++
            }
        }
        if (score == null && total == null && castle == null && tasks == 0) {
            val head = text.take(120).replace("\n", " ")
            return "readback lạ: $head"
        }
        return "score=$score totalScore=$total castleLv=$castle tasks=$tasks"
    }

    // --- Kenh antauto qua relay per-session 850ms (2026-12-09) ---------------
    // Kind goc: `daily1021` (chi lenh doc (102,1)). Tu GuestSocketTransport
    // (2026-12-09, user chot 13:27): them kind `lua` / `exec_rx` — relay
    // duoc cho Lua tuy y; bien phap giam thieu bat buoc la log moi snippet
    // vao LaunchDiagnostics (hash + do dai + 500 ky tu dau, xem
    // luaSnippetLogLine). Tat ca ham o day thuan JVM (chi org.json) de
    // unit test duoc, khong dung API Android.

    /** Clamp cho timeout lenh antauto qua relay: ngoai [5s, 30s] -> clamp, khong bao loi. */
    const val ANT_AUTO_TIMEOUT_MIN_MS = 5_000
    const val ANT_AUTO_TIMEOUT_MAX_MS = 30_000

    /** Tom tat (102,1) dang so (de build result JSON cho relay). */
    data class DailySummary(
        val score: Int?,
        val totalScore: Int?,
        val castleLv: Int?,
        val tasks: Int
    )

    /**
     * Parse chuoi DAILY_READBACK_LUA thanh so — cung logic quet dong voi
     * summarizeDailyReadback nhung tra so thay vi chuoi. Tra null khi
     * khong co field nao (score/totalScore/castleLevel deu vang va khong
     * co dong TASK\t) — khop truong hop "readback la" cua nut bam.
     */
    fun parseDailySummary(text: String): DailySummary? {
        var score: Int? = null
        var total: Int? = null
        var castle: Int? = null
        var tasks = 0
        for (line in text.split("\n")) {
            when {
                line.startsWith("score=") -> score = line.substringAfter("=").trim().toIntOrNull() ?: score
                line.startsWith("totalScore=") -> total = line.substringAfter("=").trim().toIntOrNull() ?: total
                line.startsWith("castleLevel=") -> castle = line.substringAfter("=").trim().toIntOrNull() ?: castle
                line.startsWith("TASK\t") -> tasks++
            }
        }
        if (score == null && total == null && castle == null && tasks == 0) return null
        return DailySummary(score, total, castle, tasks)
    }

    /**
     * Lenh antauto tu relay. Tu GuestSocketTransport (2026-12-09) co them
     * kind `lua` / `exec_rx`:
     * - `lua`: snippet Lua tuy y (kind `lua` va `exec_rx` bat buoc co, xem
     *   validateAntAutoCommand); null khi command khong co field `lua`.
     * - `rxDest` / `rxCmd`: (dest,cmd) can doi RX o kind `exec_rx`; null
     *   khi khong co field (kind `lua` / `daily1021` bo qua).
     * - `rxTimeoutMs`: thoi gian doi RX o kind `exec_rx`, mac dinh
     *   DEFAULT_RX_TIMEOUT_MS (8s), clamp [RX_TIMEOUT_MIN_MS,
     *   RX_TIMEOUT_MAX_MS]; kind khac bo qua gia tri nay.
     */
    data class AntAutoCommand(
        val id: Int,
        val kind: String,
        val timeoutMs: Int,
        val lua: String? = null,
        val rxDest: Int? = null,
        val rxCmd: Int? = null,
        val rxTimeoutMs: Int = DEFAULT_RX_TIMEOUT_MS
    )

    /**
     * Parse command relay -> app. Tra null khi thieu `id` (khong phai int > 0)
     * hoac thieu `kind` (rong). `timeoutMs` mac dinh DEFAULT_TIMEOUT_MS,
     * clamp [ANT_AUTO_TIMEOUT_MIN_MS, ANT_AUTO_TIMEOUT_MAX_MS]. Kind la van
     * parse duoc (quyet dinh unknown_kind nam o tang relay, khong phai parser).
     * Field `lua` / `rxDest` / `rxCmd` / `rxTimeoutMs` chi parse (khong
     * reject o day): validate chat nam o validateAntAutoCommand de relay
     * ack + tra loi ma loi ro rang thay vi bo qua lang nhu bad_command.
     */
    fun parseAntAutoCommand(json: JSONObject?): AntAutoCommand? {
        if (json == null) return null
        val id = json.optInt("id", 0)
        if (id <= 0) return null
        val kind = json.optString("kind", "")
        if (kind.isEmpty()) return null
        val rawTimeout = json.optInt("timeoutMs", DEFAULT_TIMEOUT_MS)
        val timeoutMs = when {
            rawTimeout < ANT_AUTO_TIMEOUT_MIN_MS -> ANT_AUTO_TIMEOUT_MIN_MS
            rawTimeout > ANT_AUTO_TIMEOUT_MAX_MS -> ANT_AUTO_TIMEOUT_MAX_MS
            else -> rawTimeout
        }
        val lua = if (json.has("lua") && !json.isNull("lua")) json.optString("lua") else null
        val rxDest = if (json.has("rxDest") && !json.isNull("rxDest")) json.optInt("rxDest") else null
        val rxCmd = if (json.has("rxCmd") && !json.isNull("rxCmd")) json.optInt("rxCmd") else null
        val rawRxTimeout = json.optInt("rxTimeoutMs", DEFAULT_RX_TIMEOUT_MS)
        val rxTimeoutMs = when {
            rawRxTimeout < RX_TIMEOUT_MIN_MS -> RX_TIMEOUT_MIN_MS
            rawRxTimeout > RX_TIMEOUT_MAX_MS -> RX_TIMEOUT_MAX_MS
            else -> rawRxTimeout
        }
        return AntAutoCommand(id, kind, timeoutMs, lua, rxDest, rxCmd, rxTimeoutMs)
    }

    /**
     * Validate chat 1 command da parse xong (kind `lua` / `exec_rx`).
     * Tra null neu hop le, ma loi may neu khong:
     * - `empty_lua`: kind `lua`/`exec_rx` thieu field `lua` hoac rong.
     * - `lua_too_long`: snippet dai hon MAX_LUA_BYTES (60KB, tinh theo byte UTF-8).
     * - `invalid_rx_dest`: kind `exec_rx` thieu `rxDest` hoac dest < 1 (dest that bat dau tu 1).
     * - `invalid_rx_cmd`: kind `exec_rx` thieu `rxCmd` hoac cmd < 0 (cmd 0 co that: (3,0) heartbeat).
     * Kind khac (`daily1021` va kind la — relay xu ly unknown_kind rieng)
     * khong validate gi o day. `rxTimeoutMs` da clamp o parser nen khong
     * co ma loi cho no.
     */
    fun validateAntAutoCommand(cmd: AntAutoCommand): String? {
        if (cmd.kind != "lua" && cmd.kind != "exec_rx") return null
        val lua = cmd.lua
        if (lua.isNullOrEmpty()) return "empty_lua"
        if (lua.toByteArray(Charsets.UTF_8).size > MAX_LUA_BYTES) return "lua_too_long"
        if (cmd.kind == "exec_rx") {
            if (cmd.rxDest == null || cmd.rxDest < 1) return "invalid_rx_dest"
            if (cmd.rxCmd == null || cmd.rxCmd < 0) return "invalid_rx_cmd"
        }
        return null
    }

    /** SHA-256 hex (chu thuong) cua 1 chuoi — de log snippet ma khong log nguyen van. Thuan JVM. */
    fun sha256Hex(text: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(v.toString(16))
        }
        return sb.toString()
    }

    /**
     * 1 dong log cho moi snippet Lua qua relay (bien phap giam thieu bat
     * buoc khi mo kind `lua`): hash SHA-256 + do dai byte + 500 ky tu dau
     * (xuong dong ep thanh khoang trang de giu 1 dong log). KHONG log room
     * code/token — dong nay chi co snippet; room code khong bao gio nam
     * trong snippet. `rxSuffix` chi dung cho `exec_rx` (vd " rx=102:1").
     */
    fun luaSnippetLogLine(region: Int, kind: String, lua: String, rxSuffix: String = ""): String {
        val head = lua.take(500).replace("\n", " ").replace("\r", " ")
        return "GuestAuto $kind vùng=$region$rxSuffix lua sha256=${sha256Hex(lua)}" +
            " len=${lua.toByteArray(Charsets.UTF_8).size}B head=$head"
    }

    /**
     * Build result JSON antauto (app -> relay, §3.2). Nhan tham so nguyen
     * thuy (khong nhan Daily1021Result) de GuestAutoProtocol khong phu
     * thuoc GuestAutoRouter. Khi ok=false: summary=null, co `error`.
     * Khi ok=true va summary==null (readback la): summary van la object
     * voi cac field null + tasks=0 (khong phai JSON null).
     */
    fun buildAntAutoResultJson(
        id: Int,
        ok: Boolean,
        summary: DailySummary?,
        sendMs: Long,
        readbackMs: Long,
        totalMs: Long,
        rxFound: Boolean,
        rxWaitMs: Long,
        error: String?
    ): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("ok", ok)
        if (ok) {
            val s = JSONObject()
            s.put("score", summary?.score ?: JSONObject.NULL)
            s.put("totalScore", summary?.totalScore ?: JSONObject.NULL)
            s.put("castleLv", summary?.castleLv ?: JSONObject.NULL)
            s.put("tasks", summary?.tasks ?: 0)
            o.put("summary", s)
        } else {
            o.put("summary", JSONObject.NULL)
        }
        o.put("send", sendMs)
        o.put("readback", readbackMs)
        o.put("total", totalMs)
        o.put("rxFound", rxFound)
        o.put("rxWaitMs", rxWaitMs)
        if (!ok && error != null) o.put("error", error)
        return o
    }

    /**
     * Build result JSON generic cho kind `lua` / `exec_rx` (app -> relay,
     * hop dong §6.2): field `data` (chuoi ket qua Lua nguyen ven, null khi
     * loi) + `rx` (JSON goi RX da parse, null khi khong tim thay / kind
     * `lua`) + `ms` (tong thoi gian chay) + `rxFound`/`rxCount`/`rxMsAgo`/
     * `rxWaitMs` (chan doan RX; -1 khi khong co). Khong co field `summary`
     * — `summary` chi co o kind `daily1021` (buildAntAutoResultJson, giu
     * nguyen). Khi ok=false: `data`/`rx` la JSON null, co `error`.
     * Y nghia `ok` o `exec_rx`: exec chay thanh cong hay khong; ok=true
     * + rxFound=false nghia la "da gui, het rxTimeoutMs ma RX chua ve"
     * (Python query_rx tra None truong hop nay), khong phai loi.
     */
    fun buildAntAutoGenericResultJson(
        id: Int,
        ok: Boolean,
        data: String?,
        rx: JSONObject?,
        ms: Long,
        rxFound: Boolean,
        rxCount: Int,
        rxMsAgo: Long,
        rxWaitMs: Long,
        error: String?
    ): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("ok", ok)
        o.put("data", data ?: JSONObject.NULL)
        o.put("rx", rx ?: JSONObject.NULL)
        o.put("ms", ms)
        o.put("rxFound", rxFound)
        o.put("rxCount", rxCount)
        o.put("rxMsAgo", rxMsAgo)
        o.put("rxWaitMs", rxWaitMs)
        if (!ok && error != null) o.put("error", error)
        return o
    }

    fun pidFromSocketName(name: String?): Int {
        if (name.isNullOrEmpty()) return -1
        val idx = name.lastIndexOf("_p")
        if (idx < 0) return -1
        return name.substring(idx + 2).toIntOrNull() ?: -1
    }

    /** Host -> guest: lenh exec Lua. */
    fun buildExecRequest(id: Int, token: String, lua: String, timeoutMs: Int): String {
        val o = JSONObject()
        o.put("v", PROTOCOL_VERSION)
        o.put("id", id)
        o.put("op", "exec")
        o.put("token", token)
        o.put("lua", lua)
        o.put("timeoutMs", timeoutMs)
        return o.toString()
    }

    /** Host -> guest: ping giu song / kiem tra guest con song. */
    fun buildPingRequest(id: Int, token: String): String {
        val o = JSONObject()
        o.put("v", PROTOCOL_VERSION)
        o.put("id", id)
        o.put("op", "ping")
        o.put("token", token)
        return o.toString()
    }

    /** Host -> guest: hoi trang thai native (hook, mainTid, pcallCount). */
    fun buildStatusRequest(id: Int, token: String): String {
        val o = JSONObject()
        o.put("v", PROTOCOL_VERSION)
        o.put("id", id)
        o.put("op", "status")
        o.put("token", token)
        return o.toString()
    }

    /**
     * Host -> guest: hoi counter goi RX da thay cho 1 (dest,cmd).
     * Hop dong op `rx` (native cung cap): guest tra JSON
     * `{"ok":true,"found":<bool>,"count":<int>,"msAgo":<long>,"hasJson":<bool>}`
     * trong `result` cua ExecResult — `found` = da tung thay goi dest:cmd,
     * `count` = so goi da nhan, `msAgo` = ms tu goi cuoi toi nay (-1 neu
     * chua thay), `hasJson` = co JSON goi luu hay khong.
     */
    fun buildRxRequest(id: Int, token: String, dest: Int, cmd: Int): String {
        val o = JSONObject()
        o.put("v", PROTOCOL_VERSION)
        o.put("id", id)
        o.put("op", "rx")
        o.put("token", token)
        o.put("dest", dest)
        o.put("cmd", cmd)
        return o.toString()
    }

    /**
     * Host -> guest: lay JSON goi RX (dest,cmd) da luu gan nhat o native
     * (op `rxpacket`, them cho kind `exec_rx`). Guest tra chuoi JSON goi
     * trong `result` cua ExecResult (rong khi chua thay goi nao). Chi goi
     * 1 lan sau khi poll RX thay counter tang — khong goi moi vong poll.
     */
    fun buildRxPacketRequest(id: Int, token: String, dest: Int, cmd: Int): String {
        val o = JSONObject()
        o.put("v", PROTOCOL_VERSION)
        o.put("id", id)
        o.put("op", "rxpacket")
        o.put("token", token)
        o.put("dest", dest)
        o.put("cmd", cmd)
        return o.toString()
    }

    /** Ket qua op `rx` da parse (dung chung host + test). */
    data class RxStatus(
        val ok: Boolean,
        val found: Boolean,
        val count: Int,
        val msAgo: Long,
        val hasJson: Boolean
    )

    /**
     * Parse ket qua op `rx`. Khoan dung: thieu field thi mac dinh
     * found=false / count=0 / msAgo=-1 / hasJson=false; json null thi tra
     * null. Khong nem voi JSON rac (caller truyen qua parseLine truoc).
     */
    fun parseRxStatus(json: JSONObject?): RxStatus? {
        if (json == null) return null
        return RxStatus(
            ok = json.optBoolean("ok", false),
            found = json.optBoolean("found", false),
            count = json.optInt("count", 0),
            msAgo = json.optLong("msAgo", -1L),
            hasJson = json.optBoolean("hasJson", false)
        )
    }

    /**
     * Poll RX dung khi: co tin hieu RX (baselineCount >= 0 — da doc duoc
     * baseline truoc send) va counter hien tai tang so voi baseline
     * (goi RX (dest,cmd) vua toi). Counter la tin hieu chinh; `msAgo`
     * khong tham gia quyet dinh. current==null hoac baselineCount < 0
     * (khong co tin hieu RX) -> khong dung, dung poll readback cu.
     */
    fun rxPollShouldStop(baselineCount: Int, current: RxStatus?): Boolean {
        if (baselineCount < 0 || current == null) return false
        return current.count > baselineCount
    }

    /**
     * Poll RX dung khi o kind `exec_rx` — mo rong rxPollShouldStop cho
     * truong hop khong doc duoc baseline (baselineCount < 0, vd op `rx`
     * loi trong khi exec van chay duoc): dung tin hieu `msAgo` thay the.
     * Goi RX ve sau send thi `msAgo` (ms tu goi cuoi toi luc poll) nho
     * hon thoi gian tu luc gui xong toi luc poll; goi cu (truoc send) thi
     * `msAgo` lon hon khoang do. Ca 2 moc thoi gian deu tren cung dong ho
     * monotonic cua may (native steady_clock vs SystemClock.uptimeMillis)
     * nen so sanh duoc. current==null -> khong dung. Baseline co (>= 0)
     * thi dung counter nhu cu, khong dung msAgo.
     */
    fun execRxPollShouldStop(baselineCount: Int, current: RxStatus?, elapsedSinceSendMs: Long): Boolean {
        if (current == null) return false
        if (baselineCount >= 0) return current.count > baselineCount
        return current.found && current.msAgo >= 0 && current.msAgo < elapsedSinceSendMs
    }

    /** Guest -> host: ket qua exec (native tra ve chuoi JSON nay). */
    fun buildResultResponse(id: Int, ok: Boolean, result: String?, stage: String?, error: String?, ms: Long): String {
        val o = JSONObject()
        o.put("v", PROTOCOL_VERSION)
        o.put("id", id)
        o.put("ok", ok)
        if (result != null) o.put("result", result)
        if (stage != null) o.put("stage", stage)
        if (error != null) o.put("error", error)
        o.put("ms", ms)
        return o.toString()
    }

    fun buildErrorResponse(id: Int, stage: String, error: String): String =
        buildResultResponse(id, false, null, stage, error, 0L)

    /**
     * Parse 1 dong JSON-lines. Tra null neu: qua lon, rong, khong phai JSON object,
     * hoac thieu `id`/`op` (request) — caller tu quyet dinh loi.
     */
    fun parseLine(line: String?): JSONObject? {
        if (line.isNullOrEmpty()) return null
        if (line.toByteArray(Charsets.UTF_8).size > MAX_MESSAGE_BYTES) return null
        return try {
            JSONObject(line)
        } catch (e: Exception) {
            null
        }
    }

    /** Token phai khop token guest da broadcast; token rong khong bao gio hop le. */
    fun isTokenValid(expected: String?, actual: String?): Boolean {
        if (expected.isNullOrEmpty() || actual.isNullOrEmpty()) return false
        return expected == actual
    }

    /** Ket qua exec da parse (dung chung host + test). */
    data class ExecResult(
        val id: Int,
        val ok: Boolean,
        val result: String?,
        val stage: String?,
        val error: String?,
        val ms: Long
    )

    fun parseExecResult(json: JSONObject?): ExecResult? {
        if (json == null) return null
        if (!json.has("id") || !json.has("ok")) return null
        return ExecResult(
            id = json.optInt("id", -1),
            ok = json.optBoolean("ok", false),
            result = if (json.has("result") && !json.isNull("result")) json.optString("result") else null,
            stage = if (json.has("stage") && !json.isNull("stage")) json.optString("stage") else null,
            error = if (json.has("error") && !json.isNull("error")) json.optString("error") else null,
            ms = json.optLong("ms", 0L)
        )
    }

    /**
     * Trang thai native cua guest — nativeStatus() cua antauto.cpp.
     * Parse khoan dung: cac field moi (libsluaAddr, libil2cppFound,
     * libunityFound, exportsMissing, hookAttempts, lastHookErrno/errmsg,
     * hookAttemptsByTarget, shadowhookInitRc, lastAttemptMsAgo) co the vang
     * neu native cu chua co — mac dinh an toan, khong nem. Field cu: ok,
     * hooked, hookMode ("plt"|"addr"|"none"), libslua, exports (so export
     * tim duoc /6), pcalls, mainTid, queued, busy.
     * Chan doan maps/dlopen (them 2026-12-09): loadedLuaLibs (tat ca .so
     * ten chua lua/slua trong /proc/self/maps), loadedIl2cpp/loadedUnity
     * (tu maps, khac libil2cppFound/libunityFound la ket qua dlopen trong
     * tryInstallHook), loadedSoCount, mapsSample, dlopenProbe (RTLD_NOLOAD
     * tung ten ung vien), retryAlive/lastRetryCheckMsAgo (retry thread con
     * song khong), mapsOk/mapsError.
     * Resolve maps-elf (them 2026-12-09, sau live 09:12): maps THAY
     * libslua.so (298 .so) nhung dlopen(RTLD_NOLOAD) false ca 6 ten ->
     * linker namespace isolation. Native resolve export bang cach doc
     * /proc/self/maps + parse ELF cua libslua.so (khong qua dlopen):
     * luaPcallAddr (dia chi lua_pcall, hex), libsluaBase (base libslua.so,
     * hex), resolveMethod ("maps-elf"/"dlsym"/"none"), elfSymbolsFound
     * (so export tim duoc trong ELF /6), namespaceProbe (ket qua do
     * namespace, vd "isolated"). Tat ca optional, mac dinh an toan.
     */
    data class NativeStatus(
        val ok: Boolean,
        val hooked: Boolean,
        val hookMode: String,
        val libslua: Boolean,
        val libsluaAddr: String?,
        val libil2cppFound: Boolean?,
        val libunityFound: Boolean?,
        val exports: Int,
        val exportsMissing: List<String>,
        val hookAttempts: Int,
        val lastHookErrno: Int,
        val lastHookErrmsg: String?,
        val hookAttemptsByTarget: Map<String, Int>,
        val shadowhookInitRc: Int?,
        val lastAttemptMsAgo: Long,
        val loadedLuaLibs: List<String>,
        val loadedIl2cpp: Boolean?,
        val loadedUnity: Boolean?,
        val loadedSoCount: Int,
        val mapsSample: List<String>,
        val dlopenProbe: Map<String, Boolean>,
        val retryAlive: Boolean?,
        val lastRetryCheckMsAgo: Long,
        val mapsOk: Boolean?,
        val mapsError: String?,
        val luaPcallAddr: String,
        val libsluaBase: String,
        val resolveMethod: String,
        val elfSymbolsFound: Int,
        val namespaceProbe: String,
        val pcalls: Long,
        val mainTid: Long,
        val queued: Long,
        val busy: Boolean,
        val error: String?,
        val raw: String,
        /**
         * Chan doan RX (102,1) (them 2026-12-09, op `rx` / statusJson native):
         * rxCount102_1 = so goi (102,1) native da thay, rxLastMsAgo102_1 =
         * ms tu goi (102,1) cuoi toi nay (-1 neu chua thay), sockStats =
         * bo dem recv/recvfrom/read/recvmsg/magicHits/pkts/exInvalid/exShort
         * cua socket native. Tat ca optional — JSON cu khong co -> mac
         * dinh 0 / -1 / rong, dong log/short khong doi.
         */
        val rxCount102_1: Int = 0,
        val rxLastMsAgo102_1: Long = -1L,
        val sockStats: Map<String, Long> = emptyMap()
    ) {
        /** Game da vao thanh / Lua dang chay: hook cai + da thay pcall tren main thread. */
        val isLuaRunning: Boolean get() = hooked && pcalls > 0L && mainTid != 0L
        /** Hook cai nhung Lua chua chay (game con o man hinh login / chua vao thanh). */
        val isHookedButIdle: Boolean get() = hooked && (pcalls == 0L || mainTid == 0L)
    }

    fun parseNativeStatus(json: JSONObject?): NativeStatus? {
        if (json == null) return null
        val missing = mutableListOf<String>()
        val missingArr = json.optJSONArray("exportsMissing")
        if (missingArr != null) {
            for (i in 0 until missingArr.length()) {
                val s = missingArr.optString(i, "")
                if (s.isNotEmpty()) missing.add(s)
            }
        }
        val attemptsByTarget = mutableMapOf<String, Int>()
        val attemptsObj = json.optJSONObject("hookAttemptsByTarget")
        if (attemptsObj != null) {
            val keys = attemptsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                attemptsByTarget[k] = attemptsObj.optInt(k, 0)
            }
        }
        // Chan doan maps/dlopen (them 2026-12-09): tat ca optional, parse
        // duoc ca JSON cu (khong co field nao trong nhom nay).
        val luaLibs = mutableListOf<String>()
        val luaArr = json.optJSONArray("loadedLuaLibs")
        if (luaArr != null) {
            for (i in 0 until luaArr.length()) {
                val s = luaArr.optString(i, "")
                if (s.isNotEmpty()) luaLibs.add(s)
            }
        }
        val sample = mutableListOf<String>()
        val sampleArr = json.optJSONArray("mapsSample")
        if (sampleArr != null) {
            for (i in 0 until sampleArr.length()) {
                val s = sampleArr.optString(i, "")
                if (s.isNotEmpty()) sample.add(s)
            }
        }
        val probe = mutableMapOf<String, Boolean>()
        val probeObj = json.optJSONObject("dlopenProbe")
        if (probeObj != null) {
            val keys = probeObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                probe[k] = probeObj.optBoolean(k, false)
            }
        }
        // Resolve maps-elf (them 2026-12-09): tat ca optional; JSON cu
        // khong co -> mac dinh "0"/"none"/0/"". Dia chi co the la chuoi hex
        // ("0x...") hoac so — optString lay ca 2 dang; "0"/"0x0"/rong = chua
        // resolve duoc.
        val pcallRaw = if (json.has("luaPcallAddr") && !json.isNull("luaPcallAddr")) json.optString("luaPcallAddr") else null
        val baseRaw = if (json.has("libsluaBase") && !json.isNull("libsluaBase")) json.optString("libsluaBase") else null
        // Chan doan RX (102,1) (them 2026-12-09): tat ca optional; JSON cu
        // khong co -> mac dinh 0 / -1 / rong.
        val sockStatsMap = mutableMapOf<String, Long>()
        val sockObj = json.optJSONObject("sockStats")
        if (sockObj != null) {
            val keys = sockObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                sockStatsMap[k] = sockObj.optLong(k, 0L)
            }
        }
        // libsluaAddr co the la chuoi hex ("0x...") hoac so — optString lay ca 2 dang.
        val addrRaw = if (json.has("libsluaAddr") && !json.isNull("libsluaAddr")) json.optString("libsluaAddr") else null
        return NativeStatus(
            ok = json.optBoolean("ok", false),
            hooked = json.optBoolean("hooked", false),
            hookMode = json.optString("hookMode", "none"),
            libslua = json.optBoolean("libslua", false),
            libsluaAddr = addrRaw?.takeIf { it.isNotEmpty() && it != "0" },
            libil2cppFound = if (json.has("libil2cppFound")) json.optBoolean("libil2cppFound") else null,
            libunityFound = if (json.has("libunityFound")) json.optBoolean("libunityFound") else null,
            exports = if (json.has("exports")) json.optInt("exports", -1) else -1,
            exportsMissing = missing,
            hookAttempts = json.optInt("hookAttempts", 0),
            lastHookErrno = json.optInt("lastHookErrno", 0),
            lastHookErrmsg = if (json.has("lastHookErrmsg") && !json.isNull("lastHookErrmsg"))
                json.optString("lastHookErrmsg").takeIf { it.isNotEmpty() } else null,
            hookAttemptsByTarget = attemptsByTarget,
            shadowhookInitRc = if (json.has("shadowhookInitRc")) json.optInt("shadowhookInitRc") else null,
            lastAttemptMsAgo = json.optLong("lastAttemptMsAgo", -1L),
            loadedLuaLibs = luaLibs,
            loadedIl2cpp = if (json.has("loadedIl2cpp")) json.optBoolean("loadedIl2cpp") else null,
            loadedUnity = if (json.has("loadedUnity")) json.optBoolean("loadedUnity") else null,
            loadedSoCount = json.optInt("loadedSoCount", -1),
            mapsSample = sample,
            dlopenProbe = probe,
            retryAlive = if (json.has("retryAlive")) json.optBoolean("retryAlive") else null,
            lastRetryCheckMsAgo = json.optLong("lastRetryCheckMsAgo", -1L),
            mapsOk = if (json.has("mapsOk")) json.optBoolean("mapsOk") else null,
            mapsError = if (json.has("mapsError") && !json.isNull("mapsError"))
                json.optString("mapsError").takeIf { it.isNotEmpty() } else null,
            luaPcallAddr = pcallRaw?.takeIf { it.isNotEmpty() && it != "0" && it != "0x0" } ?: "0",
            libsluaBase = baseRaw?.takeIf { it.isNotEmpty() && it != "0" && it != "0x0" } ?: "0",
            resolveMethod = json.optString("resolveMethod", "none").takeIf { it.isNotEmpty() } ?: "none",
            elfSymbolsFound = json.optInt("elfSymbolsFound", 0),
            namespaceProbe = json.optString("namespaceProbe", ""),
            pcalls = json.optLong("pcalls", 0L),
            mainTid = json.optLong("mainTid", 0L),
            queued = json.optLong("queued", 0L),
            busy = json.optBoolean("busy", false),
            error = if (json.has("error") && !json.isNull("error"))
                json.optString("error").takeIf { it.isNotEmpty() } else null,
            raw = json.toString(),
            rxCount102_1 = json.optInt("rxCount102_1", 0),
            rxLastMsAgo102_1 = json.optLong("rxLastMsAgo102_1", -1L),
            sockStats = sockStatsMap
        )
    }

    /** 1 dong ngan gon de ghi controller.log: toan bo chan doan native. */
    fun formatStatusLine(region: Int, st: NativeStatus): String {
        val b = StringBuilder("GuestAuto status vùng=$region")
        b.append(" libslua=").append(st.libslua)
        if (st.libsluaAddr != null) b.append(" libsluaAddr=").append(st.libsluaAddr)
        if (st.libil2cppFound != null) b.append(" libil2cpp=").append(st.libil2cppFound)
        if (st.libunityFound != null) b.append(" libunity=").append(st.libunityFound)
        if (st.exports >= 0) {
            b.append(" exports=").append(st.exports).append("/6")
            if (st.exportsMissing.isNotEmpty()) b.append(" thiếu=[").append(st.exportsMissing.joinToString(",")).append("]")
        }
        b.append(" hookMode=").append(st.hookMode)
        if (st.hookAttempts > 0) b.append(" hookAttempts=").append(st.hookAttempts)
        if (st.hookAttemptsByTarget.isNotEmpty()) {
            b.append(" hookAttemptsByTarget={")
                .append(st.hookAttemptsByTarget.entries.joinToString(",") { it.key + ":" + it.value })
                .append("}")
        }
        if (st.shadowhookInitRc != null) b.append(" shadowhookInitRc=").append(st.shadowhookInitRc)
        if (st.lastAttemptMsAgo >= 0) b.append(" lastAttemptMsAgo=").append(st.lastAttemptMsAgo)
        if (st.retryAlive != null) b.append(" retryAlive=").append(st.retryAlive)
        if (st.lastRetryCheckMsAgo >= 0) b.append(" lastRetryCheckMsAgo=").append(st.lastRetryCheckMsAgo)
        // Chan doan maps/dlopen (them 2026-12-09): chi hien khi native moi
        // co field (mapsOk != null); luaLibs=[] khi da quet ma khong thay
        // lib Lua nao — do chinh la chan doan (Unity chua load Lua).
        if (st.mapsOk != null) {
            b.append(" loadedLuaLibs=[").append(st.loadedLuaLibs.joinToString(",")).append("]")
            if (st.loadedIl2cpp != null) b.append(" loadedIl2cpp=").append(st.loadedIl2cpp)
            if (st.loadedUnity != null) b.append(" loadedUnity=").append(st.loadedUnity)
            if (st.loadedSoCount >= 0) b.append(" loadedSoCount=").append(st.loadedSoCount)
            if (st.dlopenProbe.isNotEmpty()) {
                b.append(" dlopenProbe={")
                    .append(st.dlopenProbe.entries.joinToString(",") { it.key + "=" + it.value })
                    .append("}")
            }
            if (st.mapsSample.isNotEmpty()) {
                b.append(" mapsSample=[").append(st.mapsSample.take(2).joinToString(" | ")).append("]")
            }
            if (st.mapsOk == false) {
                b.append(" mapsOk=false")
                if (st.mapsError != null) b.append(" mapsError=").append(st.mapsError)
            }
        }
        // Resolve maps-elf (them 2026-12-09): chi hien khi native moi co
        // ket qua resolve khac mac dinh — JSON cu khong doi dong log.
        // namespaceProbe chi kem khi co gia tri.
        if (st.resolveMethod != "none" || st.luaPcallAddr != "0" || st.libsluaBase != "0" ||
            st.elfSymbolsFound > 0 || st.namespaceProbe.isNotEmpty()
        ) {
            b.append(" resolveMethod=").append(st.resolveMethod)
            b.append(" luaPcallAddr=").append(st.luaPcallAddr)
            b.append(" libsluaBase=").append(st.libsluaBase)
            b.append(" elfSymbols=").append(st.elfSymbolsFound).append("/6")
            if (st.namespaceProbe.isNotEmpty()) b.append(" namespaceProbe=").append(st.namespaceProbe)
        }
        if (st.lastHookErrno != 0 || st.lastHookErrmsg != null) {
            b.append(" errno=").append(st.lastHookErrno)
            if (st.lastHookErrmsg != null) b.append(" errmsg=").append(st.lastHookErrmsg)
        }
        // Chan doan RX (102,1) (them 2026-12-09): chi hien khi native moi
        // co du lieu (count>0 hoac msAgo>=0) — JSON cu khong doi dong log.
        // msAgo chi de chan doan, khong dung de quyet dinh dung poll.
        if (st.rxCount102_1 > 0 || st.rxLastMsAgo102_1 >= 0) {
            b.append(" rx102_1=").append(st.rxCount102_1)
            b.append(" rxAgo=").append(st.rxLastMsAgo102_1).append("ms")
        }
        if (st.sockStats.isNotEmpty()) {
            b.append(" sockStats={")
                .append(st.sockStats.entries.joinToString(",") { it.key + "=" + it.value })
                .append("}")
        }
        b.append(" hooked=").append(st.hooked)
        b.append(" pcalls=").append(st.pcalls)
        b.append(" mainTid=").append(st.mainTid)
        b.append(" queued=").append(st.queued)
        if (st.busy) b.append(" busy=true")
        if (st.error != null) b.append(" error=").append(st.error)
        return b.toString()
    }

    /** Dong ngan cho Toast: bat buoc co libslua / exports / hookMode / pcalls / mainTid. */
    fun formatStatusShort(st: NativeStatus): String {
        val exp = if (st.exports >= 0) "${st.exports}/6" else "?"
        val b = StringBuilder("libslua=${st.libslua} exports=$exp hookMode=${st.hookMode} pcalls=${st.pcalls} mainTid=${st.mainTid}")
        if (!st.hooked && (st.lastHookErrno != 0 || st.lastHookErrmsg != null)) {
            b.append(" errno=${st.lastHookErrno}")
            if (st.lastHookErrmsg != null) b.append(" (${st.lastHookErrmsg})")
        }
        // Tom tat chan doan maps/dlopen (them 2026-12-09): chi khi native moi
        // co field (mapsOk != null) — luaLibs=[] khi da quet ma khong thay
        // lib Lua nao; probe + retryAlive chi hien khi hook chua cai (luc
        // can chan doan), tranh lam dai Toast khi hook da len.
        if (st.mapsOk != null) {
            b.append(" luaLibs=[").append(st.loadedLuaLibs.joinToString(",")).append("]")
        }
        if (!st.hooked && st.dlopenProbe.isNotEmpty()) {
            b.append(" probe={")
                .append(st.dlopenProbe.entries.joinToString(",") { it.key + "=" + it.value })
                .append("}")
        }
        if (!st.hooked && st.retryAlive != null) b.append(" retryAlive=").append(st.retryAlive)
        if (!st.hooked && st.lastAttemptMsAgo >= 0) b.append(" lastAttemptMsAgo=").append(st.lastAttemptMsAgo)
        // Resolve maps-elf (them 2026-12-09): chi khi hook chua cai (luc can
        // chan doan) va co ket qua resolve khac mac dinh; hook da cai thi
        // giu Toast ngan nhu cu (an probe/retryAlive/resolve).
        if (!st.hooked && (st.resolveMethod != "none" || st.luaPcallAddr != "0")) {
            b.append(" resolve=").append(st.resolveMethod)
            b.append(" pcallAddr=").append(st.luaPcallAddr)
        }
        // Chan doan RX (102,1) (them 2026-12-09): chi hien khi co du lieu
        // (count>0 hoac msAgo>=0) — JSON cu khong doi Toast.
        if (st.rxCount102_1 > 0 || st.rxLastMsAgo102_1 >= 0) {
            b.append(" rx102_1=").append(st.rxCount102_1)
            b.append(" rxAgo=").append(st.rxLastMsAgo102_1).append("ms")
        }
        return b.toString()
    }
}
