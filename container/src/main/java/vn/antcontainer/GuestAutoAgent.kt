package vn.antcontainer

import android.content.Context
import android.content.Intent
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import org.json.JSONObject
import top.niunaijun.blackbox.BlackBoxCore
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Guest-side agent: chay TRONG process game (Ant Legion), khoi dong tu
 * [ContainerApplication.afterApplicationOnCreate] ngay sau
 * VirtualDisplayTouchBridge.startServerForApplication, trong cung
 * `if (SharedGameStartup.isSupportedPackage(pkg) && !isMainProcess())`,
 * them gate `pkg.equals(process)` (chi process game chinh, khong phai
 * :pushservice / GMS).
 *
 * - Code native chay cung libblackbox.so (JNI: dlopen libslua.so, hook lua_pcall, hang doi Lua).
 * - Mo LocalServerSocket `ant_auto_v1_<region>` (+ `_p<pid>`) theo dung mau
 *   VirtualDisplayTouchBridge; host noi vao, gui JSON-lines, nhan ket qua.
 * - Auth: token ngau nhien moi lan khoi dong (broadcast ve host) + peer UID
 *   (chi host UID hoac chinh UID cua process moi duoc noi).
 *
 * MVP: chi lenh doc (102,1). Khong claim/shop/ghi. Khong tu restart game.
 */
object GuestAutoAgent {

    const val ACTION_AUTO_TARGET_CHANGED = "vn.antcontainer.action.AUTO_TARGET_CHANGED"
    const val EXTRA_REGION = "extra_region"
    const val EXTRA_SOCKET_NAME = "extra_socket_name"
    const val EXTRA_TOKEN = "extra_token"

    private val started = AtomicBoolean(false)
    private val legacyServerStarted = AtomicBoolean(false)
    private val processServerStarted = AtomicBoolean(false)

    @Volatile
    var regionId: Int = -1
        private set

    @Volatile
    var token: String = ""
        private set

    @Volatile
    var nativeAvailable: Boolean = false
        private set

    @Volatile
    var nativeInitOk: Boolean = false
        private set

    /** Dong status native da ghi log gan nhat — chi ghi lai khi doi (chong spam). */
    @Volatile
    private var lastStatusLine: String? = null

    // JNI — bien dich cung libblackbox.so (Bcore/src/main/cpp/antauto/).
    // libblackbox da load o moi process (NativeCore) nen loadLibrary o day
    // chi la no-op chac chan; ham native duoc JVM tim thay theo ten trong
    // cac .so da load.
    // Ten JNI: Java_vn_antcontainer_GuestAutoAgent_native* (object -> class).
    private external fun nativeInit(): Boolean
    private external fun nativeExecLua(code: String, timeoutMs: Int): String
    private external fun nativeStatus(): String
    // nativeRx (them 2026-12-09, dung that tu GuestSocketTransport):
    // hoi counter RX cho 1 (dest,cmd) BAT KY qua JNI — rxQuery native
    // tong quat theo key "dest:cmd" tu dau (rx_capture.h), chi co
    // rxStatusJson ben duoi la tung cung (102,1). Khai bao o day de
    // RegisterNatives dang ky du; thieu khai bao se nem NoSuchMethodError
    // o System.loadLibrary("blackbox") (xem ghi chu cu o duoi).
    private external fun nativeRx(dest: Int, cmd: Int): String
    // nativeRxPacket (them 2026-12-09, kind `exec_rx`): lay JSON goi RX
    // (dest,cmd) da luu gan nhat o native; chuoi rong neu chua thay goi
    // nao. Cung phai khai bao o day de RegisterNatives dang ky du 5/5
    // (nativeInit/nativeExecLua/nativeStatus/nativeRx/nativeRxPacket) —
    // JNI spec: nem NoSuchMethodError neu method khong co trong class;
    // exception treo do se vo System.loadLibrary("blackbox") ma
    // NativeCore.java goi trong static init KHONG try/catch -> hong ca
    // libblackbox/app, khong chi auto.
    private external fun nativeRxPacket(dest: Int, cmd: Int): String

