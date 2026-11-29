package com.hos.app.ui

import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Material / WCAG minimum interactive size. Apply to a clickable whose visual
 * box is smaller than 48dp so the touch and TalkBack target still meet the
 * floor — the drawn content keeps its own smaller size, only the hit area grows.
 * Place it after `.clickable(...)` in the chain.
 */
fun Modifier.minTapTarget(): Modifier = sizeIn(minWidth = 48.dp, minHeight = 48.dp)

/** Marks a text node as a section heading for screen-reader navigation. */
fun Modifier.headingSemantics(): Modifier = semantics { heading() }

/** Keyboard "Done"/"Search" key: closes the keyboard and drops focus instead of leaving the field armed. */
@Composable
fun doneKeyboardActions(): KeyboardActions {
    val focusManager = LocalFocusManager.current
    return KeyboardActions(
        onDone = { focusManager.clearFocus() },
        onSearch = { focusManager.clearFocus() },
    )
}
