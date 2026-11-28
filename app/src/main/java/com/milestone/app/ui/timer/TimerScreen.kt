package com.milestone.app.ui.timer

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.milestone.app.ui.theme.TitleLarge
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.milestone.app.MilestoneApp
import com.milestone.app.R
import com.milestone.app.data.db.ActiveTimerEntity
import com.milestone.app.data.db.SubjectEntity
import com.milestone.app.ml.StudyHistory
import com.milestone.app.timer.TimerSettings
import com.milestone.app.ui.UiMessage
import com.milestone.app.ui.appViewModel
import com.milestone.app.ui.components.EmptyState
import com.milestone.app.ui.components.FilterChip
import com.milestone.app.ui.components.OutlineButton
import com.milestone.app.ui.components.PlainButton
import com.milestone.app.ui.components.PrimaryButton
import com.milestone.app.ui.components.SectionLabel
import com.milestone.app.ui.components.MilestoneCard
import com.milestone.app.ui.components.TopBar
import com.milestone.app.ui.theme.BodyMedium
import com.milestone.app.ui.theme.Error
import com.milestone.app.ui.theme.Jakarta
import com.milestone.app.ui.theme.LabelLarge
import com.milestone.app.ui.theme.OnSurface
import com.milestone.app.ui.theme.OnSurfaceVariant
import com.milestone.app.ui.theme.Primary
import com.milestone.app.ui.theme.SurfaceContainerHigh
import com.milestone.app.ui.theme.SurfaceContainerLow
import com.milestone.app.ui.theme.OutlineText
import com.milestone.app.ui.theme.OutlineVariant
import com.milestone.app.ui.theme.OnPrimary
import com.milestone.app.ui.theme.TitleMedium
import com.milestone.app.ui.theme.LabelSmall
import com.milestone.app.ui.theme.subjectColor
import com.milestone.app.util.formatMinutes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import androidx.compose.ui.text.font.FontWeight

data class TimerUiState(
    val subjects: List<SubjectEntity> = emptyList(),
    val selectedSubjectId: Long? = null,
    /** null = stopwatch, otherwise Pomodoro length in minutes. */
    val pomodoroMinutes: Int? = 25,
    val timer: ActiveTimerEntity? = null,
    val settings: TimerSettings = TimerSettings(),
    val loading: Boolean = true,
)

class TimerViewModel(private val app: MilestoneApp, initialSubject: Long?) : ViewModel() {
    private val selection = MutableStateFlow(initialSubject)
    // The screen opens on the length used last time, so a custom habit (e.g. 90 min) is set only once.
    private val mode = MutableStateFlow(app.timerPrefs.current.lastMinutes)

    val state = combine(
        app.repository.subjects, app.timer.state, selection, mode, app.timerPrefs.settings,
    ) { subjects, timer, sel, mode, settings ->
        TimerUiState(
            subjects = subjects,
            selectedSubjectId = timer?.subjectId ?: sel ?: subjects.firstOrNull()?.id,
            pomodoroMinutes = if (timer != null) timer.targetMinutes else mode,
            timer = timer,
            settings = settings,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimerUiState())

    init {
        // With no subject passed in, preselect the "needs attention" suggestion.
        if (initialSubject == null) viewModelScope.launch {
            val subjects = app.repository.subjects.first()
            val sessions = app.repository.sessions.first()
            withContext(Dispatchers.Default) {
                app.insights.recommender.suggest(StudyHistory(subjects, sessions, LocalDate.now()))
            }?.let {
                if (selection.value == null) selection.value = it.subject.id
            }
        }
    }

    fun selectSubject(id: Long) = viewModelScope.launch {
        selection.value = id
        if (state.value.timer != null) app.timer.switchSubject(id)
    }

    fun selectMode(minutes: Int?) { if (state.value.timer == null) mode.value = minutes }

    // ---------------------------------------------------------------- customisation
    /** Picks a length that is not one of the chips yet and offers to keep it. */
    fun setCustomLength(minutes: Int) = selectMode(
        minutes.coerceIn(TimerSettings.MIN_MINUTES, TimerSettings.MAX_MINUTES))

    fun savePreset(minutes: Int) {
        app.timerPrefs.addPreset(minutes)
        app.messages.show(UiMessage("Saved ${minutes}m as a preset"))
    }

    fun removePreset(minutes: Int) {
        app.timerPrefs.removePreset(minutes)
        if (mode.value == minutes) mode.value = app.timerPrefs.current.presets.firstOrNull()
    }

    fun updateSettings(transform: (TimerSettings) -> TimerSettings) = app.timerPrefs.update(transform)

    fun start() = viewModelScope.launch {
        val s = state.value
        val subject = s.selectedSubjectId ?: return@launch
        app.timer.start(subject, if (s.pomodoroMinutes == null) ActiveTimerEntity.MODE_STOPWATCH else ActiveTimerEntity.MODE_POMODORO, s.pomodoroMinutes)
    }

    fun pause() = viewModelScope.launch { app.timer.pause() }
    fun resume() = viewModelScope.launch { app.timer.resume() }

    private var finishing = false

    /** [onDone] receives the saved session id (null when nothing was saved). */
    fun finish(onDone: (Long?) -> Unit) = viewModelScope.launch {
        if (finishing) return@launch   // a second tap must not save twice or pop the screen twice
        finishing = true
        val subjectName = state.value.subjects.firstOrNull { it.id == state.value.timer?.subjectId }?.name ?: "study"
        val saved = app.timer.finish()
        if (saved == null) {
            app.messages.show(UiMessage("Less than a minute, so nothing was saved"))
        } else {
            app.messages.show(UiMessage("Saved ${formatMinutes(saved.durationMinutes)} of $subjectName", "Undo") {
                app.repository.deleteSession(saved)
            })
        }
        onDone(saved?.id)
    }

    fun discard() = viewModelScope.launch { app.timer.discard() }

    companion object {
        fun factory(subjectId: Long?) = appViewModel { app, _ -> TimerViewModel(app, subjectId) }
    }
}

/** Live mm:ss (or h:mm:ss) text derived from the wall clock; recomposes once per second only while running. */
@Composable
fun TimerClock(t: ActiveTimerEntity, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val now = rememberTicker(t.isRunning)
    val shown = displayMs(t, now)
    Text(clock(shown), style = style.copy(fontFeatureSettings = "tnum"), color = color, modifier = modifier)
}

@Composable
private fun rememberTicker(running: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        now = System.currentTimeMillis()
        while (running) { delay(1_000L - System.currentTimeMillis() % 1_000L); now = System.currentTimeMillis() }
    }
    return now
}

