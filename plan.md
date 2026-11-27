# HOS — Personal life OS (Budget · Habits · Tasks) — Android native plan

## Context
New app in empty `/home/badhon/Documents/HOS`. One offline app combining money tracking, goal-driven habits and tasks, with a Home dashboard. Must be fast/smooth on low-end devices and copy the design + architecture decisions of `/home/badhon/Documents/dhikr`. Feature inspiration: oinkoin (budget), uhabits / Loop (habits), Tasks.org-style open-source task manager (tasks).

User decisions: multiple wallets; English only (keep strings in `strings.xml` so adding a locale later is cheap); hierarchy **Life Goal → Habit → (optional) Task**; backup = local JSON + CSV, no accounts.

## 1. Tech stack (copy dhikr exactly)
- Kotlin 2.3.20, Compose BOM 2026.08.00, Material 3, `material-icons-core` only + hand-drawn Lucide-style `ImageVector`s (stroke 2.75, round caps) — copy `dhikr/app/src/main/java/com/dhikr/app/ui/NavIcons.kt` pattern.
- compileSdk/targetSdk 37, minSdk 24, JVM 17, AGP 9.3.0, KSP 2.3.11.
- Copy `dhikr/gradle/libs.versions.toml`, drop: credentials, googleid, play-services-auth, security-crypto (no Drive), appcompat (no in-app language).
- Room 2.8.4 (KSP, `exportSchema = true`, **explicit migrations only — never destructive**, user data is irreplaceable), DataStore prefs, navigation-compose, coroutines, kotlinx-serialization (backup), profileinstaller.
- No DI framework: `HosApplication` holds lazy `database` + `applicationScope` (SupervisorJob + Default); ViewModels have nested `Factory` (dhikr `DhikrApplication.kt`, `DhikrApp.kt` pattern).
- Reminders: AlarmManager + BroadcastReceivers + BootReceiver (copy `dhikr/.../core/notifications/ReminderScheduler.kt`, `ReminderReceiver.kt`, `BootReceiver.kt`). No WorkManager, no polling.
- Widgets: RemoteViews `AppWidgetProvider` (dhikr `core/widget/` pattern), no Glance.
- Modules: `:app`, `:baselineprofile`, `:benchmark` (copy dhikr module setup + `BenchmarkTags.kt`).
- Package `com.hos.app` (confirm name before scaffold).

## 2. Structure (single `:app`, package layering like dhikr)
```
com.hos.app/
  MainActivity, HosApplication, HosApp (NavHost + Scaffold + HosBottomNav)
  core/database/{dao,entity,migration,seed}  core/datastore  core/notifications
  core/backup  core/widget  core/money (formatting, expression eval)  core/time (day boundary, recurrence)
  feature/home  feature/budget  feature/goals  feature/habits  feature/tasks  feature/settings  feature/onboarding
  ui/ (A11y, Motion, RevealWhenLoaded, Snackbar, UnsavedChangesGuard, icons)  ui/theme/ (Color, DynamicColors, Shape, Type, Theme)
```
MVVM + concrete repositories, no use-case layer. `data class XUiState(isLoaded=false,…)`, `combine(...).stateIn(viewModelScope, WhileSubscribed(5000), XUiState())`, `collectAsStateWithLifecycle`. Writes that must survive screen close run on `applicationScope`.

## 3. Design system (copy dhikr `ui/theme/*`, `ui/Motion.kt`, `design/README.md`)
- Custom `HosColorTokens` (bg, surface, card, text, dim, faint, line, track, sage, sageSoft, sageMid, terra, terraSoft, onSage) with dhikr hex values; high-contrast variants, `withStrongBorders()`, Material You mapping, theme modes SYSTEM/LIGHT/DARK/AUTO_TIME, 14-token crossfade.
- Semantic money colors: income = sage, expense = terra (no new reds/greens).
- Fonts: Figtree everywhere; Caprasimo for big numbers (balance on Home, habit score). Drop Arabic/Bangla fonts.
- Shapes: Pill 999dp, Card 28dp, Dialog 30dp, ListRow 22dp. Gutter 16dp, min tap 44dp, tonal surfaces no shadows.
- Motion: 120/160/300/340ms, `CubicBezierEasing(0.2,0.7,0.3,1)`, reduced-motion → snap, `animatedFill()` for rings/bars, `revealWhenLoaded`.
- Bottom nav: dhikr `DhikrBottomNav` custom Row — selected = sageSoft pill with expanding label. 5 tabs: **Home · Budget · Habits · Tasks · Settings**. Re-tap = scroll top. Tab-index slide transitions.
- Tone: calm, minimal. No badges, no aggressive streak shaming, no heavy gradients/images (dhikr plan.md §56). Optional subtle confetti off by default.

