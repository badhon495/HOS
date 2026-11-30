# HOS: what users want and how to make it better

Research date: 2026-11-29. Sources are app store listings and reviews, review roundups, and a few research papers (links at the bottom). Most sources describe what developers ship, not what users asked for, so treat this as direction, not proof. Where a review quotes a user directly, that is noted.

Status key:
- **Have**: HOS already does this (checked in the code).
- **Improve**: HOS has part of it.
- **New**: HOS does not have it yet.

---

## 1. Themes that apply to the whole app

| What users want | Status | How to make HOS better |
|---|---|---|
| Logging in one tap, not three screens | Improve | Count taps for the 5 most common actions (add expense, check a habit, add a task, log a prayer, log an urge). Anything above 2 taps gets a shortcut: widget button, Quick Settings tile, notification action or long-press on the bottom nav. |
| Works offline, data stays on the phone | Have | Say it on the onboarding screen and in the Play Store listing. It is a selling point that competitors advertise. |
| Simple, clean screens. Users praise simplicity and complain when apps grow "too many features" | Improve | Feature switches already exist. Add a "Simple mode" preset in onboarding that turns off Debts, Fun money, Routines and Forecast, so new users start small. |
| No paywalls, no ads | Have | Keep it. Paywalls and misleading trials are the top complaint against Todoist, PocketGuard and YNAB. |
| Bugs and data loss after updates are the most damaging reviews | Improve | Keep the Room migration tests. Add a backup that runs automatically before each app update (on first launch of a new version code). |
| Habits, tasks and goals connected, not separate apps | Have | Goal, Habit and Task already link. Show the link more: on a task, show which habit and goal it serves; on Home, show "this week moved Goal X forward by N". |
| Home screen widgets and lock screen access | Improve | Balance, Tasks and Habit widgets exist. Add a prayer or next-prayer widget and a quick-add widget (one button that opens the quick-add box). |
| Sync across devices | New | Without accounts, the cheapest path is an encrypted backup file in a folder the user picks (Google Drive or Syncthing folder through the Storage Access Framework) that is written on change and read on start. Full live sync is not worth it for a one-person app. |

## 2. Budget

| What users want | Status | How to make HOS better |
|---|---|---|
| Automatic tracking instead of typing every expense (top request in reviews) | New | **Read bKash, Nagad, Rocket and bank SMS or notifications** and turn them into draft records the user confirms with one tap. Almost no app supports bKash or Nagad; only one open-source project (Finenzo) does. This would be HOS's strongest money feature in Bangladesh. Use a NotificationListenerService (no READ_SMS permission, which Play restricts), and keep parsing on-device. |
| Budget per category | Have | Budgets tab covers it. |
| Month that starts on payday or card billing date (direct user quote) | Have | `monthStartDay` exists. Make it visible in the Budgets tab header ("Month runs 25 Oct to 24 Nov"), so users know it is set. |
| Net worth tracking (direct user quote) | Have | Make sure debts owed to the user and savings show inside net worth, and add a monthly net worth line chart in Stats. |
| Correct categories without fixing each one | Improve | Learn from history: if "icecream" was Food last time, suggest Food next time. The screenshot shows two "Uncategorised" records, so this gap is real. |
| Shared money with a partner or family | New | Out of scope without accounts. A lighter version: "split with" on a record that creates a debt entry for the other person (Debts already supports shares in splits, so this may only need a clearer entry point). |
| Quick entry from widgets and watch | Improve | Quick Spend tile and Favourites exist. Add favourites as buttons on the Balance widget. |
| Clear warnings before overspending | Improve | Budget alerts exist. Add a "you can spend ৳X per day for the rest of the month" line on the Budget tab (Forecast already computes this on Home). |
| Negative wallet balances shown without explanation (seen in screenshot: Cash −৳7,108) | Improve | When a wallet goes negative, show a hint: "Cash is below zero. Did you forget an income or a starting balance?" with a button to set the starting balance. |

## 3. Habits

