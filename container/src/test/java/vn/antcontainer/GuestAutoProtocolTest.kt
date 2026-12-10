package vn.antcontainer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit test JVM cho GuestAutoProtocol (khong can Android runtime).
 * Chay: ./gradlew :container:testDebugUnitTest --tests "vn.antcontainer.GuestAutoProtocolTest"
 */
class GuestAutoProtocolTest {

    @Test
    fun socketNames() {
        assertEquals("ant_auto_v1_1", GuestAutoProtocol.socketName(1))
        assertEquals("ant_auto_v1_2_p1234", GuestAutoProtocol.processSocketName(2, 1234))
        assertTrue(GuestAutoProtocol.isValidSocketName(1, "ant_auto_v1_1"))
        assertTrue(GuestAutoProtocol.isValidSocketName(1, "ant_auto_v1_1_p9876"))
        assertFalse(GuestAutoProtocol.isValidSocketName(1, "ant_auto_v1_2"))
        assertFalse(GuestAutoProtocol.isValidSocketName(1, "ant_auto_v1_1_p0"))
        assertFalse(GuestAutoProtocol.isValidSocketName(1, "ant_auto_v1_1_p12x"))
        assertFalse(GuestAutoProtocol.isValidSocketName(1, null))
        assertFalse(GuestAutoProtocol.isValidSocketName(1, ""))
        assertEquals(9876, GuestAutoProtocol.pidFromSocketName("ant_auto_v1_1_p9876"))
        assertEquals(-1, GuestAutoProtocol.pidFromSocketName("ant_auto_v1_1"))
        assertEquals(-1, GuestAutoProtocol.pidFromSocketName(null))
    }

    @Test
    fun execRequestRoundTrip() {
        val lua = "ActiverewardSend.RequireQuery(); return 'SENT 102,1'"
        val line = GuestAutoProtocol.buildExecRequest(12, "tok-abc", lua, 30_000)
        val parsed = GuestAutoProtocol.parseLine(line)
        assertNotNull(parsed)
        parsed!!
        assertEquals(1, parsed.getInt("v"))
        assertEquals(12, parsed.getInt("id"))
        assertEquals("exec", parsed.getString("op"))
        assertEquals("tok-abc", parsed.getString("token"))
        assertEquals(lua, parsed.getString("lua"))
        assertEquals(30_000, parsed.getInt("timeoutMs"))
    }

    @Test
    fun resultResponseRoundTrip() {
        val line = GuestAutoProtocol.buildResultResponse(12, true, "SENT 102,1", null, null, 42L)
        val res = GuestAutoProtocol.parseExecResult(GuestAutoProtocol.parseLine(line))
        assertNotNull(res)
        res!!
        assertEquals(12, res.id)
        assertTrue(res.ok)
        assertEquals("SENT 102,1", res.result)
        assertEquals(42L, res.ms)
        assertNull(res.error)
    }

    @Test
    fun errorResponseRoundTrip() {
        val line = GuestAutoProtocol.buildErrorResponse(7, "timeout", "no lua_pcall yet")
        val res = GuestAutoProtocol.parseExecResult(GuestAutoProtocol.parseLine(line))
        assertNotNull(res)
        res!!
        assertEquals(7, res.id)
        assertFalse(res.ok)
        assertEquals("timeout", res.stage)
        assertEquals("no lua_pcall yet", res.error)
    }

    @Test
    fun parseLineRejectsGarbage() {
        assertNull(GuestAutoProtocol.parseLine(null))
        assertNull(GuestAutoProtocol.parseLine(""))
        assertNull(GuestAutoProtocol.parseLine("not json"))
        assertNull(GuestAutoProtocol.parseLine("[1,2,3]")) // array, khong phai object? JSONObject("[1,2]") nem -> null
        assertNull(GuestAutoProtocol.parseExecResult(JSONObject("{\"ok\":true}"))) // thieu id
        assertNull(GuestAutoProtocol.parseExecResult(JSONObject("{\"id\":1}"))) // thieu ok
    }

    @Test
    fun tokenValidation() {
        assertTrue(GuestAutoProtocol.isTokenValid("abc", "abc"))
        assertFalse(GuestAutoProtocol.isTokenValid("abc", "xyz"))
        assertFalse(GuestAutoProtocol.isTokenValid("abc", null))
        assertFalse(GuestAutoProtocol.isTokenValid(null, "abc"))
        assertFalse(GuestAutoProtocol.isTokenValid("", ""))
    }

    @Test
    fun pingAndStatusRequests() {
        val ping = GuestAutoProtocol.parseLine(GuestAutoProtocol.buildPingRequest(3, "t"))!!
        assertEquals("ping", ping.getString("op"))
        assertEquals(3, ping.getInt("id"))
        val st = GuestAutoProtocol.parseLine(GuestAutoProtocol.buildStatusRequest(4, "t"))!!
        assertEquals("status", st.getString("op"))
    }

    @Test
    fun nativeStatusParseFullNewFields() {
        val json = JSONObject(
            "{\"ok\":true,\"hooked\":true,\"hookMode\":\"plt\",\"libslua\":true," +
                "\"libsluaAddr\":\"0x7f123456\",\"libil2cppFound\":true,\"libunityFound\":true," +
                "\"exports\":5,\"exportsMissing\":[\"lua_pcall\"],\"hookAttempts\":2," +
                "\"lastHookErrno\":0,\"lastHookErrmsg\":\"\",\"hookAttemptsByTarget\":{\"lua_pcall\":2}," +
                "\"shadowhookInitRc\":0,\"pcalls\":12,\"mainTid\":21946,\"queued\":0,\"busy\":false}"
        )
        val st = GuestAutoProtocol.parseNativeStatus(json)
        assertNotNull(st)
        st!!
        assertTrue(st.hooked)
        assertEquals("plt", st.hookMode)
        assertTrue(st.libslua)
        assertEquals("0x7f123456", st.libsluaAddr)
        assertEquals(true, st.libil2cppFound)
        assertEquals(true, st.libunityFound)
        assertEquals(5, st.exports)
        assertEquals(listOf("lua_pcall"), st.exportsMissing)
        assertEquals(2, st.hookAttempts)
        assertEquals(0, st.lastHookErrno)
        assertEquals(mapOf("lua_pcall" to 2), st.hookAttemptsByTarget)
        assertEquals(0, st.shadowhookInitRc)
        assertEquals(12L, st.pcalls)
        assertEquals(21946L, st.mainTid)
        assertTrue(st.isLuaRunning)
        assertFalse(st.isHookedButIdle)
        val line = GuestAutoProtocol.formatStatusLine(1, st)
        assertTrue(line.contains("libslua=true"))
        assertTrue(line.contains("exports=5/6"))
        assertTrue(line.contains("thiếu=[lua_pcall]"))
        assertTrue(line.contains("hookMode=plt"))
        assertTrue(line.contains("pcalls=12"))
        assertTrue(line.contains("mainTid=21946"))
        assertEquals(
            "libslua=true exports=5/6 hookMode=plt pcalls=12 mainTid=21946",
            GuestAutoProtocol.formatStatusShort(st)
        )
    }