    @JvmStatic
    fun start(region: Int, pkg: String, process: String, appContext: Context) {
        if (region <= 0) return
        if (!pkg.equals(process)) return // chi process game chinh
        if (!started.compareAndSet(false, true)) return
        regionId = region
        token = UUID.randomUUID().toString()
        // Native: load 1 lan; that bai thi socket van mo (ping/status tra loi
        // duoc, exec tra loi loi ro rang) thay vi chet ca agent.
        try {
            System.loadLibrary("blackbox")
            nativeAvailable = true
            nativeInitOk = try {
                nativeInit()
            } catch (t: Throwable) {
                LaunchDiagnostics.record("GuestAutoAgent nativeInit failed: " + t.javaClass.simpleName)
                false
            }
        } catch (t: Throwable) {
            nativeAvailable = false
            LaunchDiagnostics.record("GuestAutoAgent loadLibrary(blackbox) failed: " + t.javaClass.simpleName)
        }
        val procSocket = startServers(region)
        LaunchDiagnostics.record(
            "GuestAutoAgent active region=" + region + " pid=" + Process.myPid()
                + " pkg=" + pkg + " socket=" + procSocket
                + " native=" + nativeAvailable + " nativeInit=" + nativeInitOk
        )
        // Chan doan native 1 lan ngay sau khi khoi dong (log cua process game;
        // host cung hoi status khi nhan broadcast de dua vao controller.log).
        if (nativeAvailable) {
            try {
                recordNativeStatusLine(nativeStatus(), "start")
            } catch (t: Throwable) {
                // Log chan doan khong duoc lam hong agent.
            }
        }
        broadcastTarget(region, procSocket, appContext)
    }

    /**
     * Ghi 1 dong chan doan native ngan gon (libslua/exports/hookMode/pcalls/
     * mainTid/errno...) vao log cua process game — chi ghi khi doi so voi lan
     * truoc. Log chan doan khong bao gio duoc nem ra ngoai.
     */
    private fun recordNativeStatusLine(statusJson: String?, reason: String) {
        if (statusJson.isNullOrEmpty()) return
        try {
            val parsed = GuestAutoProtocol.parseNativeStatus(GuestAutoProtocol.parseLine(statusJson)) ?: return
            val line = GuestAutoProtocol.formatStatusLine(regionId, parsed)
            if (line != lastStatusLine) {
                lastStatusLine = line
                LaunchDiagnostics.record("GuestAutoAgent native status ($reason): $line")
            }
        } catch (t: Throwable) {
            // Khong de log chan doan lam hong agent.
        }
    }

    /** Mo ca 2 socket (legacy theo vung + theo pid). Tra ten socket theo pid. */
    private fun startServers(region: Int): String {
        val procName = GuestAutoProtocol.processSocketName(region, Process.myPid())
        if (processServerStarted.compareAndSet(false, true)) {
            launchAcceptLoop(region, procName, processServerStarted)
        }
        if (legacyServerStarted.compareAndSet(false, true)) {
            launchAcceptLoop(region, GuestAutoProtocol.socketName(region), legacyServerStarted)
        }
        return procName
    }

    private fun launchAcceptLoop(region: Int, name: String, startedFlag: AtomicBoolean) {
        LaunchDiagnostics.runBackground("GuestAutoServer-$name") {
            try {
                LocalServerSocket(name).use { server ->
                    LaunchDiagnostics.record("GuestAutoAgent server started: $name")
                    while (true) {
                        val client = server.accept()
                        LaunchDiagnostics.runBackground("GuestAutoClient-$region") {
                            handleClient(client, region)
                        }
                    }
                }
            } catch (t: Throwable) {
                LaunchDiagnostics.record("GuestAutoAgent server stopped ($name): " + t.message)
                startedFlag.set(false) // cho phep bind lai sau (nhu touch bridge)
            }
        }
    }

