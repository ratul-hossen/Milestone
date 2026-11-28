package com.milestone.app.data.repo

import com.milestone.app.data.db.SessionEntity
import com.milestone.app.data.db.SubjectEntity
import com.milestone.app.ml.StudyHistory
import com.milestone.app.util.startOfWeek
import java.time.LocalDate

/** Per-subject numbers shown on subject cards. */
data class SubjectSummary(
    val subject: SubjectEntity,
    val weekMinutes: Int,
    val todayMinutes: Int,
    val lastStudied: LocalDate?,
    val sessionCount: Int,
) {
    val progress: Float
        get() = if (subject.weeklyGoalMinutes <= 0) 0f else weekMinutes.toFloat() / subject.weeklyGoalMinutes
}

/** Plain (non-ML) statistics. Every function is pure so it is easy to test and explain. */
object StudyMath {

    fun summaries(h: StudyHistory): List<SubjectSummary> {
        val weekStart = h.today.startOfWeek().toEpochDay()
        val tomorrow = h.todayEpoch + 1
        val counts = h.sessions.groupingBy { it.subjectId }.eachCount()
        return h.subjects.map { s ->
            SubjectSummary(
                subject = s,
                weekMinutes = h.total(s.id, weekStart, tomorrow),
                todayMinutes = h.minutes(s.id, h.todayEpoch),
                lastStudied = h.lastStudied(s.id, tomorrow)?.let(LocalDate::ofEpochDay),
                sessionCount = counts[s.id] ?: 0,
            )
        }
    }

    /**
     * Consecutive study days ending today. If nothing is logged yet today the streak is still alive
     * when yesterday counts, because the day isn't over.
     */
    fun currentStreak(h: StudyHistory): Int {
        var day = if (h.minutes(h.todayEpoch) > 0) h.todayEpoch else h.todayEpoch - 1
        var streak = 0
        while (h.minutes(day) > 0) { streak++; day-- }
        return streak
    }

    fun longestStreak(sessions: List<SessionEntity>): Int {
        val days = sessions.map { it.dateEpochDay }.toSortedSet()
        var best = 0
        var run = 0
        var prev: Long? = null
        for (d in days) {
            run = if (prev != null && d == prev + 1) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return best
    }

    fun weeklyGoal(subjects: List<SubjectEntity>) = subjects.sumOf { it.weeklyGoalMinutes }

    // ------------------------------------------------------------------ report statistics
    //
    // Everything below answers "when and on what did the time go?" for the Progress report.
    // All of it is pure arithmetic over the sessions in a half-open day range [from, to), so each
    // function can be unit-tested without Room, Compose or a device.

    /** The four parts of the day the report groups start times into. */
    enum class TimeBlock(val label: String, val hours: IntRange) {
        MORNING("Morning", 5..11),
        AFTERNOON("Afternoon", 12..16),
        EVENING("Evening", 17..21),
        NIGHT("Night", 22..28);          // 22:00–04:59, wrapping past midnight

        fun contains(hour: Int) = (if (hour < 5) hour + 24 else hour) in hours
    }

    fun inRange(sessions: List<SessionEntity>, from: Long, to: Long) =
        sessions.filter { it.dateEpochDay in from until to }

    /** Minutes per weekday, Monday first. */
    fun minutesByWeekday(sessions: List<SessionEntity>, from: Long, to: Long): List<Int> {
        val out = IntArray(7)
        inRange(sessions, from, to).forEach {
            val index = LocalDate.ofEpochDay(it.dateEpochDay).dayOfWeek.value - 1
            out[index] += it.durationMinutes
        }
        return out.toList()
    }

    /** Minutes per part of the day, in [TimeBlock] order. */
    fun minutesByTimeBlock(sessions: List<SessionEntity>, from: Long, to: Long): List<Int> {
        val blocks = TimeBlock.entries
        val out = IntArray(blocks.size)
        inRange(sessions, from, to).forEach { s ->
            val i = blocks.indexOfFirst { it.contains(s.startHour) }
            if (i >= 0) out[i] += s.durationMinutes
        }
        return out.toList()
    }

    /** Days inside the range with at least one session. */
    fun activeDays(sessions: List<SessionEntity>, from: Long, to: Long): Int =
        inRange(sessions, from, to).map { it.dateEpochDay }.distinct().size

    fun averageSessionMinutes(sessions: List<SessionEntity>): Int =
        if (sessions.isEmpty()) 0 else sessions.sumOf { it.durationMinutes } / sessions.size

    /** The day with the most minutes inside the range, or null when nothing was logged. */
    fun bestDay(sessions: List<SessionEntity>, from: Long, to: Long): Pair<LocalDate, Int>? =
        inRange(sessions, from, to)
            .groupBy { it.dateEpochDay }
            .mapValues { (_, list) -> list.sumOf { it.durationMinutes } }
            .maxByOrNull { it.value }
            ?.let { LocalDate.ofEpochDay(it.key) to it.value }
}
