package vn.antcontainer

import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * State machine kênh antauto cho 1 vùng (regionId cố định) — điều khiển
 * từ xa (102,1) qua relay per-session 850ms (2026-12-09).
 *
 * - Chủ sở hữu: WebControlSession (1 instance / session, sống qua nhiều
 *   attempt trong standing mode; ack/lastResult không mất khi attempt
 *   đổi room mới — nhưng room id mới thì relay coi như room mới, id lệnh
 *   tăng đơn điệu theo room mới là việc của relay).
 * - Thread: vòng poll gọi buildReport()/onCommand() trên worker thread
 *   "AntWebAntAuto"; thực thi lệnh chạy trên executor riêng
 *   "AntWebAntAutoExec-<region>" (không bao giờ chạy trên main thread
 *   hay trên vòng poll — lệnh tốn tới ~30s, sample 1s của automate sẽ
 *   timeout ngay).
 * - Không dùng API Android trong class này (chỉ org.json + java.util.concurrent)
 *   để logic ack/busy test được trên JVM: việc chạy lệnh đi qua `runner`,
 *   `luaRunner` / `execRxRunner`, việc ghi log đi qua `log` (mặc định
 *   LaunchDiagnostics.record).
 *   Runner mặc định: GuestAutoRouter.runDaily1021Blocking với
 *   failFastOnNullStatus=true (relay fail-fast khi không nối được guest,
 *   khác nút bấm vẫn gửi tiếp) + logPrefix "AntAuto relay Auto test";
 *   luaRunner/execRxRunner mặc định: GuestAutoRouter.runLuaBlocking /
 *   runExecRxBlocking (kind `lua` / `exec_rx`, GuestSocketTransport,
 *   2026-12-09 — user chốt mở kind `lua` 13:27).
 *
 * Quy tắc idempotency (§3.3, copy pattern ack của automate, theo thứ tự):
 * 1. cmdId <= 0 / thiếu id/kind → bỏ qua, không ack, không chạy.
 * 2. cmdId <= ack → lệnh trùng/cũ: bỏ qua hoàn toàn (không chạy lại,
 *    không báo busy, không đổi lastResult).
 * 3. cmdId mới:
 *    a. đang chạy → ack ngay + lastResult = {ok:false, error:"busy"},
 *       lệnh bị hủy, không xếp hàng đợi. Relay muốn chạy lại thì gửi id mới.
 *    b. kind lạ (không phải daily1021/lua/exec_rx) → ack ngay +
 *       lastResult = {ok:false, error:"unknown_kind"}, không chạy.
 *    c. kind `lua`/`exec_rx` nhưng validate lỗi (lua rỗng/quá dài, thiếu
 *       rxDest/rxCmd) → ack ngay + lastResult = {ok:false,
 *       error:"empty_lua"|"lua_too_long"|"invalid_rx_dest"|"invalid_rx_cmd"},
 *       không chạy. (Validate ở đây — không phải ở parser — để relay còn
 *       trả được mã lỗi thay vì bỏ qua lặng như bad_command.)
 *    d. còn lại → accept: ack TRƯỚC khi dispatch (giống automate),
 *       rồi dispatch lên executor riêng.
 * 4. Khi thực thi xong (thành công hay lỗi): lastResult = result của lệnh
 *    đó (ghi đè lastResult cũ, kể cả result busy của lệnh sau — thứ tự này
 *    có chủ ý: relay đọc lastResult.id == N để biết lệnh N xong).
 * 5. Không có validForMs/validUntil như automate đợt này.
 *
 * Result theo kind: `daily1021` dùng buildAntAutoResultJson (field
 * `summary`, giữ nguyên); `lua`/`exec_rx` dùng buildAntAutoGenericResultJson
 * (field `data` + `rx` + `ms`, không có `summary`). Busy/unknown_kind/
 * validate-fail cũng theo builder của kind đó (kind lạ không xác định
 * được builder generic/daily thì dùng builder daily như cũ).
 *
 * Guard busy 2 lớp (§3.4): `running` ở đây (quyết định busy/accept) +
 * GuestAutoRouter.tryAcquireDailyRun (chống nút bấm xen vào). Race hẹp
 * giữa 2 lớp vẫn có thể cho 1 lần acquire thất bại ở
 * runDaily1021Blocking — khi đó executor trả result lỗi `busy` (không
 * crash, không chạy trùng).
 *
 * Gate (§3.5): chạy ở đầu runDaily1021Blocking (failFastOnNullStatus):
 * fetchNativeStatus null → guest_unreachable; !hooked → not_hooked;
 * isHookedButIdle → game_idle. Gate fail là lỗi nhanh (chỉ tốn 1 lần
 * status(), không chờ 30s, không gửi lệnh game). Gate KHÔNG gồm
 * inputEnabled (viewer) — cố ý: standing session tồn tại cả khi không ai
 * xem, auto chạy nền là mục đích của kênh này, lệnh duy nhất là chỉ-đọc.
 * 3 điều kiện chặn ở tầng report (stopped / quá deadline / regions
 * suspended → state="unavailable", không accept) nằm ở syncAntAuto,
 * không phải ở đây.
 */
