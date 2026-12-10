package vn.antcontainer

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Host-side router: noi app (host process) toi GuestAutoAgent trong process
 * game qua LocalSocket `ant_auto_v1_<region>` (mau VirtualDisplayTouchBridge
 * Client: retry 3x, fallback legacy socket, throttle 250ms, 1 lenh/vung).
 *
 * - install(appContext): goi 1 lan tu ContainerApplication.onCreate (main
 *   process), canh WebControlHostLink.install.
 * - onTargetChanged(region, socketName, token): goi tu broadcast
 *   GuestAutoAgent.ACTION_AUTO_TARGET_CHANGED (khi pid game doi).
 * - runDaily1021Async(context, region): nut "Auto test (102,1)" trong
 *   floating menu — send (102,1) -> poll readback (baseline truoc send,
 *   moi 100ms, toi da 1500ms, dung ngay khi ket qua doi) -> Toast + log.
 * - runDaily1021Blocking(region, timeoutMs, ...): cung 1 lan chay (102,1)
 *   dang dong bo (khong Toast), de ca nut bam va kenh relay antauto
 *   (GuestAutoRelay) dung chung, co guard busy 1 lan chay/vung.
 *
 * MVP: chi lenh doc. Kenh relay antauto chay qua WebControlSession
 * (syncAntAuto, vong 850ms) — khong dung gate viewer nhu automate.
 */
object GuestAutoRouter {

    private val nextId = AtomicInteger(1)

    @Volatile
    private var appContext: Context? = null

    private val clients = ConcurrentHashMap<Int, Client>()

    /**
     * Guard "1 lan chay (102,1) / vung" dung chung nut bam + relay (§3.4):
     * 2 lop voi GuestAutoRelay.running (quyet dinh busy/accept o tang relay)
     * + guard nay (chong nut bam xen vao dung luc relay accept). Race hep
     * giua 2 lop van co the cho 1 lan acquire that bai o
     * runDaily1021Blocking — khi do executor tra result loi `busy` (khong
     * crash, khong chay trung).
     */
    private val dailyRunning = ConcurrentHashMap<Int, AtomicBoolean>()

    /** true neu gianh duoc quyen chay (102,1) o vung nay; false neu dang co lan chay khac. */
    fun tryAcquireDailyRun(region: Int): Boolean =
        dailyRunning.computeIfAbsent(region) { AtomicBoolean(false) }.compareAndSet(false, true)

    fun releaseDailyRun(region: Int) {
        dailyRunning[region]?.set(false)
    }

    @JvmStatic
    fun install(context: Context) {
        appContext = context.applicationContext
        LaunchDiagnostics.record("GuestAutoRouter installed")
    }

