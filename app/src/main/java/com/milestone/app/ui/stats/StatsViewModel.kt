package com.milestone.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milestone.app.MilestoneApp
import com.milestone.app.data.db.SubjectEntity
import com.milestone.app.data.repo.StudyMath
import com.milestone.app.ml.StudyHistory
import com.milestone.app.ui.appViewModel
import com.milestone.app.ui.todayFlow
import com.milestone.app.util.startOfWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import com.milestone.app.ml.SubjectRecommender
import com.milestone.app.ml.WeeklyForecaster
import com.milestone.app.util.formatMinutes
import com.milestone.app.util.shortLabel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Days of the range the student could actually have logged in (used for the "x of y days" line). */
private fun activeDaysWindow(firstLoggedDay: Long, end: Long): Int =
    (end - firstLoggedDay).toInt().coerceAtLeast(1)

enum class StatsRange(val label: String, val days: Int?) {
    W1("1W", 7), M1("1M", 28), M3("3M", 91), M6("6M", 182), Y1("1Y", 365), ALL("ALL", null)
}

/** One chart point: a day, or a week when the range is long (keeps the line readable). */
data class ChartPoint(val start: LocalDate, val end: LocalDate, val minutes: Int)

data class SubjectTrend(
    val subject: SubjectEntity,
    val weekMinutes: Int,
    val sessions: Int,
    /** Minutes per day for the last 7 days, oldest first. */
    val spark: List<Int>,
    /** % change vs last week; null when last week was 0 (no meaningful %). */
    val changePct: Double?,
)

/** One subject's share of the studied time inside the selected range. */
data class SubjectSplit(val subject: SubjectEntity, val minutes: Int, val sessions: Int)

data class StatsState(
    val loading: Boolean = true,
    val range: StatsRange = StatsRange.M1,
    val rangeDays: Int = 28,
    val total: Int = 0,
    val previousTotal: Int? = null,
    val points: List<ChartPoint> = emptyList(),
    val weekly: Boolean = false,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val sessions: Int = 0,
    val previousSessions: Int? = null,
    val dailyAverage: Int = 0,
    val previousDailyAverage: Int? = null,
    val goalWeeksHit: Int = 0,
    val goalWeeks: Int = 0,
    val trends: List<SubjectTrend> = emptyList(),
    val hasData: Boolean = false,
    // ---- report sections
    /** Time per subject inside the range, biggest first. */
    val split: List<SubjectSplit> = emptyList(),
    /** Minutes per weekday (Mon..Sun) inside the range. */
    val byWeekday: List<Int> = emptyList(),
    /** Minutes per part of the day inside the range. */
    val byTimeBlock: List<Int> = emptyList(),
    val activeDays: Int = 0,
    val averageSession: Int = 0,
    val bestDay: Pair<LocalDate, Int>? = null,
    /** Plain-English highlights generated from the numbers above. */
    val highlights: List<String> = emptyList(),
    // ---- machine-learning output, shown as charts on the same screen
    val forecast: WeeklyForecaster.Forecast? = null,
    val suggestion: SubjectRecommender.Suggestion? = null,
    val weeklyGoal: Int = 0,
)

class StatsViewModel(private val app: MilestoneApp) : ViewModel() {
    private val range = MutableStateFlow(StatsRange.M1)

