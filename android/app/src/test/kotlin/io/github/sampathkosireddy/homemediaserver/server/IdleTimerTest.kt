package io.github.sampathkosireddy.homemediaserver.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleTimerTest {
    private var now = 1_000_000L
    private val timer = IdleTimer { now }
    private val minute = 60_000L

    @Test
    fun turnsOffAfterTheChosenTimeWithNothingHappening() {
        assertEquals(1_000_000L + 60 * minute, timer.stopsAt(60))
        now += 59 * minute
        assertFalse(timer.expired(60))
        now += minute
        assertTrue(timer.expired(60))
    }

    @Test
    fun activityStartsTheCountAgain() {
        now += 50 * minute
        timer.touch()
        now += 50 * minute
        assertFalse(timer.expired(60))
        assertEquals(now + 10 * minute, timer.stopsAt(60))
    }

    @Test
    fun neverMeansNever() {
        now += 1000 * minute
        assertFalse(timer.expired(0))
        assertNull(timer.stopsAt(0))
    }

    @Test
    fun labels() {
        assertEquals(listOf("Never", "30 minutes", "1 hour", "2 hours", "4 hours"), IdleTimer.CHOICES.map(IdleTimer::label))
        assertTrue(IdleTimer.DEFAULT_MINUTES in IdleTimer.CHOICES)
    }
}
