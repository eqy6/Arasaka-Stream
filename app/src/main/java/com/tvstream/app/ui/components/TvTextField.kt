package com.tvstream.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import com.tvstream.app.ui.LocalIsTv
import com.tvstream.app.ui.theme.TvColors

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

/**
 * Champ de saisie des réglages.
 * TV : en descendant avec la télécommande, c'est un simple bouton (pas de clavier, la page ne tremble pas) ;
 * OK → on entre dans le champ et le clavier s'ouvre ; OK du clavier / ▲ / ▼ / Retour → on en ressort.
 * Téléphone : champ texte normal.
 */
@Composable
fun EditField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Uri,
    textStyle: TextStyle? = null,
    initialFocus: Boolean = false,      // TV : sélectionné à l'ouverture de l'écran
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = TvColors.Focus, unfocusedBorderColor = Color.White.copy(alpha = 0.25f), cursorColor = TvColors.Accent,
        focusedLabelColor = TvColors.Text, unfocusedLabelColor = TvColors.TextDim,
    )
    if (!LocalIsTv.current) {
        OutlinedTextField(
            value = value, onValueChange = onValueChange, singleLine = true, label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.clearFocus() }),
            shape = RoundedCornerShape(16.dp), colors = colors, textStyle = textStyle ?: MaterialTheme.typography.bodyLarge, modifier = modifier,
        )
        return
    }

    var editing by remember { mutableStateOf(false) }
    val boxFr = remember { FocusRequester() }
    val fieldFr = remember { FocusRequester() }
    var wasFocused by remember { mutableStateOf(false) }
    var returnFocus by remember { mutableStateOf(false) }

    fun stopEditing(move: FocusDirection? = null) {
        keyboard?.hide()
        returnFocus = move == null
        if (move != null) focus.moveFocus(move)
        editing = false
    }

    if (initialFocus) LaunchedEffect(Unit) { runCatching { boxFr.requestFocus() } }

    if (editing) {
        LaunchedEffect(Unit) { runCatching { fieldFr.requestFocus() }; keyboard?.show() }
        OutlinedTextField(
            value = value, onValueChange = onValueChange, singleLine = true, label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { stopEditing() }),
            shape = RoundedCornerShape(16.dp), colors = colors, textStyle = textStyle ?: MaterialTheme.typography.bodyLarge,
            modifier = modifier
                .focusRequester(fieldFr)
                .onFocusChanged {
                    if (it.isFocused) wasFocused = true
                    else if (wasFocused) { wasFocused = false; if (editing) { editing = false; keyboard?.hide() } }
                }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> { stopEditing(FocusDirection.Down); true }
                        Key.DirectionUp -> { stopEditing(FocusDirection.Up); true }
                        Key.Back -> { stopEditing(); true }
                        else -> false
                    }
                },
        )
    } else {
        // revient sur le « bouton » après la saisie (OK du clavier, Retour)
        LaunchedEffect(Unit) { wasFocused = false; if (returnFocus) { returnFocus = false; runCatching { boxFr.requestFocus() } } }
        TvFocusable({ editing = true }, modifier, shape = RoundedCornerShape(16.dp), focusedScale = 1.015f, focusRequester = boxFr) { focused ->
            Column(
                Modifier.fillMaxWidth()
                    .background(rowColor(focused))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(label + if (focused) "  ·  OK pour modifier" else "", color = if (focused) TvColors.Text else TvColors.TextDim,
                    style = MaterialTheme.typography.labelLarge)
                Text(value.ifEmpty { "—" }, color = TvColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = textStyle ?: MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
