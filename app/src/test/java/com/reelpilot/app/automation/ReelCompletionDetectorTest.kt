package com.reelpilot.app.automation

import org.junit.Assert.*
import org.junit.Test

class ReelCompletionDetectorTest {
    private fun sample(position: Long, time: Long = position + 1, id: String = "video-a", state: VideoPlaybackState = VideoPlaybackState.PLAYING, duration: Long? = 1000) =
        PlaybackSample("com.reelpilot.fixture", id, PlaybackSource.MEDIA_SESSION, duration, position, state, time)
    private fun progress(detector: ReelCompletionDetector) {
        assertFalse(detector.observe(sample(0))); assertFalse(detector.observe(sample(300))); assertFalse(detector.observe(sample(600)))
    }
    @Test fun completionRequiresRealProgressionAndIsConsumedOnce() {
        val detector = ReelCompletionDetector(); progress(detector)
        assertTrue(detector.observe(sample(1000)))
        repeat(4) { assertFalse(detector.observe(sample(1000, 1100L + it))) }
    }
    @Test fun passiveObservationDoesNotConsumeTheNextArmedCompletion() {
        val detector = ReelCompletionDetector()
        for (position in listOf(0L, 300L, 600L, 1000L)) assertFalse(detector.observe(sample(position), allowCompletion = false))
        assertTrue(detector.observe(sample(0, 1100))) // A measured end-to-start loop completes when armed.
        assertFalse(detector.observe(sample(300, 1400)))
        assertFalse(detector.observe(sample(600, 1700)))
        assertFalse(detector.observe(sample(1000, 2100))) // The armed loop is consumed only once.
    }
    @Test fun unavailableDurationNeverBecomesATimer() {
        val detector = ReelCompletionDetector()
        assertFalse(detector.observe(sample(0, duration = null)))
        assertFalse(detector.observe(sample(1000, 999999, duration = null)))
        assertFalse(detector.status.value.available)
    }
    @Test fun cachedOrProjectedPositionsDoNotComplete() {
        val detector = ReelCompletionDetector(); progress(detector)
        assertFalse(detector.observe(sample(1000, time = 601)))
    }
    @Test fun frameworkExtrapolatedGetterValuesNeverQualifyAsCompletion() {
        val detector = ReelCompletionDetector()
        for (position in listOf(0L, 300L, 600L, 1000L)) assertFalse(detector.observe(sample(position).copy(reportedTimeline = false)))
        assertFalse(detector.status.value.available)
    }
    @Test fun pausedPlaybackDoesNotComplete() {
        val detector = ReelCompletionDetector(); progress(detector)
        assertFalse(detector.observe(sample(1000, state = VideoPlaybackState.PAUSED)))
        assertEquals(VideoPlaybackState.PAUSED, detector.status.value.playback)
    }
    @Test fun nearEndIsNotAnEndAndUnknownStateCannotTrigger() {
        val detector = ReelCompletionDetector(); progress(detector)
        assertFalse(detector.observe(sample(950)))
        assertFalse(detector.observe(sample(1000, state = VideoPlaybackState.UNKNOWN)))
    }
    @Test fun startingNearEndOrSeekingToEndCannotSkip() {
        val detector = ReelCompletionDetector()
        assertFalse(detector.observe(sample(900))); assertFalse(detector.observe(sample(1000)))
        detector.reset(); detector.observe(sample(0, 1))
        assertFalse(detector.observe(sample(950, 20))); assertFalse(detector.observe(sample(1000, 80)))
    }
    @Test fun reportedTerminalStateAtEndCanComplete() {
        val detector = ReelCompletionDetector(); progress(detector)
        detector.observe(sample(950))
        assertTrue(detector.observe(sample(1000, state = VideoPlaybackState.ENDED)))
    }
    @Test fun aMeasuredEndToBeginningLoopIsOneCompletion() {
        val detector = ReelCompletionDetector(); progress(detector)
        detector.observe(sample(990))
        assertTrue(detector.observe(sample(0, 1020)))
        assertFalse(detector.observe(sample(0, 2020)))
    }
    @Test fun swipeWaitsForNewContentAndKeepsNewDataArrivingDuringGesture() {
        val detector = ReelCompletionDetector(); progress(detector)
        assertTrue(detector.observe(sample(1000)))
        detector.awaitNextContent()
        assertFalse(detector.observe(sample(1000, 2000)))
        assertFalse(detector.observe(sample(0, 2001, "video-b")))
        assertFalse(detector.observe(sample(500, 2501, "video-b")))
        assertTrue(detector.observe(sample(1000, 3001, "video-b")))
    }
    @Test fun repeatedSameIdentityAfterNavigationNeverCascades() {
        val detector = ReelCompletionDetector(); progress(detector); detector.awaitNextContent()
        for (time in 2000L..5000L step 1000) assertFalse(detector.observe(sample(1000, time)))
        assertFalse(detector.status.value.available)
    }
    @Test fun explicitTimeParserRejectsPercentagesAndUnrelatedClockText() {
        assertEquals(14_000L to 15_000L, ExplicitTimelineParser.parse("00:14 / 00:15"))
        assertEquals(3_614_000L to 3_615_000L, ExplicitTimelineParser.parse("01:00:14 of 01:00:15"))
        listOf("100%", "playing", "Today 00:14 / 00:15", "00:99 / 01:00", "00:20 / 00:10", "0:00 / 0:00").forEach { assertNull(it, ExplicitTimelineParser.parse(it)) }
    }
}
