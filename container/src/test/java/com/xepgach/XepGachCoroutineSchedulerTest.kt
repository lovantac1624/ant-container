package com.xepgach

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class XepGachCoroutineSchedulerTest {

    @Test
    fun autoLoopWaitsWhileBusyAndRunsOnceIdle() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scheduler = XepGachCoroutineScheduler(dispatcher)
        var busy = true
        var ran = 0

        scheduler.scheduleAutoLoop(
            delayMs = 500L,
            shouldContinue = { true },
            isBusy = { busy },
            busyRetryDelayMs = 200L,
            onReady = { ran++ }
        )

        advanceTimeBy(500L)
        runCurrent()
        assertEquals(0, ran)

        busy = false
        advanceTimeBy(200L)
        runCurrent()
        assertEquals(1, ran)

        scheduler.close()
        assertEquals(XepGachSessionPhase.Destroyed, scheduler.phase.value)
    }

    @Test
    fun captureTimeoutCancelsCleanlyWhenFrameArrivesInTime() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scheduler = XepGachCoroutineScheduler(dispatcher)
        var dispatched = false
        var timedOut = false

        scheduler.scheduleCaptureDispatch(
            dispatchDelayMs = 100L,
            timeoutMs = 1000L,
            onDispatch = {
                dispatched = true
                true
            },
            onTimeout = { timedOut = true }
        )

        advanceTimeBy(100L)
        runCurrent()
        assertTrue(dispatched)

        scheduler.cancelCaptureTimeout()
        advanceTimeBy(2000L)
        runCurrent()
        assertEquals(false, timedOut)

        scheduler.close()
    }
}
