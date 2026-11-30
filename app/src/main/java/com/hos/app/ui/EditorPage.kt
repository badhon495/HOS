package com.hos.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hos.app.ui.theme.HosTheme

/**
 * Full-screen create/edit page drawn over the screen that opened it, so it keeps that screen's state
 * without a nav route. Delete asks first when [onDelete] is set.
 */
@Composable
fun EditorPage(
    title: String,
    onBack: () -> Unit,
    saveEnabled: Boolean,
    onSave: () -> Unit,
    onDelete: (() -> Unit)? = null,
    deleteTitle: String = "Delete?",
    deleteText: String = "This can't be undone.",
    saveLabel: String = "Save",
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = HosTheme.colors
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(c.bg)
            // Swallow taps so the screen underneath can't be touched.
            .clickable(remember { MutableInteractionSource() }, null) {}
            .imePadding(),
    ) {
        ScreenHeader(title, onBack = onBack) {
            if (onDelete != null) IconAction(HosIcons.Trash, "Delete", { confirmDelete = true }, tint = c.terra)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            content()
            Spacer(Modifier.height(24.dp))
        }
        PillButton(saveLabel, { onSave(); onBack() }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = saveEnabled)
    }
    if (confirmDelete) ConfirmDialog(deleteTitle, deleteText, "Delete", { onDelete?.invoke(); onBack() }, { confirmDelete = false })
}