    @Test
    fun nativeStatusParseOldFieldsOnly() {
        // Native cu (truoc khi them field moi): khong co field moi nao — van parse duoc.
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                    "\"exports\":0,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
            )
        )
        assertNotNull(st)
        st!!
        assertFalse(st.hooked)
        assertEquals("none", st.hookMode)
        assertNull(st.libsluaAddr)
        assertNull(st.libil2cppFound)
        assertNull(st.libunityFound)
        assertTrue(st.exportsMissing.isEmpty())
        assertEquals(0, st.hookAttempts)
        assertNull(st.shadowhookInitRc)
        // Chan doan maps/dlopen (them 2026-12-09): JSON cu khong co -> mac dinh an toan.
        assertEquals(-1L, st.lastAttemptMsAgo)
        assertTrue(st.loadedLuaLibs.isEmpty())
        assertNull(st.loadedIl2cpp)
        assertNull(st.loadedUnity)
        assertEquals(-1, st.loadedSoCount)
        assertTrue(st.mapsSample.isEmpty())
        assertTrue(st.dlopenProbe.isEmpty())
        assertNull(st.retryAlive)
        assertEquals(-1L, st.lastRetryCheckMsAgo)
        assertNull(st.mapsOk)
        assertNull(st.mapsError)
        assertFalse(st.isLuaRunning)
        assertFalse(st.isHookedButIdle) // hooked=false -> khong phai idle
        assertEquals(
            "libslua=false exports=0/6 hookMode=none pcalls=0 mainTid=0",
            GuestAutoProtocol.formatStatusShort(st)
        )
    }

    @Test
    fun nativeStatusParseMapsDiagFields() {
        // Tinh huong live 2026-12-09: da vao thanh nhung libslua=false,
        // hookAttempts=0 — maps/dlopen moi la chan doan quyet dinh.
        val json = JSONObject(
            "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                "\"libsluaAddr\":null,\"libil2cppFound\":false,\"libunityFound\":false," +
                "\"exports\":0,\"exportsMissing\":[],\"hookAttempts\":0," +
                "\"lastHookErrno\":0,\"lastHookErrmsg\":\"\"," +
                "\"hookAttemptsByTarget\":{\"plt-il2cpp\":\"not-tried\",\"plt-unity\":\"not-tried\",\"plt-libslua\":\"not-tried\",\"addr\":\"not-tried\"}," +
                "\"shadowhookInitRc\":-1,\"lastAttemptMsAgo\":-1," +
                "\"loadedLuaLibs\":[\"/data/app/com.global.antgame/lib/arm64/libslua.so\"]," +
                "\"loadedIl2cpp\":true,\"loadedUnity\":true,\"loadedSoCount\":87," +
                "\"mapsSample\":[\"7f123456-7f234567 r-xp 00000000 fd:00 123 /data/app/com.global.antgame/lib/arm64/libslua.so\"]," +
                "\"dlopenProbe\":{\"libslua.so\":false,\"liblua.so\":false,\"libtolua.so\":false,\"libslua5.1.so\":false,\"libil2cpp.so\":true,\"libunity.so\":true}," +
                "\"retryAlive\":true,\"lastRetryCheckMsAgo\":120,\"mapsOk\":true," +
                "\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
        )
        val st = GuestAutoProtocol.parseNativeStatus(json)
        assertNotNull(st)
        st!!
        assertFalse(st.hooked)
        assertEquals(-1, st.shadowhookInitRc)
        assertEquals(-1L, st.lastAttemptMsAgo)
        assertEquals(listOf("/data/app/com.global.antgame/lib/arm64/libslua.so"), st.loadedLuaLibs)
        assertEquals(true, st.loadedIl2cpp)
        assertEquals(true, st.loadedUnity)
        assertEquals(87, st.loadedSoCount)
        assertEquals(1, st.mapsSample.size)
        assertEquals(
            mapOf(
                "libslua.so" to false, "liblua.so" to false, "libtolua.so" to false,
                "libslua5.1.so" to false, "libil2cpp.so" to true, "libunity.so" to true
            ),
            st.dlopenProbe
        )
        assertEquals(true, st.retryAlive)
        assertEquals(120L, st.lastRetryCheckMsAgo)
        assertEquals(true, st.mapsOk)
        assertNull(st.mapsError)
        val line = GuestAutoProtocol.formatStatusLine(1, st)
        assertTrue(line.contains("loadedLuaLibs=[/data/app/com.global.antgame/lib/arm64/libslua.so]"))
        assertTrue(line.contains("loadedIl2cpp=true"))
        assertTrue(line.contains("loadedUnity=true"))
        assertTrue(line.contains("loadedSoCount=87"))
        // Thu tu key trong JSONObject.keys() khong dam bao (HashMap) nen
        // chi kiem tra tung cap key=value, khong khop chuoi join nguyen ven.
        assertTrue(line.contains("dlopenProbe={"))
        for ((k, v) in st.dlopenProbe) {
            assertTrue(line.contains("$k=$v"))
        }
        assertTrue(line.contains("retryAlive=true"))
        assertTrue(line.contains("lastRetryCheckMsAgo=120"))
        assertTrue(line.contains("mapsSample=[7f123456-7f234567 r-xp 00000000 fd:00 123 /data/app/com.global.antgame/lib/arm64/libslua.so]"))
        val short = GuestAutoProtocol.formatStatusShort(st)
        assertTrue(short.startsWith("libslua=false exports=0/6 hookMode=none pcalls=0 mainTid=0"))
        assertTrue(short.contains("luaLibs=[/data/app/com.global.antgame/lib/arm64/libslua.so]"))
        assertTrue(short.contains("probe={"))
        for ((k, v) in st.dlopenProbe) {
            assertTrue(short.contains("$k=$v"))
        }
        assertTrue(short.contains("retryAlive=true"))
    }

    @Test
    fun nativeStatusShortNoLuaLibsScannedEmpty() {
        // Da quet maps ma khong thay lib Lua nao: luaLibs=[] phai hien
        // (khac JSON cu khong co field — do la chan doan "Unity chua load Lua").
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                    "\"exports\":0,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false," +
                    "\"loadedLuaLibs\":[],\"loadedIl2cpp\":true,\"loadedUnity\":true," +
                    "\"loadedSoCount\":42,\"mapsSample\":[],\"dlopenProbe\":{\"libslua.so\":false}," +
                    "\"retryAlive\":true,\"lastRetryCheckMsAgo\":500,\"mapsOk\":true," +
                    "\"lastAttemptMsAgo\":-1}"
            )
        )
        assertNotNull(st)
        st!!
        assertEquals(true, st.mapsOk)
        assertTrue(st.loadedLuaLibs.isEmpty())
        val short = GuestAutoProtocol.formatStatusShort(st)
        assertTrue(short.contains("luaLibs=[]"))
        assertTrue(short.contains("probe={libslua.so=false}"))
        assertTrue(short.contains("retryAlive=true"))
        val line = GuestAutoProtocol.formatStatusLine(2, st)
        assertTrue(line.contains("loadedLuaLibs=[]"))
        assertTrue(line.contains("loadedSoCount=42"))
    }

    @Test
    fun nativeStatusShortHookedHidesProbe() {
        // Hook da cai: Toast ngan khong keo theo probe/retryAlive (khong can
        // chan doan nua), nhung van hien luaLibs neu maps co.
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":true,\"hookMode\":\"plt-il2cpp\",\"libslua\":true," +
                    "\"exports\":6,\"pcalls\":12,\"mainTid\":21946,\"queued\":0,\"busy\":false," +
                    "\"loadedLuaLibs\":[\"/data/app/com.global.antgame/lib/arm64/libslua.so\"]," +
                    "\"dlopenProbe\":{\"libslua.so\":true},\"retryAlive\":false,\"mapsOk\":true}"
            )
        )
        assertNotNull(st)
        st!!
        assertEquals(
            "libslua=true exports=6/6 hookMode=plt-il2cpp pcalls=12 mainTid=21946" +
                " luaLibs=[/data/app/com.global.antgame/lib/arm64/libslua.so]",
            GuestAutoProtocol.formatStatusShort(st)
        )
    }

    @Test
    fun nativeStatusParseResolveMapsElfFields() {
        // Live 2026-12-09 09:12: maps THAY libslua.so (298 .so, retry con
        // song) nhung dlopen(RTLD_NOLOAD) false ca 6 ten -> linker namespace
        // isolation. Native moi resolve export bang maps+ELF: luaPcallAddr != 0.
        val json = JSONObject(
            "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                "\"libil2cppFound\":false,\"libunityFound\":false," +
                "\"exports\":0,\"exportsMissing\":[\"lua_pcall\",\"lua_gettop\",\"lua_settop\",\"lua_type\",\"luaL_loadstring\",\"lua_tolstring\"]," +
                "\"hookAttempts\":0,\"shadowhookInitRc\":-1," +
                "\"loadedLuaLibs\":[\"/data/app/~~XFVXBWYjbc9g5QFEVAclQA==/com.global.antgame-01x-fXbpuBl97s7d8nQeVQ==/lib/arm64/libslua.so\"]," +
                "\"loadedIl2cpp\":true,\"loadedUnity\":true,\"loadedSoCount\":298," +
                "\"dlopenProbe\":{\"libslua.so\":false,\"liblua.so\":false,\"libtolua.so\":false,\"libslua5.1.so\":false,\"libil2cpp.so\":false,\"libunity.so\":false}," +
                "\"retryAlive\":true,\"lastRetryCheckMsAgo\":34,\"mapsOk\":true," +
                "\"luaPcallAddr\":\"0x7f8a1b2c3d\",\"libsluaBase\":\"0x7f89a00000\",\"resolveMethod\":\"maps-elf\",\"elfSymbolsFound\":6," +
                "\"namespaceProbe\":\"isolated\"," +
                "\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
        )
        val st = GuestAutoProtocol.parseNativeStatus(json)
        assertNotNull(st)
        st!!
        assertEquals("0x7f8a1b2c3d", st.luaPcallAddr)
        assertEquals("0x7f89a00000", st.libsluaBase)
        assertEquals("maps-elf", st.resolveMethod)
        assertEquals(6, st.elfSymbolsFound)
        assertEquals("isolated", st.namespaceProbe)
        val line = GuestAutoProtocol.formatStatusLine(1, st)
        assertTrue(line.contains("resolveMethod=maps-elf"))
        assertTrue(line.contains("luaPcallAddr=0x7f8a1b2c3d"))
        assertTrue(line.contains("libsluaBase=0x7f89a00000"))
        assertTrue(line.contains("elfSymbols=6/6"))
        assertTrue(line.contains("namespaceProbe=isolated"))
        val short = GuestAutoProtocol.formatStatusShort(st)
        assertTrue(short.startsWith("libslua=false exports=0/6 hookMode=none pcalls=0 mainTid=0"))
        assertTrue(short.contains("resolve=maps-elf"))
        assertTrue(short.contains("pcallAddr=0x7f8a1b2c3d"))
    }

    @Test
    fun nativeStatusParseOldJsonResolveDefaults() {
        // JSON cu (truoc resolve maps-elf): khong co 5 field moi -> mac dinh
        // an toan, dong log/short khong doi.
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                    "\"exports\":0,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
            )
        )
        assertNotNull(st)
        st!!
        assertEquals("0", st.luaPcallAddr)
        assertEquals("0", st.libsluaBase)
        assertEquals("none", st.resolveMethod)
        assertEquals(0, st.elfSymbolsFound)
        assertEquals("", st.namespaceProbe)
        val line = GuestAutoProtocol.formatStatusLine(1, st)
        assertFalse(line.contains("resolveMethod="))
        assertFalse(line.contains("luaPcallAddr="))
        assertFalse(line.contains("elfSymbols="))
        assertEquals(
            "libslua=false exports=0/6 hookMode=none pcalls=0 mainTid=0",
            GuestAutoProtocol.formatStatusShort(st)
        )
    }

    @Test
    fun nativeStatusShortHookedHidesResolve() {
        // Hook da cai (qua dia chi maps-elf): Toast ngan an resolve/pcallAddr
        // (nhu probe/retryAlive), giu luaLibs neu maps co; dong log day du
        // van co thong tin resolve.
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":true,\"hookMode\":\"addr\",\"libslua\":true," +
                    "\"exports\":6,\"pcalls\":12,\"mainTid\":21946,\"queued\":0,\"busy\":false," +
                    "\"loadedLuaLibs\":[\"/data/app/com.global.antgame/lib/arm64/libslua.so\"]," +
                    "\"dlopenProbe\":{\"libslua.so\":false},\"retryAlive\":false,\"mapsOk\":true," +
                    "\"luaPcallAddr\":\"0x7f8a1b2c3d\",\"libsluaBase\":\"0x7f89a00000\",\"resolveMethod\":\"maps-elf\",\"elfSymbolsFound\":6}"
            )
        )
        assertNotNull(st)
        st!!
        val short = GuestAutoProtocol.formatStatusShort(st)
        assertFalse(short.contains("resolve="))
        assertFalse(short.contains("pcallAddr="))
        assertEquals(
            "libslua=true exports=6/6 hookMode=addr pcalls=12 mainTid=21946" +
                " luaLibs=[/data/app/com.global.antgame/lib/arm64/libslua.so]",
            short
        )
        val line = GuestAutoProtocol.formatStatusLine(1, st)
        assertTrue(line.contains("resolveMethod=maps-elf"))
        assertTrue(line.contains("luaPcallAddr=0x7f8a1b2c3d"))
        assertTrue(line.contains("elfSymbols=6/6"))
    }

    @Test
    fun nativeStatusHookedButIdle() {
        // Live failure 2026-12-09: hooked nhung pcalls=0 mainTid=0 (game o man hinh login).
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":true,\"hookMode\":\"plt\",\"libslua\":true," +
                    "\"exports\":6,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
            )
        )
        assertNotNull(st)
        st!!
        assertTrue(st.isHookedButIdle)
        assertFalse(st.isLuaRunning)
    }

    @Test
    fun nativeStatusParseRejectsGarbage() {
        assertNull(GuestAutoProtocol.parseNativeStatus(null))
        assertNull(GuestAutoProtocol.parseNativeStatus(GuestAutoProtocol.parseLine("not json")))
    }

    // --- Readback poll (2026-12-09, thay sleep co dinh 2s) -----------------
    @Test
    fun readbackPollConfigDefaults() {
        // Khong co field nao: poll 100ms, maxWait 1500ms (hang so mac dinh).
        val cfg = GuestAutoProtocol.resolveReadbackPollConfig(JSONObject("{}"))
        assertEquals(100L, cfg.pollMs)
        assertEquals(1500L, cfg.maxWaitMs)
        assertEquals(GuestAutoProtocol.DAILY_READBACK_POLL_MS, cfg.pollMs)
        assertEquals(GuestAutoProtocol.DAILY_READBACK_MAX_WAIT_MS, cfg.maxWaitMs)
    }

    @Test
    fun readbackPollConfigNewFields() {
        // snippets.json hien tai: readbackPollMs 100 + readbackMaxWaitMs 1500.
        val cfg = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackWaitMs\":2000,\"readbackPollMs\":100,\"readbackMaxWaitMs\":1500}")
        )
        assertEquals(100L, cfg.pollMs)
        assertEquals(1500L, cfg.maxWaitMs)
    }

    @Test
    fun readbackPollConfigFallbackReadbackWaitMs() {
        // File cu chi co readbackWaitMs (khong co field moi): maxWait lay
        // readbackWaitMs lam fallback; poll lay hang so mac dinh.
        val cfg = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackWaitMs\":2000}")
        )
        assertEquals(100L, cfg.pollMs)
        assertEquals(2000L, cfg.maxWaitMs)
        // readbackMaxWaitMs uu tien hon readbackWaitMs khi ca 2 deu co.
        val cfg2 = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackWaitMs\":2000,\"readbackMaxWaitMs\":1200}")
        )
        assertEquals(1200L, cfg2.maxWaitMs)
    }

    @Test
    fun readbackPollConfigClamps() {
        // pollMs < 50 -> 50; maxWait < 500 -> 500; maxWait > 5000 -> 5000.
        val low = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackPollMs\":10,\"readbackMaxWaitMs\":100}")
        )
        assertEquals(50L, low.pollMs)
        assertEquals(500L, low.maxWaitMs)
        val high = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackPollMs\":250,\"readbackMaxWaitMs\":99999}")
        )
        assertEquals(250L, high.pollMs)
        assertEquals(5000L, high.maxWaitMs)
        // Fallback readbackWaitMs cung bi clamp (vd file cu ghi 200 -> 500).
        val fb = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackWaitMs\":200}")
        )
        assertEquals(500L, fb.maxWaitMs)
        val fbHigh = GuestAutoProtocol.resolveReadbackPollConfig(
            JSONObject("{\"readbackWaitMs\":30000}")
        )
        assertEquals(5000L, fbHigh.maxWaitMs)
    }

    @Test
    fun readbackChangedAndPollShouldStop() {
        val base = "score=0\ntotalScore=2900\ncastleLevel=27\ntasks=34"
        val same = "score=0\ntotalScore=2900\ncastleLevel=27\ntasks=34"
        val changed = "score=5\ntotalScore=2905\ncastleLevel=27\ntasks=34"
        // Giong baseline -> chua doi, poll tiep.
        assertFalse(GuestAutoProtocol.readbackChanged(base, same))
        assertFalse(GuestAutoProtocol.readbackPollShouldStop(base, same))
        // Doi bat ky field nao -> dung poll ngay.
        assertTrue(GuestAutoProtocol.readbackChanged(base, changed))
        assertTrue(GuestAutoProtocol.readbackPollShouldStop(base, changed))
        // Baseline null (doc baseline loi): khong so sanh duoc; poll dung
        // o lan dau co ket qua thay vi cho het maxWait.
        assertFalse(GuestAutoProtocol.readbackChanged(null, same))
        assertTrue(GuestAutoProtocol.readbackPollShouldStop(null, same))
        // Poll loi (current null): khong dung, thu lai lan sau.
        assertFalse(GuestAutoProtocol.readbackChanged(base, null))
        assertFalse(GuestAutoProtocol.readbackPollShouldStop(base, null))
        assertFalse(GuestAutoProtocol.readbackPollShouldStop(null, null))
    }

    @Test
    fun summarizeDailyReadbackUnchanged() {
        // Live 10 lan (102,1) deu totalScore=2900 tasks=34: 2 lan readback
        // lien tiep giong nhau tung ky tu -> tom tat giong nhau, poll het
        // maxWait roi dung ket qua cuoi (van dung). Fixture rut gon 2 task.
        val rb = "score=0\ntotalScore=2900\ncastleLevel=27\nendTime=1797000000\n" +
            "unionEndTime=1797000000\nboxes=1,2\ntasks=2\nTASK\t3\t2\t{}\nTASK\t4\t3\t{}"
        val s1 = GuestAutoProtocol.summarizeDailyReadback(rb)
        val s2 = GuestAutoProtocol.summarizeDailyReadback(rb)
        assertEquals("score=0 totalScore=2900 castleLv=27 tasks=2", s1)
        assertEquals(s1, s2)
        // Readback doi (nhan them diem) -> tom tat doi theo.
        val rb2 = rb.replace("score=0", "score=5").replace("totalScore=2900", "totalScore=2905")
        assertEquals("score=5 totalScore=2905 castleLv=27 tasks=2",
            GuestAutoProtocol.summarizeDailyReadback(rb2))
        // Readback la (khong co field nao): tra dong tom tat loi, khong nem.
        assertTrue(GuestAutoProtocol.summarizeDailyReadback("ERR_NO_DTO").startsWith("readback lạ: "))
        assertTrue(GuestAutoProtocol.summarizeDailyReadback("").startsWith("readback lạ: "))
    }

    // --- Op `rx` / poll RX (2026-12-09) ------------------------------------
    @Test
    fun rxRequestRoundTrip() {
        val line = GuestAutoProtocol.buildRxRequest(9, "tok-abc", 102, 1)
        val parsed = GuestAutoProtocol.parseLine(line)
        assertNotNull(parsed)
        parsed!!
        assertEquals(1, parsed.getInt("v"))
        assertEquals(9, parsed.getInt("id"))
        assertEquals("rx", parsed.getString("op"))
        assertEquals("tok-abc", parsed.getString("token"))
        assertEquals(102, parsed.getInt("dest"))
        assertEquals(1, parsed.getInt("cmd"))
        assertEquals(50L, GuestAutoProtocol.RX_POLL_MS)
        assertEquals(2_000, GuestAutoProtocol.RX_TIMEOUT_MS)
    }

    @Test
    fun rxStatusParseFull() {
        // Hop dong op rx day du: {"ok":true,"found":true,"count":7,"msAgo":120,"hasJson":true}
        val st = GuestAutoProtocol.parseRxStatus(
            JSONObject("{\"ok\":true,\"found\":true,\"count\":7,\"msAgo\":120,\"hasJson\":true}")
        )
        assertNotNull(st)
        st!!
        assertTrue(st.ok)
        assertTrue(st.found)
        assertEquals(7, st.count)
        assertEquals(120L, st.msAgo)
        assertTrue(st.hasJson)
    }

    @Test
    fun rxStatusParseMissingFields() {
        // Thieu field -> mac dinh found=false / count=0 / msAgo=-1 / hasJson=false.
        val empty = GuestAutoProtocol.parseRxStatus(JSONObject("{}"))
        assertNotNull(empty)
        empty!!
        assertFalse(empty.ok)
        assertFalse(empty.found)
        assertEquals(0, empty.count)
        assertEquals(-1L, empty.msAgo)
        assertFalse(empty.hasJson)
        // Chi co ok + count: cac field con lai van mac dinh.
        val partial = GuestAutoProtocol.parseRxStatus(
            JSONObject("{\"ok\":true,\"count\":3}")
        )
        assertNotNull(partial)
        partial!!
        assertTrue(partial.ok)
        assertFalse(partial.found)
        assertEquals(3, partial.count)
        assertEquals(-1L, partial.msAgo)
        assertFalse(partial.hasJson)
    }

    @Test
    fun rxStatusParseGarbageDoesNotThrow() {
        assertNull(GuestAutoProtocol.parseRxStatus(null))
        assertNull(GuestAutoProtocol.parseRxStatus(GuestAutoProtocol.parseLine("not json")))
        assertNull(GuestAutoProtocol.parseRxStatus(GuestAutoProtocol.parseLine("[1,2,3]")))
        assertNull(GuestAutoProtocol.parseRxStatus(GuestAutoProtocol.parseLine("")))
        // JSON object rac kieu sai van parse khoan dung, khong nem.
        val weird = GuestAutoProtocol.parseRxStatus(JSONObject("{\"ok\":\"yes\",\"count\":\"x\",\"msAgo\":null}"))
        assertNotNull(weird)
        weird!!
        assertFalse(weird.ok)
        assertEquals(0, weird.count)
        assertEquals(-1L, weird.msAgo)
    }

    @Test
    fun nativeStatusParseRxFields() {
        // statusJson native moi: co rxCount102_1 / rxLastMsAgo102_1 / sockStats.
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":true,\"hookMode\":\"plt\",\"libslua\":true," +
                    "\"exports\":6,\"pcalls\":12,\"mainTid\":21946,\"queued\":0,\"busy\":false," +
                    "\"rxCount102_1\":7,\"rxLastMsAgo102_1\":120," +
                    "\"sockStats\":{\"recv\":100,\"recvfrom\":50,\"read\":20,\"recvmsg\":10," +
                    "\"magicHits\":7,\"pkts\":7,\"exInvalid\":0,\"exShort\":1}}"
            )
        )
        assertNotNull(st)
        st!!
        assertEquals(7, st.rxCount102_1)
        assertEquals(120L, st.rxLastMsAgo102_1)
        assertEquals(
            mapOf(
                "recv" to 100L, "recvfrom" to 50L, "read" to 20L, "recvmsg" to 10L,
                "magicHits" to 7L, "pkts" to 7L, "exInvalid" to 0L, "exShort" to 1L
            ),
            st.sockStats
        )
        val line = GuestAutoProtocol.formatStatusLine(1, st)
        assertTrue(line.contains("rx102_1=7"))
        assertTrue(line.contains("rxAgo=120ms"))
        assertTrue(line.contains("sockStats={"))
        for ((k, v) in st.sockStats) {
            assertTrue(line.contains("$k=$v"))
        }
        val short = GuestAutoProtocol.formatStatusShort(st)
        assertTrue(short.contains("rx102_1=7"))
        assertTrue(short.contains("rxAgo=120ms"))
    }

    @Test
    fun nativeStatusParseOldJsonRxDefaults() {
        // JSON cu (truoc op rx): khong co field rx nao -> mac dinh 0/-1/rong,
        // dong log/short khong doi (khong hien rx102_1 / sockStats).
        val st = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                    "\"exports\":0,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
            )
        )
        assertNotNull(st)
        st!!
        assertEquals(0, st.rxCount102_1)
        assertEquals(-1L, st.rxLastMsAgo102_1)
        assertTrue(st.sockStats.isEmpty())
        assertFalse(GuestAutoProtocol.formatStatusLine(1, st).contains("rx102_1="))
        assertFalse(GuestAutoProtocol.formatStatusLine(1, st).contains("sockStats="))
        assertEquals(
            "libslua=false exports=0/6 hookMode=none pcalls=0 mainTid=0",
            GuestAutoProtocol.formatStatusShort(st)
        )
    }

    @Test
    fun rxPollShouldStop() {
        // Baseline 5 -> count 6: goi RX (102,1) vua toi -> dung poll.
        assertTrue(
            GuestAutoProtocol.rxPollShouldStop(
                5, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 6, msAgo = 30L, hasJson = true)
            )
        )
        // Count khong doi -> khong dung (du lieu readback khong doi cung khong sao).
        assertFalse(
            GuestAutoProtocol.rxPollShouldStop(
                5, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 5, msAgo = 900L, hasJson = true)
            )
        )
        // Count giam (khong the xay ra binh thuong) -> khong dung.
        assertFalse(
            GuestAutoProtocol.rxPollShouldStop(
                5, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 4, msAgo = 10L, hasJson = true)
            )
        )
        // Baseline -1 (khong co tin hieu RX) -> khong dung RX, dung poll readback cu.
        assertFalse(
            GuestAutoProtocol.rxPollShouldStop(
                -1, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 100, msAgo = 5L, hasJson = true)
            )
        )
        // Poll rx loi/null -> khong dung, thu lai vong sau.
        assertFalse(GuestAutoProtocol.rxPollShouldStop(5, null))
        assertFalse(GuestAutoProtocol.rxPollShouldStop(-1, null))
        // msAgo khong tham gia quyet dinh: count tang thi dung du msAgo lon.
        assertTrue(
            GuestAutoProtocol.rxPollShouldStop(
                0, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 1, msAgo = 1400L, hasJson = false)
            )
        )
    }

    // --- Kenh antauto qua relay (2026-12-09) --------------------------------
    @Test
    fun parseDailySummaryFull() {
        // Readback mau live (102,1): score=0 totalScore=2925 castleLv=27 tasks=34 + 2 dong TASK.
        val rb = "score=0\ntotalScore=2925\ncastleLevel=27\nendTime=1797000000\n" +
            "unionEndTime=1797000000\nboxes=1,2\ntasks=34\nTASK\t3\t2\t{}\nTASK\t4\t3\t{}"
        val s = GuestAutoProtocol.parseDailySummary(rb)
        assertNotNull(s)
        s!!
        assertEquals(0, s.score)
        assertEquals(2925, s.totalScore)
        assertEquals(27, s.castleLv)
        assertEquals(2, s.tasks)
        // Readback la (khong co field nao): null — khop "readback lạ" cua nut bam.
        assertNull(GuestAutoProtocol.parseDailySummary("ERR_NO_DTO"))
        assertNull(GuestAutoProtocol.parseDailySummary(""))
    }

    @Test
    fun parseDailySummaryPartial() {
        // Thieu 1 dong (khong co castleLevel=): field do null, cac field khac van parse.
        val rb = "score=5\ntotalScore=2905\ntasks=34\nTASK\t3\t2\t{}"
        val s = GuestAutoProtocol.parseDailySummary(rb)
        assertNotNull(s)
        s!!
        assertEquals(5, s.score)
        assertEquals(2905, s.totalScore)
        assertNull(s.castleLv)
        assertEquals(1, s.tasks)
        // Khong co dong TASK\t nao: tasks=0 (nhung van co summary vi co score).
        val s2 = GuestAutoProtocol.parseDailySummary("score=0\ntotalScore=2925\ncastleLevel=27\n")
        assertNotNull(s2)
        s2!!
        assertEquals(0, s2.tasks)
        // Gia tri khong phai so: field do null, khong nem.
        val s3 = GuestAutoProtocol.parseDailySummary("score=abc\ntotalScore=2925\n")
        assertNotNull(s3)
        s3!!
        assertNull(s3.score)
        assertEquals(2925, s3.totalScore)
    }

    @Test
    fun parseAntAutoCommandValid() {
        val cmd = GuestAutoProtocol.parseAntAutoCommand(
            JSONObject("{\"id\":12,\"kind\":\"daily1021\",\"timeoutMs\":30000}")
        )
        assertNotNull(cmd)
        cmd!!
        assertEquals(12, cmd.id)
        assertEquals("daily1021", cmd.kind)
        assertEquals(30000, cmd.timeoutMs)
    }

    @Test
    fun parseAntAutoCommandDefaultsAndClamp() {
        // Thieu timeoutMs -> 30000.
        val d = GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1,\"kind\":\"daily1021\"}"))
        assertNotNull(d)
        assertEquals(30000, d!!.timeoutMs)
        // timeoutMs=1000 -> clamp 5000; 99999 -> clamp 30000; 15000 giu nguyen.
        assertEquals(
            5000,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"daily1021\",\"timeoutMs\":1000}")
            )!!.timeoutMs
        )
        assertEquals(
            30000,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"daily1021\",\"timeoutMs\":99999}")
            )!!.timeoutMs
        )
        assertEquals(
            15000,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"daily1021\",\"timeoutMs\":15000}")
            )!!.timeoutMs
        )
    }

    @Test
    fun parseAntAutoCommandInvalid() {
        assertNull(GuestAutoProtocol.parseAntAutoCommand(null))
        assertNull(GuestAutoProtocol.parseAntAutoCommand(JSONObject("{}")))
        assertNull(GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":0,\"kind\":\"daily1021\"}")))
        assertNull(GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":-1,\"kind\":\"daily1021\"}")))
        assertNull(GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":\"x\",\"kind\":\"daily1021\"}")))
        assertNull(GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1}")))
        assertNull(GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1,\"kind\":\"\"}")))
        // Kind khac van parse duoc (quyet dinh unknown_kind nam o tang relay, khong phai parser).
        val other = GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":3,\"kind\":\"shop\"}"))
        assertNotNull(other)
        assertEquals("shop", other!!.kind)
    }

    @Test
    fun buildAntAutoResultJsonOk() {
        val json = GuestAutoProtocol.buildAntAutoResultJson(
            12, true, GuestAutoProtocol.DailySummary(0, 2925, 27, 34),
            43, 1527, 1590, true, 306, null
        )
        assertEquals(12, json.getInt("id"))
        assertTrue(json.getBoolean("ok"))
        assertFalse(json.has("error"))
        val s = json.getJSONObject("summary")
        assertEquals(0, s.getInt("score"))
        assertEquals(2925, s.getInt("totalScore"))
        assertEquals(27, s.getInt("castleLv"))
        assertEquals(34, s.getInt("tasks"))
        assertEquals(43, json.getLong("send"))
        assertEquals(1527, json.getLong("readback"))
        assertEquals(1590, json.getLong("total"))
        assertTrue(json.getBoolean("rxFound"))
        assertEquals(306, json.getLong("rxWaitMs"))
        // Readback la (summary null) nhung ok=true: summary van la object voi field null + tasks=0.
        val weird = GuestAutoProtocol.buildAntAutoResultJson(
            13, true, null, 10, 1500, 1510, false, -1, null
        )
        assertTrue(weird.getBoolean("ok"))
        val ws = weird.getJSONObject("summary")
        assertTrue(ws.isNull("score"))
        assertTrue(ws.isNull("totalScore"))
        assertTrue(ws.isNull("castleLv"))
        assertEquals(0, ws.getInt("tasks"))
    }

    @Test
    fun buildAntAutoResultJsonError() {
        val json = GuestAutoProtocol.buildAntAutoResultJson(
            2, false, null, 0, 0, 0, false, -1, "busy"
        )
        assertEquals(2, json.getInt("id"))
        assertFalse(json.getBoolean("ok"))
        assertEquals("busy", json.getString("error"))
        assertTrue(json.isNull("summary"))
        assertEquals(0, json.getLong("send"))
        assertEquals(0, json.getLong("readback"))
        assertEquals(0, json.getLong("total"))
        assertFalse(json.getBoolean("rxFound"))
        assertEquals(-1, json.getLong("rxWaitMs"))
    }

    // --- Kind `lua` / `exec_rx` (GuestSocketTransport, 2026-12-09) --------
    @Test
    fun parseAntAutoCommandLuaFields() {
        // Kind lua day du field: lua + rxTimeoutMs (khong lien quan o kind lua nhung van parse).
        val lua = GuestAutoProtocol.parseAntAutoCommand(
            JSONObject("{\"id\":7,\"kind\":\"lua\",\"timeoutMs\":15000,\"lua\":\"return 1\",\"rxTimeoutMs\":8000}")
        )
        assertNotNull(lua)
        lua!!
        assertEquals(7, lua.id)
        assertEquals("lua", lua.kind)
        assertEquals(15000, lua.timeoutMs)
        assertEquals("return 1", lua.lua)
        assertNull(lua.rxDest)
        assertNull(lua.rxCmd)
        assertEquals(8000, lua.rxTimeoutMs)
        // Kind exec_rx day du: lua + rxDest + rxCmd + rxTimeoutMs.
        val rx = GuestAutoProtocol.parseAntAutoCommand(
            JSONObject("{\"id\":8,\"kind\":\"exec_rx\",\"lua\":\"return 'x'\",\"rxDest\":5,\"rxCmd\":1,\"rxTimeoutMs\":8000}")
        )
        assertNotNull(rx)
        rx!!
        assertEquals("exec_rx", rx.kind)
        assertEquals("return 'x'", rx.lua)
        assertEquals(5, rx.rxDest)
        assertEquals(1, rx.rxCmd)
        assertEquals(8000, rx.rxTimeoutMs)
        // Kind daily1021 cu: khong co field moi -> lua/rx null, rxTimeoutMs mac dinh 8000.
        val daily = GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1,\"kind\":\"daily1021\"}"))
        assertNotNull(daily)
        daily!!
        assertNull(daily.lua)
        assertNull(daily.rxDest)
        assertNull(daily.rxCmd)
        assertEquals(8000, daily.rxTimeoutMs)
    }

    @Test
    fun parseAntAutoCommandRxTimeoutClamp() {
        // rxTimeoutMs mac dinh 8000; 100 -> clamp 500; 99999 -> clamp 30000; 12000 giu nguyen.
        assertEquals(
            8000,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\"}")
            )!!.rxTimeoutMs
        )
        assertEquals(
            500,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"rxTimeoutMs\":100}")
            )!!.rxTimeoutMs
        )
        assertEquals(
            30000,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"rxTimeoutMs\":99999}")
            )!!.rxTimeoutMs
        )
        assertEquals(
            12000,
            GuestAutoProtocol.parseAntAutoCommand(
                JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"rxTimeoutMs\":12000}")
            )!!.rxTimeoutMs
        )
        // timeoutMs van clamp rieng [5000, 30000], khong lien quan rxTimeoutMs.
        val c = GuestAutoProtocol.parseAntAutoCommand(
            JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"timeoutMs\":1000,\"rxTimeoutMs\":600}")
        )!!
        assertEquals(5000, c.timeoutMs)
        assertEquals(600, c.rxTimeoutMs)
    }

    @Test
    fun validateAntAutoCommandLua() {
        // Lua hop le (ngan): null.
        assertNull(
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(
                    JSONObject("{\"id\":1,\"kind\":\"lua\",\"lua\":\"return 1\"}")
                )!!
            )
        )
        // Thieu field lua / lua rong -> empty_lua.
        assertEquals(
            "empty_lua",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1,\"kind\":\"lua\"}"))!!
            )
        )
        assertEquals(
            "empty_lua",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(
                    JSONObject("{\"id\":1,\"kind\":\"lua\",\"lua\":\"\"}")
                )!!
            )
        )
        // Lua dung 60KB (61440 byte ASCII) thi duoc; 61441 byte thi qua dai.
        val okLen = "x".repeat(GuestAutoProtocol.MAX_LUA_BYTES)
        assertNull(
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.AntAutoCommand(1, "lua", 30000, okLen)
            )
        )
        val tooLong = "x".repeat(GuestAutoProtocol.MAX_LUA_BYTES + 1)
        assertEquals(
            "lua_too_long",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.AntAutoCommand(1, "lua", 30000, tooLong)
            )
        )
        // Kind daily1021 khong can lua: khong validate gi.
        assertNull(
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1,\"kind\":\"daily1021\"}"))!!
            )
        )
        // Kind la cung khong validate o day (relay xu ly unknown_kind rieng).
        assertNull(
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(JSONObject("{\"id\":1,\"kind\":\"shop\"}"))!!
            )
        )
    }

    @Test
    fun validateAntAutoCommandExecRx() {
        // exec_rx hop le: lua + rxDest + rxCmd (cmd 0 hop le — (3,0) heartbeat).
        assertNull(
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(
                    JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"rxDest\":3,\"rxCmd\":0}")
                )!!
            )
        )
        // Thieu rxDest -> invalid_rx_dest; rxDest=0 -> invalid_rx_dest (dest that bat dau tu 1).
        assertEquals(
            "invalid_rx_dest",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(
                    JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"rxCmd\":1}")
                )!!
            )
        )
        assertEquals(
            "invalid_rx_dest",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.AntAutoCommand(1, "exec_rx", 30000, "return 1", 0, 1)
            )
        )
        // Thieu rxCmd / rxCmd am -> invalid_rx_cmd.
        assertEquals(
            "invalid_rx_cmd",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(
                    JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"return 1\",\"rxDest\":5}")
                )!!
            )
        )
        assertEquals(
            "invalid_rx_cmd",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.AntAutoCommand(1, "exec_rx", 30000, "return 1", 5, -1)
            )
        )
        // Lua loi uu tien truoc rx: lua rong + thieu rxDest -> empty_lua.
        assertEquals(
            "empty_lua",
            GuestAutoProtocol.validateAntAutoCommand(
                GuestAutoProtocol.parseAntAutoCommand(
                    JSONObject("{\"id\":1,\"kind\":\"exec_rx\",\"lua\":\"\"}")
                )!!
            )
        )
    }

    @Test
    fun buildAntAutoGenericResultJsonOk() {
        val rx = JSONObject("{\"bag\":[1,2]}")
        val json = GuestAutoProtocol.buildAntAutoGenericResultJson(
            7, true, "SENT 5,1", rx, 520, true, 3, 120, 400, null
        )
        assertEquals(7, json.getInt("id"))
        assertTrue(json.getBoolean("ok"))
        assertFalse(json.has("error"))
        assertFalse(json.has("summary")) // builder generic khong co summary
        assertEquals("SENT 5,1", json.getString("data"))
        assertEquals(2, json.getJSONObject("rx").getJSONArray("bag").length())
        assertEquals(520, json.getLong("ms"))
        assertTrue(json.getBoolean("rxFound"))
        assertEquals(3, json.getInt("rxCount"))
        assertEquals(120, json.getLong("rxMsAgo"))
        assertEquals(400, json.getLong("rxWaitMs"))
        // Kind lua (khong RX): rx null, rxFound=false, rxWaitMs=-1.
        val lua = GuestAutoProtocol.buildAntAutoGenericResultJson(
            8, true, "OK", null, 120, false, -1, -1, -1, null
        )
        assertTrue(lua.getBoolean("ok"))
        assertTrue(lua.isNull("rx"))
        assertFalse(lua.getBoolean("rxFound"))
        assertEquals(-1, lua.getInt("rxCount"))
        assertEquals(-1, lua.getLong("rxWaitMs"))
        // exec_rx ok=true + rxFound=false (da gui, RX chua ve): van ok, khong co error.
        val noRx = GuestAutoProtocol.buildAntAutoGenericResultJson(
            9, true, "SENT 5,1", null, 8120, false, 2, -1, -1, null
        )
        assertTrue(noRx.getBoolean("ok"))
        assertFalse(noRx.has("error"))
        assertFalse(noRx.getBoolean("rxFound"))
    }

    @Test
    fun buildAntAutoGenericResultJsonError() {
        val json = GuestAutoProtocol.buildAntAutoGenericResultJson(
            2, false, null, null, 0, false, -1, -1, -1, "empty_lua"
        )
        assertEquals(2, json.getInt("id"))
        assertFalse(json.getBoolean("ok"))
        assertEquals("empty_lua", json.getString("error"))
        assertTrue(json.isNull("data"))
        assertTrue(json.isNull("rx"))
        assertEquals(0, json.getLong("ms"))
        assertFalse(json.has("summary"))
    }

    @Test
    fun sha256HexKnownVector() {
        // SHA-256("abc") — vector chuan.
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            GuestAutoProtocol.sha256Hex("abc")
        )
        assertEquals(64, GuestAutoProtocol.sha256Hex("").length)
        // Deterministic: 2 lan giong nhau; khac input -> khac hash.
        assertEquals(
            GuestAutoProtocol.sha256Hex("return 1"),
            GuestAutoProtocol.sha256Hex("return 1")
        )
        assertTrue(
            GuestAutoProtocol.sha256Hex("return 1") != GuestAutoProtocol.sha256Hex("return 2")
        )
    }

    @Test
    fun luaSnippetLogLineTruncatesHead() {
        // Snippet ngan: log du hash + len + toan bo head.
        val line = GuestAutoProtocol.luaSnippetLogLine(1, "lua", "return 1")
        assertTrue(line.contains("GuestAuto lua vùng=1"))
        assertTrue(line.contains("sha256=" + GuestAutoProtocol.sha256Hex("return 1")))
        assertTrue(line.contains("len=8B"))
        assertTrue(line.endsWith("head=return 1"))
        // Snippet dai 600 ky tu: head chi 500 ky tu dau, xuong dong ep thanh khoang trang.
        val long = "a".repeat(300) + "\n" + "b".repeat(299)
        val line2 = GuestAutoProtocol.luaSnippetLogLine(2, "exec_rx", long, " rx=5:1")
        assertTrue(line2.contains("GuestAuto exec_rx vùng=2 rx=5:1"))
        assertTrue(line2.contains("len=600B"))
        val head = line2.substringAfter("head=")
        assertEquals(500, head.length)
        assertFalse(head.contains("\n"))
        assertEquals("a".repeat(300) + " " + "b".repeat(199), head)
        // Khong log room code/token: dong log khong chua cac truong do (chi snippet).
        assertFalse(line.contains("room"))
        assertFalse(line.contains("token"))
    }

    @Test
    fun rxPacketRequestRoundTrip() {
        val line = GuestAutoProtocol.buildRxPacketRequest(11, "tok-abc", 5, 1)
        val parsed = GuestAutoProtocol.parseLine(line)
        assertNotNull(parsed)
        parsed!!
        assertEquals(1, parsed.getInt("v"))
        assertEquals(11, parsed.getInt("id"))
        assertEquals("rxpacket", parsed.getString("op"))
        assertEquals("tok-abc", parsed.getString("token"))
        assertEquals(5, parsed.getInt("dest"))
        assertEquals(1, parsed.getInt("cmd"))
    }

    @Test
    fun execRxPollShouldStop() {
        // Co baseline: counter tang -> dung (giong rxPollShouldStop).
        assertTrue(
            GuestAutoProtocol.execRxPollShouldStop(
                5, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 6, msAgo = 30L, hasJson = true), 1000L
            )
        )
        assertFalse(
            GuestAutoProtocol.execRxPollShouldStop(
                5, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 5, msAgo = 900L, hasJson = true), 1000L
            )
        )
        assertFalse(GuestAutoProtocol.execRxPollShouldStop(5, null, 1000L))
        // Khong co baseline (-1): dung tin hieu msAgo — goi ve sau send
        // (msAgo < thoi gian tu luc gui xong toi luc poll) thi dung.
        assertTrue(
            GuestAutoProtocol.execRxPollShouldStop(
                -1, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 4, msAgo = 200L, hasJson = true), 1000L
            )
        )
        // Goi cu (truoc send): msAgo lon hon khoang tu send toi poll -> khong dung.
        assertFalse(
            GuestAutoProtocol.execRxPollShouldStop(
                -1, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 4, msAgo = 1500L, hasJson = true), 1000L
            )
        )
        // msAgo -1 (chua thay goi nao) hoac found=false -> khong dung.
        assertFalse(
            GuestAutoProtocol.execRxPollShouldStop(
                -1, GuestAutoProtocol.RxStatus(ok = true, found = false, count = 0, msAgo = -1L, hasJson = false), 1000L
            )
        )
        assertFalse(
            GuestAutoProtocol.execRxPollShouldStop(
                -1, GuestAutoProtocol.RxStatus(ok = true, found = true, count = 1, msAgo = -1L, hasJson = false), 1000L
            )
        )
        assertFalse(GuestAutoProtocol.execRxPollShouldStop(-1, null, 1000L))
    }

    @Test
    fun gateCheckMapping() {
        // Hook chua cai -> NOT_HOOKED.
        val nohook = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":false,\"hookMode\":\"none\",\"libslua\":false," +
                    "\"exports\":0,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
            )
        )!!
        assertEquals(GuestAutoRouter.GateResult.NOT_HOOKED, GuestAutoRouter.gateCheck(nohook))
        // Hook cai nhung pcalls=0/mainTid=0 (game o login) -> GAME_IDLE.
        val idle = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":true,\"hookMode\":\"plt\",\"libslua\":true," +
                    "\"exports\":6,\"pcalls\":0,\"mainTid\":0,\"queued\":0,\"busy\":false}"
            )
        )!!
        assertEquals(GuestAutoRouter.GateResult.GAME_IDLE, GuestAutoRouter.gateCheck(idle))
        // Hook cai + pcalls>0 + mainTid!=0 (da vao thanh) -> OK.
        val ok = GuestAutoProtocol.parseNativeStatus(
            JSONObject(
                "{\"ok\":true,\"hooked\":true,\"hookMode\":\"plt\",\"libslua\":true," +
                    "\"exports\":6,\"pcalls\":12,\"mainTid\":21946,\"queued\":0,\"busy\":false}"
            )
        )!!
        assertEquals(GuestAutoRouter.GateResult.OK, GuestAutoRouter.gateCheck(ok))
    }
}
