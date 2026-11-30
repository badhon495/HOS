package com.hos.app

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hos.app.core.datastore.AppSettings
import com.hos.app.feature.money.BudgetDetailScreen
import com.hos.app.feature.money.BudgetEditorScreen
import com.hos.app.feature.money.MoneyScreen
import com.hos.app.feature.money.CategoriesScreen
import com.hos.app.feature.money.RecurringScreen
import com.hos.app.feature.money.TxnEditorScreen
import com.hos.app.feature.money.WalletsScreen
import com.hos.app.feature.habits.GoalEditorScreen
import com.hos.app.feature.habits.GoalDetailScreen
import com.hos.app.feature.tasks.FocusScreen
import com.hos.app.feature.review.ReviewScreen
import com.hos.app.feature.search.SearchScreen
import com.hos.app.feature.habits.GoalsScreen
import com.hos.app.feature.habits.HabitDetailScreen
import com.hos.app.feature.habits.HabitEditorScreen
import com.hos.app.feature.habits.HabitsScreen
import com.hos.app.feature.home.HomeScreen
import com.hos.app.feature.onboarding.OnboardingScreen
import com.hos.app.feature.settings.SettingsScreen
import com.hos.app.feature.tasks.TaskEditorScreen
import com.hos.app.feature.tasks.TasksScreen
import com.hos.app.ui.AppSnackbar
import com.hos.app.ui.HosIcons
import com.hos.app.ui.PillButton
import com.hos.app.ui.LocalReducedMotion
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.Motion
import com.hos.app.ui.minTapTarget
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.PillShape

object Routes {
    const val HOME = "home"
    const val MONEY = "money"
    const val HABITS = "habits"
    const val TASKS = "tasks"
    const val SETTINGS = "settings"

    const val TXN = "txn?id={id}&type={type}&amount={amount}&title={title}&wallet={wallet}"
    /** [amount], [title] and [wallet] prefill a new record (e.g. from a quick-entry box). */
    fun txn(id: Long = 0, type: Int = 0, amount: Long = 0, title: String = "", wallet: Long = 0) =
        "txn?id=$id&type=$type&amount=$amount&title=${android.net.Uri.encode(title)}&wallet=$wallet"
    const val WALLETS = "wallets"
    const val CATEGORIES = "categories"
    const val RECURRING = "recurring"
    const val BUDGET_EDIT = "budgetEdit?id={id}"
    fun budgetEdit(id: Long = 0) = "budgetEdit?id=$id"
    const val DEBT_EDIT = "debtEdit?id={id}"
    fun debtEdit(id: Long = 0) = "debtEdit?id=$id"
    const val BUDGET_DETAIL = "budgetDetail/{id}"
    fun budgetDetail(id: Long) = "budgetDetail/$id"

    const val GOALS = "goals"
    const val GOAL_EDIT = "goalEdit?id={id}&thenHabit={thenHabit}"
    fun goalEdit(id: Long = 0, thenHabit: Boolean = false) = "goalEdit?id=$id&thenHabit=$thenHabit"
    const val GOAL_DETAIL = "goal/{id}"
    fun goalDetail(id: Long) = "goal/$id"
    const val SEARCH = "search"
    const val MOODS = "moods"
    const val GROWTH = "growth"
    const val HOME_LAYOUT = "homeLayout"
    const val ROUTINES = "routines"
    const val PLAN = "plan/{day}"
    fun plan(day: Long) = "plan/$day"
    const val REVIEW = "review?year={year}"
    fun review(year: Int = 0) = "review?year=$year" // 0 = this week
    const val FOCUS = "focus/{id}"
    fun focus(taskId: Long) = "focus/$taskId"
    const val HABIT_EDIT = "habitEdit?id={id}&goalId={goalId}"
    fun habitEdit(id: Long = 0, goalId: Long = 0) = "habitEdit?id=$id&goalId=$goalId"
    const val HABIT_DETAIL = "habit/{id}"
    fun habitDetail(id: Long) = "habit/$id"

