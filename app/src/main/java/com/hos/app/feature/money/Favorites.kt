package com.hos.app.feature.money

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Favorite
import com.hos.app.core.database.TxnType
import com.hos.app.core.datastore.AppSettings
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.HosIcons
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.money
import com.hos.app.ui.tapAndHold
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.PillShape
import kotlinx.coroutines.launch

/** One-tap favourites: tap records it now (with Undo), long-press removes it. Nothing shows when there are none. */
@Composable
fun FavoritesRow(app: HosApplication, settings: AppSettings, modifier: Modifier = Modifier) {
    val c = HosTheme.colors
    val snackbar = LocalSnackbar.current
    val dao = app.database.moneyDao()
    val favorites by remember { dao.observeFavorites() }.collectAsStateWithLifecycle(emptyList())
    var removing by remember { mutableStateOf<Favorite?>(null) }
    if (favorites.isEmpty()) return
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(favorites, key = { it.id }) { f ->
            val color = when (f.type) { TxnType.INCOME -> c.sage; TxnType.EXPENSE -> c.terra; else -> c.dim }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clip(PillShape).background(c.card).border(1.dp, c.line, PillShape)
                    .tapAndHold(
                        label = "Add ${f.title} now",
                        onClick = {
                            app.applicationScope.launch {
                                val id = app.money.addFavorite(f)
                                snackbar?.show("Added ${f.title} · ${settings.money(f.amountMinor)}", "Undo") {
                                    app.applicationScope.launch { app.money.deleteTxns(listOf(id)) }
                                }
                            }
                        },
                        onLongClick = { removing = f },
                    )
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Icon(HosIcons.Star, null, tint = color, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(f.title, fontSize = 13.sp, color = c.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                Spacer(Modifier.width(6.dp))
                Text(settings.money(f.amountMinor), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
            }
        }
    }
    removing?.let { f ->
        ConfirmDialog("Remove favourite?", "\"${f.title}\" leaves the quick list. Records already added stay.", "Remove",
            { app.applicationScope.launch { dao.deleteFavorite(f) } }, { removing = null })
    }
}
