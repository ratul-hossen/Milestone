package com.milestone.app.timer

import android.content.Context
import com.milestone.app.util.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the focus timer is set up. Saved in SharedPreferences, so it survives restarts. */
data class TimerSettings(
    /** Pomodoro lengths offered as chips on the timer screen (minutes, 5–180). */
    val presets: List<Int> = DEFAULT_PRESETS,
    /** Length used the last time the timer was started; the screen opens on it. */
    val lastMinutes: Int? = 25,
    /** Minutes of break suggested after a Pomodoro; 0 turns the suggestion off. */
    val breakMinutes: Int = 5,
    /** Keep the screen awake while the timer is on screen and running. */
    val keepScreenOn: Boolean = true,
    /** Vibrate when a Pomodoro reaches zero. */
    val vibrate: Boolean = true,
    /** Save the session automatically when a Pomodoro ends; off = ask on the timer screen. */
    val autoSave: Boolean = true,
) {
    companion object {
        val DEFAULT_PRESETS = listOf(25, 50)
        const val MIN_MINUTES = 5
        const val MAX_MINUTES = 180
        const val MAX_PRESETS = 4
    }
}

/**
 * Store for [TimerSettings].
 *
 * It is a plain SharedPreferences file read once at start-up and then kept in a [StateFlow], so the
 * timer screen can collect it like any other state and the broadcast receiver (which has no
 * ViewModel) can read the current values synchronously when a Pomodoro ends.
 */
class TimerPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("timer", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<TimerSettings> = _settings.asStateFlow()

    val current: TimerSettings get() = _settings.value

    private fun read(): TimerSettings {
        val saved = prefs.getString("presets", null)
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in TimerSettings.MIN_MINUTES..TimerSettings.MAX_MINUTES }
            ?.distinct()
            ?.sorted()
        return TimerSettings(
            presets = saved?.takeIf { it.isNotEmpty() } ?: TimerSettings.DEFAULT_PRESETS,
            lastMinutes = prefs.getInt("lastMinutes", 25).takeIf { it > 0 },
            breakMinutes = prefs.getInt("breakMinutes", 5),
            keepScreenOn = prefs.getBoolean("keepScreenOn", true),
            vibrate = prefs.getBoolean("vibrate", true),
            autoSave = prefs.getBoolean("autoSave", true),
        )
    }

    private fun write(s: TimerSettings) {
        prefs.edit()
            .putString("presets", s.presets.joinToString(","))
            .putInt("lastMinutes", s.lastMinutes ?: 0)
            .putInt("breakMinutes", s.breakMinutes)
            .putBoolean("keepScreenOn", s.keepScreenOn)
            .putBoolean("vibrate", s.vibrate)
            .putBoolean("autoSave", s.autoSave)
            .apply()
        _settings.value = s
        AppLog.d(AppLog.TIMER, "Settings saved: $s")
    }

    fun update(transform: (TimerSettings) -> TimerSettings) = write(transform(current))

    /** Adds a custom length to the chips (oldest custom one drops out), keeping the list sorted. */
    fun addPreset(minutes: Int) {
        val m = minutes.coerceIn(TimerSettings.MIN_MINUTES, TimerSettings.MAX_MINUTES)
        update { s ->
            if (m in s.presets) s
            else s.copy(presets = (s.presets + m).takeLast(TimerSettings.MAX_PRESETS).sorted())
        }
    }

    fun removePreset(minutes: Int) = update { s ->
        // Never leave the student with no Pomodoro option at all.
        if (s.presets.size <= 1) s else s.copy(presets = s.presets - minutes)
    }

    fun rememberLast(minutes: Int?) = update { it.copy(lastMinutes = minutes) }
}