## 4. Data model (Room)
**Money**
- `Wallet(id, name, icon, color, currency, initialAmountMinor, isArchived, isHidden, isDefault, sortOrder)` — balance computed.
- `Category(id, name, icon, color, type EXPENSE|INCOME, isArchived, sortOrder)` — seed defaults.
- `Transaction(id, type EXPENSE|INCOME|TRANSFER, amountMinor: Long, walletId, toWalletId?, toAmountMinor?, categoryId?, title, note, dateUtc, zone, recurrenceId?)` index (dateUtc), (walletId), (categoryId).
- `TransactionTag(transactionId, tag)`.
- `RecurringPattern(id, …transaction template, period, customValue, customUnit, endDate?, lastGenerated)` — oinkoin `RecurrentPeriod` set.
- `Budget(id, name, type EXPENSE|SAVING, targetMinor, startDate, endDate?, period?, customValue?, customUnit?, categoryIds, tags, walletIds, categoryTagOr, tagOr, alertAtPercent, isArchived)`.
- Money stored as `Long` minor units (no floating point).

**Goals / Habits** (Loop model)
- `LifeGoal(id, title, why, icon, color, targetDate?, isArchived, sortOrder)`.
- `Habit(id, goalId NOT NULL FK, name, question, description, color, type YES_NO|NUMERICAL, targetType AT_LEAST|AT_MOST, targetValue, unit, freqNum, freqDen, priority 1..4, reminderHour?, reminderMin?, reminderDays bitmask, isArchived, position)`.
- `HabitEntry(habitId, date, value Int (×1000 for numerical), notes)` PK(habitId,date). States UNKNOWN/NO/YES_AUTO/YES_MANUAL/SKIP.
- Derived (not stored, cached in memory per habit): computed entries (YES_AUTO intervals), score, streaks.

**Tasks** (Tasks.org-style)
- `Task(id, title, notes, priority 1..4 (P1 highest), dueDate?, dueTime?, startDate?, habitId? FK, parentId? (subtasks), listId?, recurrence rule?, recurFromCompletion: Bool, reminderAt?, estimatedMin?, completedAt?, deletedAt?, position, createdAt)` index (dueDate, completedAt), (habitId), (parentId).
- `TaskList(id, name, color, icon, sortOrder)` (e.g. Inbox, Work, Personal).
- `TaskTag(taskId, tag)`.

Hierarchy rule: Habit requires Goal; Task optionally under Habit (inherits goal through it). Deleting a goal → must reassign or archive its habits (confirm dialog); deleting a habit → its tasks unlinked, not deleted.

## 5. Features by section

### 5.1 Home (`feature/home`) — order fixed per spec
1. **Money card**: total balance across non-hidden wallets (main currency, Caprasimo), month income/expense mini line, **Add** (income) and **Spend** (expense) pill buttons → quick-entry sheet; **last 3 transactions** list, "See all" → Budget.
2. **Tasks today card**: "X done · Y left" + progress ring (due today + overdue).
3. **Top 5 tasks today**: sorted priority asc, then dueTime, then position; checkbox completes inline (undo snackbar).
4. **Habits stat strip**: done today / due today, average score of active habits, best current streak.
5. **Top 5 habits today**: due-today habits by priority then position; tap toggles (Loop cycle), long-press opens value/notes dialog; numerical → number sheet.
- Optional backup-stale nudge (dhikr `BackupNudge.kt`: 14 days, 7-day snooze).
- One `HomeViewModel` combining 4 lightweight Flows (indexed queries, LIMIT 3/5) — no full-table loads.

