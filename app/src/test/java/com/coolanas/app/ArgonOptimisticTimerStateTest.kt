package com.coolanas.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArgonOptimisticTimerStateTest {
    @Test
    fun startUsesTapTimestampAndSelectedSubject() {
        val idle = StudyTimerState(
            elapsedMs = 12_000L,
            startedAtMs = null,
            selectedSubject = "Biology",
            runningSubject = null
        )

        val started = argonOptimisticTimerState(idle, "start", 50_000L, "Biology")

        assertEquals(12_000L, started.elapsedMs)
        assertEquals(50_000L, started.startedAtMs)
        assertEquals("Biology", started.runningSubject)
    }

    @Test
    fun pauseFreezesElapsedTimeAtTapTimestamp() {
        val running = StudyTimerState(
            elapsedMs = 12_000L,
            startedAtMs = 50_000L,
            selectedSubject = "Biology",
            runningSubject = "Biology"
        )

        val paused = argonOptimisticTimerState(running, "pause", 54_250L, "Biology")

        assertEquals(16_250L, paused.elapsedMs)
        assertNull(paused.startedAtMs)
        assertNull(paused.runningSubject)
    }

    @Test
    fun resetClearsElapsedAndRunningStateImmediately() {
        val running = StudyTimerState(
            elapsedMs = 12_000L,
            startedAtMs = 50_000L,
            selectedSubject = "Biology",
            runningSubject = "Biology"
        )

        val reset = argonOptimisticTimerState(running, "reset", 54_250L, "Biology")

        assertEquals(0L, reset.elapsedMs)
        assertNull(reset.startedAtMs)
        assertNull(reset.runningSubject)
    }
}
