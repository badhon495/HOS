package com.hos.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hos.app.ui.theme.CardShape
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import com.hos.app.ui.theme.PillShape

/** Muted palette that reads on both cream and near-black backgrounds. Stored as an index. */
val Palette = listOf(
    Color(0xFFC0614A), Color(0xFFD08A3E), Color(0xFFC9A93B), Color(0xFF8FA14F), Color(0xFF6E9A6A),
    Color(0xFF4F9A8E), Color(0xFF4F86A8), Color(0xFF6C74B8), Color(0xFF9468B0), Color(0xFFB8678F),
    Color(0xFF8C7B6B), Color(0xFF6F7780),
)

fun paletteColor(index: Int): Color = Palette[index.mod(Palette.size)]

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = HosTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
    ) {
        if (onBack != null) {
            IconAction(HosIcons.Back, "Back", onBack)
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.headingSemantics())
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = c.dim)
        }
        actions()
    }
}

/** Trailing-lambda form: `IconAction(icon, "Label") { … }`. */
@Composable
fun IconAction(icon: ImageVector, description: String, tint: Color = HosTheme.colors.text, onClick: () -> Unit) =
    IconAction(icon, description, onClick, tint)

@Composable
fun IconAction(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = HosTheme.colors.text) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClickLabel = description, onClick = onClick).minTapTarget(),
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun HosCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = HosTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(c.card)
            .border(1.dp, c.line, CardShape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(padding),
        content = content,
    )
}

/** True inside a [FormCard]: fields drop their outline so the card isn't a box inside a box. */
private val LocalInFormCard = staticCompositionLocalOf { false }