### 5.2 Budget (`feature/budget`) — oinkoin inspired
- Sub-tabs (segmented pill): **Records · Budgets · Stats**; wallets + categories reachable from top bar.
- Records: grouped by day cards with daily totals, month switcher (prev/next + custom range), search, filter sheet (category/tag/wallet, any/all), long-press multi-select (delete, move wallet).
- Add/edit: custom keypad with expression eval (`12+5`, oinkoin `evaluate_expression.dart` logic), type tabs Expense/Income/Transfer, category grid, wallet chip, date/time, tags, note, title suggestions, repeat option.
- Wallets: list with balances, add/edit/archive/hide, transfer with exchange rate, per-wallet currency, manual conversion rates.
- Categories: icon+color picker, archive, drag reorder, seed defaults.
- Recurring records: generated on app start + day change (no background job), list/edit patterns.
- Budgets: expense/saving, recurring cycles (copy oinkoin `Budget.currentCycle` incl. month-end clamping), filters by category/tag/wallet with OR/AND, detail with cycle prev/next arrows + matching records, transfer side rule (oinkoin `transferBudgetSide`).
- **Beyond oinkoin**: alert notification at `alertAtPercent` (e.g. 80%) and at 100% — checked on transaction insert, not polled; "safe to spend per day" = remaining ÷ days left in cycle.
- Stats: category donut, income vs expense bars by day/week/month/year, balance trend line, tag breakdown, drill-down to records. Charts drawn with Compose `Canvas` (no chart lib).

### 5.3 Habits (`feature/goals` + `feature/habits`) — Loop inspired
- Habits tab top: horizontal **Life Goal chips** (All + each goal) + "Manage goals".
- **Onboarding/empty rule**: "New habit" when no goal exists → goal creation sheet first, then returns to habit form with goal preselected. Habit form goal field mandatory.
- Goal screen: title, why/motivation, color, icon, optional target date; detail shows its habits, avg score ring, linked tasks (via habits) open/done counts.
- Habit list row: score ring + name + checkmark panel of last 5 days (Loop `CheckmarkPanel`), haptic toggle, drag reorder, long-press multi-select (archive, color, move goal, delete).
- Types: Yes/No and Measurable (at least / at most, unit, target).
- Frequency: every day, every X days, X/week, X/month, X in Y days.
- Entry states incl. SKIP and YES_AUTO (port `EntryList.recomputeFrom` intervals + `snapIntervalsTogether`); settings toggles for skip & unknown.
- Score: port Loop formula `multiplier = 0.5^(sqrt(freq)/13)`, `score = prev*m + v*(1-m)` with Loop's windowed checkmark value; streaks from completed runs.
- Habit detail: overview (score, Δ month/year, total), score line chart (bucket day/week/month/quarter/year), history heatmap (editable), bar chart, weekday frequency grid, best streaks bars, notes, linked tasks list + "add task to this habit".
- Reminders: time + weekdays, notification with question text, Yes/No actions (Enter for numerical), re-armed after boot/time change.
- Sort: manual/name/score/priority/status; show/hide archived & completed.
- Settings: first day of week, day-start offset (midnight delay).

### 5.4 Tasks (`feature/tasks`) — Tasks.org-style
- Smart views (chips): **Today** (due ≤ today, incl. overdue), **Upcoming** (grouped by date), **Inbox** (no date), **All**, **Completed**; plus user lists.
- Quick add bar with natural-ish parsing kept small: `!1..!4` priority, `#tag`, `today/tomorrow` keywords. (shortcut: keyword set only, full NLP later if asked)
- Task fields: title, notes, priority P1–P4 (colored flag), due date/time, start date, list, tags, optional **parent habit** picker (shows its goal), subtasks (one level), reminder, repeat (daily/weekly/monthly/yearly/custom, from due or from completion), estimate.
- Swipe right = complete, swipe left = reschedule sheet (today/tomorrow/next week/pick); undo snackbar.
- Overdue section, drag reorder within a day, sort by priority/due/created/manual.
- Search, filter by list/tag/priority/habit.
- Completing a recurring task creates next occurrence.
- Task reminders via same AlarmManager scheduler.

