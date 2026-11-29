package com.hos.app.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.datastore.Feature
import com.hos.app.core.datastore.Keys
import com.hos.app.ui.HosIcons
import com.hos.app.ui.IconAction
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import kotlinx.coroutines.launch

/** Reorderable, hideable Home cards. [feature]: the card also disappears when that feature is off. */
enum class HomeCard(val key: String, val title: String, val feature: Feature? = null) {
    SHORTCUTS("shortcuts", "Shortcuts"),
    QUICK_ADD("quickadd", "Quick add box"),
    PLAN("plan", "Today's plan", Feature.PLAN),
    BALANCE("balance", "Balance"),
    FORECAST("forecast", "Safe to spend", Feature.FORECAST),
    FAVORITES("favorites", "Favourites", Feature.FAVORITES),
    RECENT("recent", "Recent records"),
    CHECKIN("checkin", "Daily check-in", Feature.CHECKIN),
    OVERDUE("overdue", "Overdue tasks"),
    TASKS("tasks", "Tasks"),
    HABITS("habits", "Habits");

    companion object {
        /** Saved order first, then any cards added in later versions, in their default place. */
        fun ordered(s: AppSettings): List<HomeCard> {
            val saved = s.homeOrder.split(',').mapNotNull { k -> entries.firstOrNull { it.key == k } }
            return saved + entries.filter { it !in saved }
        }

        fun visible(s: AppSettings): List<HomeCard> {
            val hidden = s.homeHidden.split(',').toSet()
            return ordered(s).filter { it.key !in hidden && (it.feature == null || s.on(it.feature)) }
        }
    }
}

/** Settings › Customise Home: move cards up/down and show or hide them. */
@Composable
fun HomeLayoutScreen(app: HosApplication, onBack: () -> Unit) {
    val c = HosTheme.colors
    val s by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val cards = HomeCard.ordered(s)
    val hidden = s.homeHidden.split(',').filter { it.isNotEmpty() }.toSet()
    fun save(order: List<HomeCard>) = app.applicationScope.launch { app.prefs.set(Keys.homeOrder, order.joinToString(",") { it.key }) }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Customise Home", subtitle = "Order and show the cards you use", onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            itemsIndexed(cards, key = { _, it -> it.key }) { i, card ->
                val off = card.feature?.let { !s.on(it) } == true
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).padding(start = 14.dp, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(card.title, fontSize = 15.sp, color = if (off) c.faint else c.text)
                        if (off) Text("${card.feature!!.title} is switched off", fontSize = 12.sp, color = c.faint)
                    }
                    IconAction(HosIcons.ChevronUp, "Move ${card.title} up", {
                        if (i > 0) save(cards.toMutableList().also { it.add(i - 1, it.removeAt(i)) })
                    }, tint = if (i > 0) c.dim else c.line)
                    IconAction(HosIcons.ChevronDown, "Move ${card.title} down", {
                        if (i < cards.lastIndex) save(cards.toMutableList().also { it.add(i + 1, it.removeAt(i)) })
                    }, tint = if (i < cards.lastIndex) c.dim else c.line)
                    Switch(
                        checked = card.key !in hidden, enabled = !off,
                        onCheckedChange = { show ->
                            val next = if (show) hidden - card.key else hidden + card.key
                            app.applicationScope.launch { app.prefs.set(Keys.homeHidden, next.joinToString(",")) }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = c.sage),
                    )
                }
            }
        }
    }
}

/** "3 tasks from before today": move them all to today in one tap (with Undo), or open Tasks to review. Hidden when none. */
@Composable
fun OverdueCard(app: HosApplication, today: Long, modifier: Modifier = Modifier, onReview: () -> Unit) {
    val c = HosTheme.colors
    val snackbar = com.hos.app.ui.LocalSnackbar.current
    val open by remember { app.database.taskDao().observeOpen() }.collectAsStateWithLifecycle(emptyList())
    val overdue = open.filter { (it.task.dueEpochDay ?: Long.MAX_VALUE) < today }
    if (overdue.isEmpty()) return
    com.hos.app.ui.HosCard(modifier) {
        Text("${overdue.size} task${if (overdue.size == 1) "" else "s"} from before today", fontSize = 15.sp, color = c.text)
        Text(overdue.take(3).joinToString(" · ") { it.task.title } + if (overdue.size > 3) " …" else "", fontSize = 12.sp, color = c.faint, maxLines = 1)
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            com.hos.app.ui.PillButton("Move all to today", {
                val before = overdue.map { it.task }
                app.applicationScope.launch {
                    before.forEach { app.tasks.save(it.copy(dueEpochDay = today)) }
                    snackbar?.show("${before.size} moved to today", "Undo") { app.applicationScope.launch { before.forEach { app.tasks.save(it) } } }
                }
            }, style = com.hos.app.ui.PillStyle.TONAL)
            com.hos.app.ui.PillButton("Review", onReview, style = com.hos.app.ui.PillStyle.OUTLINE)
        }
    }
}
