# Milestone — Study Progress Tracker

[![Build & Release APK](https://github.com/ratul-hossen/Milestone/actions/workflows/release.yml/badge.svg)](https://github.com/ratul-hossen/Milestone/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/ratul-hossen/Milestone?label=Release)](https://github.com/ratul-hossen/Milestone/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-26-3DDC84?logo=android&logoColor=white)](https://developer.android.com/studio/releases/platforms)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-37-3DDC84?logo=android&logoColor=white)](https://developer.android.com/studio/releases/platforms)
[![License: AGPL v3](https://img.shields.io/badge/License-AGPLv3-blue.svg)](LICENSE)

An **offline-first** Android app for students to track study time per subject, manage weekly goals, and get explainable on-device study insights — built from the Figma design *"Milestone — Study Progress Tracker"*.

The app requests **no network permission**, so your study history never leaves your device (aside from Android's own system backup if enabled in your device settings).

<p align="center">
  <img src="docs/figures/app_screens.png" alt="Milestone app screens overview" width="100%" />
</p>

---

## Download

Download the latest signed APK directly from [**GitHub Releases**](https://github.com/ratul-hossen/Milestone/releases):

1. Open the latest release (e.g. `Milestone v1.0`) and download `Milestone-<version>.apk`.
2. Enable **Install from unknown sources** on your Android device (Android 8.0+ / API 26+).
3. Install and launch **Milestone**.

---

## Technical Requirements & Implementation

| Requirement | Implementation in Milestone |
|---|---|
| **Language** | **Kotlin** (`2.2.10`) with Coroutines & `Flow` |
| **UI Framework** | **Jetpack Compose** with **Material 3** (`composeBom 2026.02.01`) and custom `Plus Jakarta Sans` typography |
| **Architecture** | **MVVM** — dedicated `ViewModel`s (`HomeViewModel`, `StatsViewModel`, `EditSessionViewModel`, `TimerViewModel`, `SubjectsViewModel`) exposing immutable `StateFlow` UI states |
| **Data Persistence** | **Room Library** (`2.8.4`) with 3 entities (`SubjectEntity`, `SessionEntity`, `ActiveTimerEntity`), reactive `Flow` DAOs (`SubjectDao`, `SessionDao`, `TimerDao`), and exported schema (`app/schemas`) |
| **Navigation** | **Navigation Compose** (`NavHost` & `NavHostController` in `MilestoneNavHost.kt`) with typed argument passing (`session/{sessionId}`, `subject/{subjectId}`, `edit?sessionId=...&subjectId=...`, `timer?subjectId=...`) |
| **State Management** | Reactive `MutableStateFlow` / `StateFlow` via `combine()` + `stateIn(WhileSubscribed(5_000))`, observed in Compose via `collectAsStateWithLifecycle()` for real-time UI updates |
| **Input Validation** | Prevents empty subject names and unselected subjects, validates numeric ranges (session duration `1–600` min, focus timer `5–180` min, break `0–30` min), blocks future session dates, and displays inline field errors |
| **User Feedback** | Centralized Material 3 `SnackbarHost` / `Snackbar` notifications for CRUD operations (add, edit, delete with **Undo** action, and validation error banners) |

---

## Features

- **Subject Management:** Create, edit, or delete subjects with unique case-insensitive names, 8 WCAG contrast-checked colour tags, and per-subject weekly hour goals.
- **Session Logging (Manual & Timer):**
  - **Manual entry:** Select subject, duration (`1–600` min with quick-pick chips), date (today or past), and optional notes, guarded by inline validation.
  - **Focus Timer:** Supports open-ended **Stopwatch** and configurable **Pomodoro** countdown (`5–180` min, up to 4 custom presets, `0–30` min break reminder, auto-save, vibration at zero, keep-screen-on). Timer state is persisted in Room using wall-clock timestamps so it survives app closure or process death.
- **History & Session Details:** Filter logs by subject and date range (`7D`, `30D`, `ALL`), swipe to delete with **Undo** Snackbar, inspect session metadata, or tap any subject to open its dedicated subject history page.
- **Progress Report & Analytics:** Multi-range study charts (`1W`, `1M`, `3M`, `6M`, `1Y`, `ALL`), period-over-period comparison, study streaks, daily averages, goal weeks, per-subject weekly watchlist, written *"What stands out"* summary, 100% subject distribution bar, and weekday/time-of-day heatmaps.
- **Explainable On-Device ML:** Every prediction includes a **"Why?"** bottom sheet showing exact feature inputs, weights, decision rules, and custom Compose `Canvas` charts (forecast trajectory, subject need bars, and duration histogram).

---

## Architecture

Milestone follows the official Android **MVVM** architecture with **Unidirectional Data Flow (UDF)**:

```text
ui/            Compose screens + ViewModels (one per screen), shared components, Material 3 theme
  ├─ navigation/  MilestoneNavHost (NavHost, NavController routes/args, centralized SnackbarHost)
  ├─ home/        HomeScreen + HomeViewModel (daily summary, streak, ML forecast & suggestion)
  ├─ history/     HistoryScreen + swipe-to-delete with Undo
  ├─ subjects/    SubjectsScreen + SubjectDetailScreen + SubjectEditor (validation & dialogs)
  ├─ session/     EditSessionScreen + EditSessionViewModel + SessionDetailScreen
  ├─ timer/       TimerScreen (Stopwatch / Pomodoro UI, presets, settings)
  └─ stats/       StatsScreen + StatsViewModel (custom Canvas analytics)
data/
  ├─ db/          Room entities (SubjectEntity, SessionEntity, ActiveTimerEntity), DAOs, MilestoneDatabase
  └─ repo/        StudyRepository (single source of truth), StudyMath (streaks, weekly summaries)
ml/            WeeklyForecaster, SubjectRecommender, DurationSuggester (+ assets/ml/*.json)
timer/         FocusTimer (Room-backed timer, notification, Pomodoro alarm), TimerPrefs
util/          AppLog (Logcat tags), date/time formatting
```

Dependencies are wired cleanly by hand in `MilestoneApp` (no external DI framework overhead needed at this scale).

---

## Machine Learning (On-Device, `ml/`)

All models are trained offline in reproducible Jupyter notebooks (`ml/0*.ipynb`, executed top-to-bottom) and exported as lightweight JSON parameters to `app/src/main/assets/ml/*.json` for zero-latency on-device inference:

| Notebook | Task & Algorithm | Dataset | Held-out Evaluation |
|---|---|---|---|
| `00_dataset_preprocessing.ipynb` | Downloads and cleans **Open University Learning Analytics Dataset** (OULAD, CC-BY 4.0) | Real (OULAD) | 21,471 enrolments kept; student-level split |
| `01_weekly_goal_forecast.ipynb` | **WeeklyForecaster:** Ridge regression predicting total study minutes by Sunday | OULAD | **38.6%** relative MAE vs **50.0%** pace baseline |
| `02_next_subject_recommender.ipynb` | **SubjectRecommender:** Calibrated Logistic regression $P(\text{study subject today})$, ranked by $\text{need} = \text{goal left} \times (1 - p)$ | OULAD (412 multi-module learners) | **ROC-AUC 0.795**, calibration error **0.007** |
| `03_session_duration_knn.ipynb` | **DurationSuggester:** Weighted $k$-NN vs per-subject baselines | Simulated logs | **Per-subject median** won (**18.81 min** MAE), so it ships |

Re-run the training pipeline and regenerate JSON assets:
```bash
cd ml && python build_notebooks.py && jupyter nbconvert --to notebook --execute --inplace 0*.ipynb
```

### Honest Limitations
- **Clicks vs. minutes:** OULAD records VLE clicks rather than minutes; the forecast and recommender use unit-free or unit-linear features so weights transfer, though clicks remain a proxy for study time.
- **Cold-start & personalisation:** The weekly forecast stays hidden for the first 14 days and blends global OULAD weights with a personal Ridge fit after 3 full weeks of local history.
- **Recommender framing:** Because the classifier does not beat *"same subject as yesterday"* on raw top-1 accuracy (79.7% vs 80.6%), it is used strictly for its calibrated probabilities to surface subjects most likely to be neglected.
- **Duration baseline:** Public timed-session datasets (e.g. BLS ATUS) block scripted downloads, so duration methods were benchmarked on simulated logs where the per-subject median outperformed $k$-NN and ships using only your local history.

---

## Known Gaps (Scope Choices)
- Weekly goals are stored as current targets rather than per-week historical snapshots, so *"weeks at goal"* in Stats evaluates past weeks against current targets (labelled in the UI).
- No push reminders, CSV export, subject archiving, dark theme, or manual start-time picker.
- A running stopwatch is capped at 10 hours; Pomodoro alarms are not rescheduled after a device reboot (the timer state itself persists in Room and can still be finished).
- Room database is at schema version `1`; add `AutoMigration`s and migration tests before altering tables.

---

## Debugging & Demo Data

### Logcat
Filter all app logs in Android Studio with `tag:Milestone` or via `adb`:
```bash
adb logcat -s Milestone.UI Milestone.DB Milestone.ML Milestone.Timer
```
`Milestone.ML` logs every model's feature inputs, weights, and decision (e.g. `Recommender: Biology(p=0.14, left=1.00, need=0.86), ... -> 'Biology'`).

### Demo Data (Debug Builds Only)
`app/src/debug` registers a broadcast receiver that populates 10 weeks of sample study sessions for testing and screenshots (excluded from release builds):
```bash
adb shell am broadcast -a com.milestone.app.DEMO_DATA -p com.milestone.app
adb shell am broadcast -a com.milestone.app.DEMO_DATA -p com.milestone.app --ez clear true
```

---

## Build & CI/CD

**Requirements:** Android Studio (AGP `9.4.1`, Gradle `9.6`, JDK `17+`), `minSdk 26`, `targetSdk 37`.

```bash
./gradlew assembleDebug        # Build debug APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # Run 21 JUnit 4 unit tests (ReportStatsTest & ModelsTest)
./gradlew assembleRelease      # Build release APK (uses KEYSTORE_PATH / PASSWORD / ALIAS env vars)
```

### Automated GitHub Actions Releases
Pushing any `v*` tag (e.g. `git tag v1.0 && git push origin v1.0`) triggers [`.github/workflows/release.yml`](.github/workflows/release.yml), which automatically builds a signed Release APK (`Milestone-<version>.apk`) and publishes it to **GitHub Releases**.

---

## Documentation

Full technical report (Coursework #3 — Individual Project):
- Word Document: [`docs/I26042435_final report.docx`](docs/I26042435_final%20report.docx)
- PDF Version: [`docs/I26042435_final report.pdf`](docs/I26042435_final%20report.pdf)

---

## License

Copyright (C) 2026 Ratul. Licensed under the **GNU Affero General Public License v3.0 only** (see [`LICENSE`](LICENSE)), with **additional attribution / no-misrepresentation terms** under AGPL Section 7 (see [`NOTICE`](NOTICE)).

Anyone who publishes this app or a modified version must:
- release their full source code under the same license,
- keep the credit *"Based on Milestone by Ratul"*, and
- not present it as their own original work or use the Milestone name or logo.

Third-party components (fonts, dataset, AndroidX libraries) retain their own licenses, listed in [`NOTICE`](NOTICE).
