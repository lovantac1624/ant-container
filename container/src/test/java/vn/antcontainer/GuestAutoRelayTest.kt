package vn.antcontainer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit test JVM cho GuestAutoRelay (khong can Android runtime):
 * state machine ack/idempotency/busy voi fake runner (khong cham socket).
 * Chay: ./gradlew :container:testDebugUnitTest --tests "vn.antcontainer.GuestAutoRelayTest"
 *
 * Luu y: GuestAutoRelay nhan logger qua constructor (mac dinh
 * LaunchDiagnostics.record — android.util.Log stub se nem tren JVM),
 * nen test truyen logger gom vao list de vua tranh stub vua kiem tra
 * duoc dong log accept/duplicate/busy/unknown_kind.
 */
class GuestAutoRelayTest {

    private fun okResult(): GuestAutoRouter.Daily1021Result =
        GuestAutoRouter.Daily1021Result(
            ok = true,
            summary = GuestAutoProtocol.DailySummary(0, 2925, 27, 34),
            sendMs = 43, readbackMs = 1527, totalMs = 1590,
            rxFound = true, rxWaitMs = 306, pollAttempts = 8, error = null
        )

    private fun cmd(id: Int, kind: String = "daily1021"): JSONObject =
        JSONObject("{\"id\":$id,\"kind\":\"$kind\",\"timeoutMs\":30000}")

