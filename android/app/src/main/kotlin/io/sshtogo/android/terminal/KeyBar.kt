package io.sshtogo.android.terminal

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ctrl from the key bar: applies to the next key typed, then switches itself off. */
class StickyCtrl {
    var armed by mutableStateOf(false)
}

/** A key that types [text], or presses [keyCode] (which honours the terminal's cursor-key mode). */
private class Key(val label: String, val text: String = "", val keyCode: Int = 0, val spoken: String = label)

private val TOP = listOf(
    Key("Esc", "\u001B", spoken = "Escape"),
    Key("Tab", "\t"),
)
private val TOP_END = listOf(
    Key("/", "/", spoken = "Slash"),
    Key("|", "|", spoken = "Pipe"),
    Key("^C", "\u0003", spoken = "Control C"),
)
private val BOTTOM = listOf(
    Key("←", keyCode = KeyEvent.KEYCODE_DPAD_LEFT, spoken = "Left"),
    Key("↓", keyCode = KeyEvent.KEYCODE_DPAD_DOWN, spoken = "Down"),
    Key("↑", keyCode = KeyEvent.KEYCODE_DPAD_UP, spoken = "Up"),
    Key("→", keyCode = KeyEvent.KEYCODE_DPAD_RIGHT, spoken = "Right"),
    Key("~", "~", spoken = "Tilde"),
    Key("^D", "\u0004", spoken = "Control D"),
)

/** Keys a phone keyboard lacks, in two rows, or one when the phone is sideways. Arrows repeat while held. */
@Composable
fun KeyBar(
    ctrl: StickyCtrl,
    onText: (String) -> Unit,
    onKeyCode: (Int) -> Unit,
    onPaste: () -> Unit,
    onKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val press = { key: Key -> if (key.keyCode != 0) onKeyCode(key.keyCode) else onText(key.text) }
    val top: @Composable RowScope.() -> Unit = {
        TOP.forEach { KeyButton(it.label, it.spoken, Modifier.weight(1f)) { press(it) } }
        KeyButton("Ctrl", "Control", Modifier.weight(1f), on = ctrl.armed) { ctrl.armed = !ctrl.armed }
        TOP_END.forEach { KeyButton(it.label, it.spoken, Modifier.weight(1f)) { press(it) } }
        KeyButton("Paste", "Paste", Modifier.weight(1f), onPress = onPaste)
    }
    val bottom: @Composable RowScope.() -> Unit = {
        BOTTOM.forEach { KeyButton(it.label, it.spoken, Modifier.weight(1f), repeat = it.keyCode != 0) { press(it) } }
        KeyButton("", "Show or hide the keyboard", Modifier.weight(1f), onPress = onKeyboard)
    }
    Column(
        modifier.background(MaterialTheme.colorScheme.surfaceContainer).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val gap = Arrangement.spacedBy(6.dp)
        // Sideways there is width to spare and hardly any height.
        if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            Row(horizontalArrangement = gap) { top(); bottom() }
        } else {
            Row(horizontalArrangement = gap, content = top)
            Row(horizontalArrangement = gap, content = bottom)
        }
    }
}

@Composable
private fun KeyButton(
    label: String,
    spoken: String,
    modifier: Modifier,
    on: Boolean = false,
    repeat: Boolean = false,
    onPress: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val action by rememberUpdatedState(onPress)
    var down by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    // Not a clickable: that would take focus away from the terminal, and it
    // has no press-and-hold repeat.
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (on) colors.primary else if (down) colors.surfaceContainerHighest else colors.surfaceContainerHigh)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
                selected = on
                onClick { action(); true }
            }
            .pointerInput(repeat) {
                detectTapGestures(onPress = {
                    down = true
                    val held = if (repeat) scope.launch {
                        action()
                        delay(400)
                        while (true) { action(); delay(60) }
                    } else null
                    val released = tryAwaitRelease()
                    held?.cancel()
                    down = false
                    if (!repeat && released) action()
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        if (label.isEmpty()) Icon(Icons.Outlined.Keyboard, contentDescription = null, modifier = Modifier.size(20.dp))
        else Text(label, fontSize = 14.sp, maxLines = 1, softWrap = false, color = if (on) colors.onPrimary else colors.onSurface)
    }
}