class GuestAutoRelay @JvmOverloads constructor(
    private val regionId: Int,
    private val runner: (region: Int, timeoutMs: Int) -> GuestAutoRouter.Daily1021Result =
        { r, t ->
            GuestAutoRouter.runDaily1021Blocking(
                r, t, failFastOnNullStatus = true, logPrefix = "AntAuto relay Auto test"
            )
        },
    private val log: (String) -> Unit = { LaunchDiagnostics.record(it) },
    private val luaRunner: (region: Int, lua: String, timeoutMs: Int) -> GuestAutoRouter.GenericRunResult =
        { r, lua, t ->
            GuestAutoRouter.runLuaBlocking(r, lua, t)
        },
    private val execRxRunner: (region: Int, lua: String, rxDest: Int, rxCmd: Int, rxTimeoutMs: Int, timeoutMs: Int) -> GuestAutoRouter.GenericRunResult =
        { r, lua, d, c, rt, t ->
            GuestAutoRouter.runExecRxBlocking(r, lua, d, c, rt, t)
        }
) {

    companion object {
        /** Mã lỗi gate (§3.5) — executor ghi thêm dòng "gate fail" cho các lỗi này. */
        private val GATE_ERRORS = setOf("not_hooked", "game_idle", "guest_unreachable")

        /** Kind dung builder result generic (data/rx/ms); kind khac dung builder daily (summary). */
        private fun isGenericKind(kind: String): Boolean = kind == "lua" || kind == "exec_rx"
    }

    private val lastAntAutoCommand = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private val lastResult = AtomicReference<JSONObject?>(null)
    private val runningCommandId = AtomicInteger(0)
    private val lastCommandAtMs = AtomicLong(0L)
    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "AntWebAntAutoExec-$regionId").apply { isDaemon = true }
        }

    /** Report gửi relay mỗi vòng 850ms: {state, ack, lastResult}. state do caller truyền vào (idle/running/unavailable). */
    fun buildReport(state: String): JSONObject {
        val report = JSONObject()
        report.put("state", state)
        report.put("ack", lastAntAutoCommand.get())
        report.putOpt("lastResult", lastResult.get())
        return report
    }

    /**
     * Xử lý 1 command từ relay. Trả true nếu vừa accept 1 lệnh mới (để
     * caller `continue` ngay không sleep 850ms — fast-path như automate).
     * Duplicate / bad_command / busy / unknown_kind đều trả false (đã ack
     * + ghi lastResult nếu cần, không cần báo cáo gấp).
     * KHÔNG chạy lệnh ở đây — chỉ accept + dispatch lên executor.
     */
    fun onCommand(command: JSONObject?): Boolean {
        val cmd = GuestAutoProtocol.parseAntAutoCommand(command)
        if (cmd == null) {
            if (command != null) {
                log("AntAuto relay vùng=$regionId: command lỗi (thiếu id/kind), bỏ qua")
            }
            return false
        }
        val cmdId = cmd.id
        val ack = lastAntAutoCommand.get()
        if (cmdId <= ack) {
            log("AntAuto relay vùng=$regionId cmd id=$cmdId -> duplicate (ack=$ack), bỏ qua")
            return false
        }
        if (running.get()) {
            lastAntAutoCommand.set(cmdId)
            lastResult.set(
                if (isGenericKind(cmd.kind)) {
                    GuestAutoProtocol.buildAntAutoGenericResultJson(
                        cmdId, false, null, null, 0, false, -1, -1, -1, "busy"
                    )
                } else {
                    GuestAutoProtocol.buildAntAutoResultJson(
                        cmdId, false, null, 0, 0, 0, false, -1, "busy"
                    )
                }
            )
            log("AntAuto relay vùng=$regionId cmd id=$cmdId -> busy (đang chạy id=${runningCommandId.get()}), trả busy")
            return false
        }
        if (cmd.kind != "daily1021" && !isGenericKind(cmd.kind)) {
            lastAntAutoCommand.set(cmdId)
            lastResult.set(
                GuestAutoProtocol.buildAntAutoResultJson(
                    cmdId, false, null, 0, 0, 0, false, -1, "unknown_kind"
                )
            )
            log("AntAuto relay vùng=$regionId cmd id=$cmdId kind=${cmd.kind} -> unknown_kind")
            return false
        }
        // Validate chat kind lua/exec_rx (lua rong/qua dai, thieu rxDest/
        // rxCmd): ack ngay + tra ma loi, khong dispatch. daily1021 khong
        // validate gi o day.
        val validationError = GuestAutoProtocol.validateAntAutoCommand(cmd)
        if (validationError != null) {
            lastAntAutoCommand.set(cmdId)
            lastResult.set(
                GuestAutoProtocol.buildAntAutoGenericResultJson(
                    cmdId, false, null, null, 0, false, -1, -1, -1, validationError
                )
            )
            log("AntAuto relay vùng=$regionId cmd id=$cmdId kind=${cmd.kind} -> $validationError")
            return false
        }
        // Accept: ack TRƯỚC khi dispatch (relay xóa pending, không gửi lại
        // cùng id; gửi lại cùng id sau đó rơi vào nhánh duplicate ở trên).
        lastAntAutoCommand.set(cmdId)
        running.set(true)
        runningCommandId.set(cmdId)
        lastCommandAtMs.set(System.currentTimeMillis())
        log("AntAuto relay vùng=$regionId cmd id=$cmdId kind=${cmd.kind} timeoutMs=${cmd.timeoutMs} -> accept")
        executor.execute {
            try {
                when (cmd.kind) {
                    "daily1021" -> {
                        val r = runner(regionId, cmd.timeoutMs)
                        if (!r.ok && r.error in GATE_ERRORS) {
                            val statusPart = r.statusLine?.let { " | $it" } ?: ""
                            log("AntAuto relay vùng=$regionId cmd id=$cmdId gate fail: ${r.error}$statusPart")
                        }
                        if (!r.ok) {
                            log("AntAuto relay vùng=$regionId cmd id=$cmdId lỗi: ${r.error} | total=${r.totalMs}ms${r.statusSuffix}")
                        }
                        lastResult.set(
                            GuestAutoProtocol.buildAntAutoResultJson(
                                cmdId, r.ok, r.summary, r.sendMs, r.readbackMs, r.totalMs,
                                r.rxFound, r.rxWaitMs, r.error
                            )
                        )
                    }
                    "lua", "exec_rx" -> {
                        val r = if (cmd.kind == "lua") {
                            luaRunner(regionId, cmd.lua!!, cmd.timeoutMs)
                        } else {
                            execRxRunner(
                                regionId, cmd.lua!!, cmd.rxDest!!, cmd.rxCmd!!,
                                cmd.rxTimeoutMs, cmd.timeoutMs
                            )
                        }
                        if (!r.ok && r.error in GATE_ERRORS) {
                            val statusPart = r.statusLine?.let { " | $it" } ?: ""
                            log("AntAuto relay vùng=$regionId cmd id=$cmdId gate fail: ${r.error}$statusPart")
                        }
                        if (!r.ok) {
                            log("AntAuto relay vùng=$regionId cmd id=$cmdId lỗi: ${r.error} | total=${r.ms}ms${r.statusSuffix}")
                        }
                        lastResult.set(
                            GuestAutoProtocol.buildAntAutoGenericResultJson(
                                cmdId, r.ok, r.data, r.rx, r.ms,
                                r.rxFound, r.rxCount, r.rxMsAgo, r.rxWaitMs, r.error
                            )
                        )
                    }
                    else -> {
                        // Khong toi duoc: kind la da bi chan o tren; phong thu.
                        lastResult.set(
                            GuestAutoProtocol.buildAntAutoResultJson(
                                cmdId, false, null, 0, 0, 0, false, -1, "unknown_kind"
                            )
                        )
                    }
                }
            } catch (t: Throwable) {
                // Runner không được ném ra ngoài executor (sẽ mất result);
                // ghi lỗi nội bộ để relay còn biết lệnh đã kết thúc.
                log("AntAuto relay vùng=$regionId cmd id=$cmdId lỗi: ${t.javaClass.simpleName} | total=0ms")
                lastResult.set(
                    if (isGenericKind(cmd.kind)) {
                        GuestAutoProtocol.buildAntAutoGenericResultJson(
                            cmdId, false, null, null, 0, false, -1, -1, -1, "internal_error"
                        )
                    } else {
                        GuestAutoProtocol.buildAntAutoResultJson(
                            cmdId, false, null, 0, 0, 0, false, -1, "internal_error"
                        )
                    }
                )
            } finally {
                // lastResult set TRƯỚC khi hạ running: relay đọc
                // lastResult.id == N để biết lệnh N xong, không bị race.
                running.set(false)
                runningCommandId.set(0)
            }
        }
        return true
    }

    /** Trạng thái chạy: true nếu đang có lệnh thực thi (để syncAntAuto tính state). */
    fun isRunning(): Boolean = running.get()

    /** Ack hiện tại (để test/log). */
    fun ack(): Int = lastAntAutoCommand.get()

    /** Id lệnh đang chạy (0 nếu không có); chỉ để chẩn đoán trong log busy. */
    fun runningCommandId(): Int = runningCommandId.get()
}