/** Card grouping editor fields and rows, with one shared inset so everything lines up on the same edges. */
@Composable
fun FormCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalInFormCard provides true) {
        HosCard(modifier.padding(bottom = 4.dp), padding = 12.dp, content = content)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val c = HosTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp, start = 4.dp)) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f).headingSemantics())
        if (action != null && onAction != null) {
            Text(
                action, fontSize = 13.sp, color = c.sage, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(PillShape).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

enum class PillStyle { FILLED, TONAL, TERRA, OUTLINE }

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.FILLED,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val c = HosTheme.colors
    val (bg, fg) = when (style) {
        PillStyle.FILLED -> c.sage to c.onSage
        PillStyle.TONAL -> c.sageSoft to c.text
        PillStyle.TERRA -> c.terraSoft to c.text
        PillStyle.OUTLINE -> Color.Transparent to c.text
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(PillShape)
            .background(if (enabled) bg else c.track)
            .let { if (style == PillStyle.OUTLINE) it.border(1.dp, c.line, PillShape) else it }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .minTapTarget()
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (enabled) fg else c.faint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (enabled) fg else c.faint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun HosChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color? = null, icon: String? = null) {
    val c = HosTheme.colors
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(PillShape)
            .background(if (selected) c.sageSoft else c.card)
            .border(1.dp, if (selected) c.sageMid else c.line, PillShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        if (color != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        if (icon != null) {
            Icon(appIcon(icon), null, tint = color ?: c.dim, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 13.sp, color = if (selected) c.text else c.dim, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp))
    }
}

/** Segmented pill control (Records / Budgets / Stats, Expense / Income …). */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, accents: List<Color>? = null) {
    val c = HosTheme.colors
    // Large font scales: equal-width segments would split words, so let them size to their label and scroll.
    val scroll = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    Row(
        modifier.fillMaxWidth().clip(PillShape).background(c.surface)
            .then(if (scroll) Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier).padding(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .then(if (scroll) Modifier.padding(horizontal = 2.dp) else Modifier.weight(1f))
                    .clip(PillShape)
                    .background(if (!sel) Color.Transparent else accents?.get(i)?.copy(alpha = 0.22f) ?: c.sageSoft)
                    .then(if (sel) Modifier.border(1.dp, accents?.get(i) ?: c.sageMid, PillShape) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(vertical = 10.dp, horizontal = if (scroll) 14.dp else 0.dp),
            ) {
                Text(label, maxLines = 1, softWrap = false, fontSize = 13.sp, color = if (sel) accents?.get(i) ?: c.text else c.dim, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    stroke: Dp = 5.dp,
    color: Color = HosTheme.colors.sage,
    label: String? = null,
    content: @Composable () -> Unit = {},
) {
    val track = HosTheme.colors.track
    val fill = animatedFill(progress.coerceIn(0f, 1f))
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size).let { m -> if (label != null) m.semantics { contentDescription = label } else m },
    ) {
        Canvas(Modifier.size(size)) {
            val s = stroke.toPx()
            val arc = Size(this.size.width - s, this.size.height - s)
            val tl = Offset(s / 2, s / 2)
            drawArc(track, 0f, 360f, false, tl, arc, style = Stroke(s))
            drawArc(color, -90f, 360f * fill.value, false, tl, arc, style = Stroke(s, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier, color: Color = HosTheme.colors.sage, height: Dp = 8.dp) {
    val track = HosTheme.colors.track
    val fill = animatedFill(progress.coerceIn(0f, 1f))
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (fill.value > 0f) drawRoundRect(color, size = Size(size.width * fill.value, size.height), cornerRadius = r)
    }
}

@Composable
/** [icon] is an [AppIcons] key. */
fun EmptyState(icon: String, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val c = HosTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp)) {
        IconBadge(icon, c.sage, 64.dp)
        Spacer(Modifier.height(14.dp))
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        Spacer(Modifier.height(4.dp))
        Text(body, fontSize = 13.sp, color = c.dim, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            PillButton(action, onAction, icon = HosIcons.Plus)
        }
    }
}

@Composable
/** Tinted circle holding an [AppIcons] icon; [icon] is a key or a legacy emoji. */
fun IconBadge(icon: String, color: Color, size: Dp = 40.dp) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.18f))) {
        Icon(appIcon(icon), contentDescription = null, tint = color, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
fun HosTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    supporting: String? = null,
    password: Boolean = false,
    placeholder: String? = null,
) {
    val c = HosTheme.colors
    val visual = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None
    val keyboard = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType)
    val labelText: @Composable () -> Unit = { Text(label) }
    val hint: (@Composable () -> Unit)? = placeholder?.let { { Text(it, color = c.dim) } }
    val support: (@Composable () -> Unit)? = supporting?.let { { Text(it) } }
    if (LocalInFormCard.current) {
        // Inside a card: a filled, borderless field (label inside) instead of a second outline.
        androidx.compose.material3.TextField(
            value = value, onValueChange = onValueChange, label = labelText, placeholder = hint,
            singleLine = singleLine, minLines = if (singleLine) 1 else 2, shape = RoundedCornerShape(16.dp),
            visualTransformation = visual, keyboardOptions = keyboard, keyboardActions = doneKeyboardActions(), supportingText = support,
            colors = androidx.compose.material3.TextFieldDefaults.colors(
                focusedContainerColor = c.bg, unfocusedContainerColor = c.bg, disabledContainerColor = c.bg,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                focusedLabelColor = c.sage, unfocusedLabelColor = c.dim, focusedTextColor = c.text, unfocusedTextColor = c.text, cursorColor = c.sage,
            ),
            modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        return
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = labelText,
        placeholder = hint,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        shape = RoundedCornerShape(18.dp),
        visualTransformation = visual,
        keyboardOptions = keyboard,
        keyboardActions = doneKeyboardActions(),
        supportingText = support,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedLabelColor = c.sage,
            unfocusedLabelColor = c.dim, focusedTextColor = c.text, unfocusedTextColor = c.text, cursorColor = c.sage,
            focusedContainerColor = c.card, unfocusedContainerColor = c.card,
        ),
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, enabled: Boolean = true) {
    val c = HosTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(ListRowShape).clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }.padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = if (enabled) c.text else c.faint)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = c.faint)
        }
        Switch(
            // Disabled shows off: the stored value is kept, but nothing it promises will happen.
            checked = checked && enabled, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = c.sage, checkedThumbColor = c.onSage, uncheckedTrackColor = c.track, uncheckedBorderColor = c.line),
        )
    }
}

/** Tappable settings/editor row: label left, value right. */
@Composable
fun ValueRow(title: String, value: String, onClick: () -> Unit, icon: ImageVector? = null) {
    val c = HosTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(ListRowShape).clickable(role = Role.Button, onClick = onClick).minTapTarget().padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, tint = c.dim, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
        }
        // Label and value each get at most half, so a long value (e.g. a goal title) ellipsizes instead of squeezing the label.
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, color = c.text, modifier = Modifier.weight(1f, fill = false))
            Text(value, fontSize = 14.sp, color = c.dim, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp))
        }
    }
}

data class Currency(val code: String, val symbol: String, val name: String)

