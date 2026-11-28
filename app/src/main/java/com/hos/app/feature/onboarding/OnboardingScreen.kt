package com.hos.app.feature.onboarding

import com.hos.app.core.i18n.tr

import com.hos.app.ui.IconBadge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.Wallet
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.datastore.Keys
import com.hos.app.core.datastore.ThemeMode
import com.hos.app.core.money.Money
import com.hos.app.ui.IconPicker
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosTextField
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(app: HosApplication) {
    val c = HosTheme.colors
    val scope = rememberCoroutineScope()
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val pager = rememberPagerState { 3 }
    var symbol by remember { mutableStateOf("৳") }
    var walletName by remember { mutableStateOf(tr("Cash")) }
    var balance by remember { mutableStateOf("") }
    var goalTitle by remember { mutableStateOf("") }
    var goalWhy by remember { mutableStateOf("") }
    var goalEmoji by remember { mutableStateOf("target") }

    fun finish() = scope.launch {
        val money = app.database.moneyDao()
        app.prefs.set(Keys.currencySymbol, symbol.ifBlank { "৳" })
        if (money.walletCount() == 0) {
            money.upsertWallet(Wallet(name = walletName.ifBlank { tr("Cash") }, emoji = "wallet", color = 4, initialMinor = balance.toDoubleOrNull()?.let { Money.toMinor(it) } ?: 0))
        }
        if (goalTitle.isNotBlank()) app.database.habitDao().upsertGoal(LifeGoal(title = goalTitle.trim(), why = goalWhy.trim(), emoji = goalEmoji, color = 3))
        app.prefs.set(Keys.hasSeenOnboarding, true)
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding()) {
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
                when (page) {
                    0 -> {
                        IconBadge("nature", HosTheme.colors.sage, 80.dp)
                        Title(tr("Welcome to HOS"))
                        Body(tr("Your money, habits and tasks — together, offline, and calm. Habits grow from life goals; tasks can belong to habits."))
                        Spacer(Modifier.height(20.dp))
                        Text(tr("Theme"), color = c.dim, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            listOf(ThemeMode.SYSTEM to tr("System"), ThemeMode.LIGHT to tr("Light"), ThemeMode.DARK to tr("Dark")).forEach { (m, l) ->
                                HosChip(l, settings.themeMode == m, { scope.launch { app.prefs.set(Keys.themeMode, m.name) } })
                            }
                        }
                    }
                    1 -> {
                        IconBadge("wallet", HosTheme.colors.sage, 80.dp)
                        Title(tr("Your first wallet"))
                        Body(tr("Add more later — bank, bKash, savings. Home shows the total."))
                        HosTextField(symbol, { symbol = it.take(4) }, tr("Currency symbol"))
                        HosTextField(walletName, { walletName = it }, tr("Wallet name"))
                        HosTextField(balance, { balance = it.filter { ch -> ch.isDigit() || ch == '.' } }, tr("Current balance"), keyboardType = KeyboardType.Decimal)
                    }
                    else -> {
                        IconBadge(goalEmoji, HosTheme.colors.sage, 80.dp)
                        Title(tr("A life goal"))
                        Body(tr("What are you working toward? Every habit lives under a goal. You can skip this and add one later."))
                        HosTextField(goalTitle, { goalTitle = it }, tr("e.g. Be healthy and strong"))
                        HosTextField(goalWhy, { goalWhy = it }, tr("Why it matters (optional)"), singleLine = false)
                        IconPicker(goalEmoji) { goalEmoji = it }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
            repeat(3) { i -> Box(Modifier.padding(4.dp).size(if (i == pager.currentPage) 10.dp else 7.dp).clip(CircleShape).background(if (i == pager.currentPage) c.sage else c.track)) }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pager.currentPage < 2) PillButton(tr("Skip"), { finish() }, style = PillStyle.OUTLINE)
            Spacer(Modifier.weight(1f))
            PillButton(if (pager.currentPage == 2) tr("Start") else tr("Next"), {
                if (pager.currentPage == 2) finish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            })
        }
    }
}

@Composable
private fun Title(t: String) = Text(t, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))

@Composable
private fun Body(t: String) = Text(t, fontSize = 15.sp, color = HosTheme.colors.dim, modifier = Modifier.padding(bottom = 16.dp))