/** Countdown shows time left; stopwatch shows time elapsed. */
private fun displayMs(t: ActiveTimerEntity, now: Long): Long {
    val elapsed = t.elapsedMs(now)
    return t.targetMinutes?.let { (it * 60_000L - elapsed).coerceAtLeast(0) } ?: elapsed
}

private fun clock(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
fun TimerScreen(
    subjectId: Long?,
    onBack: () -> Unit,
    onAddSubject: () -> Unit,
    onSaved: (sessionId: Long) -> Unit,
    vm: TimerViewModel = viewModel(factory = TimerViewModel.factory(subjectId)),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val t = state.timer
    val now = rememberTicker(t?.isRunning == true)
    val context = LocalContext.current
    var notificationsOn by remember { mutableStateOf(notificationsAllowed(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsOn = granted
        vm.start()
    }
    // Ask only when not yet granted (Android stops showing the prompt by itself after two refusals).
    val startWithPermission = {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsOn) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.start()
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    var customising by remember { mutableStateOf(false) }

    // Keep the screen awake while a session is actually running (and only then), if the student wants it.
    val view = LocalView.current
    val keepAwake = state.settings.keepScreenOn && t?.isRunning == true
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }
    val chipRow = rememberLazyListState()
    LaunchedEffect(state.selectedSubjectId, state.subjects.size) {
        // Make sure the preselected subject (e.g. from "Needs attention") is visible, not off-screen.
        val i = state.subjects.indexOfFirst { it.id == state.selectedSubjectId }
        if (i >= 0) chipRow.animateScrollToItem(i)
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Focus timer", onBack = onBack, actions = {
            IconButton(onClick = { customising = true }) {
                Icon(painterResource(R.drawable.ic_filter), contentDescription = "Timer settings", tint = OnSurface)
            }
        })
        if (!state.loading && state.subjects.isEmpty()) {
            EmptyState(R.drawable.ic_book, "No subjects yet", "Add a subject first, then time your study sessions.",
                "Add subject", onAddSubject)
            return@Column
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            SectionLabel("SUBJECT")
            LazyRow(state = chipRow, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.subjects, key = { it.id }) { s ->
                    FilterChip(s.name, s.id == state.selectedSubjectId, { vm.selectSubject(s.id) },
                        dotColor = subjectColor(s.colorIndex).accent)
                }
            }
            SectionLabel("MODE")
            val presets = state.settings.presets
            val custom = state.pomodoroMinutes?.takeIf { it !in presets }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets, key = { it }) { m ->
                    FilterChip("${m}m focus", state.pomodoroMinutes == m, { vm.selectMode(m) })
                }
                if (custom != null) item(key = "custom") { FilterChip("${custom}m focus", true, { }) }
                item(key = "stopwatch") {
                    FilterChip("Stopwatch", state.pomodoroMinutes == null, { vm.selectMode(null) })
                }
                item(key = "customise") {
                    FilterChip("Customise", false, { customising = true })
                }
            }
            if (t != null) Text("Mode is locked while the timer runs.", style = BodyMedium, color = OnSurfaceVariant)
            if (!notificationsOn && (state.pomodoroMinutes != null)) {
                Text("Notifications are off, so you won't get an alert when the Pomodoro ends while the app is closed. " +
                    "The session is still saved automatically.", style = BodyMedium, color = OnSurfaceVariant)
            }

            TimerDial(state, t)
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                t == null -> PrimaryButton("Start focusing", { startWithPermission() }, Modifier.fillMaxWidth(),
                    enabled = state.selectedSubjectId != null)
                else -> {
                    val done = t.targetMinutes != null && t.elapsedMs(now) >= t.targetMinutes * 60_000L
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!done) {
                            OutlineButton(if (t.isRunning) "Pause" else "Resume", { if (t.isRunning) vm.pause() else vm.resume() },
                                Modifier.weight(1f))
                        }
                        PrimaryButton("Finish & save", { vm.finish { id -> if (id != null) onSaved(id) else onBack() } },
                            Modifier.weight(1f), icon = R.drawable.ic_check_18)
                    }
                    PlainButton("Discard", { confirmDiscard = true }, Modifier.fillMaxWidth(), color = Error)
                }
            }
        }
    }

    if (customising) {
        TimerSettingsSheet(
            settings = state.settings,
            selected = state.pomodoroMinutes,
            locked = t != null,
            onPick = { vm.selectMode(it) },
            onCustom = { vm.setCustomLength(it) },
            onSavePreset = { vm.savePreset(it) },
            onRemovePreset = { vm.removePreset(it) },
            onChange = { vm.updateSettings(it) },
            onDismiss = { customising = false },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            containerColor = Color.White,
            title = { Text("Discard this timer?", style = TitleLarge, color = OnSurface) },
            text = { Text("The time on the clock won't be saved.", style = BodyMedium, color = OnSurfaceVariant) },
            confirmButton = { PlainButton("Discard", { confirmDiscard = false; vm.discard() }, color = Error) },
            dismissButton = { PlainButton("Keep timing", { confirmDiscard = false }) },
        )
    }
}