    /** Cho toi khi relay het running (executor da ghi xong lastResult); false neu het timeout. */
    private fun waitUntilIdle(relay: GuestAutoRelay, timeoutMs: Long = 5_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (!relay.isRunning()) return true
            Thread.sleep(10)
        }
        return !relay.isRunning()
    }

    @Test
    fun acceptNewCommandAcksImmediately() {
        // Runner block tren latch: ack phai =1 ngay truoc khi runner chay xong.
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            started.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            okResult()
        }, { logs.add(it) })
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        // Runner dang block trong latch, nhung ack da =1 tu luc accept.
        assertEquals(1, relay.ack())
        assertTrue(relay.isRunning())
        assertTrue(logs.any { it.contains("cmd id=1") && it.contains("accept") })
        release.countDown()
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        val report = relay.buildReport("idle")
        assertEquals(1, report.getJSONObject("lastResult").getInt("id"))
    }

    @Test
    fun duplicateIdDoesNotRunAgain() {
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            okResult()
        }, { logs.add(it) })
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        // Gui lai {id:1} khi lan 1 da xong: khong chay lai, ack van 1.
        assertFalse(relay.onCommand(cmd(1)))
        assertEquals(1, runCount.get())
        assertEquals(1, relay.ack())
        assertEquals(1, relay.buildReport("idle").getJSONObject("lastResult").getInt("id"))
        assertTrue(logs.any { it.contains("duplicate") && it.contains("id=1") })
    }

    @Test
    fun duplicateIdWhileRunningIgnored() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val runCount = AtomicInteger(0)
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            started.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            okResult()
        }, {})
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        // Gui lai {id:1} trong luc lan 1 dang chay: khong chay lai, khong tao result busy.
        assertFalse(relay.onCommand(cmd(1)))
        assertEquals(1, runCount.get())
        assertEquals(1, relay.ack())
        assertNull(relay.buildReport("running").optJSONObject("lastResult"))
        release.countDown()
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        assertEquals(1, relay.buildReport("idle").getJSONObject("lastResult").getInt("id"))
    }

    @Test
    fun newIdWhileRunningReturnsBusy() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            started.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            okResult()
        }, { logs.add(it) })
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        // Len 1 dang chay -> gui {id:2}: ack ngay =2, lastResult = busy id=2.
        assertFalse(relay.onCommand(cmd(2)))
        assertEquals(2, relay.ack())
        val busy = relay.buildReport("running").getJSONObject("lastResult")
        assertEquals(2, busy.getInt("id"))
        assertFalse(busy.getBoolean("ok"))
        assertEquals("busy", busy.getString("error"))
        assertTrue(busy.isNull("summary"))
        assertTrue(logs.any { it.contains("cmd id=2") && it.contains("busy") })
        // Lan 1 xong: result that (id=1) ghi de busy — thu tu nay co chu y:
        // relay doc lastResult.id==1 de biet lan 1 xong.
        release.countDown()
        assertTrue(waitUntilIdle(relay))
        val done = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(1, done.getInt("id"))
        assertTrue(done.getBoolean("ok"))
        assertEquals(1, runCount.get())
    }

    @Test
    fun unknownKindAcksWithError() {
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            okResult()
        }, { logs.add(it) })
        // Kind la: ack ngay, lastResult unknown_kind, runner KHONG chay.
        assertFalse(relay.onCommand(cmd(3, "shop")))
        assertEquals(3, relay.ack())
        val r = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(3, r.getInt("id"))
        assertFalse(r.getBoolean("ok"))
        assertEquals("unknown_kind", r.getString("error"))
        assertEquals(0, runCount.get())
        assertTrue(logs.any { it.contains("unknown_kind") })
    }

    @Test
    fun badCommandIgnored() {
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            okResult()
        }, { logs.add(it) })
        assertFalse(relay.onCommand(null))
        assertFalse(relay.onCommand(JSONObject("{}")))
        assertFalse(relay.onCommand(JSONObject("{\"id\":0}")))
        assertFalse(relay.onCommand(JSONObject("{\"id\":1}"))) // thieu kind
        assertFalse(relay.onCommand(JSONObject("{\"kind\":\"daily1021\"}"))) // thieu id
        assertEquals(0, relay.ack())
        assertEquals(0, runCount.get())
        assertNull(relay.buildReport("idle").optJSONObject("lastResult"))
        // Chi log khi co command object nhung thieu id/kind (null thi khong log).
        assertTrue(logs.any { it.contains("command lỗi (thiếu id/kind)") })
    }

    @Test
    fun reportContainsAckAndLastResult() {
        val relay = GuestAutoRelay(1, { _, _ -> okResult() }, {})
        // Truoc khi co lenh nao: ack=0, lastResult vang.
        val empty = relay.buildReport("idle")
        assertEquals("idle", empty.getString("state"))
        assertEquals(0, empty.getInt("ack"))
        assertNull(empty.optJSONObject("lastResult"))
        // Sau 1 lenh xong: state/ack/lastResult du.
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(waitUntilIdle(relay))
        val report = relay.buildReport("idle")
        assertEquals("idle", report.getString("state"))
        assertEquals(1, report.getInt("ack"))
        val r = report.getJSONObject("lastResult")
        assertEquals(1, r.getInt("id"))
        assertTrue(r.getBoolean("ok"))
        val s = r.getJSONObject("summary")
        assertEquals(0, s.getInt("score"))
        assertEquals(2925, s.getInt("totalScore"))
        assertEquals(27, s.getInt("castleLv"))
        assertEquals(34, s.getInt("tasks"))
        assertEquals(43, r.getLong("send"))
        assertEquals(1590, r.getLong("total"))
        assertTrue(r.getBoolean("rxFound"))
        assertEquals(306, r.getLong("rxWaitMs"))
    }

    @Test
    fun resultSurvivesUntilNextCommand() {
        val relay = GuestAutoRelay(1, { _, _ -> okResult() }, {})
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(waitUntilIdle(relay))
        // Nhieu lan buildReport lien tiep deu tra cung lastResult.id==1
        // (relay khong bo lo result du poll cham).
        repeat(3) {
            assertEquals(1, relay.buildReport("idle").getJSONObject("lastResult").getInt("id"))
        }
    }

    // --- Kind `lua` / `exec_rx` (GuestSocketTransport, 2026-12-09) --------
    private fun luaCmd(id: Int, lua: String): JSONObject =
        JSONObject().put("id", id).put("kind", "lua").put("timeoutMs", 30000).put("lua", lua)

    private fun execRxCmd(id: Int, lua: String, rxDest: Int? = 5, rxCmd: Int? = 1, rxTimeoutMs: Int = 8000): JSONObject {
        val o = JSONObject().put("id", id).put("kind", "exec_rx").put("timeoutMs", 30000).put("lua", lua)
        if (rxDest != null) o.put("rxDest", rxDest)
        if (rxCmd != null) o.put("rxCmd", rxCmd)
        o.put("rxTimeoutMs", rxTimeoutMs)
        return o
    }

    private fun genericOkResult(): GuestAutoRouter.GenericRunResult =
        GuestAutoRouter.GenericRunResult(
            ok = true, data = "SENT 5,1", ms = 520, pollAttempts = 0, error = null
        )

    @Test
    fun luaDispatchAcceptsAndReturnsGenericResult() {
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(
            1, { _, _ -> okResult() }, { logs.add(it) },
            luaRunner = { _, lua, _ ->
                runCount.incrementAndGet()
                assertEquals("return 'OK'", lua)
                genericOkResult()
            }
        )
        assertTrue(relay.onCommand(luaCmd(5, "return 'OK'")))
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        assertEquals(5, relay.ack())
        val r = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(5, r.getInt("id"))
        assertTrue(r.getBoolean("ok"))
        assertEquals("SENT 5,1", r.getString("data"))
        assertTrue(r.isNull("rx"))
        assertEquals(520, r.getLong("ms"))
        assertFalse(r.getBoolean("rxFound"))
        assertFalse(r.has("summary")) // builder generic khong co summary
        assertFalse(r.has("error"))
        assertTrue(logs.any { it.contains("cmd id=5") && it.contains("kind=lua") && it.contains("accept") })
    }

    @Test
    fun execRxDispatchReturnsRxObject() {
        val runCount = AtomicInteger(0)
        val relay = GuestAutoRelay(
            1, { _, _ -> okResult() }, {},
            execRxRunner = { _, lua, dest, cmd, rxTimeoutMs, _ ->
                runCount.incrementAndGet()
                assertEquals("return 'SEND'", lua)
                assertEquals(5, dest)
                assertEquals(1, cmd)
                assertEquals(8000, rxTimeoutMs)
                GuestAutoRouter.GenericRunResult(
                    ok = true, data = "SENT 5,1",
                    rx = JSONObject("{\"bag\":[1,2]}"),
                    rxFound = true, rxCount = 3, rxMsAgo = 120, rxWaitMs = 400,
                    ms = 520, pollAttempts = 4, error = null
                )
            }
        )
        assertTrue(relay.onCommand(execRxCmd(6, "return 'SEND'")))
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        val r = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(6, r.getInt("id"))
        assertTrue(r.getBoolean("ok"))
        assertEquals("SENT 5,1", r.getString("data"))
        assertEquals(2, r.getJSONObject("rx").getJSONArray("bag").length())
        assertTrue(r.getBoolean("rxFound"))
        assertEquals(3, r.getInt("rxCount"))
        assertEquals(120, r.getLong("rxMsAgo"))
        assertEquals(400, r.getLong("rxWaitMs"))
        assertFalse(r.has("summary"))
    }

    @Test
    fun luaBusyWhileDailyRunningReturnsGenericBusy() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val luaRuns = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(
            1, { _, _ ->
                started.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                okResult()
            }, { logs.add(it) },
            luaRunner = { _, _, _ ->
                luaRuns.incrementAndGet()
                genericOkResult()
            }
        )
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(started.await(5, TimeUnit.SECONDS))
        // Len daily dang chay -> gui lua {id:2}: ack ngay =2, lastResult busy DANG generic (khong co summary).
        assertFalse(relay.onCommand(luaCmd(2, "return 1")))
        assertEquals(2, relay.ack())
        val busy = relay.buildReport("running").getJSONObject("lastResult")
        assertEquals(2, busy.getInt("id"))
        assertFalse(busy.getBoolean("ok"))
        assertEquals("busy", busy.getString("error"))
        assertTrue(busy.isNull("data"))
        assertFalse(busy.has("summary"))
        assertEquals(0, luaRuns.get())
        assertTrue(logs.any { it.contains("cmd id=2") && it.contains("busy") })
        release.countDown()
        assertTrue(waitUntilIdle(relay))
    }

    @Test
    fun luaDuplicateIdDoesNotRunAgain() {
        val runCount = AtomicInteger(0)
        val relay = GuestAutoRelay(
            1, { _, _ -> okResult() }, {},
            luaRunner = { _, _, _ ->
                runCount.incrementAndGet()
                genericOkResult()
            }
        )
        assertTrue(relay.onCommand(luaCmd(1, "return 1")))
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        assertEquals(1, relay.buildReport("idle").getJSONObject("lastResult").getInt("id"))
        // Gui lai {id:1} kind lua: khong chay lai.
        assertFalse(relay.onCommand(luaCmd(1, "return 2")))
        assertEquals(1, runCount.get())
        assertEquals(1, relay.ack())
        assertEquals("SENT 5,1", relay.buildReport("idle").getJSONObject("lastResult").getString("data"))
    }

    @Test
    fun luaInvalidEmptyAckedWithError() {
        val runCount = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val relay = GuestAutoRelay(
            1, { _, _ -> okResult() }, { logs.add(it) },
            luaRunner = { _, _, _ ->
                runCount.incrementAndGet()
                genericOkResult()
            }
        )
        // Kind lua nhung thieu field lua: ack ngay, lastResult empty_lua, runner KHONG chay.
        val noLua = JSONObject().put("id", 4).put("kind", "lua").put("timeoutMs", 30000)
        assertFalse(relay.onCommand(noLua))
        assertEquals(4, relay.ack())
        val r = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(4, r.getInt("id"))
        assertFalse(r.getBoolean("ok"))
        assertEquals("empty_lua", r.getString("error"))
        assertTrue(r.isNull("data"))
        assertEquals(0, runCount.get())
        assertTrue(logs.any { it.contains("empty_lua") })
        // Lua rong cung vay.
        assertFalse(relay.onCommand(luaCmd(5, "")))
        assertEquals(5, relay.ack())
        assertEquals("empty_lua", relay.buildReport("idle").getJSONObject("lastResult").getString("error"))
        assertEquals(0, runCount.get())
    }

    @Test
    fun luaTooLongAckedWithError() {
        val runCount = AtomicInteger(0)
        val relay = GuestAutoRelay(
            1, { _, _ -> okResult() }, {},
            luaRunner = { _, _, _ ->
                runCount.incrementAndGet()
                genericOkResult()
            }
        )
        val tooLong = "x".repeat(GuestAutoProtocol.MAX_LUA_BYTES + 1)
        assertFalse(relay.onCommand(luaCmd(6, tooLong)))
        assertEquals(6, relay.ack())
        val r = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(6, r.getInt("id"))
        assertFalse(r.getBoolean("ok"))
        assertEquals("lua_too_long", r.getString("error"))
        assertEquals(0, runCount.get())
        // Dung 60KB thi accept (runner chay).
        val exact = "x".repeat(GuestAutoProtocol.MAX_LUA_BYTES)
        assertTrue(relay.onCommand(luaCmd(7, exact)))
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, runCount.get())
        assertTrue(relay.buildReport("idle").getJSONObject("lastResult").getBoolean("ok"))
    }

    @Test
    fun execRxMissingRxDestAckedWithError() {
        val runCount = AtomicInteger(0)
        val relay = GuestAutoRelay(
            1, { _, _ -> okResult() }, {},
            execRxRunner = { _, _, _, _, _, _ ->
                runCount.incrementAndGet()
                genericOkResult()
            }
        )
        // exec_rx thieu rxDest: ack ngay, invalid_rx_dest, runner KHONG chay.
        assertFalse(relay.onCommand(execRxCmd(3, "return 1", rxDest = null)))
        assertEquals(3, relay.ack())
        val r = relay.buildReport("idle").getJSONObject("lastResult")
        assertEquals(3, r.getInt("id"))
        assertFalse(r.getBoolean("ok"))
        assertEquals("invalid_rx_dest", r.getString("error"))
        assertEquals(0, runCount.get())
        // exec_rx thieu rxCmd: invalid_rx_cmd.
        assertFalse(relay.onCommand(execRxCmd(4, "return 1", rxCmd = null)))
        assertEquals(4, relay.ack())
        assertEquals("invalid_rx_cmd", relay.buildReport("idle").getJSONObject("lastResult").getString("error"))
        assertEquals(0, runCount.get())
    }

    @Test
    fun monotonicAckAcrossCommands() {
        val runCount = AtomicInteger(0)
        val relay = GuestAutoRelay(1, { _, _ ->
            runCount.incrementAndGet()
            okResult()
        }, {})
        assertTrue(relay.onCommand(cmd(1)))
        assertTrue(waitUntilIdle(relay))
        assertEquals(1, relay.ack())
        assertEquals(1, relay.buildReport("idle").getJSONObject("lastResult").getInt("id"))
        assertTrue(relay.onCommand(cmd(2)))
        assertEquals(2, relay.ack())
        assertTrue(waitUntilIdle(relay))
        assertEquals(2, runCount.get())
        assertEquals(2, relay.ack())
        assertEquals(2, relay.buildReport("idle").getJSONObject("lastResult").getInt("id"))
    }
}
