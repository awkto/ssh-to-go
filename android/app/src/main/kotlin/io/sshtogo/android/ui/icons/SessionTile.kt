package io.sshtogo.android.ui.icons

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A session's icon and colour, by their names in the web UI's set. */
data class SessionIcon(val icon: String = "", val color: String = "")

/** What the web shows for a session without its own. */
private const val DEFAULT_ICON = "terminal"
private const val DEFAULT_COLOR = "indigo"

private val shapes = SESSION_ICONS.associateBy { it.name }
private val colors = SESSION_ICON_COLORS.associateBy { it.name }
private val vectors = mutableMapOf<String, ImageVector>()

/** Unknown names, from a newer server, fall back to the default. */
private fun vectorOf(icon: String): ImageVector {
    val shape = shapes[icon] ?: shapes.getValue(DEFAULT_ICON)
    return vectors.getOrPut(shape.name) {
        ImageVector.Builder(shape.name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(shape.path), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
}

/** The colour, moved away from the background where it would hardly show: midnight on dark, white on light. */
@Composable
private fun tint(name: String): Color {
    val c = Color((colors[name] ?: colors.getValue(DEFAULT_COLOR)).argb)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return when {
        dark && c.luminance() < 0.12f -> lerp(c, Color.White, 0.4f)
        !dark && c.luminance() > 0.4f -> lerp(c, Color.Black, 0.45f)
        else -> c
    }
}

/** The icon on a square in a faint shade of its colour. */
@Composable
fun SessionTile(icon: SessionIcon, size: Dp = 30.dp, modifier: Modifier = Modifier) {
    val color = tint(icon.color)
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(vectorOf(icon.icon), contentDescription = null, tint = color, modifier = Modifier.size(size * 0.58f))
    }
}

/** Colours and icons to choose from. A tap applies at once; the sheet stays for the other one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconPickerSheet(name: String, current: SessionIcon, onPick: (SessionIcon) -> Unit, onDismiss: () -> Unit) {
    val icon = current.icon.takeIf { it in shapes } ?: DEFAULT_ICON
    val color = current.color.takeIf { it in colors } ?: DEFAULT_COLOR
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(
            Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SessionTile(current, 36.dp)
            Text("Icon for $name", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Grid(SESSION_ICON_COLORS, 8) { c ->
                Choice(c.label, c.name == color, { onPick(SessionIcon(icon, c.name)) }) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c.argb))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                }
            }
            Spacer(Modifier.height(12.dp))
            Grid(SESSION_ICONS, 6) { s ->
                Choice(s.label, s.name == icon, { onPick(SessionIcon(s.name, color)) }) {
                    Icon(
                        vectorOf(s.name), contentDescription = null, modifier = Modifier.size(24.dp),
                        tint = if (s.name == icon) tint(color) else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> Grid(items: List<T>, columns: Int, cell: @Composable (T) -> Unit) {
    items.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cell(it) } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) { content() }
}
