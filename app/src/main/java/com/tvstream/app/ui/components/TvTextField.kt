package com.tvstream.app.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.SoftwareKeyboardController

/**
 * Évite le piège du focus D-Pad dans un champ texte :
 * ▲/▼ quittent le champ, OK ouvre le clavier.
 */
fun Modifier.tvTextField(focus: FocusManager, keyboard: SoftwareKeyboardController?): Modifier =
    onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> { keyboard?.hide(); focus.moveFocus(FocusDirection.Down) }
            Key.DirectionUp -> { keyboard?.hide(); focus.moveFocus(FocusDirection.Up) }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { keyboard?.show(); true }
            else -> false
        }
    }