### 5.5 Settings (`feature/settings`) — dhikr accordion of `SettingsSection` cards
- Appearance: theme mode + AUTO_TIME, dynamic color, high contrast, strong borders, reduced motion.
- Money: main currency + symbol position, decimals, separators, first day of month, privacy mode (hide amounts), enable budgets.
- Habits: first day of week, day-start offset, skip/unknown toggles, short-toggle swap.
- Tasks: default list, default reminder time, show completed.
- Notifications: per-category toggles, blocked hint (dhikr `NotificationsOffHint.kt`).
- Data: export JSON (everything), import JSON (validate version + schema, replace or merge confirm), CSV export (transactions, habit entries, tasks), local auto-backup with retention (dhikr `LocalAutoBackup.kt`/`AutoBackupPolicy.kt`), delete all data (double confirm).
- App lock (biometric/PIN) — **phase 3**, optional.
- About, privacy policy.

### 5.6 Cross-cutting
- Onboarding pager (dhikr `OnboardingScreen.kt`): theme pick → create first life goal (skippable) → main currency + first wallet.
- Widgets (phase 3): Balance + quick add, Today tasks, Habit checkmark.
- Launcher shortcuts: Add expense, Add task. Quick Settings tile: quick spend (phase 3).
- Accessibility: content descriptions, 44dp targets, TalkBack labels on rings/charts.

## 6. Performance rules (dhikr plan.md §47–52, §66)
- R8 + shrinkResources, benchmark build type, baseline profile generated from Home → each tab → add transaction → toggle habit → complete task.
- Keyed `LazyColumn`s, `@Immutable` UI models, `derivedStateOf` for computed views.
- Indexed queries, aggregation in SQL (SUM/GROUP BY), LIMITs on Home; no N+1.
- Habit score/streak computed off main thread, cached per habit, invalidated on entry change for that habit only.
- Startup: only Home's queries; recurring-record generation + alarm reconciliation on `applicationScope` after first frame.
- Macrobenchmarks: startup, tab switch, records scroll, habit toggle. No perf claim without numbers.

## 7. Phases
1. **Foundation**: gradle/modules, theme + nav + motion copied from dhikr, Room schema v1 with exported schema, DataStore, onboarding.
2. **Budget core**: wallets, categories, transactions, keypad, records list, Home money card.
3. **Goals + Habits core**: goals, habit CRUD (goal required), entries, score/streak port + unit tests, list panel, Home habit cards.
4. **Tasks core**: CRUD, smart views, priority, subtasks, habit link, recurrence, Home task cards.
5. **Reminders**: habit + task + budget alerts, boot re-arm.
6. **Depth**: budgets, recurring records, stats charts, habit detail charts, search/filter.
7. **Data**: JSON backup/import, CSV, auto-backup.
8. **Polish**: widgets, shortcuts, baseline profile, benchmarks, a11y pass, app lock.

## 8. Tests / verification
- JVM unit tests: Loop score + YES_AUTO interval port (golden values copied from uhabits core tests), streaks, budget cycle (month-end clamp, recurring), budget matching incl. transfers, expression evaluator, task recurrence next-date, money minor-unit formatting, backup round-trip (export → import → equal).
- Room migration test per schema bump (`MigrationTestHelper`).
- Compose UI smoke: Home renders 3 tx / 5 tasks / 5 habits from seeded DB; habit creation blocked without goal.
- Manual on device: `./gradlew installDebug`, run onboarding, add expense/income/transfer, verify Home balance; create goal → habit → task under habit; toggle from Home; reminder fires and notification action marks habit; reboot re-arms alarms; export/import JSON.
- `./gradlew :benchmark:connectedBenchmarkAndroidTest` before/after baseline profile.

## Open (confirm at scaffold)
- App display name + package (`com.hos.app` assumed).
- Default currency (assume BDT ৳, changeable).