private fun notificationsAllowed(context: android.content.Context) = Build.VERSION.SDK_INT < 33 ||
    androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
    android.content.pm.PackageManager.PERMISSION_GRANTED

@Composable
private fun TimerDial(state: TimerUiState, t: ActiveTimerEntity?) {
    val subject = state.subjects.firstOrNull { it.id == state.selectedSubjectId }
    val accent = subject?.let { subjectColor(it.colorIndex).accent } ?: Primary
    val now = rememberTicker(t?.isRunning == true)
    val target = (t?.targetMinutes ?: state.pomodoroMinutes)?.times(60_000L)
    val elapsed = t?.elapsedMs(now) ?: 0L
    val progress = when {
        target != null -> (elapsed.toFloat() / target).coerceIn(0f, 1f)
        else -> ((elapsed % 3_600_000L) / 3_600_000f)   // stopwatch: one lap per hour
    }
    val shown = if (t == null) (target ?: 0L) else displayMs(t, now)
    val finished = target != null && t != null && elapsed >= target
    Box(Modifier.fillMaxWidth().height(280.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(260.dp)) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(SurfaceContainerHigh, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(accent, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            // No live region: announcing every second would flood TalkBack. Only completion is announced.
            modifier = Modifier.semantics(mergeDescendants = true) {
                if (finished) { liveRegion = LiveRegionMode.Polite; contentDescription = "Session complete" }
            }) {
            Text(
                clock(shown),
                style = TextStyle(fontFamily = Jakarta, fontWeight = FontWeight.ExtraBold, fontSize = 52.sp,
                    letterSpacing = (-1).sp, fontFeatureSettings = "tnum"),
                color = OnSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    t == null -> if (target == null) "Stopwatch" else "Ready"
                    finished -> "Session complete!"
                    !t.isRunning -> "Paused"
                    target != null -> "remaining · ${subject?.name.orEmpty()}"
                    else -> subject?.name.orEmpty()
                },
                style = LabelLarge, color = if (finished) Primary else OnSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------- customisation sheet

/**
 * "Customise" sheet: the focus length (any value from 5 to 180 minutes, saveable as a chip),
 * the break suggested afterwards, and three switches. Everything is written straight to
 * [TimerSettings] through [TimerPrefs], so the choice is still there next time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimerSettingsSheet(
    settings: TimerSettings,
    selected: Int?,
    locked: Boolean,
    onPick: (Int?) -> Unit,
    onCustom: (Int) -> Unit,
    onSavePreset: (Int) -> Unit,
    onRemovePreset: (Int) -> Unit,
    onChange: ((TimerSettings) -> TimerSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    // While a timer runs the length can't change, so the stepper edits a draft the student can keep as a preset.
    var minutes by remember { mutableStateOf(selected ?: settings.lastMinutes ?: 25) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Customise your timer", style = TitleLarge, color = OnSurface)

            SectionLabel("FOCUS LENGTH")
            MilestoneCard {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StepperButton("−", "5 minutes less", minutes > TimerSettings.MIN_MINUTES) {
                            minutes = (minutes - 5).coerceAtLeast(TimerSettings.MIN_MINUTES)
                            if (!locked) onCustom(minutes)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${minutes}m", style = TitleLarge, color = OnSurface)
                            Text("per focus session", style = LabelSmall, color = OnSurfaceVariant)
                        }
                        StepperButton("+", "5 minutes more", minutes < TimerSettings.MAX_MINUTES) {
                            minutes = (minutes + 5).coerceAtMost(TimerSettings.MAX_MINUTES)
                            if (!locked) onCustom(minutes)
                        }
                    }
                    if (locked) {
                        Text("The running timer keeps its own length; this one is used next time.",
                            style = BodyMedium, color = OnSurfaceVariant)
                    }
                    PrimaryButton(
                        if (minutes in settings.presets) "Already a preset" else "Save ${minutes}m as a preset",
                        { onSavePreset(minutes) },
                        Modifier.fillMaxWidth(),
                        enabled = minutes !in settings.presets && settings.presets.size < TimerSettings.MAX_PRESETS,
                    )
                    if (settings.presets.size >= TimerSettings.MAX_PRESETS && minutes !in settings.presets) {
                        Text("You already have ${TimerSettings.MAX_PRESETS} presets. Remove one below to add another.",
                            style = LabelSmall, color = OnSurfaceVariant)
                    }
                }
            }

            SectionLabel("YOUR PRESETS")
            MilestoneCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    settings.presets.forEachIndexed { i, m ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FilterChip("${m}m", selected == m, { minutes = m; if (!locked) onPick(m) })
                            Text(if (selected == m) "in use" else "tap to use", style = LabelSmall,
                                color = OnSurfaceVariant, modifier = Modifier.weight(1f))
                            // The last preset can't be removed: the student would be left with no Pomodoro at all.
                            if (settings.presets.size > 1) {
                                PlainButton("Remove", { onRemovePreset(m) }, color = Error)
                            }
                        }
                        if (i < settings.presets.lastIndex) HorizontalDivider(color = OutlineVariant)
                    }
                }
            }

            HorizontalDivider(color = OutlineVariant)
            SectionLabel("AFTER A SESSION")
            MilestoneCard {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Break reminder", style = TitleMedium, color = OnSurface)
                            Text(if (settings.breakMinutes == 0) "Off" else "Suggests a ${settings.breakMinutes}-minute break",
                                style = BodyMedium, color = OnSurfaceVariant)
                        }
                        StepperButton("−", "shorter break", settings.breakMinutes > 0) {
                            onChange { it.copy(breakMinutes = (it.breakMinutes - 5).coerceAtLeast(0)) }
                        }
                        StepperButton("+", "longer break", settings.breakMinutes < 30) {
                            onChange { it.copy(breakMinutes = (it.breakMinutes + 5).coerceAtMost(30)) }
                        }
                    }
                    HorizontalDivider(color = OutlineVariant)
                    SettingSwitch("Save automatically", "A finished Pomodoro is logged without asking.",
                        settings.autoSave) { on -> onChange { it.copy(autoSave = on) } }
                    SettingSwitch("Vibrate when it ends", "A short buzz at zero, even if the screen is off.",
                        settings.vibrate) { on -> onChange { it.copy(vibrate = on) } }
                    SettingSwitch("Keep the screen on", "While the timer is open and running.",
                        settings.keepScreenOn) { on -> onChange { it.copy(keepScreenOn = on) } }
                }
            }
            PlainButton("Done", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun StepperButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
            .background(if (enabled) SurfaceContainerHigh else SurfaceContainerLow)
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = TitleLarge, color = if (enabled) OnSurface else OutlineText)
    }
}

@Composable
private fun SettingSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = LabelLarge, color = OnSurface)
            Text(detail, style = LabelSmall, color = OnSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnPrimary,
                checkedTrackColor = Primary,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = SurfaceContainerHigh,
            ),
        )
    }
}