    val state = combine(app.repository.subjects, app.repository.sessions, range, todayFlow()) { subjects, sessions, r, today ->
        val h = StudyHistory(subjects, sessions, today)
        val end = today.toEpochDay() + 1                              // exclusive
        val first = h.firstDay ?: today.toEpochDay()
        val days = r.days ?: (end - first).toInt().coerceAtLeast(7)
        val start = end - days
        val prevStart = start - days
        // A previous period only exists if the user was already logging back then.
        val hasPrevious = r.days != null && first < start

        val weekly = days > 91
        val points = if (!weekly) {
            (start until end).map { d -> LocalDate.ofEpochDay(d).let { ChartPoint(it, it, h.minutes(d)) } }
        } else {
            // Buckets are built backwards from today so every point is a full 7 days (no fake dip at the end).
            generateSequence(end) { it - 7 }.takeWhile { it - 7 >= start }.toList().reversed().map { e ->
                ChartPoint(LocalDate.ofEpochDay(e - 7), LocalDate.ofEpochDay(e - 1), h.total(e - 7, e))
            }
        }
        // Averages and goal weeks only count days since the first log, so a new user isn't divided by 365.
        val activeStart = maxOf(start, first)
        val activeDays = (end - activeStart).toInt().coerceAtLeast(1)
        val inRange = sessions.filter { it.dateEpochDay in start until end }
        val inPrev = sessions.filter { it.dateEpochDay in prevStart until start }
        val total = inRange.sumOf { it.durationMinutes }
        val prevTotal = inPrev.sumOf { it.durationMinutes }

        // Goal weeks: complete Mon–Sun weeks inside the range, compared with today's total goal.
        val goal = StudyMath.weeklyGoal(subjects)
        val thisWeek = today.startOfWeek().toEpochDay()
        val weeks = generateSequence(LocalDate.ofEpochDay(activeStart).startOfWeek().toEpochDay().let { if (it < activeStart) it + 7 else it }) { it + 7 }
            .takeWhile { it + 7 <= thisWeek }.toList()
        val weeksHit = if (goal == 0) 0 else weeks.count { h.total(it, it + 7) >= goal }

        val trends = subjects.map { s ->
            val week = h.total(s.id, thisWeek, end)
            val last = h.total(s.id, thisWeek - 7, thisWeek - 7 + (end - thisWeek))  // same weekdays last week
            SubjectTrend(
                subject = s,
                weekMinutes = week,
                sessions = sessions.count { it.subjectId == s.id && it.dateEpochDay in thisWeek until end },
                spark = (end - 7 until end).map { h.minutes(s.id, it) },
                changePct = if (last == 0) null else (week - last) * 100.0 / last,
            )
        }.sortedByDescending { it.weekMinutes }

        // ---- report sections -------------------------------------------------------------
        val split = subjects.map { s ->
            val own = inRange.filter { it.subjectId == s.id }
            SubjectSplit(s, own.sumOf { it.durationMinutes }, own.size)
        }.filter { it.minutes > 0 }.sortedByDescending { it.minutes }
        val byWeekday = StudyMath.minutesByWeekday(sessions, start, end)
        val byTimeBlock = StudyMath.minutesByTimeBlock(sessions, start, end)
        val daysStudied = StudyMath.activeDays(sessions, start, end)
        val averageSession = StudyMath.averageSessionMinutes(inRange)
        val bestDay = StudyMath.bestDay(sessions, start, end)

        val highlights = buildList {
            bestDay?.let { (day, minutes) ->
                add("Your best day was ${day.shortLabel()} with ${formatMinutes(minutes)}.")
            }
            byWeekday.indices.maxByOrNull { byWeekday[it] }?.takeIf { byWeekday[it] > 0 }?.let { i ->
                add("${DayOfWeek.of(i + 1).getDisplayName(TextStyle.FULL, Locale.ENGLISH)} is your strongest weekday.")
            }
            StudyMath.TimeBlock.entries.indices.maxByOrNull { byTimeBlock[it] }?.takeIf { byTimeBlock[it] > 0 }?.let { i ->
                val share = byTimeBlock[i] * 100 / byTimeBlock.sum().coerceAtLeast(1)
                add("${share}% of your study time is in the ${StudyMath.TimeBlock.entries[i].label.lowercase()}.")
            }
            split.firstOrNull()?.let {
                add("${it.subject.name} took the most time: ${formatMinutes(it.minutes)} over ${it.sessions} session${if (it.sessions == 1) "" else "s"}.")
            }
            if (daysStudied > 0) {
                add("You studied on $daysStudied of the last ${minOf(days, activeDaysWindow(first, end))} days, ${formatMinutes(averageSession)} per session on average.")
            }
        }

        // ---- the two models, so the Progress screen can show what they predict -------------
        StatsState(
            loading = false, range = r, rangeDays = days, total = total,
            previousTotal = if (hasPrevious) prevTotal else null,
            points = points, weekly = weekly,
            streak = StudyMath.currentStreak(h), bestStreak = StudyMath.longestStreak(sessions),
            sessions = inRange.size, previousSessions = if (hasPrevious) inPrev.size else null,
            dailyAverage = total / activeDays,
            previousDailyAverage = if (hasPrevious) prevTotal / (start - maxOf(prevStart, first)).toInt().coerceAtLeast(1) else null,
            goalWeeksHit = weeksHit, goalWeeks = if (goal == 0) 0 else weeks.size,
            trends = trends, hasData = sessions.isNotEmpty(),
            split = split, byWeekday = byWeekday, byTimeBlock = byTimeBlock,
            activeDays = daysStudied, averageSession = averageSession, bestDay = bestDay,
            highlights = highlights,
            forecast = if (goal > 0) app.insights.forecaster.forecast(h, goal) else null,
            suggestion = app.insights.recommender.suggest(h),
            weeklyGoal = goal,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsState())

    fun setRange(r: StatsRange) { range.value = r }

    companion object {
        val Factory = appViewModel { app, _ -> StatsViewModel(app) }
    }
}
