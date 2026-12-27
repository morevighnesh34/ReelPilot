package com.reelpilot.app.automation

import com.reelpilot.app.accessibility.ActionResult
import com.reelpilot.app.accessibility.GestureGateway
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import com.reelpilot.app.settings.AutoScrollMode
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoScrollManagerTest {
    private class FakeGestures : GestureGateway {
        override var connected = true
        var count = 0
        var automatic = false
        var failure = false
        var duration = 0L
        var inFlight = 0
        var maximumInFlight = 0
        override suspend fun swipeNext(automatic: Boolean): ActionResult {
            this.automatic = automatic; count++; inFlight++; maximumInFlight = maxOf(maximumInFlight, inFlight)
            try { delay(duration); return if (failure) ActionResult.error("Gesture rejected") else ActionResult.ok("swiped") }
            finally { inFlight-- }
        }
        override suspend fun swipePrevious() = ActionResult.ok("previous")
        override fun back() = ActionResult.ok("back")
        override fun play() = ActionResult.ok("play")
    }

    @Test fun waitsFullDefaultIntervalAndRepeats() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.start(); runCurrent(); advanceTimeBy(14_999); runCurrent(); assertEquals(0, gestures.count)
        advanceTimeBy(1); runCurrent(); assertEquals(1, gestures.count); assertTrue(gestures.automatic)
        advanceTimeBy(15_000); runCurrent(); assertEquals(2, gestures.count)
        manager.stop()
    }
    @Test fun pauseCancelsFutureWorkAndResumeWaitsAgain() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.start(); runCurrent(); advanceTimeBy(10_000); manager.pause()
        advanceTimeBy(120_000); runCurrent(); assertEquals(0, gestures.count); assertEquals(ScrollState.PAUSED, manager.state.value)
        manager.resume(); runCurrent(); advanceTimeBy(14_999); runCurrent(); assertEquals(0, gestures.count)
        advanceTimeBy(1); runCurrent(); assertEquals(1, gestures.count)
        manager.stop()
    }
    @Test fun stopAndResumeNeverImplicitlyEnable() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.resume(); advanceTimeBy(30_000); runCurrent(); assertEquals(0, gestures.count)
        manager.start(); runCurrent(); manager.stop(); manager.resume()
        advanceTimeBy(120_000); runCurrent(); assertEquals(0, gestures.count); assertEquals(ScrollState.STOPPED, manager.state.value)
    }
    @Test fun repeatedStartDoesNotCreateExtraTimers() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        repeat(4) { manager.start() }; runCurrent(); advanceTimeBy(15_000); runCurrent()
        assertEquals(1, gestures.count); manager.stop()
    }
    @Test fun validatesIntervalsAndSpeedBoundaries() = runTest {
        val manager = AutoScrollManager(backgroundScope, FakeGestures())
        manager.setInterval(-100); assertEquals(3, manager.interval.value)
        manager.faster(); assertEquals(3, manager.interval.value)
        manager.setInterval(300); assertEquals(120, manager.interval.value)
        manager.slower(); assertEquals(120, manager.interval.value)
        manager.faster(); assertEquals(117, manager.interval.value)
        assertEquals(ScrollState.STOPPED, manager.state.value)
    }
    @Test fun changedIntervalCancelsOldDeadline() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.start(); runCurrent(); advanceTimeBy(10_000); manager.setInterval(20); runCurrent()
        advanceTimeBy(19_999); runCurrent(); assertEquals(0, gestures.count)
        advanceTimeBy(1); runCurrent(); assertEquals(1, gestures.count); manager.stop()
    }
    @Test fun connectionLossStopsWithoutSwiping() = runTest {
        val gestures = FakeGestures(); var error = ""; val manager = AutoScrollManager(backgroundScope, gestures, { error = it })
        manager.start(); runCurrent(); gestures.connected = false
        advanceTimeBy(15_000); runCurrent(); assertEquals(0, gestures.count)
        assertEquals(ScrollState.STOPPED, manager.state.value); assertTrue(error.contains("Scrolling stopped"))
        assertFalse(manager.start().success)
    }
    @Test fun gestureFailurePausesAndCanBeResumed() = runTest {
        val gestures = FakeGestures().apply { failure = true }; var error = ""
        val manager = AutoScrollManager(backgroundScope, gestures, { error = it })
        manager.start(); runCurrent(); advanceTimeBy(15_000); runCurrent()
        assertEquals(ScrollState.PAUSED, manager.state.value); assertEquals("Gesture rejected", error)
        advanceTimeBy(100_000); runCurrent(); assertEquals(1, gestures.count)
        gestures.failure = false; manager.resume(); runCurrent(); advanceTimeBy(15_000); runCurrent()
        assertEquals(2, gestures.count); manager.stop()
    }
    @Test fun gesturesNeverOverlapEvenWithSlowCallbacks() = runTest {
        val gestures = FakeGestures().apply { duration = 5000 }
        val manager = AutoScrollManager(backgroundScope, gestures)
        manager.setInterval(3); manager.start(); runCurrent(); advanceTimeBy(20_000); runCurrent()
        assertEquals(3, gestures.count); assertEquals(1, gestures.maximumInFlight)
        manager.stop(); runCurrent(); assertEquals(0, gestures.inFlight)
    }
    @Test fun disconnectAndCloseCancelPendingTasks() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.start(); runCurrent(); manager.onDisconnected(); advanceTimeBy(30_000); runCurrent()
        assertEquals(0, gestures.count)
        manager.start(); runCurrent(); manager.close(); advanceTimeBy(30_000); runCurrent()
        assertEquals(0, gestures.count)
    }
    @Test fun smartModeHasNoTimerFallback() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.setMode(AutoScrollMode.SMART); manager.start(); runCurrent()
        advanceTimeBy(1_000_000); runCurrent(); assertEquals(0, gestures.count)
        manager.onCompletion(); runCurrent(); assertEquals(1, gestures.count)
        manager.stop(); manager.onCompletion(); runCurrent(); assertEquals(1, gestures.count)
    }
    @Test fun manualModeNeverSchedulesAndChangingModeStopsAutomation() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.start(); runCurrent(); manager.setMode(AutoScrollMode.MANUAL_ONLY)
        assertFalse(manager.start().success); advanceTimeBy(120_000); runCurrent(); assertEquals(0, gestures.count)
        assertEquals(ScrollState.STOPPED, manager.state.value)
    }
    @Test fun playbackPauseHoldsTimerWithoutResumingScrollPause() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.start(); runCurrent(); advanceTimeBy(10_000); manager.setPlaybackPaused(true)
        advanceTimeBy(120_000); runCurrent(); assertEquals(0, gestures.count)
        assertEquals(ScrollState.RUNNING, manager.state.value); assertTrue(manager.heldByPlayback.value)
        manager.pause(); manager.setPlaybackPaused(false); advanceTimeBy(120_000); runCurrent()
        assertEquals(ScrollState.PAUSED, manager.state.value); assertEquals(0, gestures.count)
        manager.resume(); runCurrent(); advanceTimeBy(15_000); runCurrent(); assertEquals(1, gestures.count); manager.stop()
    }
    @Test fun smartCompletionRespectsPlaybackPauseAndExplicitOverride() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.setMode(AutoScrollMode.SMART); manager.start(); manager.setPlaybackPaused(true)
        manager.onCompletion(); runCurrent(); assertEquals(0, gestures.count)
        manager.setPlaybackPaused(true, allowWhilePaused = true); manager.onCompletion(); runCurrent()
        assertEquals(1, gestures.count); manager.stop()
    }
    @Test fun manualPriorityCancelsAutoWorkAndRestartsWithFreshInterval() = runTest {
        val gestures = FakeGestures().apply { duration = 5000 }; val manager = AutoScrollManager(backgroundScope, gestures)
        manager.setInterval(3); manager.start(); runCurrent(); advanceTimeBy(3000); runCurrent()
        assertEquals(1, gestures.inFlight)
        manager.manualCommandStarting(); runCurrent(); assertEquals(0, gestures.inFlight)
        advanceTimeBy(10_000); runCurrent(); assertEquals(1, gestures.count)
        manager.manualCommandFinished(); runCurrent(); advanceTimeBy(2999); runCurrent(); assertEquals(1, gestures.count)
        advanceTimeBy(1); runCurrent(); assertEquals(2, gestures.count); manager.stop()
    }
    @Test fun completionCannotInterruptManualCommand() = runTest {
        val gestures = FakeGestures(); val manager = AutoScrollManager(backgroundScope, gestures)
        manager.setMode(AutoScrollMode.SMART); manager.start(); manager.manualCommandStarting()
        manager.onCompletion(); runCurrent(); assertEquals(0, gestures.count)
        manager.manualCommandFinished(); manager.onCompletion(); runCurrent()
        assertEquals(1, gestures.count); manager.stop()
    }
}
