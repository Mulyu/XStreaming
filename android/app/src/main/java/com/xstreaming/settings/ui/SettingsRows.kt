package com.xstreaming.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xstreaming.R
import com.xstreaming.core.ui.sliderKeys
import com.xstreaming.core.ui.tvFocusRing
import kotlin.math.round
import kotlin.math.roundToInt

// Mirrors shared/config/palette.ts's accent/onAccent and provider.xbox/gfn
// exactly. SettingsTheme.kt is always dark (like the JS app), so these are
// read directly as row text as well as pill fills. Rows default to the
// plain accent; XboxLane/GfnLane/LaneTab pass XboxAccent/GfnAccent
// explicitly for the same rows SettingsView.tsx colored that way.
val SettingsAccent = Color(0xFF7AA2F7)
val SettingsOnAccent = Color(0xFF12172B)
val XboxAccent = Color(0xFF3FBF3F)
val GfnAccent = Color(0xFF76B900)

/** One labeled value this settings row can be set to. */
/**
 * One choice in a [ChoiceRow]. [group], when set, is a heading the dialog shows above the first
 * option of each run of equal groups (e.g. the aspect ratio in the resolution picker).
 */
data class SettingOption<T>(val value: T, val label: String, val group: String? = null)

/**
 * A single-line row (title, current value, a trailing chevron only when
 * [onClick] is set) with a Divider below -- the Compose counterpart of
 * shared/ui/SettingRows' ValueRow: "every row is one line -- the title and
 * the current value -- and pressing it opens a dialog that picks the
 * value. What the setting does is explained in that dialog, not in the
 * list" (that file's own header comment). ChoiceRow/SwitchRow/InfoRow/
 * SliderRow below are each just a different way of producing [valueText]
 * and [onClick], same composition the JS source uses.
 */
@Composable
private fun ValueRow(title: String, valueText: String, accent: Color, onClick: (() -> Unit)?) {
    Column {
        BoxWithConstraints(
            modifier = (if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .fillMaxWidth(),
        ) {
            // The value may take up to 55% of the row (min 140dp), so a long value such as the GFN
            // queue estimate isn't cut off on wide screens, while a narrow phone still keeps the title.
            val valueMax = maxOf(140.dp, maxWidth * 0.55f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Mirrors rowTitle/rowValue's own flex split: the title wraps up
                // to 2 lines (numberOfLines={2}) and takes the remaining space
                // (weight(1f)); the value is capped to valueMax (a share of the row
                // width, like rowValue's own maxWidth) so a long value ellipsizes
                // there instead of indefinitely squeezing the title.
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    valueText,
                    color = accent,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = valueMax).padding(start = 8.dp),
                )
                if (onClick != null) {
                    Icon(
                        Icons.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
        Divider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

// The dialog frame ChoiceRow/SwitchRow's OptionsDialog and SliderRow's own
// stepper dialog both build on -- mirrors SettingRows.tsx's own shared
// Dialog component (title + optional description + body + footer), so a
// future change to that shared shape (styling, a "flag" warning line,...)
// has one place to land instead of two copies that can drift apart.
// [confirmButton] defaults to none, matching OptionsDialog's Cancel-only
// footer; SliderRow's own dialog passes one for its separate Confirm step.
@Composable
private fun SettingsDialog(
    title: String,
    description: String?,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (!description.isNullOrEmpty()) {
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                content()
            }
        },
        confirmButton = confirmButton,
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.Cancel))
            }
        },
    )
}

