package com.milestone.app.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.milestone.app.MilestoneApp
import com.milestone.app.data.db.SessionEntity
import com.milestone.app.data.db.SubjectEntity
import com.milestone.app.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * Debug-only helper that fills the database with ten weeks of believable study sessions, so the
 * screenshots in the report and the demo video show a realistic app instead of empty screens.
 *
 *     adb shell am broadcast -a com.milestone.app.DEMO_DATA -p com.milestone.app
 *     adb shell am broadcast -a com.milestone.app.DEMO_DATA -p com.milestone.app --ez clear true
 *
 * It lives in `app/src/debug`, so it is merged into debug builds only and can never reach a release
 * build. It writes through the normal repository, so the data is exactly what the app itself would
 * have produced.
 */
class DemoDataReceiver : BroadcastReceiver() {

    private data class Plan(
        val name: String,
        val colorIndex: Int,
        val goalMinutes: Int,
        /** Weekdays it is usually studied (1 = Monday … 7 = Sunday). */
        val weekdays: List<Int>,
        val hours: List<Int>,
        val lengths: List<Int>,
        val notes: List<String>,
    )

    private val plans = listOf(
        Plan("Physics", 0, 300, listOf(1, 3, 5, 6), listOf(19, 20, 10), listOf(45, 60, 90),
            listOf("Circular motion problems", "Work, energy and power", "Past year paper Q1–Q5", "")),
        Plan("Mathematics", 1, 360, listOf(1, 2, 4, 6, 7), listOf(16, 19, 20), listOf(60, 85, 110),
            listOf("Matrices revision", "Integration by parts practice", "Differential equations tutorial", "")),
        Plan("English", 6, 180, listOf(2, 4, 7), listOf(10, 16), listOf(40, 55, 70),
            listOf("Presentation script draft", "Essay outline", "")),
        Plan("Chemistry", 3, 240, listOf(2, 3, 5), listOf(10, 16, 19), listOf(35, 55, 95),
            listOf("Periodic table trends", "Organic reactions flashcards", "Lab report write-up", "")),
        Plan("Biology", 4, 150, listOf(3, 6, 7), listOf(20, 10), listOf(45, 50, 60),
            listOf("Genetics problem set", "Cell biology revision", "")),
    )

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MilestoneApp
        val clear = intent.getBooleanExtra("clear", false)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Deleting the subjects cascades to their sessions, so one pass empties the database.
                app.repository.subjects.first().forEach { app.repository.deleteSubject(it) }
                app.timer.discard()
                if (clear) {
                    AppLog.i(AppLog.DB, "DEMO DATA cleared")
                    return@launch
                }
                val random = Random(20261014)
                val today = LocalDate.now()
                val zone = ZoneId.systemDefault()
                var sessions = 0
                var minutes = 0
                for (plan in plans) {
                    val subjectId = app.repository.saveSubject(
                        SubjectEntity(
                            name = plan.name,
                            colorIndex = plan.colorIndex,
                            weeklyGoalMinutes = plan.goalMinutes,
                            createdAt = today.minusDays(74).atStartOfDay(zone).toInstant().toEpochMilli(),
                        )
                    )
                    for (offset in 70L downTo 0L) {
                        val day = today.minusDays(offset)
                        if (day.dayOfWeek.value !in plan.weekdays) continue
                        if (random.nextFloat() < 0.35f) continue                 // not every planned day happens
                        if (day == today && random.nextFloat() < 0.5f) continue  // today is still in progress
                        val length = (plan.lengths.random(random) + listOf(-10, -5, 0, 0, 5, 10).random(random))
                            .coerceAtLeast(15)
                        val hour = plan.hours.random(random)
                        app.repository.saveSession(
                            SessionEntity(
                                subjectId = subjectId,
                                durationMinutes = length,
                                dateEpochDay = day.toEpochDay(),
                                startHour = hour,
                                loggedAt = day.atTime(LocalTime.of(hour % 24, listOf(5, 20, 40).random(random)))
                                    .atZone(zone).toInstant().toEpochMilli(),
                                notes = plan.notes.random(random),
                                source = if (random.nextFloat() < 0.35f) SessionEntity.SOURCE_TIMER
                                else SessionEntity.SOURCE_MANUAL,
                            )
                        )
                        sessions++
                        minutes += length
                    }
                }
                AppLog.i(AppLog.DB, "DEMO DATA: ${plans.size} subjects, $sessions sessions, $minutes minutes")
            } finally {
                pending.finish()
            }
        }
    }
}
