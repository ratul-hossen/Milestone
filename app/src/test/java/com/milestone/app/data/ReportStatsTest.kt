package com.milestone.app.data

import com.milestone.app.data.db.SessionEntity
import com.milestone.app.data.repo.StudyMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Unit tests for the statistics behind the Progress report (no Room, no Compose, no device). */
class ReportStatsTest {
    private val monday = LocalDate.of(2026, 10, 12)      // week of 12–18 Oct 2026
    private val from = monday.toEpochDay()
    private val to = from + 7                            // exclusive

    private fun session(dayOffset: Long, minutes: Int, hour: Int, subject: Long = 1) = SessionEntity(
        id = 0, subjectId = subject, durationMinutes = minutes,
        dateEpochDay = from + dayOffset, startHour = hour, loggedAt = dayOffset,
    )

    @Test fun `weekday totals start on monday and add up per day`() {
        val sessions = listOf(session(0, 30, 9), session(0, 45, 20), session(2, 60, 14), session(6, 25, 23))
        val week = StudyMath.minutesByWeekday(sessions, from, to)
        assertEquals(listOf(75, 0, 60, 0, 0, 0, 25), week)
    }

    @Test fun `sessions outside the range are ignored`() {
        val sessions = listOf(session(-1, 90, 10), session(0, 30, 10), session(7, 120, 10))
        assertEquals(30, StudyMath.inRange(sessions, from, to).sumOf { it.durationMinutes })
    }

    @Test fun `a session started after midnight counts as night, not morning`() {
        // 1 a.m. belongs to the night block (22:00–04:59), which is why TimeBlock wraps past midnight.
        val blocks = StudyMath.minutesByTimeBlock(listOf(session(0, 50, 1)), from, to)
        assertEquals(listOf(0, 0, 0, 50), blocks)
    }

    @Test fun `each part of the day collects its own sessions`() {
        val sessions = listOf(session(0, 20, 7), session(1, 30, 13), session(2, 40, 19), session(3, 10, 23))
        assertEquals(listOf(20, 30, 40, 10), StudyMath.minutesByTimeBlock(sessions, from, to))
    }

    @Test fun `active days counts days, not sessions`() {
        val sessions = listOf(session(0, 20, 9), session(0, 20, 11), session(3, 20, 9))
        assertEquals(2, StudyMath.activeDays(sessions, from, to))
    }

    @Test fun `average session length rounds down and ignores an empty list`() {
        assertEquals(35, StudyMath.averageSessionMinutes(listOf(session(0, 30, 9), session(1, 41, 9))))
        assertEquals(0, StudyMath.averageSessionMinutes(emptyList()))
    }

    @Test fun `best day sums every session on that day`() {
        val sessions = listOf(session(0, 60, 9), session(1, 40, 9), session(1, 45, 20))
        val best = StudyMath.bestDay(sessions, from, to)!!
        assertEquals(monday.plusDays(1), best.first)
        assertEquals(85, best.second)
    }

    @Test fun `best day is null when nothing was logged in the range`() {
        assertNull(StudyMath.bestDay(listOf(session(-3, 60, 9)), from, to))
    }
}