// The option-list dialog ChoiceRow (and so SwitchRow) opens -- mirrors
// SettingRows.tsx's own Dialog+OptionItem: a scrollable list of options
// (the active one checkmarked in [accent]). Unlike SliderRow's own dialog,
// there's no separate confirm step: tapping an option both picks it and
// closes the dialog, same as OptionItem's own onPress there.
@Composable
private fun <T> OptionsDialog(
    title: String,
    description: String?,
    options: List<SettingOption<T>>,
    value: T,
    accent: Color,
    onChange: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(title = title, description = description, onDismiss = onDismiss) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            var lastGroup: String? = null
            options.forEach { option ->
                val active = option.value == value
                if (option.group != null && option.group != lastGroup) {
                    Text(
                        option.group,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                    )
                }
                lastGroup = option.group
                Row(
                    // selectable(), not plain clickable(): sets the
                    // selected/RadioButton accessibility semantics a
                    // screen reader needs to announce which option is
                    // currently active, same as the radio-button list
                    // this dialog replaced.
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = active, onClick = {
                            onChange(option.value)
                            onDismiss()
                        })
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        option.label,
                        color = if (active) accent else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (active) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
                    }
                }
            }
        }
    }
}

/**
 * A title + current-value row that opens a dialog listing [options] when
 * tapped -- the Compose counterpart of shared/ui/SettingRows' ChoiceRow. A
 * value is never changed in place: the row only shows the current one,
 * [description] only ever appears inside the dialog the tap opens, same as
 * the JS source. [accent] colors the current value and the active option,
 * same as that file's own per-caller accent prop (Material's primary color
 * by default, matching every call site that doesn't pass a provider color).
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    description: String?,
    options: List<SettingOption<T>>,
    value: T,
    onChange: (T) -> Unit,
    accent: Color = SettingsAccent,
) {
    var open by remember { mutableStateOf(false) }
    val currentLabel = options.firstOrNull { it.value == value }?.label ?: value.toString()
    ValueRow(title = title, valueText = currentLabel, accent = accent, onClick = { open = true })
    if (open) {
        OptionsDialog(
            title = title,
            description = description,
            options = options,
            value = value,
            accent = accent,
            onChange = onChange,
            onDismiss = { open = false },
        )
    }
}

/**
 * An on/off setting -- the Compose counterpart of shared/ui/SettingRows'
 * SwitchRow, which is literally ChoiceRow with Enable/Disable options:
 * there's no inline Switch in the original design either (a value is never
 * changed in place there, booleans included).
 */
@Composable
fun SwitchRow(
    title: String,
    description: String?,
    value: Boolean,
    onChange: (Boolean) -> Unit,
    accent: Color = SettingsAccent,
) {
    ChoiceRow(
        title = title,
        description = description,
        options = listOf(
            SettingOption(true, stringResource(R.string.Enable)),
            SettingOption(false, stringResource(R.string.Disable)),
        ),
        value = value,
        onChange = onChange,
        accent = accent,
    )
}

/**
 * A title + current-value row with a stepper dialog -- the Compose
 * counterpart of shared/ui/SettingRows' SliderRow: a draft value stepped
 * with «« / ‹ / › / »» buttons (the big step moves a tenth of the range,
 * same as that file's own bigStep), committed via [onChange] only on
 * Confirm, never continuously while stepping -- see this row's own earlier
 * version for why that matters (one MMKV write per commit, not one per
 * frame of what used to be a drag gesture).
 */