    /** Guest broadcast socket moi (+ token moi) khi process game khoi dong lai. */
    @JvmStatic
    fun onTargetChanged(region: Int, socketName: String?, token: String?) {
        if (region <= 0) return
        val client = clientFor(region)
        client.switchTarget(socketName, token)
        LaunchDiagnostics.record(
            "GuestAutoRouter target region=$region socket=$socketName tokenSet=${!token.isNullOrEmpty()}"
        )
        // Guest vua khoi dong xong (nativeInit da chay truoc broadcast): hoi
        // status 1 lan sau 1s de dua chan doan native vao controller.log —
        // chi ghi khi doi so voi lan truoc (chong spam).
        LaunchDiagnostics.runBackground("GuestAuto-status-$region") {
            try {
                Thread.sleep(1_000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            val st = fetchNativeStatus(region)
            if (st != null) logNativeStatus(region, st, force = false)
        }
    }

    fun clientFor(region: Int): Client =
        clients.computeIfAbsent(region) { Client(region) }

    /** Ping guest (kiem tra song). Tra null neu khong noi duoc. */
    fun ping(region: Int): GuestAutoProtocol.ExecResult? {
        val client = clientFor(region)
        val id = nextId.getAndIncrement()
        return client.request(GuestAutoProtocol.buildPingRequest(id, client.token ?: ""), id)
    }

    /** Exec 1 snippet Lua (dong bo, goi tu background thread). */
    fun exec(region: Int, lua: String, timeoutMs: Int = GuestAutoProtocol.DEFAULT_TIMEOUT_MS): GuestAutoProtocol.ExecResult? {
        val client = clientFor(region)
        val id = nextId.getAndIncrement()
        return client.request(GuestAutoProtocol.buildExecRequest(id, client.token ?: "", lua, timeoutMs), id)
    }

    /** Trang thai native cua guest (hook/mainTid/pcalls). Tra null neu khong noi duoc. */
    fun status(region: Int, timeoutMs: Int = 5_000): GuestAutoProtocol.ExecResult? {
        val client = clientFor(region)
        val id = nextId.getAndIncrement()
        return client.request(GuestAutoProtocol.buildStatusRequest(id, client.token ?: ""), id, timeoutMs)
    }

    /** Dong status da ghi log gan nhat moi vung — chi ghi lai khi doi (chong spam). */
    private val lastStatusLines = ConcurrentHashMap<Int, String>()

    /**
     * Lay NativeStatus cua guest qua op `status` (guest tra nguyen van
     * statusJson cua native trong `result`). Tra null neu khong noi duoc
     * guest / parse loi. Parse khoan dung: field moi vang thi mac dinh an toan.
     */
    fun fetchNativeStatus(region: Int): GuestAutoProtocol.NativeStatus? {
        val res = status(region) ?: return null
        if (!res.ok || res.result.isNullOrEmpty()) return null
        return try {
            GuestAutoProtocol.parseNativeStatus(GuestAutoProtocol.parseLine(res.result))
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Lay RxStatus cua guest qua op `rx` (chi doc counter native, timeout
     * rieng ~2s). Tra null neu khong noi duoc guest / guest bao loi /
     * parse loi — caller coi nhu khong co tin hieu RX (fallback poll cu),
     * khong throw, khong crash.
     */
    fun fetchRxStatus(region: Int, dest: Int, cmd: Int): GuestAutoProtocol.RxStatus? {
        val client = clientFor(region)
        val id = nextId.getAndIncrement()
        val res = client.request(
            GuestAutoProtocol.buildRxRequest(id, client.token ?: "", dest, cmd),
            id, GuestAutoProtocol.RX_TIMEOUT_MS
        ) ?: return null
        if (!res.ok || res.result.isNullOrEmpty()) return null
        return try {
            GuestAutoProtocol.parseRxStatus(GuestAutoProtocol.parseLine(res.result))
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Lay JSON goi RX (dest,cmd) da luu gan nhat o native qua op `rxpacket`
     * (chi doc kho RX, timeout rieng ~2s). Tra chuoi JSON goi, null neu
     * khong noi duoc guest / guest bao loi / chua co goi nao. Chi goi 1
     * lan sau khi poll RX thay counter tang (kind `exec_rx`); khong goi
     * moi vong poll. Khong throw, khong crash.
     */
    fun fetchRxPacket(region: Int, dest: Int, cmd: Int): String? {
        val client = clientFor(region)
        val id = nextId.getAndIncrement()
        val res = client.request(
            GuestAutoProtocol.buildRxPacketRequest(id, client.token ?: "", dest, cmd),
            id, GuestAutoProtocol.RX_TIMEOUT_MS
        ) ?: return null
        if (!res.ok || res.result.isNullOrEmpty()) return null
        return res.result
    }

    /**
     * Ghi 1 dong chan doan native vao controller.log. force=true: ghi ngay ca
     * khi khong doi (tap Auto / xem tay); false: chi ghi khi doi.
     */
    fun logNativeStatus(region: Int, st: GuestAutoProtocol.NativeStatus?, force: Boolean) {
        if (st == null) return
        val line = GuestAutoProtocol.formatStatusLine(region, st)
        if (!force && line == lastStatusLines[region]) return
        lastStatusLines[region] = line
        LaunchDiagnostics.record(line)
    }

    /** Hau to chan doan ngan gan vao message loi (rong neu khong co status). */
    fun statusSuffix(st: GuestAutoProtocol.NativeStatus?): String {
        if (st == null) return ""
        return " | autoStatus: " + GuestAutoProtocol.formatStatusShort(st)
    }

    /**
     * Gate truoc khi gui lenh: tra message loi tieng Viet neu trang thai hien
     * tai khong chay duoc lenh, null neu chay duoc. Phan biet 2 trang thai:
     * (a) hook chua cai — Toast kem hookMode/errno/exports de chan doan;
     * (b) hook cai nhung pcalls==0/mainTid==0 — game chua vao thanh / Lua
     * chua chay, bao ro thay vi cho timeout 30s. Ca 2 deu fail-fast.
     */
    fun gateMessage(region: Int, st: GuestAutoProtocol.NativeStatus): String? {
        if (!st.hooked) {
            val missing = if (st.exportsMissing.isNotEmpty())
                " thiếu=[" + st.exportsMissing.joinToString(",") + "]" else ""
            val err = if (st.lastHookErrno != 0 || st.lastHookErrmsg != null) {
                " errno=" + st.lastHookErrno +
                    (if (st.lastHookErrmsg != null) " (" + st.lastHookErrmsg + ")" else "")
            } else ""
            val exp = if (st.exports >= 0) "${st.exports}/6" else "?"
            // Chan doan maps/dlopen (them 2026-12-09): chi khi native moi co
            // field — giup phan biet ten lib Lua khac / namespace / Unity
            // chua load Lua / retry thread chet, ngay trong Toast loi.
            val diag = StringBuilder()
            if (st.mapsOk != null) {
                diag.append(" luaLibs=[").append(st.loadedLuaLibs.joinToString(",")).append("]")
            }
            if (st.dlopenProbe.isNotEmpty()) {
                diag.append(" probe={")
                    .append(st.dlopenProbe.entries.joinToString(",") { it.key + "=" + it.value })
                    .append("}")
            }
            if (st.retryAlive != null) diag.append(" retryAlive=").append(st.retryAlive)
            // Resolve maps-elf (them 2026-12-09): doc duoc ngay trong Toast
            // loi — phan biet dlopen that bai vi namespace (resolve=maps-elf,
            // pcallAddr!=0) hay chua resolve duoc gi (resolve=none).
            if (st.resolveMethod != "none" || st.luaPcallAddr != "0") {
                diag.append(" resolveMethod=").append(st.resolveMethod)
                diag.append(" luaPcallAddr=").append(st.luaPcallAddr)
            }
            return "Auto test (102,1) vùng $region lỗi: hook Lua chưa cài" +
                " (hookMode=${st.hookMode} libslua=${st.libslua} exports=$exp$missing$err$diag)" +
                " — xem controller.log rồi bấm lại"
        }
        if (st.isHookedButIdle) {
            return "Auto test (102,1) vùng $region: game chưa vào thành / Lua chưa chạy" +
                " (hook đã cài, pcalls=${st.pcalls} mainTid=${st.mainTid})" +
                " — hãy đăng nhập vào thành rồi bấm lại"
        }
        return null
    }

    /** Ket qua gate dang may: OK / NOT_HOOKED / GAME_IDLE. Dung chung logic dieu kien voi gateMessage. */
    enum class GateResult { OK, NOT_HOOKED, GAME_IDLE }

    /**
     * Gate dang ma may cho duong relay (thay vi chuoi Toast cua gateMessage):
     * NOT_HOOKED khi hook chua cai, GAME_IDLE khi hook cai nhung Lua chua chay.
     * `fetchNativeStatus` tra null -> caller tu map thanh `guest_unreachable`,
     * khong dua vao enum.
     */
    fun gateCheck(st: GuestAutoProtocol.NativeStatus): GateResult {
        if (!st.hooked) return GateResult.NOT_HOOKED
        if (st.isHookedButIdle) return GateResult.GAME_IDLE
        return GateResult.OK
    }

    /**
     * Long-press nut "Auto" trong floating menu: xem trang thai hook/Lua
     * TRUOC khi bam Auto (khong gui lenh game). Toast dong ngan + ghi
     * controller.log (1 dong status day du).
     */
    @JvmStatic
    fun showStatusAsync(context: Context, region: Int) {
        if (region <= 0) {
            showToast(context, "Auto status: chưa chọn vùng đang chạy")
            return
        }
        val appCtx = context.applicationContext
        showToast(appCtx, "Auto status vùng $region: đang hỏi guest…")
        LaunchDiagnostics.runBackground("GuestAuto-status-$region") {
            val st = fetchNativeStatus(region)
            if (st == null) {
                val msg = "Auto status vùng $region: không nối được guest" +
                    " (game chưa mở, hoặc token chưa về) — xem controller.log"
                LaunchDiagnostics.record("$msg | statusFetch=null")
                showToast(appCtx, msg)
                return@runBackground
            }
            logNativeStatus(region, st, force = true)
            val short = GuestAutoProtocol.formatStatusShort(st)
            val hint = when {
                !st.hooked -> " — hook Lua chưa cài, xem controller.log"
                st.isHookedButIdle -> " — game chưa vào thành / Lua chưa chạy"
                else -> ""
            }
            showToast(appCtx, "Auto status vùng $region: $short$hint")
        }
    }

    /**
     * MVP (102,1): baseline readback + baseline counter RX -> send -> poll
     * tin hieu RX (moi 50ms, dung ngay khi count (102,1) tang) roi doc
     * readback 1 lan; khong co tin hieu RX thi fallback poll readback cu
     * (baseline truoc send, moi 100ms, toi da 1500ms, dung ngay khi ket
     * qua doi) -> Toast + log. Ket qua Toast tai cho + ghi
     * LaunchDiagnostics (kem thoi gian tung chang de do live sau). Gọi tu
     * UI thread duoc (tu chay background). Poll chi doc model/counter,
     * khong gui lai lenh game.
     */
    @JvmStatic
    fun runDaily1021Async(context: Context, region: Int) {
        if (region <= 0) {
            showToast(context, "Auto test: chưa chọn vùng đang chạy")
            return
        }
        val appCtx = context.applicationContext
        showToast(appCtx, "Auto test (102,1) vùng $region: đang gửi…")
        LaunchDiagnostics.runBackground("GuestAuto-1021-$region") {
            val r = runDaily1021Blocking(region)
            if (r.ok) {
                showToast(appCtx, "Auto test (102,1) vùng $region: ${r.summaryText}")
            } else {
                // errorMessage đã là dòng đầy đủ như cũ (kể cả gate/busy); chỉ thêm total + Toast.
                LaunchDiagnostics.record("${r.errorMessage} | total=${r.totalMs}ms")
                showToast(appCtx, r.errorMessage ?: "Auto test (102,1) vùng $region lỗi")
            }
        }
    }

    /**
     * Kết quả 1 lần chạy (102,1) đồng bộ — nút bấm + relay dùng chung.
     * `summary` null khi ok=false; khi ok=true mà readback lạ thì summary
     * cũng null (buildAntAutoResultJson vẫn gửi object null-field + tasks=0).
     * `errorMessage` là dòng lỗi đầy đủ cho nút bấm (đã gồm tiền tố
     * "Auto test (102,1) vùng …"), null khi ok. `statusLine` là dòng status
     * đầy đủ (formatStatusLine) lúc lỗi gate, để relay ghi log chẩn đoán.
     */
    data class Daily1021Result(
        val ok: Boolean,
        val summary: GuestAutoProtocol.DailySummary?,
        val sendMs: Long,
        val readbackMs: Long,
        val totalMs: Long,
        val rxFound: Boolean,
        val rxWaitMs: Long,
        val pollAttempts: Int,
        val error: String?,
        val summaryText: String = "",
        val errorMessage: String? = null,
        val statusLine: String? = null,
        val statusSuffix: String = "",
        val sendResult: String? = null,
        val readbackExecMs: Long = 0L
    )

    /**
     * Chạy 1 lần (102,1) đồng bộ (baseline → send → poll RX/readback).
     * CHỈ gọi từ background thread. Không Toast; chỉ log dòng thành công
     * (dạng như nút Auto, với logPrefix). Lỗi trả về trong Daily1021Result
     * (mã máy + dòng lỗi đầy đủ cho nút bấm) để caller tự log/Toast.
     * Tự acquire/release guard busy (§3.4) trong try/finally — bên gọi
     * không cần gọi tay.
     * - timeoutMs: truyền vào mọi exec() (mặc định 30s), clamp [5000, 30000].
     * - failFastOnNullStatus=true (đường relay): fetchNativeStatus null →
     *   lỗi guest_unreachable ngay thay vì vẫn gửi như nút bấm.
     * - logPrefix: "Auto test" (nút bấm) hoặc "AntAuto relay Auto test" (relay).
     */
    fun runDaily1021Blocking(
        region: Int,
        timeoutMs: Int = GuestAutoProtocol.DEFAULT_TIMEOUT_MS,
        failFastOnNullStatus: Boolean = false,
        logPrefix: String = "Auto test"
    ): Daily1021Result {
        val t0 = SystemClock.uptimeMillis()
        val clampedTimeout = timeoutMs.coerceIn(
            GuestAutoProtocol.ANT_AUTO_TIMEOUT_MIN_MS,
            GuestAutoProtocol.ANT_AUTO_TIMEOUT_MAX_MS
        )
        if (!tryAcquireDailyRun(region)) {
            return Daily1021Result(
                ok = false, summary = null, sendMs = 0, readbackMs = 0,
                totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                pollAttempts = 0, error = "busy",
                errorMessage = "Auto test (102,1) vùng $region: đang chạy, chờ xong rồi bấm lại"
            )
        }
        try {
            return runDaily1021Locked(region, clampedTimeout, failFastOnNullStatus, logPrefix, t0)
        } finally {
            releaseDailyRun(region)
        }
    }

    /**
     * Thân chạy (102,1) — đã giữ guard busy. Giữ nguyên thứ tự
     * gate/baseline/send/poll, timeout, format log/Toast của nút bấm;
     * chỉ đổi: lỗi trả về Daily1021Result thay vì finish() (để relay
     * dùng chung), exec() nào cũng nhận timeoutMs (thay default 30s cứng).
     */
    private fun runDaily1021Locked(
        region: Int,
        timeoutMs: Int,
        failFastOnNullStatus: Boolean,
        logPrefix: String,
        t0: Long
    ): Daily1021Result {
        val appCtx = appContext
        if (appCtx == null) {
            return Daily1021Result(
                ok = false, summary = null, sendMs = 0, readbackMs = 0,
                totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                pollAttempts = 0, error = "snippets_missing",
                errorMessage = "Auto test (102,1) vùng $region lỗi: không đọc được assets/antauto/snippets.json"
            )
        }
        val snippets = loadSnippets(appCtx)
        if (snippets == null) {
            return Daily1021Result(
                ok = false, summary = null, sendMs = 0, readbackMs = 0,
                totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                pollAttempts = 0, error = "snippets_missing",
                errorMessage = "Auto test (102,1) vùng $region lỗi: không đọc được assets/antauto/snippets.json"
            )
        }
        val cmd = snippets.optJSONObject("102,1")
        if (cmd == null) {
            return Daily1021Result(
                ok = false, summary = null, sendMs = 0, readbackMs = 0,
                totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                pollAttempts = 0, error = "snippets_missing",
                errorMessage = "Auto test (102,1) vùng $region lỗi: snippets.json thiếu lệnh 102,1"
            )
        }
        val sendLua = cmd.optString("send", "")
        val readbackLua = cmd.optString("readback", "")
            // Gate chan doan truoc khi gui: hook chua cai, hoac hook cai nhung
            // game chua vao thanh (pcalls==0) thi bao ro ngay, khong gui lenh
            // de roi cho timeout 30s. Lay duoc status thi ghi controller.log.
            val preStatus = fetchNativeStatus(region)
            if (preStatus != null) {
                logNativeStatus(region, preStatus, force = true)
                val gate = gateCheck(preStatus)
                if (gate != GateResult.OK) {
                    val err = if (gate == GateResult.NOT_HOOKED) "not_hooked" else "game_idle"
                    return Daily1021Result(
                        ok = false, summary = null, sendMs = 0, readbackMs = 0,
                        totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                        pollAttempts = 0, error = err,
                        errorMessage = gateMessage(region, preStatus),
                        statusLine = GuestAutoProtocol.formatStatusLine(region, preStatus),
                        statusSuffix = statusSuffix(preStatus)
                    )
                }
            } else if (failFastOnNullStatus) {
                // Đường relay: không nối được guest thì lỗi nhanh, không gửi
                // như nút bấm (nút bấm vẫn gửi tiếp, giữ hành vi cũ).
                return Daily1021Result(
                    ok = false, summary = null, sendMs = 0, readbackMs = 0,
                    totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                    pollAttempts = 0, error = "guest_unreachable",
                    errorMessage = "Auto test (102,1) vùng $region lỗi: không nối được guest (socket/token)"
                )
            } else {
                LaunchDiagnostics.record(
                    "GuestAuto status vùng=$region: không lấy được status trước khi gửi (không nối được guest)"
                )
            }
            // Baseline readback TRUOC khi gui: de poll sau send biet model
            // da doi chua. Baseline loi/null thi van gui nhu cu (khong
            // chan), baseline coi nhu null — poll se dung o lan dau co ket
            // qua hoac het maxWait.
            val baselineRes = exec(region, readbackLua, timeoutMs)
            val baseline: String? = if (baselineRes != null && baselineRes.ok) baselineRes.result else null
            if (baseline == null) {
                LaunchDiagnostics.record(
                    "GuestAuto baseline readback vùng $region lỗi/null (" +
                        (baselineRes?.error ?: baselineRes?.stage ?: "không nối được guest") +
                        ") — vẫn gửi (102,1), poll sẽ dừng ở lần đầu có kết quả hoặc hết maxWait"
                )
            }
            // Baseline counter RX (102,1) TRUOC khi gui — de poll sau send
            // biet goi RX vua toi chua. Op rx loi/null hoac ok=false thi
            // rxBaselineCount = -1 (khong co tin hieu RX) -> fallback poll
            // readback cu nhu ban 10:32, khong chan gui.
            val rxBaseline = fetchRxStatus(region, 102, 1)
            val rxBaselineCount: Int = if (rxBaseline != null && rxBaseline.ok) rxBaseline.count else -1
            val rxBaselineMsAgo: Long = rxBaseline?.msAgo ?: -1L
            if (rxBaselineCount >= 0) {
                LaunchDiagnostics.record(
                    "GuestAuto rx baseline vùng $region (102,1): count=$rxBaselineCount msAgo=${rxBaselineMsAgo}ms"
                )
            } else {
                LaunchDiagnostics.record(
                    "GuestAuto rx baseline vùng $region (102,1) không lấy được — fallback poll readback cũ"
                )
            }
            val sendRes = exec(region, sendLua, timeoutMs)
            val tSend = SystemClock.uptimeMillis() - t0
            if (sendRes == null || !sendRes.ok) {
                val st = fetchNativeStatus(region)
                logNativeStatus(region, st, force = false)
                val why = sendRes?.error ?: sendRes?.stage ?: "không nối được guest (socket/token)"
                val err = if (sendRes?.stage == "timeout") "timeout" else "send_failed"
                return Daily1021Result(
                    ok = false, summary = null, sendMs = tSend, readbackMs = 0,
                    totalMs = SystemClock.uptimeMillis() - t0, rxFound = false, rxWaitMs = -1,
                    pollAttempts = 0, error = err,
                    errorMessage = "Auto test (102,1) vùng $region lỗi: send (102,1) lỗi sau ${tSend}ms: $why" + statusSuffix(st),
                    statusSuffix = statusSuffix(st)
                )
            }
            // Poll ket qua sau send — 2 che do, chung deadline maxWait
            // (giu 1500ms nhu ban 10:32):
            // (A) Co tin hieu RX (rxBaselineCount >= 0): poll op rx moi
            // RX_POLL_MS (50ms, chi doc counter, re hon exec readback);
            // thay count (102,1) tang so voi baseline thi doc readback
            // ngay 1 lan va dung (rxFound=true, rxWaitMs = thoi gian tu
            // sau send toi luc thay RX tang). Het maxWait ma chua thay RX
            // tang thi doc readback lan cuoi 1 lan nhu cu (rxFound=false).
            // 1 lan poll rx loi thi chi ghi log ngan va thu lai vong sau;
            // khong bao loi ngay — chi khi het maxWait ma chua co lan poll
            // rx nao ok (va readback cuoi cung loi) moi bao loi readback
            // nhu cu. `msAgo` chi de chan doan, khong dung de dung poll.
            // (B) Khong co tin hieu RX (rxBaselineCount < 0): poll
            // readback cu y nhu ban 10:32 (moi pollMs, dung khi ket qua
            // doi so voi baseline hoac lan dau co ket qua neu baseline
            // null); het maxWait thi dung ket qua poll cuoi.
            // pollAttempts = so vong poll (rx o che do A, readback o che
            // do B); readback/waitMs = tong thoi gian poll nhu cu.
            val pollCfg = GuestAutoProtocol.resolveReadbackPollConfig(cmd)
            val tSendEnd = SystemClock.uptimeMillis()
            val pollDeadline = tSendEnd + pollCfg.maxWaitMs
            var pollAttempts = 0
            var lastRb: GuestAutoProtocol.ExecResult? = null
            var lastPollError: String? = null
            var lastPollStage: String? = null // stage cua lan exec loi gan nhat (de map loi "timeout")
            var finalResult: String? = null
            var rxFound = false
            var rxWaitMs = -1L
            var rxPollOk = false
            if (rxBaselineCount >= 0) {
                // Che do (A): poll RX.
                while (true) {
                    val rx = fetchRxStatus(region, 102, 1)
                    pollAttempts++
                    if (rx != null && rx.ok) {
                        rxPollOk = true
                        if (GuestAutoProtocol.rxPollShouldStop(rxBaselineCount, rx)) {
                            rxFound = true
                            rxWaitMs = SystemClock.uptimeMillis() - tSendEnd
                            val rb = exec(region, readbackLua, timeoutMs)
                            if (rb != null && rb.ok) {
                                lastRb = rb
                                finalResult = rb.result
                            } else {
                                lastPollError = rb?.error ?: rb?.stage ?: "không nối được guest"
                                lastPollStage = rb?.stage
                                LaunchDiagnostics.record(
                                    "GuestAuto readback sau RX vùng $region lỗi: $lastPollError"
                                )
                            }
                            break
                        }
                    } else {
                        LaunchDiagnostics.record(
                            "GuestAuto rx poll vùng $region lần $pollAttempts lỗi (thử lại)"
                        )
                    }
                    val remaining = pollDeadline - SystemClock.uptimeMillis()
                    if (remaining <= 0L) break
                    try {
                        Thread.sleep(minOf(GuestAutoProtocol.RX_POLL_MS, remaining))
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
                if (!rxFound) {
                    // Het maxWait (hoac bi ngat) ma chua thay RX tang: doc
                    // readback lan cuoi 1 lan nhu cu.
                    val rb = exec(region, readbackLua, timeoutMs)
                    if (rb != null && rb.ok) {
                        lastRb = rb
                        finalResult = rb.result
                    } else {
                        lastPollError = rb?.error ?: rb?.stage ?: "không nối được guest"
                        lastPollStage = rb?.stage
                        if (!rxPollOk) {
                            LaunchDiagnostics.record(
                                "GuestAuto rx poll vùng $region: hết maxWait mà chưa có lần poll nào ok"
                            )
                        }
                    }
                }
            } else {
                // Che do (B): poll readback cu (ban 10:32), khong doi.
                // Poll chi doc model, khong gui lai lenh game. 1 lan poll
                // loi thi chi ghi log ngan va thu lai lan sau; chi bao loi
                // readback khi het maxWait ma chua co lan poll nao ok.
                while (true) {
                    val rb = exec(region, readbackLua, timeoutMs)
                    pollAttempts++
                    if (rb != null && rb.ok) {
                        lastRb = rb
                        finalResult = rb.result
                        if (GuestAutoProtocol.readbackPollShouldStop(baseline, rb.result)) break
                    } else {
                        lastPollError = rb?.error ?: rb?.stage ?: "không nối được guest"
                        lastPollStage = rb?.stage
                        LaunchDiagnostics.record(
                            "GuestAuto readback poll vùng $region lần $pollAttempts lỗi: $lastPollError (thử lại)"
                        )
                    }
                    val remaining = pollDeadline - SystemClock.uptimeMillis()
                    if (remaining <= 0L) break
                    try {
                        Thread.sleep(minOf(pollCfg.pollMs, remaining))
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            }
            val tRead = SystemClock.uptimeMillis() - tSendEnd
            if (lastRb == null) {
                val st = fetchNativeStatus(region)
                logNativeStatus(region, st, force = false)
                val why = lastPollError ?: "không nối được guest"
                val err = if (lastPollStage == "timeout") "timeout" else "readback_failed"
                return Daily1021Result(
                    ok = false, summary = null, sendMs = tSend, readbackMs = tRead,
                    totalMs = SystemClock.uptimeMillis() - t0, rxFound = rxFound, rxWaitMs = rxWaitMs,
                    pollAttempts = pollAttempts, error = err,
                    errorMessage = "Auto test (102,1) vùng $region lỗi: readback lỗi sau ${tRead}ms ($pollAttempts lần poll): $why" + statusSuffix(st),
                    statusSuffix = statusSuffix(st)
                )
            }
            val summaryText = summarizeDailyReadback(finalResult ?: "")
            val total = SystemClock.uptimeMillis() - t0
            LaunchDiagnostics.record(
                "$logPrefix (102,1) vùng $region: $summaryText"
                    + " | send=${tSend}ms readback=${tRead}ms total=${total}ms"
                    + " | sendResult=${sendRes.result} readbackMs=${lastRb.ms}"
                    + " pollAttempts=$pollAttempts waitMs=${tRead}ms"
                    + " rxFound=$rxFound rxWaitMs=${if (rxWaitMs >= 0) "${rxWaitMs}ms" else "-1"}"
            )
            return Daily1021Result(
                ok = true, summary = GuestAutoProtocol.parseDailySummary(finalResult ?: ""),
                sendMs = tSend, readbackMs = tRead, totalMs = total,
                rxFound = rxFound, rxWaitMs = rxWaitMs, pollAttempts = pollAttempts, error = null,
                summaryText = summaryText, sendResult = sendRes.result, readbackExecMs = lastRb.ms
            )
    }

    /**
     * Ket qua 1 lan chay kind `lua` / `exec_rx` dong bo (relay dung).
     * `data` = chuoi ket qua Lua nguyen ven (null khi loi); `rx` = JSON
     * goi RX da parse (chi `exec_rx` khi tim thay RX, null neu khong);
     * `rxFound`/`rxCount`/`rxMsAgo`/`rxWaitMs` = chan doan RX (-1 khi
     * khong co); `ms` = tong thoi gian chay; `pollAttempts` = so vong
     * poll RX (`exec_rx`, 0 o `lua`); `error` = ma loi may (null khi ok);
     * `statusLine` = dong status day du luc loi gate (de relay ghi log
     * chan doan). Y nghia `ok` o `exec_rx`: exec chay thanh cong hay
     * khong — ok=true + rxFound=false la "da gui, het rxTimeoutMs ma RX
     * chua ve" (Python query_rx tra None), khong phai loi.
     */
    data class GenericRunResult(
        val ok: Boolean,
        val data: String?,
        val rx: JSONObject? = null,
        val rxFound: Boolean = false,
        val rxCount: Int = -1,
        val rxMsAgo: Long = -1L,
        val rxWaitMs: Long = -1L,
        val ms: Long,
        val pollAttempts: Int = 0,
        val error: String? = null,
        val statusLine: String? = null,
        val statusSuffix: String = ""
    )

    /** Ket qua gate dang may cho runner moi (tra ve ma loi + status de caller log). */
    private data class GateOutcome(val error: String?, val status: GuestAutoProtocol.NativeStatus?)

    /**
     * Gate chung cho runner `lua` / `exec_rx` (cung 3 trang thai voi
     * runDaily1021Locked: khong noi duoc guest / hook chua cai / game
     * chua vao thanh). `failFastOnNullStatus=true` (duong relay): khong
     * noi duoc guest thi loi `guest_unreachable` ngay thay vi van gui.
     */
    private fun checkGate(region: Int, failFastOnNullStatus: Boolean): GateOutcome {
        val st = fetchNativeStatus(region)
        if (st == null) {
            if (failFastOnNullStatus) return GateOutcome("guest_unreachable", null)
            LaunchDiagnostics.record(
                "GuestAuto status vùng=$region: không lấy được status trước khi gửi (không nối được guest)"
            )
            return GateOutcome(null, null)
        }
        logNativeStatus(region, st, force = true)
        val gate = gateCheck(st)
        if (gate != GateResult.OK) {
            return GateOutcome(
                if (gate == GateResult.NOT_HOOKED) "not_hooked" else "game_idle", st
            )
        }
        return GateOutcome(null, st)
    }

    /** Ma loi may cho 1 exec that bai (timeout > error > stage > mac dinh). */
    private fun execErrorOf(res: GuestAutoProtocol.ExecResult?): String {
        if (res == null) return "no_guest"
        if (res.stage == "timeout") return "timeout"
        if (!res.error.isNullOrEmpty()) return res.error
        if (!res.stage.isNullOrEmpty()) return res.stage
        return "exec_failed"
    }

    /**
     * Chay 1 snippet Lua tuy y dong bo qua LocalSocket (kind `lua`).
     * CHỈ gọi từ background thread (executor cua GuestAutoRelay). Dung
     * lai thu tu gate -> exec nhu runDaily1021Blocking (khong baseline,
     * khong poll — ket qua tra ve la chuoi Lua nguyen ven trong `data`).
     * Guard busy 1 lan chay/vung tai dung tryAcquireDailyRun (chung voi
     * nut bam + kind daily1021: lua khong chen ngang luc daily dang chay
     * va nguoc lai). Log snippet (hash + do dai + 500 ky tu dau) truoc
     * khi gui — bien phap giam thieu bat buoc khi mo kind `lua`.
     * - timeoutMs: truyen vao exec(), clamp [5000, 30000] (khong doi
     *   timeout exec 30s).
     * - failFastOnNullStatus=true (duong relay): fetchNativeStatus null →
     *   loi guest_unreachable ngay thay vi van gui.
     */
    fun runLuaBlocking(
        region: Int,
        lua: String,
        timeoutMs: Int = GuestAutoProtocol.DEFAULT_TIMEOUT_MS,
        failFastOnNullStatus: Boolean = true,
        logPrefix: String = "AntAuto relay lua"
    ): GenericRunResult {
        val t0 = SystemClock.uptimeMillis()
        val clampedTimeout = timeoutMs.coerceIn(
            GuestAutoProtocol.ANT_AUTO_TIMEOUT_MIN_MS,
            GuestAutoProtocol.ANT_AUTO_TIMEOUT_MAX_MS
        )
        LaunchDiagnostics.record(GuestAutoProtocol.luaSnippetLogLine(region, "lua", lua))
        if (!tryAcquireDailyRun(region)) {
            return GenericRunResult(
                ok = false, data = null, ms = SystemClock.uptimeMillis() - t0, error = "busy"
            )
        }
        try {
            val gate = checkGate(region, failFastOnNullStatus)
            if (gate.error != null) {
                return GenericRunResult(
                    ok = false, data = null, ms = SystemClock.uptimeMillis() - t0,
                    error = gate.error,
                    statusLine = gate.status?.let { GuestAutoProtocol.formatStatusLine(region, it) },
                    statusSuffix = statusSuffix(gate.status)
                )
            }
            val res = exec(region, lua, clampedTimeout)
            val total = SystemClock.uptimeMillis() - t0
            if (res == null || !res.ok) {
                val st = fetchNativeStatus(region)
                logNativeStatus(region, st, force = false)
                val err = execErrorOf(res)
                LaunchDiagnostics.record(
                    "$logPrefix vùng $region lỗi: $err | total=${total}ms" + statusSuffix(st)
                )
                return GenericRunResult(
                    ok = false, data = null, ms = total, error = err,
                    statusSuffix = statusSuffix(st)
                )
            }
            LaunchDiagnostics.record(
                "$logPrefix vùng $region: ok total=${total}ms execMs=${res.ms}" +
                    " resultLen=${res.result?.length ?: 0}"
            )
            return GenericRunResult(ok = true, data = res.result, ms = total)
        } finally {
            releaseDailyRun(region)
        }
    }

    /**
     * Chay 1 snippet Lua + doi goi RX (dest,cmd) dong bo (kind `exec_rx`,
     * thay cho `query_rx` cua Python). CHỈ gọi từ background thread
     * (executor cua GuestAutoRelay). Thu tu:
     * baseline counter RX (dest,cmd) -> gate -> exec send -> **poll RX
     * trong app** moi EXEC_RX_POLL_MS (100ms) toi khi counter tang hoac
     * het `rxTimeoutMs` (mac dinh 8s, giong query_rx) -> lay JSON goi 1
     * lan qua op `rxpacket`. Poll RX o phia app la bat buoc — moi lan
     * poll la 1 round-trip relay thi scan se thanh hang gio.
     * Khong co buoc clear-RX bang Lua: counter native don dieu (khong co
     * API reset — xem rx_capture.h), baseline truoc send dong vai tro
     * clear (giong runDaily1021Blocking voi (102,1)); neu khong doc duoc
     * baseline thi dung tin hieu `msAgo` lam fallback (xem
     * execRxPollShouldStop). Guard busy + gate + log snippet nhu
     * runLuaBlocking. `ok` chi phan anh exec (xem GenericRunResult).
     */
    fun runExecRxBlocking(
        region: Int,
        lua: String,
        rxDest: Int,
        rxCmd: Int,
        rxTimeoutMs: Int = GuestAutoProtocol.DEFAULT_RX_TIMEOUT_MS,
        timeoutMs: Int = GuestAutoProtocol.DEFAULT_TIMEOUT_MS,
        failFastOnNullStatus: Boolean = true,
        logPrefix: String = "AntAuto relay exec_rx"
    ): GenericRunResult {
        val t0 = SystemClock.uptimeMillis()
        val clampedTimeout = timeoutMs.coerceIn(
            GuestAutoProtocol.ANT_AUTO_TIMEOUT_MIN_MS,
            GuestAutoProtocol.ANT_AUTO_TIMEOUT_MAX_MS
        )
        val clampedRxTimeout = rxTimeoutMs.coerceIn(
            GuestAutoProtocol.RX_TIMEOUT_MIN_MS,
            GuestAutoProtocol.RX_TIMEOUT_MAX_MS
        ).toLong()
        LaunchDiagnostics.record(
            GuestAutoProtocol.luaSnippetLogLine(region, "exec_rx", lua, " rx=$rxDest:$rxCmd")
        )
        if (!tryAcquireDailyRun(region)) {
            return GenericRunResult(
                ok = false, data = null, ms = SystemClock.uptimeMillis() - t0, error = "busy"
            )
        }
        try {
            val gate = checkGate(region, failFastOnNullStatus)
            if (gate.error != null) {
                return GenericRunResult(
                    ok = false, data = null, ms = SystemClock.uptimeMillis() - t0,
                    error = gate.error,
                    statusLine = gate.status?.let { GuestAutoProtocol.formatStatusLine(region, it) },
                    statusSuffix = statusSuffix(gate.status)
                )
            }
            // Baseline counter RX TRUOC khi gui (xem ghi chu o docstring:
            // baseline thay cho clear — counter native khong reset duoc).
            val rxBaseline = fetchRxStatus(region, rxDest, rxCmd)
            val rxBaselineCount: Int = if (rxBaseline != null && rxBaseline.ok) rxBaseline.count else -1
            if (rxBaselineCount >= 0) {
                LaunchDiagnostics.record(
                    "GuestAuto rx baseline vùng $region ($rxDest,$rxCmd): count=$rxBaselineCount msAgo=${rxBaseline?.msAgo ?: -1L}ms"
                )
            } else {
                LaunchDiagnostics.record(
                    "GuestAuto rx baseline vùng $region ($rxDest,$rxCmd) không lấy được — poll sẽ dùng tín hiệu msAgo"
                )
            }
            val sendRes = exec(region, lua, clampedTimeout)
            val tSend = SystemClock.uptimeMillis() - t0
            val tSendEnd = SystemClock.uptimeMillis()
            if (sendRes == null || !sendRes.ok) {
                val st = fetchNativeStatus(region)
                logNativeStatus(region, st, force = false)
                val err = execErrorOf(sendRes)
                LaunchDiagnostics.record(
                    "$logPrefix ($rxDest,$rxCmd) vùng $region lỗi send sau ${tSend}ms: $err" +
                        statusSuffix(st)
                )
                return GenericRunResult(
                    ok = false, data = null, ms = SystemClock.uptimeMillis() - t0, error = err,
                    statusSuffix = statusSuffix(st)
                )
            }
            // Poll RX trong app (khong gui lai lenh game): dung ngay khi
            // counter tang so voi baseline (hoac msAgo chi goi moi khi
            // khong co baseline); het rxTimeoutMs thi dung voi rxFound=false.
            val pollDeadline = tSendEnd + clampedRxTimeout
            var pollAttempts = 0
            var rxFound = false
            var rxWaitMs = -1L
            var lastRx: GuestAutoProtocol.RxStatus? = null
            while (true) {
                val rx = fetchRxStatus(region, rxDest, rxCmd)
                pollAttempts++
                if (rx != null && rx.ok) lastRx = rx
                val elapsed = SystemClock.uptimeMillis() - tSendEnd
                if (GuestAutoProtocol.execRxPollShouldStop(rxBaselineCount, rx, elapsed)) {
                    rxFound = true
                    rxWaitMs = elapsed
                    break
                }
                val remaining = pollDeadline - SystemClock.uptimeMillis()
                if (remaining <= 0L) break
                try {
                    Thread.sleep(minOf(GuestAutoProtocol.EXEC_RX_POLL_MS, remaining))
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            // Chi lay JSON goi 1 lan khi da thay RX ve (khong poll JSON).
            var rxJson: JSONObject? = null
            if (rxFound) {
                val pkt = fetchRxPacket(region, rxDest, rxCmd)
                if (!pkt.isNullOrEmpty()) {
                    try {
                        rxJson = JSONObject(pkt)
                    } catch (t: Throwable) {
                        LaunchDiagnostics.record(
                            "$logPrefix vùng $region: gói RX ($rxDest,$rxCmd) không parse được JSON (${pkt.length} ký tự)"
                        )
                    }
                } else {
                    LaunchDiagnostics.record(
                        "$logPrefix vùng $region: thấy counter RX ($rxDest,$rxCmd) tăng nhưng không lấy được JSON gói"
                    )
                }
            }
            val total = SystemClock.uptimeMillis() - t0
            LaunchDiagnostics.record(
                "$logPrefix ($rxDest,$rxCmd) vùng $region: ok rxFound=$rxFound" +
                    " rxWaitMs=${if (rxWaitMs >= 0) "${rxWaitMs}ms" else "-1"}" +
                    " rxCount=${lastRx?.count ?: rxBaselineCount}" +
                    " send=${tSend}ms total=${total}ms pollAttempts=$pollAttempts"
            )
            return GenericRunResult(
                ok = true, data = sendRes.result, rx = rxJson, rxFound = rxFound,
                rxCount = lastRx?.count ?: rxBaselineCount,
                rxMsAgo = lastRx?.msAgo ?: -1L,
                rxWaitMs = rxWaitMs, ms = total, pollAttempts = pollAttempts
            )
        } finally {
            releaseDailyRun(region)
        }
    }

    /** Tom tat chuoi DAILY_READBACK_LUA: score/totalScore/castleLevel/tasks=N (delegate sang GuestAutoProtocol de unit test duoc tren JVM). */
    fun summarizeDailyReadback(text: String): String =
        GuestAutoProtocol.summarizeDailyReadback(text)

    /** Doc assets/antauto/snippets.json (cache lan dau). */
    @Volatile
    private var snippetsCache: JSONObject? = null

    fun loadSnippets(context: Context): JSONObject? {
        snippetsCache?.let { return it }
        return try {
            val text = context.assets.open("antauto/snippets.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(text)
            val commands = root.optJSONObject("commands")
            if (commands != null) {
                snippetsCache = commands
                commands
            } else {
                null
            }
        } catch (t: Throwable) {
            LaunchDiagnostics.record("GuestAutoRouter loadSnippets failed: " + t.javaClass.simpleName)
            null
        }
    }

    private fun showToast(context: Context, msg: String) {
        try {
            Handler(Looper.getMainLooper()).post {
                try {
                    Toast.makeText(context.applicationContext, msg, Toast.LENGTH_LONG).show()
                } catch (t: Throwable) {
                    LaunchDiagnostics.record("GuestAutoRouter toast failed: " + t.javaClass.simpleName)
                }
            }
        } catch (t: Throwable) {
            LaunchDiagnostics.record("GuestAutoRouter toast post failed: " + t.javaClass.simpleName)
        }
    }

    /** Client cho 1 vung: 1 socket, 1 lenh tai 1 thoi diem (lock). */
    class Client(val regionId: Int) {
        @Volatile
        var targetSocketName: String = GuestAutoProtocol.socketName(regionId)
            private set

        @Volatile
        var token: String? = null
            private set

        @Volatile
        private var socket: LocalSocket? = null

        @Volatile
        private var reader: BufferedReader? = null

        @Volatile
        private var writer: BufferedWriter? = null

        @Volatile
        private var connectedSocketName: String? = null

        @Volatile
        private var lastConnectAttemptMs: Long = 0L

        private val lock = Any()

        fun switchTarget(newSocketName: String?, newToken: String?) {
            if (!newSocketName.isNullOrEmpty() && GuestAutoProtocol.isValidSocketName(regionId, newSocketName)) {
                targetSocketName = newSocketName
            }
            if (!newToken.isNullOrEmpty()) token = newToken
            synchronized(lock) { closeQuietlyLocked() }
        }

        /** Gui 1 request, doc 1 dong response. Tra null neu khong noi/duoc. */
        fun request(line: String, id: Int, timeoutMs: Int = GuestAutoProtocol.DEFAULT_TIMEOUT_MS): GuestAutoProtocol.ExecResult? {
            synchronized(lock) {
                if (!ensureConnectedLocked()) return null
                try {
                    val w = writer ?: return null
                    val r = reader ?: return null
                    socket?.soTimeout = timeoutMs + 5_000
                    w.write(line)
                    w.write("\n")
                    w.flush()
                    val respLine = r.readLine() ?: run {
                        closeQuietlyLocked()
                        return null
                    }
                    val json = GuestAutoProtocol.parseLine(respLine) ?: run {
                        closeQuietlyLocked()
                        return null
                    }
                    val res = GuestAutoProtocol.parseExecResult(json)
                    if (res == null || res.id != id) {
                        // Response lech id: coi nhu loi giao thuc, dong socket.
                        closeQuietlyLocked()
                        return null
                    }
                    return res
                } catch (t: Throwable) {
                    LaunchDiagnostics.record("GuestAutoRouter region=$regionId request failed: " + t.javaClass.simpleName)
                    closeQuietlyLocked()
                    return null
                }
            }
        }

        private fun ensureConnectedLocked(): Boolean {
            if (isConnectedLocked()) return true
            val now = SystemClock.uptimeMillis()
            if (now - lastConnectAttemptMs < 250L) return false // throttle 250ms
            lastConnectAttemptMs = now
            val candidates = listOf(targetSocketName, GuestAutoProtocol.socketName(regionId)).distinct()
            for (name in candidates) {
                repeat(3) { attempt ->
                    try {
                        val s = LocalSocket()
                        s.connect(LocalSocketAddress(name))
                        socket = s
                        reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                        writer = BufferedWriter(OutputStreamWriter(s.outputStream, Charsets.UTF_8))
                        connectedSocketName = name
                        return true
                    } catch (t: Throwable) {
                        try {
                            Thread.sleep(50)
                        } catch (ie: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                        if (attempt == 2) {
                            LaunchDiagnostics.record(
                                "GuestAutoRouter region=$regionId connect pending: $name (${t.javaClass.simpleName})"
                            )
                        }
                    }
                }
            }
            return false
        }

        private fun isConnectedLocked(): Boolean {
            val s = socket
            return s != null && s.isConnected && connectedSocketName != null
        }

        private fun closeQuietlyLocked() {
            try {
                socket?.close()
            } catch (t: Throwable) {
            }
            socket = null
            reader = null
            writer = null
            connectedSocketName = null
        }
    }
}