    const val TASK_EDIT = "taskEdit?id={id}&habitId={habitId}"
    fun taskEdit(id: Long = 0, habitId: Long = 0) = "taskEdit?id=$id&habitId=$habitId"

    val tabs = listOf(HOME, MONEY, HABITS, TASKS, SETTINGS)
}

private val longArg = { name: String -> navArgument(name) { type = NavType.LongType; defaultValue = 0L } }

@Composable
fun HosApp(
    app: HosApplication,
    settings: AppSettings,
    pendingOpen: String?,
    onPendingOpenConsumed: () -> Unit,
    locked: Boolean = false,
    onUnlock: () -> Unit = {},
) {
    HosTheme(
        themeMode = settings.themeMode,
        dynamicColor = settings.dynamicColor,
        strongBorders = settings.strongBorders,
        highContrast = settings.highContrast,
        autoLightStart = settings.autoLightStart,
        autoDarkStart = settings.autoDarkStart,
        reducedMotion = settings.reducedMotion,
    ) {
        val colors = HosTheme.colors
        val nav = rememberNavController()
        val snackbarHost = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val snackbar = remember { AppSnackbar(snackbarHost, scope) }
        val reduced = settings.reducedMotion
        val backStack by nav.currentBackStackEntryAsState()
        val route = backStack?.destination?.route
        val onTab = route in Routes.tabs

        LaunchedEffect(pendingOpen, settings.hasSeenOnboarding) {
            if (pendingOpen == null || settings.hasSeenOnboarding != true) return@LaunchedEffect
            when (pendingOpen) {
                MainActivity.OPEN_HABITS -> nav.navigate(Routes.HABITS) { launchSingleTop = true }
                MainActivity.OPEN_TASKS -> nav.navigate(Routes.TASKS) { launchSingleTop = true }
                MainActivity.OPEN_MONEY -> nav.navigate(Routes.MONEY) { launchSingleTop = true }
                MainActivity.OPEN_SPEND -> nav.navigate(Routes.txn(type = 0))
                MainActivity.OPEN_NEW_TASK -> nav.navigate(Routes.taskEdit())
                MainActivity.OPEN_REVIEW -> nav.navigate(Routes.review())
                MainActivity.OPEN_HOME -> nav.navigate(Routes.HOME) { launchSingleTop = true }
                else -> if (pendingOpen.startsWith("txn?") || pendingOpen.startsWith("plan/") || pendingOpen == Routes.GROWTH) nav.navigate(pendingOpen)
            }
            onPendingOpenConsumed()
        }

        CompositionLocalProvider(LocalReducedMotion provides reduced, LocalSnackbar provides snackbar) {
            if (settings.hasSeenOnboarding == null) {
                Box(Modifier.fillMaxSize().background(colors.bg))
                return@CompositionLocalProvider
            }
            if (settings.hasSeenOnboarding == false) {
                OnboardingScreen(app)
                return@CompositionLocalProvider
            }
            // Lock covers the app instead of replacing it, so the back stack survives a lock/unlock.
            Box(Modifier.fillMaxSize()) {
            Box(if (locked) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = colors.bg,
                snackbarHost = {
                    SnackbarHost(snackbarHost) { Snackbar(it, containerColor = colors.text, contentColor = colors.bg, actionColor = colors.sageMid, shape = PillShape) }
                },
                bottomBar = { if (onTab) HosBottomNav(nav) },
            ) { padding ->
                NavHost(
                    navController = nav,
                    startDestination = Routes.HOME,
                    modifier = Modifier.fillMaxSize().background(colors.bg).padding(bottom = padding.calculateBottomPadding()),
                    enterTransition = { navEnter(reduced, tabForward(), true) },
                    exitTransition = { navExit(reduced, tabForward(), true) },
                    popEnterTransition = { navEnter(reduced, tabForward(), false) },
                    popExitTransition = { navExit(reduced, tabForward(), false) },
                ) {
                    val back: () -> Unit = { nav.popBackStack() }
                    composable(Routes.HOME) { HomeScreen(app, nav) }
                    composable(Routes.MONEY) { MoneyScreen(app, nav) }
                    composable(Routes.HABITS) { HabitsScreen(app, nav) }
                    composable(Routes.TASKS) { TasksScreen(app, nav) }
                    composable(Routes.SETTINGS) { SettingsScreen(app, nav) }

                    composable(Routes.TXN, listOf(
                        longArg("id"), navArgument("type") { type = NavType.IntType; defaultValue = 0 }, longArg("amount"), longArg("wallet"),
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    )) {
                        val a = it.arguments!!
                        TxnEditorScreen(app, a.getLong("id"), a.getInt("type"), back, a.getLong("amount"), a.getString("title").orEmpty(), a.getLong("wallet"))
                    }
                    composable(Routes.WALLETS) { WalletsScreen(app, back) }
                    composable(Routes.CATEGORIES) { CategoriesScreen(app, back) }
                    composable(Routes.RECURRING) { RecurringScreen(app, back) { nav.navigate(Routes.txn()) } }
                    composable(Routes.DEBT_EDIT, listOf(longArg("id"))) { com.hos.app.feature.money.DebtEditorScreen(app, it.arguments!!.getLong("id"), back) }
                    composable(Routes.BUDGET_EDIT, listOf(longArg("id"))) { BudgetEditorScreen(app, it.arguments!!.getLong("id"), back) }
                    composable(Routes.BUDGET_DETAIL, listOf(longArg("id"))) { BudgetDetailScreen(app, it.arguments!!.getLong("id"), nav) }

                    composable(Routes.GOALS) { GoalsScreen(app, nav) }
                    composable(Routes.GOAL_EDIT, listOf(longArg("id"), navArgument("thenHabit") { type = NavType.BoolType; defaultValue = false })) {
                        GoalEditorScreen(app, it.arguments!!.getLong("id"), it.arguments!!.getBoolean("thenHabit"), nav)
                    }
                    composable(Routes.HABIT_EDIT, listOf(longArg("id"), longArg("goalId"))) {
                        HabitEditorScreen(app, it.arguments!!.getLong("id"), it.arguments!!.getLong("goalId"), back)
                    }
                    composable(Routes.SEARCH) { SearchScreen(app, nav) }
                    composable(Routes.HOME_LAYOUT) { com.hos.app.feature.home.HomeLayoutScreen(app, back) }
                    composable(Routes.GROWTH) { com.hos.app.feature.habits.GrowthScreen(app, back) }
                    composable(Routes.MOODS) { com.hos.app.feature.checkin.MoodCalendarScreen(app, back) }
                    composable(Routes.ROUTINES) { com.hos.app.feature.tasks.RoutinesScreen(app, back) }
                    composable(Routes.PLAN, listOf(longArg("day"))) { com.hos.app.feature.plan.PlanScreen(app, it.arguments!!.getLong("day"), back) }
                    composable(Routes.REVIEW, listOf(navArgument("year") { type = NavType.IntType; defaultValue = 0 })) {
                        ReviewScreen(app, it.arguments!!.getInt("year"), nav)
                    }
                    composable(Routes.FOCUS, listOf(longArg("id"))) { FocusScreen(app, it.arguments!!.getLong("id"), back) }
                    composable(Routes.GOAL_DETAIL, listOf(longArg("id"))) { GoalDetailScreen(app, it.arguments!!.getLong("id"), nav) }
                    composable(Routes.HABIT_DETAIL, listOf(longArg("id"))) { HabitDetailScreen(app, it.arguments!!.getLong("id"), nav) }
                    composable(Routes.TASK_EDIT, listOf(longArg("id"), longArg("habitId"))) {
                        TaskEditorScreen(app, it.arguments!!.getLong("id"), it.arguments!!.getLong("habitId"), back) { id -> nav.navigate(Routes.focus(id)) }
                    }
                }
            }
            }
            if (locked) LockScreen(onUnlock)
            }
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    val colors = HosTheme.colors
    Column(
        Modifier.fillMaxSize().background(colors.bg).pointerInput(Unit) { detectTapGestures { } },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Lock, null, tint = colors.sage, modifier = Modifier.size(48.dp))
        Text("HOS is locked", color = colors.text, fontSize = 20.sp, modifier = Modifier.padding(top = 16.dp, bottom = 24.dp))
        PillButton("Unlock", onUnlock)
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabForward(): Boolean? {
    val from = Routes.tabs.indexOf(initialState.destination.route)
    val to = Routes.tabs.indexOf(targetState.destination.route)
    if (from < 0 || to < 0) return null
    return to > from
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.navEnter(reduced: Boolean, tab: Boolean?, forward: Boolean): EnterTransition {
    if (reduced) return EnterTransition.None
    val dir = if (tab ?: forward) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End
    return fadeIn(tween(Motion.SCREEN_MS, delayMillis = 60, easing = Motion.StandardEasing)) +
        slideIntoContainer(dir, tween(Motion.SCREEN_MS, easing = Motion.StandardEasing), initialOffset = { it / 5 })
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.navExit(reduced: Boolean, tab: Boolean?, forward: Boolean): ExitTransition {
    if (reduced) return ExitTransition.None
    val dir = if (tab ?: forward) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End
    return fadeOut(tween(Motion.SCREEN_MS / 2)) +
        slideOutOfContainer(dir, tween(Motion.SCREEN_MS, easing = Motion.StandardEasing), targetOffset = { it / 8 })
}

/** dhikr's DhikrBottomNav: selected tab grows into a sageSoft pill with its label. */
@Composable
private fun HosBottomNav(nav: NavController) {
    val colors = HosTheme.colors
    val backStackEntry by nav.currentBackStackEntryAsState()
    val current = backStackEntry?.destination?.route
    val items: List<Triple<String, String, ImageVector>> = remember {
        listOf(
            Triple(Routes.HOME, "Home", HosIcons.Home),
            Triple(Routes.MONEY, "Money", HosIcons.Wallet),
            Triple(Routes.HABITS, "Habits", HosIcons.Habits),
            Triple(Routes.TASKS, "Tasks", HosIcons.Tasks),
            Triple(Routes.SETTINGS, "Settings", HosIcons.Settings),
        )
    }
    val reduced = LocalReducedMotion.current
    Row(
        modifier = Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (route, label, icon) ->
            val selected = route == current
            val spec = if (reduced) snap<androidx.compose.ui.unit.Dp>() else tween(Motion.SCREEN_MS, easing = Motion.StandardEasing)
            val pad by animateDpAsState(if (selected) 16.dp else 12.dp, spec, label = "navPad")
            val pill by animateColorAsState(
                if (selected) colors.sageSoft else colors.sageSoft.copy(alpha = 0f),
                if (reduced) snap() else tween(Motion.SCREEN_MS, easing = Motion.StandardEasing), label = "navPill",
            )
            val tint by animateColorAsState(
                if (selected) colors.text else colors.faint,
                if (reduced) snap() else tween(Motion.SCREEN_MS, easing = Motion.StandardEasing), label = "navTint",
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(PillShape)
                    .drawBehind { drawRect(pill) }
                    .clickable(role = Role.Tab) {
                        if (!selected) {
                            // Home is the start entry: pop back to it. A single-top navigate to it swaps the entry
                            // and leaves Home's lifecycle stopped, so its flows freeze.
                            if (route == Routes.HOME) nav.popBackStack(Routes.HOME, inclusive = false)
                            else nav.navigate(route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                    .minTapTarget()
                    .padding(horizontal = pad, vertical = 10.dp),
            ) {
                Icon(icon, contentDescription = if (selected) null else label, tint = tint)
                AnimatedVisibility(
                    visible = selected,
                    enter = if (reduced) EnterTransition.None else fadeIn(tween(Motion.SCREEN_MS)) + expandHorizontally(tween(Motion.SCREEN_MS, easing = Motion.StandardEasing)),
                    exit = if (reduced) ExitTransition.None else fadeOut(tween(Motion.SCREEN_MS / 2)) + shrinkHorizontally(tween(Motion.SCREEN_MS, easing = Motion.StandardEasing)),
                ) {
                    Text(label, fontSize = 13.sp, color = colors.text, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
