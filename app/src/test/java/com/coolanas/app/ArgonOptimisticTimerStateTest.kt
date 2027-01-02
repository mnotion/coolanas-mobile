package com.coolanas.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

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

    @Test
    fun offlineIntervalKeepsExactTimestampsAndSplitsAcrossLocalMidnight() {
        val zone = ZoneId.of("Europe/London")
        val start = Instant.parse("2027-01-01T23:59:30Z").toEpochMilli()
        val end = Instant.parse("2027-01-02T00:01:15Z").toEpochMilli()

        val records = splitStudyTimerInterval(
            startAtMs = start,
            endAtMs = end,
            subject = "Biology",
            offlineRecorded = true,
            zone = zone
        )

        assertEquals(2, records.size)
        assertEquals("2027-01-01", records[0].date)
        assertEquals("2027-01-02", records[1].date)
        assertEquals(30_000L, records[0].durationMs)
        assertEquals(75_000L, records[1].durationMs)
        assertEquals(end - start, records.sumOf { it.durationMs })
        records.forEach { record ->
            assertEquals(record.durationMs, record.hourlyMs.values.sum())
            assertEquals(record.durationMs, record.minuteMs.values.sum())
        }
        assertEquals(start, records.first().startedAtMs)
        assertEquals(end, records.last().endedAtMs)
        assertEquals(30_000L, records[0].hourlyMs[23])
        assertEquals(30_000L, records[0].minuteMs[1_439])
        assertEquals(60_000L, records[1].minuteMs[0])
        assertEquals(15_000L, records[1].minuteMs[1])
        assertEquals("Europe/London", records.first().timeZone)
        assertEquals(true, records.all { it.offlineRecorded })
    }
    @Test
    fun offlineIntervalKeepsMinuteBucketsCorrectAcrossDaylightSavingFallback() {
        val zone = ZoneId.of("Europe/London")
        val start = Instant.parse("2027-10-31T00:00:00Z").toEpochMilli()
        val end = Instant.parse("2027-10-31T02:00:00Z").toEpochMilli()

        val record = splitStudyTimerInterval(
            startAtMs = start,
            endAtMs = end,
            subject = "Biology",
            offlineRecorded = true,
            zone = zone
        ).single()

        assertEquals(7_200_000L, record.durationMs)
        assertEquals(120_000L, record.minuteMs[60])
        assertEquals(120_000L, record.minuteMs[119])
        assertEquals(7_200_000L, record.hourlyMs[1])
        assertEquals(record.durationMs, record.minuteMs.values.sum())
    }

}