| What users want | Status | How to make HOS better |
|---|---|---|
| Flexible schedules: specific days, X times per week, X times per day (most requested on Habitify's public board) | Check | Confirm "3 times a week" and "twice a day" both work. If weekly targets exist, add weekly and monthly streaks, not only daily ones. |
| Habit end dates (top upvoted on Habitify's board) | Check | Add an optional end date, for 30-day challenges and Ramadan. Challenges exist, so this may already be covered. |
| Streaks that do not punish one missed day | Have | Streak freeze and skip exist. Research (Lally 2010) suggests one missed day does not undo habit formation. Show "92% this month" next to the streak, so one miss does not feel like a reset to zero. |
| Dependency on the app: people drop the habit when they drop the app (Renfree et al.) | New | Add a "graduate" action: when a habit has been done 60+ days at 85%+, offer to move it to a weekly check instead of daily. That fades the app out instead of the habit. |
| Reminders that adapt | Improve | Reminders are fixed times now. Simple adaptive version: if a habit is usually checked at 9 PM, suggest moving the reminder to 8:45 PM. |
| More icons, night-time slot (top upvoted on Habitify's board) | Check | Group habits by Morning, Afternoon, Evening and Night on the Habits screen. |

## 4. Tasks

| What users want | Status | How to make HOS better |
|---|---|---|
| A reminder time separate from the due date (direct user quote about Todoist) | Check | Allow "due Friday, remind me Thursday 8 PM". |
| Start dates, so tasks stay hidden until they matter (Todoist reviewers) | New | Add an optional start date; hide the task from Today until then. |
| Recurring task moves to the next date when completed (direct user quote about Microsoft To Do) | Check | Confirm completing a repeating task creates the next one immediately and does not leave it stuck as done. |
| Filter to one type of task at a time (Capterra reviewer) | Improve | Add filter chips on Tasks: by goal, by tag, by priority. |
| AI help to sort and prioritise | Improve | Gemini formatting exists in quick add. Add "plan my day": send today's tasks (titles only, with consent) and get a suggested order. Keep it optional and off by default. |
| Features hidden behind gestures users can't remember | Improve | Every long-press and swipe action should also be reachable from a visible menu. |

## 5. Prayer and deen

| What users want | Status | How to make HOS better |
|---|---|---|
| Prayer times filled in from location, not typed by hand (direct user quote, Salah Diary review) | Check | Prayer reminders exist. Confirm times are calculated from location with a choice of method (Karachi is standard in Bangladesh) and Asr madhab. |
| Mark each prayer as on time, late, missed or at the mosque | Check | Most salah trackers have this. It also feeds better stats than done or not done. |
| **Qada counter**: estimate missed prayers over past years and pay them back with a daily target | New | Found in many salah apps, missing in HOS. Fits the existing habits model: a "Qada" tracker with a total count and a daily goal (for example 1 extra Fajr per day), with progress and an estimated finish date. |
| Exempt days handled without breaking streaks (menstruation) | New | Add an "exempt" state for prayer days that keeps the streak and is not counted as missed. Keep it private and unlabelled in stats. |
| Prayer alerts that break through Do Not Disturb | Check | Offer it as an option using alarm-type notifications. |
| Ramadan mode: suhoor and iftar times, fasting tracker, Taraweeh | New | Fasting as a seasonal habit that turns on in Ramadan, with suhoor and iftar reminders from the same prayer-time calculation. |
| Next prayer on the lock screen or widget | New | Small widget: next prayer name and time, tap to mark the last one done. |

## 6. Quit trackers

| What users want | Status | How to make HOS better |
|---|---|---|
| Log urges with intensity, feeling and situation, then see patterns | New | Add an "urge" log (intensity 1 to 5, feeling, place) to each quit tracker. Add a "your urges happen most at 11 PM, when bored" summary after 2 weeks of data. |
| A slip should not erase all progress | Improve | Slip handling exists. Show both "current run" and "total clean days this year", so a slip does not wipe the bigger number. Let users undo a slip logged by mistake. |
| Something to do in the moment of a craving | New | A "craving now" button that starts a 2-minute breathing timer and shows the user's own reason for quitting. |
| Money saved by quitting | Check | Show "৳X saved" from a daily cost, and offer to move it into a savings wallet (fits Fun money). |
| Milestone alerts (1 day, 1 week, 30 days) | Check | Notification on each milestone. |

## 7. Bangladesh-specific ideas

These came out of the research as gaps that few apps fill:

1. **bKash and Nagad auto-import** (see Budget). The biggest gap in the market.
2. **Bangla language.** Strings are already in `strings.xml`, so adding `values-bn` is mostly translation work. Bangla digits (০১২৩) as an option for amounts.
3. **Bangla in quick add.** Voice input and Gemini formatting exist; check that "২০০ টাকা চা" parses.
4. **Hijri date** next to the Gregorian date on Home.

---

## Suggested order

Ranked by value to users against the work it takes:

1. Category suggestions from history (small work, fixes the visible "Uncategorised" problem).
2. Negative balance hint and visible month-start range (small).
3. Qada counter and exempt days (medium, clear gap).
4. Percent-this-month next to streaks, and "total clean days" for quit trackers (small).
5. Task start dates and a separate reminder time (medium).
6. bKash and Nagad notification import (large, biggest win).
7. Bangla translation (medium, mostly not code).
8. Folder-based backup sync (medium).

Items marked **Check** need a quick test in the app before deciding whether to build anything.

---

## Sources

- [The State of Habit Tracking in 2026](https://habit-streak.com/en/blog/habit-tracking/state-of-habit-tracking-2026)
- [10 Best Habit Tracker Apps (2026), AppRundown](https://apprundown.com/best/habit-tracker-apps)
- [20 Best Habit Tracker Apps in 2026, Expirel](https://expirel.com/best-apps-for-habit-tracking)
- [Daily Habit Tracker App guide, HabitBox](https://habitbox.app/blog/daily-habit-tracker-app)
- [Best Habit-Tracking Apps 2026, Apps-Hunt](https://apps-hunt.com/blogs/best-habit-tracking-apps-2026)
- [7 Best Personal Expense Tracker Apps of 2026, NerdWallet](https://www.nerdwallet.com/finance/learn/best-expense-tracker-apps)
- [Best Budgeting Apps of 2026, Forbes](https://www.forbes.com/advisor/banking/best-budgeting-apps/)
- [Wallet: Budget Expense Tracker, Google Play](https://play.google.com/store/apps/details?id=com.droid4you.application.wallet&hl=en)
- [Budget app reviews, JustUseApp](https://justuseapp.com/en/app/1525179720/budget-app-spending-tracker/reviews)
- [Spending Tracker reviews, JustUseApp](https://justuseapp.com/en/app/548615579/spending-tracker/reviews)
- [Money Manager Expense & Budget](https://mwm.ai/apps/money-manager-expense-budget/560481810)
- [Todoist reviews, Capterra](https://www.capterra.com/p/149339/Todoist-for-Business/reviews/)
- [TickTick reviews, Capterra](https://www.capterra.com/p/170641/TickTick/reviews/)
- [Todoist reviews, G2](https://www.g2.com/products/todoist)
- [Todoist shoutouts, Product Hunt](https://www.producthunt.com/products/todoist/shoutouts)
- [TRAKL: Life Tracker & Habits](https://play.google.com/store/apps/details?id=trakl.app)
- [Goal Tracker: Griply](https://apps.apple.com/app/id1556692747)
- [HabitGenius](https://apps.apple.com/app/id6466812469)
- [Expense tracker Bangladesh, Pocket Clear](https://pocketclear.app/blog/expense-tracker-bangladesh.html)
- [Finenzo (bKash and Nagad SMS parsing)](https://gh.r-mj.com/shafisma/Finenzo)
- [Exp Tracker, Google Play](https://play.google.com/store/apps/details?id=com.ak.exptracker)
- [Qaza Qada: Missed Salah](https://apps.apple.com/app/id6757791803)
- [Qadha Prayer Counter](https://apps.apple.com/us/app/-/id1249876340)
- [Istiqamah: Salah Tracker](https://play.google.com/store/apps/details?id=com.salattracker)
- [Salah Diary](https://apps.apple.com/us/app/salah-diary/id1448145730?uo=4)
- [Sajdah: Muslim Prayer Tracker](https://apps.apple.com/app/id6748613025)
- [SoberStack: Sobriety Tracker](https://apps.apple.com/app/id6758746424)
- [Sober: Quit Anything](https://apps.apple.com/app/id6772129200)
- [Quitly](https://apps.apple.com/app/id6446411814)
- [Sunflower sober day counter](https://apps.apple.com/is/app/sober-day-counter-sunflower/id1547099435)
- [TryPhase: Quit Addictions](https://apps.apple.com/us/app/id6746395498)
- [Don't kick the habit: dependency in habit formation apps (Renfree et al.)](https://researchportal.northumbria.ac.uk/en/publications/dont-kick-the-habit-the-role-of-dependency-in-habit-formation-app/)
- [Epstein et al., why people stop self-tracking (PMC)](https://pmc.ncbi.nlm.nih.gov/articles/PMC5428074)
- [Why keeping a streak boosts motivation, Scientific American](https://scientificamerican.com/article/why-keeping-a-streak-boosts-your-motivation/)
