Dr. Unslopovich's diagnosis
Verdict: A calm app with its own face, let down by gray text you can barely read and a forecast that predicts your month from zero days of data.
Stack: Kotlin, Jetpack Compose, Material 3 with custom HosColorTokens; Android phone only
Reviewed: Onboarding (3 pages), Home, Budget, Habits, Tasks, all empty after a fresh install. Running app on a physical phone (1080x2400) in dark, light, and font scale 2.0. Top tasks: log money from Home, check off today's habits and tasks.
Score: 17/24 Outpatient  Task path 3 · Truth 3 · Native fit 3 · States 3 · Access 2 · Specificity 3
Performance: Not profiled. No static leads worth reporting: main lists are LazyColumn with keys; the 5 unvirtualized-list hits are forms or Settings.

Noticeable
- ui/theme/Color.kt:27 `faint` (#A19786) is used as text in 85 places, at 2.4:1 on bg and 2.6:1 on card in light mode (dark: 3.7:1). Examples: "2 days to 1 Dec", the forecast line, unselected nav icons (2.15:1 on surface). Sage link text ("History", "New task", "Examples") is 3.1:1, and onSage on a sage button ("Create life goal") is 3.4:1. High contrast mode fixes it, but it is opt-in and the defaults fail AA. -> Darken light `faint` to about #7A7062 and `sage` to about #5F6E45 (check against 4.5:1 on card and bg), and keep `faint` for hairlines and disabled states only.
- feature/home/ForecastCard.kt:36 "Safe to spend today" and "you'll have about X left by 30 Nov" are computed from 30 days of history even when there are none. On day one with a real balance it says the whole balance will be left at payday, which is a guess shown as a fact. With a zero balance it shows ৳0 in terra as a warning. -> Below about 7 days of recorded expenses, show "Needs a week of spending to forecast" instead of the numbers.
- feature/home/HomeScreen.kt:171 Only the first item (DayHeader:337) gets statusBarsPadding. When you scroll, card text runs under the clock and status icons ("Safe to spend today" collides with 1:55 in the dark screenshot). -> Add a status-bar-height bg scrim above the LazyColumn, or use `Modifier.windowInsetsPadding(WindowInsets.statusBars)` on the list, with contentPadding for the header.
- feature/habits/HabitsScreen.kt:127 Four unlabeled icon actions; "Sort" uses the bar-chart icon, which reads as stats, and a flag means "Quit trackers & challenges". -> Use a sort icon for Sort; move Growth and Goals into a single overflow menu, or keep them and give them clearer icons.
- HosApp.kt:349 Switching tabs uses popUpTo without saveState/restoreState, so going back to Budget or Tasks resets the scroll position, filter chip, and date. A returning user who checks Tasks and comes back to Budget loses their place. -> `popUpTo(startId) { saveState = true }; launchSingleTop = true; restoreState = true`.

Minor
- feature/home/HomeScreen.kt:197 Sparkle icon on "Year in review", and on HabitsScreen.kt:130 "Now · Morning". The app also uses ✨ to mean Gemini, so the sparkle means two things. -> Keep ✨ for Gemini only; use calendar and clock icons here.
- feature/tasks/TasksScreen.kt:307 Sparkle in the "All clear" empty state, same reason. -> A check or the list icon.
- feature/home/QuickAddBox.kt:218 "Examples" is a 12sp text link with 4dp padding, a tap target well under 48dp. -> `.minTapTarget()`.
- Home DayHeader: the "0/0" ring shows next to "Nothing scheduled today". -> Hide the ring when nothing is scheduled.
- Habits empty state shows "Show archived" when nothing is archived. -> Show it only when an archived habit exists.
- Onboarding page dots have no semantics, and the goal field's floating label is the example text "e.g. Be healthy and strong". -> Label it "Life goal" with the example as the placeholder; give the dots "Page 2 of 3" semantics.
- Font scale 2.0: "earned in November" truncates to "earned in N…" on the Add and Spend tiles. -> Allow 2 lines.

Ask first
- HosApp.kt:310 Unselected bottom-nav tabs are icons only; the label appears only on the selected tab. A first-time user has to guess that the target icon means Habits. -> Show labels on all five tabs (small, under or beside the icon). This changes the look of the nav, so it is your call.

Waived
- emoji-icon (core/notifications/Reminders.kt:227): mood faces are the content of the mood check-in, not icons standing in for UI.
- sparkle-icon on the Gemini controls (QuickAddBox, TaskEditor, Review, Settings): opt-in, hidden until you add a key, and never in the path of the core task. The sparkle there means AI and is honest.
- status-dot hits (BudgetScreen:344, HabitWidgets:102, TasksScreen:521, Components:191): calendar dots that mark days with records or tasks, with contentDescription. They are statuses.

Worth keeping
- Palette and type: sand, sage, and terra, plus the serif date header. Cover the name and this still is not a bank or fitness template.
- Local voice: ৳ default, "bank, bKash, savings", "Habits grow from life goals".
- Natural-language quick add on Home and Tasks, with voice input. It is the fastest path to every core task.
- Empty states that say what to do next, with one button.
- High contrast, stronger borders, and reduced-motion settings, and predictive back turned on.
- Large text: layout reflows and nothing clips except the one tile caption.

Not checked
- Performance not profiled.
- Screens with real data (long lists, many habits); only the empty states were seen.
- TalkBack walkthrough: labels were checked in code, not with a screen reader.
- Tablet or foldable widths; Material You dynamic color variant.
- A thin white vertical bar at the top left of every screenshot, including onboarding. Probably a system or overlay app, not HOS; not investigated.