val Currencies = listOf(
    Currency("BDT", "৳", "Bangladeshi taka"),
    Currency("USD", "$", "US dollar"),
    Currency("EUR", "€", "Euro"),
    Currency("GBP", "£", "British pound"),
    Currency("INR", "₹", "Indian rupee"),
    Currency("PKR", "Rs", "Pakistani rupee"),
    Currency("NPR", "रू", "Nepalese rupee"),
    Currency("LKR", "Rs", "Sri Lankan rupee"),
    Currency("JPY", "¥", "Japanese yen"),
    Currency("CNY", "¥", "Chinese yuan"),
    Currency("KRW", "₩", "South Korean won"),
    Currency("SAR", "﷼", "Saudi riyal"),
    Currency("AED", "د.إ", "UAE dirham"),
    Currency("QAR", "ر.ق", "Qatari riyal"),
    Currency("KWD", "د.ك", "Kuwaiti dinar"),
    Currency("MYR", "RM", "Malaysian ringgit"),
    Currency("SGD", "S$", "Singapore dollar"),
    Currency("IDR", "Rp", "Indonesian rupiah"),
    Currency("THB", "฿", "Thai baht"),
    Currency("PHP", "₱", "Philippine peso"),
    Currency("TRY", "₺", "Turkish lira"),
    Currency("RUB", "₽", "Russian ruble"),
    Currency("CAD", "C$", "Canadian dollar"),
    Currency("AUD", "A$", "Australian dollar"),
    Currency("NZD", "NZ$", "New Zealand dollar"),
    Currency("CHF", "Fr", "Swiss franc"),
    Currency("BRL", "R$", "Brazilian real"),
    Currency("MXN", "Mex$", "Mexican peso"),
    Currency("ZAR", "R", "South African rand"),
    Currency("NGN", "₦", "Nigerian naira"),
    Currency("EGP", "E£", "Egyptian pound"),
)

/** A [ValueRow] that opens a dropdown of [Currencies]; [value] is whatever the row should show (symbol or code). */
@Composable
fun CurrencyPicker(title: String, value: String, onPick: (Currency) -> Unit) {
    val c = HosTheme.colors
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box {
        ValueRow(title, value, { open = true })
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = c.card, modifier = Modifier.heightIn(max = 360.dp)) {
            Currencies.forEach { cur ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("${cur.symbol}  ${cur.code} · ${cur.name}", color = c.text) },
                    onClick = { open = false; onPick(cur) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(selected: Int, onSelect: (Int) -> Unit) {
    val c = HosTheme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        Palette.forEachIndexed { i, color ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(34.dp).clip(CircleShape).background(color)
                    .border(if (i == selected) 3.dp else 0.dp, c.text, CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(i) },
            ) {
                if (i == selected) Icon(HosIcons.Check, "Selected", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconPicker(selected: String, onSelect: (String) -> Unit) {
    val c = HosTheme.colors
    val sel = AppIcons.keyOf(selected)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        AppIcons.all.forEach { e ->
            val on = e.key == sel
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(if (on) c.sageSoft else Color.Transparent)
                    .let { if (on) it.border(1.5.dp, c.sage, CircleShape) else it }
                    .semantics { contentDescription = e.label; this.selected = on }
                    .clickable(role = Role.RadioButton) { onSelect(e.key) },
            ) { Icon(e.icon, null, tint = if (on) c.text else c.dim, modifier = Modifier.size(22.dp)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tapAndHold(onClick: () -> Unit, onLongClick: () -> Unit, label: String? = null): Modifier =
    combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = label)

/** [size] that grows with the system font scale only up to [max]×, for text inside fixed-size cells that would clip otherwise. */
@Composable
fun cappedSp(size: Float, max: Float = 1.3f): androidx.compose.ui.unit.TextUnit {
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    return (size * minOf(scale, max) / scale).sp
}

/** Priority 1..4 → colour from the theme's own accents (P1 terra, P2 sage, P3 dim, P4 faint). */
@Composable
fun priorityColor(p: Int): Color {
    val c = HosTheme.colors
    return when (p) { 1 -> c.terra; 2 -> c.sage; 3 -> c.dim; else -> c.faint }
}

/** Returns a callback that asks for POST_NOTIFICATIONS (Android 13+) when not yet granted. */
@Composable
fun rememberNotificationPermissionRequest(): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    return {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !com.hos.app.core.notifications.Reminders.canPost(context)) {
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