    private fun handleClient(socket: LocalSocket, region: Int) {
        socket.use { s ->
            try {
                if (!isAuthorizedPeer(s)) {
                    LaunchDiagnostics.record("GuestAutoAgent rejected peer uid=" + peerUidOf(s))
                    return
                }
                val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(s.outputStream, Charsets.UTF_8))
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val raw = line ?: break
                    if (raw.toByteArray(Charsets.UTF_8).size > GuestAutoProtocol.MAX_MESSAGE_BYTES) {
                        writeLine(writer, GuestAutoProtocol.buildErrorResponse(-1, "oversize", "message > 1MB"))
                        break
                    }
                    val req = GuestAutoProtocol.parseLine(raw)
                    if (req == null) {
                        writeLine(writer, GuestAutoProtocol.buildErrorResponse(-1, "bad_json", "not a JSON object"))
                        continue
                    }
                    val id = req.optInt("id", -1)
                    val op = req.optString("op", "")
                    val reqToken = if (req.has("token") && !req.isNull("token")) req.optString("token") else null
                    if (!GuestAutoProtocol.isTokenValid(token, reqToken)) {
                        writeLine(writer, GuestAutoProtocol.buildErrorResponse(id, "auth", "bad or missing token"))
                        continue
                    }
                    val startedAt = System.currentTimeMillis()
                    when (op) {
                        "ping" -> writeLine(
                            writer,
                            GuestAutoProtocol.buildResultResponse(id, true, "pong", null, null, System.currentTimeMillis() - startedAt)
                        )
                        "status" -> {
                            val st = if (nativeAvailable) {
                                try {
                                    nativeStatus()
                                } catch (t: Throwable) {
                                    "{\"ok\":false,\"error\":\"status failed: " + t.javaClass.simpleName + "\"}"
                                }
                            } else {
                                "{\"ok\":false,\"error\":\"native unavailable\"}"
                            }
                            // Tra nguyen van statusJson cua native ve host (host
                            // parse + ghi controller.log); guest chi ghi 1 dong
                            // ngan khi status doi, khong spam moi lan hoi.
                            if (nativeAvailable) recordNativeStatusLine(st, "status-op")
                            writeLine(
                                writer,
                                GuestAutoProtocol.buildResultResponse(id, true, st, null, null, System.currentTimeMillis() - startedAt)
                            )
                        }
                        "rx" -> {
                            // Op `rx` (2026-12-09): host hoi counter goi RX
                            // cho 1 (dest,cmd) BAT KY — chi doc counter
                            // native, khong chay Lua, khong gui lenh game.
                            // Tra JSON {"ok","found","count","msAgo",
                            // "hasJson"} trong `result` (xem
                            // GuestAutoProtocol.parseRxStatus). Tong quat
                            // theo moi (dest,cmd) tu GuestSocketTransport:
                            // native dem theo key "dest:cmd" (rx_capture.h)
                            // nen khong con cung (102,1) nhu truoc.
                            val dest = req.optInt("dest", -1)
                            val cmd = req.optInt("cmd", -1)
                            val rxJson = rxStatusJson(dest, cmd)
                            writeLine(
                                writer,
                                GuestAutoProtocol.buildResultResponse(id, true, rxJson, null, null, System.currentTimeMillis() - startedAt)
                            )
                        }
                        "rxpacket" -> {
                            // Op `rxpacket` (2026-12-09, kind `exec_rx`):
                            // host lay JSON goi RX (dest,cmd) da luu gan
                            // nhat o native — tra chuoi JSON goi trong
                            // `result` (rong khi chua thay goi nao). Chi
                            // doc kho RX, khong xoa (tinh "moi" do app
                            // xac dinh bang baseline counter).
                            val dest = req.optInt("dest", -1)
                            val cmd = req.optInt("cmd", -1)
                            val pktJson = rxPacketJson(dest, cmd)
                            writeLine(
                                writer,
                                GuestAutoProtocol.buildResultResponse(id, true, pktJson, null, null, System.currentTimeMillis() - startedAt)
                            )
                        }
                        "exec" -> {
                            val lua = if (req.has("lua") && !req.isNull("lua")) req.optString("lua") else ""
                            val timeoutMs = req.optInt("timeoutMs", GuestAutoProtocol.DEFAULT_TIMEOUT_MS)
                            if (lua.isEmpty()) {
                                writeLine(writer, GuestAutoProtocol.buildErrorResponse(id, "bad_request", "empty lua"))
                                continue
                            }
                            if (!nativeAvailable) {
                                writeLine(writer, GuestAutoProtocol.buildErrorResponse(id, "native", "native agent not loaded (libblackbox)"))
                                continue
                            }
                            // nativeExecLua tra ve chuoi JSON ket qua (da co id/ok/result/ms
                            // hoac ok=false + stage/error); gui thang ve host.
                            val resJson = try {
                                nativeExecLua(lua, timeoutMs)
                            } catch (t: Throwable) {
                                GuestAutoProtocol.buildErrorResponse(id, "jni", t.javaClass.simpleName)
                            }
                            val parsed = GuestAutoProtocol.parseExecResult(GuestAutoProtocol.parseLine(resJson))
                            if (parsed != null && parsed.id == id) {
                                writeLine(writer, resJson)
                            } else {
                                // Native tra ve dang khac ky vong: boc lai giu dung id.
                                val ok = parsed?.ok ?: false
                                writeLine(
                                    writer,
                                    GuestAutoProtocol.buildResultResponse(
                                        id, ok, parsed?.result, parsed?.stage,
                                        parsed?.error ?: resJson, parsed?.ms ?: 0L
                                    )
                                )
                            }
                        }
                        else -> writeLine(writer, GuestAutoProtocol.buildErrorResponse(id, "bad_op", "unknown op: $op"))
                    }
                }
            } catch (t: Throwable) {
                // Client dong socket / loi doc: khong crash agent, chi log.
                LaunchDiagnostics.record("GuestAutoAgent client ended region=$region: " + t.javaClass.simpleName)
            }
        }
    }

    private fun writeLine(writer: BufferedWriter, line: String) {
        writer.write(line)
        writer.write("\n")
        writer.flush()
    }

    /**
     * JSON op `rx` cho 1 (dest,cmd) BAT KY — goi thang JNI nativeRx
     * (rxQuery native tong quat theo key "dest:cmd" tu dau, xem
     * rx_capture.h). Truoc GuestSocketTransport, ham nay cung (102,1)
     * va doc rxCount102_1/rxLastMsAgo102_1 tu statusJson — da bo: moi
     * dest/cmd deu di 1 duong nativeRx. Native chua san sang / dest/cmd
     * am / parse loi -> ok=false, count=0 (caller coi nhu khong co tin
     * hieu RX, khong throw).
     */
    private fun rxStatusJson(dest: Int, cmd: Int): String {
        val o = JSONObject()
        o.put("found", false)
        o.put("count", 0)
        o.put("msAgo", -1L)
        o.put("hasJson", false)
        if (dest < 0 || cmd < 0) {
            o.put("ok", false)
            return o.toString()
        }
        if (!nativeAvailable) {
            o.put("ok", false)
            return o.toString()
        }
        return try {
            val rxJson = nativeRx(dest, cmd)
            val parsed = GuestAutoProtocol.parseLine(rxJson)
            if (parsed != null && parsed.optBoolean("ok", false)) {
                parsed.toString()
            } else {
                o.put("ok", false)
                o.toString()
            }
        } catch (t: Throwable) {
            o.put("ok", false)
            o.toString()
        }
    }

    /**
     * JSON goi RX (dest,cmd) da luu gan nhat o native (op `rxpacket`,
     * kind `exec_rx`): chuoi JSON goi, rong neu chua thay goi nao / dest/
     * cmd am / native chua san sang / JNI loi. Chi doc, khong xoa.
     */
    private fun rxPacketJson(dest: Int, cmd: Int): String {
        if (dest < 0 || cmd < 0 || !nativeAvailable) return ""
        return try {
            nativeRxPacket(dest, cmd)
        } catch (t: Throwable) {
            ""
        }
    }

    /** Giong VirtualDisplayTouchBridge: chap nhan host UID hoac chinh UID process. */
    private fun isAuthorizedPeer(socket: LocalSocket): Boolean {
        val peerUid = peerUidOf(socket)
        if (peerUid < 0) return false
        val hostUid = try {
            if (BlackBoxCore.get() != null) BlackBoxCore.getHostUid() else -1
        } catch (t: Throwable) {
            -1
        }
        val myUid = Process.myUid()
        return peerUid == hostUid || peerUid == myUid
    }

    private fun peerUidOf(socket: LocalSocket): Int {
        return try {
            val creds = socket.peerCredentials
            creds?.uid ?: -1
        } catch (t: Throwable) {
            -1
        }
    }

    /** Bao cho host biet socket + token (de host noi lai khi pid doi). */
    private fun broadcastTarget(region: Int, procSocket: String, fallbackContext: Context) {
        try {
            val broadcast = Intent(ACTION_AUTO_TARGET_CHANGED)
            broadcast.setPackage(BlackBoxCore.getHostPkg())
            broadcast.putExtra(EXTRA_REGION, region)
            broadcast.putExtra(EXTRA_SOCKET_NAME, procSocket)
            broadcast.putExtra(EXTRA_TOKEN, token)
            val hostCtx = try {
                BlackBoxCore.getContext()
            } catch (t: Throwable) {
                null
            }
            val senderCtx = hostCtx ?: fallbackContext
            senderCtx.sendBroadcast(broadcast)
        } catch (t: Throwable) {
            LaunchDiagnostics.record("GuestAutoAgent broadcastTarget failed: " + t.javaClass.simpleName)
        }
    }

    /** De test / log: trang thai hien tai dang JSON. */
    fun statusJson(): String {
        val o = JSONObject()
        o.put("region", regionId)
        o.put("pid", Process.myPid())
        o.put("native", nativeAvailable)
        o.put("nativeInit", nativeInitOk)
        o.put("socket", if (regionId > 0) GuestAutoProtocol.processSocketName(regionId, Process.myPid()) else "")
        return o.toString()
    }
}