@Composable
fun SliderRow(
    title: String,
    description: String?,
    min: Float,
    max: Float,
    step: Float,
    value: Float,
    onChange: (Float) -> Unit,
    formatValue: (Float) -> String,
    accent: Color = SettingsAccent,
) {
    var open by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value) }

    // Mirrors SettingRows.tsx's own snap(): snaps the UNCLAMPED value to
    // the step grid first, then clamps -- clamping before snapping can
    // round down past the clamp when max isn't an exact multiple of step
    // from min, leaving the draft permanently stuck short of max with no
    // way to reach it. Also mirrors that function's own `.toFixed(6)`:
    // rounding to 6 decimal digits trims the float noise a fractional step
    // (e.g. 0.01f, not exactly representable in Float32) would otherwise
    // pile up over repeated taps. step <= 0f (shouldn't happen, but a
    // caller could pass a degenerate range) falls back to a plain clamp
    // rather than dividing by zero.
    fun snap(v: Float): Float {
        if (step <= 0f) {
            return v.coerceIn(min, max)
        }
        val snapped = (min + ((v - min) / step).roundToInt() * step).coerceIn(min, max)
        // kotlin.math.round, not roundToInt(): stays in Float range, so a
        // slider with a large magnitude (beyond Int range once multiplied
        // by 1e6) saturates to +/-Infinity instead of silently wrapping
        // through an Int overflow.
        return round(snapped * 1_000_000f) / 1_000_000f
    }

    val steps = if (step > 0f) ((max - min) / step).roundToInt().coerceAtLeast(1) else 0
    val bigStep = if (step > 0f) step * maxOf(2, (steps / 10f).roundToInt()) else 0f

    fun move(delta: Float) {
        draft = snap(draft + delta)
    }

    ValueRow(
        title = title,
        valueText = formatValue(value),
        accent = accent,
        onClick = {
            draft = snap(value)
            open = true
        },
    )
    if (open) {
        SettingsDialog(
            title = title,
            description = description,
            onDismiss = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    onChange(draft)
                    open = false
                }) {
                    Text(stringResource(R.string.Confirm))
                }
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { move(-bigStep) }, enabled = draft > min) { Text("««") }
                TextButton(onClick = { move(-step) }, enabled = draft > min) { Text("‹") }
                Text(formatValue(draft), color = accent, style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = { move(step) }, enabled = draft < max) { Text("›") }
                TextButton(onClick = { move(bigStep) }, enabled = draft < max) { Text("»»") }
            }
            Text(
                "${formatValue(min)} – ${formatValue(max)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A read-only line (title and value) -- the Compose counterpart of
 * shared/ui/SettingRows' InfoRow, for a figure the user can't change here
 * (e.g. GFN's remaining-playtime). No onLongPress-to-copy like the JS
 * version's own InfoRow has: that copies an auth token to the clipboard for
 * off-device inspection, a developer convenience rather than a setting, and
 * not ported here.
 */
@Composable
fun InfoRow(title: String, value: String, accent: Color = SettingsAccent) {
    ValueRow(title = title, valueText = value, accent = accent, onClick = null)
}

/**
 * A title (+ optional description) row the whole row triggers [onClick] on
 * -- shared by AccountSection.kt's account rows and the GFN lane's
 * resync-library row (a tappable action with a status line as its
 * description), and by the Common lane's "Key mapping" row, which -- like
 * SettingItem's own [description] prop in the JS source -- has none. A
 * trailing chevron + Divider, mirroring SettingItem's own Paper List.Item
 * (used for exactly these rows in SettingsView.tsx).
 */
@Composable
fun ActionRow(title: String, description: String? = null, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!description.isNullOrEmpty()) {
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Divider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * A [TopAppBar] with a back [IconButton] -- shared by SettingsScreen.kt's
 * own top bar and XboxSignInDialog.kt's full-screen sign-in flow, instead
 * of each hand-rolling the identical title+ArrowBack-IconButton shape.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = null)
            }
        },
    )
}

/**
 * A slider that is dragged right on the row (like the in-game volume), not opened in a dialog.
 * Follows the finger locally and stores the value when it lets go. On a remote the left/right keys
 * move it one step.
 */
@Composable
fun InlineSliderRow(
    title: String,
    description: String?,
    min: Float,
    max: Float,
    step: Float,
    value: Float,
    onChange: (Float) -> Unit,
    formatValue: (Float) -> String,
    accent: Color = SettingsAccent,
) {
    var local by remember { mutableStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) local = value }
    val steps = if (step > 0f) (((max - min) / step).roundToInt() - 1).coerceAtLeast(0) else 0
    Column {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatValue(local),
                    color = accent,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Slider(
                value = local,
                onValueChange = {
                    dragging = true
                    local = it
                },
                onValueChangeFinished = {
                    dragging = false
                    onChange(local)
                },
                valueRange = min..max,
                steps = steps,
                modifier = Modifier
                    .fillMaxWidth()
                    // A gamepad or remote moves it a step per press; touch drags as above.
                    .sliderKeys { direction ->
                        local = (local + direction * step).coerceIn(min, max)
                        onChange(local)
                    }
                    .tvFocusRing(RoundedCornerShape(8.dp)),
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
            )
            if (description != null) {
                Text(
                    description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Divider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
