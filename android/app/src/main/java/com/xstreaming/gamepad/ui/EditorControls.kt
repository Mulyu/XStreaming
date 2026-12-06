package com.xstreaming.gamepad.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.core.ui.tvFocusRow
import kotlin.math.roundToInt

/**
 * The small building blocks the gamepad editors' dialogs share: a centered
 * card (RN's Portal + Modal + Card), a titled section, radio groups and a
 * slider that snaps to a step the way RN's community Slider does.
 */
@Composable
internal fun EditorDialog(
    onDismiss: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Palette.surface,
            contentColor = Palette.text,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 520.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Palette.text,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                content()
            }
        }
    }
}

/** RN's "title + divider" section header inside the editor modals. */
@Composable
internal fun SectionTitle(text: String) {
    Column(modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) {
        Text(text = text, color = Palette.text, style = MaterialTheme.typography.bodyMedium)
        Divider(color = Palette.outline, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
internal fun <T> RadioGroup(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column(modifier = Modifier.selectableGroup()) {
        options.forEach { (label, value) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusRow()
                    .selectable(
                        selected = value == selected,
                        onClick = { onSelect(value) },
                        role = Role.RadioButton,
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(text = label, color = Palette.text, modifier = Modifier.weight(1f))
                RadioButton(selected = value == selected, onClick = null)
            }
        }
    }
}

/** A titled Disable / Enable (or Show / Hide) pair, as RN writes every boolean option. */
@Composable
internal fun BoolSection(
    title: String,
    value: Boolean,
    onChange: (Boolean) -> Unit,
    falseLabel: String,
    trueLabel: String,
    trueFirst: Boolean = false,
) {
    SectionTitle(title)
    val options = if (trueFirst) listOf(trueLabel to true, falseLabel to false) else listOf(falseLabel to false, trueLabel to true)
    RadioGroup(options = options, selected = value, onSelect = onChange)
}

/**
 * A slider over [min]..[max] that snaps to [step]. Material's own `steps`
 * draws a tick per stop, which is unreadable for hundreds of stops, so the
 * value is rounded here instead.
 */
@Composable
internal fun SnapSlider(
    value: Double,
    min: Double,
    max: Double,
    step: Double,
    onChange: (Double) -> Unit,
    onChangeFinished: (() -> Unit)? = null,
) {
    Slider(
        value = value.coerceIn(min, max).toFloat(),
        onValueChange = { raw -> onChange(snap(raw.toDouble(), min, max, step)) },
        onValueChangeFinished = onChangeFinished,
        valueRange = min.toFloat()..max.toFloat(),
        colors = SliderDefaults.colors(
            thumbColor = Palette.accent,
            activeTrackColor = Palette.accent,
            inactiveTrackColor = Palette.textDim,
        ),
        modifier = Modifier.tvFocusRing(),
    )
}

internal fun snap(value: Double, min: Double, max: Double, step: Double): Double {
    val stops = ((value - min) / step).roundToInt()
    val snapped = min + stops * step
    // Clear float noise (0.30000000000000004) so the value reads and stores cleanly.
    val decimals = decimalsOf(step)
    val factor = Math.pow(10.0, decimals.toDouble())
    return (Math.round(snapped * factor) / factor).coerceIn(min, max)
}

private fun decimalsOf(step: Double): Int {
    var d = 0
    var s = step
    while (d < 6 && Math.abs(s - Math.rint(s)) > 1e-9) {
        s *= 10
        d++
    }
    return d
}

/** A number as JS prints it: 1 not 1.0, 1.2 not 1.2000000000000002. */
internal fun jsNumber(value: Double): String {
    val rounded = Math.round(value * 1_000_000.0) / 1_000_000.0
    return if (rounded == Math.rint(rounded)) rounded.toLong().toString() else rounded.toString()
}

@Composable
internal fun DialogActions(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
internal fun CloseButton(label: String, onClick: () -> Unit) {
    DialogActions {
        TextButton(onClick = onClick, modifier = Modifier.tvFocusRing()) { Text(label) }
    }
}

/** A pair of mutually exclusive buttons: the selected one is filled (RN contained vs outlined). */
@Composable
internal fun SegmentButtons(options: List<Pair<String, Boolean>>, onClick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        options.forEachIndexed { index, (label, selected) ->
            if (selected) {
                Button(onClick = { onClick(index) }, modifier = Modifier.weight(1f).tvFocusRing()) { Text(label) }
            } else {
                OutlinedButton(onClick = { onClick(index) }, modifier = Modifier.weight(1f).tvFocusRing()) { Text(label) }
            }
        }
    }
}

@Composable
internal fun ValueLabel(text: String) {
    Text(text = text, color = Palette.text, modifier = Modifier.padding(top = 8.dp))
}

@Composable
internal fun DimText(text: String) {
    Text(
        text = text,
        color = Palette.textSoft,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

@Composable
internal fun BoldText(text: String, modifier: Modifier = Modifier) {
    Text(text = text, color = Palette.text, fontWeight = FontWeight.Bold, modifier = modifier)
}

/** RN shared/ui/GridBackground: faint lines every [gridDp]. */
@Composable
internal fun GridBackground(gridDp: Float = 20f, color: Color = Palette.white.copy(alpha = 0.08f)) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val step = gridDp * density
        var x = 0f
        while (x <= size.width) {
            drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
    }
}

@Composable
internal fun VSpace(dp: Int) = Spacer(modifier = Modifier.height(dp.dp))

@Composable
internal fun Scrim(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.bg),
    ) { content() }
}
