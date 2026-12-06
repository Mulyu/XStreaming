package com.xstreaming.gamepad.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.gamepad.model.CoverButton
import com.xstreaming.gamepad.model.GamepadLayout
import com.xstreaming.gamepad.model.GamepadProfileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Kotlin side of features/controller-customization coverGamepadBus: joins the
 * foldable cover screen ([CoverDisplay]) to the stream screen. The stream
 * registers its press/release handlers and marks a game live while
 * connected; the editor pushes each layout change so the cover previews it.
 * Main thread only.
 */
object CoverGamepadBus {
    private val _layout = MutableStateFlow<List<CoverButton>>(emptyList())
    val layout: StateFlow<List<CoverButton>> = _layout.asStateFlow()

    private val _active = MutableStateFlow(false)

    /** A stream is connected, so the cover shows its buttons (not the idle text). */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private var onPressIn: ((String) -> Unit)? = null
    private var onPressOut: ((String) -> Unit)? = null

    fun setLayout(buttons: List<CoverButton>) {
        _layout.value = buttons
    }

    fun setActive(value: Boolean) {
        _active.value = value
    }

    fun setHandlers(pressIn: (String) -> Unit, pressOut: (String) -> Unit) {
        onPressIn = pressIn
        onPressOut = pressOut
    }

    fun clearHandlers() {
        onPressIn = null
        onPressOut = null
    }

    fun pressIn(name: String) {
        onPressIn?.invoke(name)
    }

    fun pressOut(name: String) {
        onPressOut?.invoke(name)
    }
}

/**
 * Port of CoverLayoutOverlay: arrange a profile's cover-screen buttons on the
 * inner screen, which stands in for the cover. Positions and sizes are
 * fractions of the surface. The "enable" switch is written at once (as RN
 * does); the layout only on Save. The cover is presented while editing so the
 * layout previews live there during a stream; leaving dismisses it, and the
 * stream screen brings it back if the profile has it enabled.
 */
@Composable
fun CoverLayoutEditor(store: GamepadProfileStore, profileName: String, onClose: () -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.bg),
    ) {
        val w = maxWidth.value.toDouble()
        val h = maxHeight.value.toDouble()
        var buttons by remember { mutableStateOf<List<CoverButton>>(emptyList()) }
        var enabled by remember { mutableStateOf(false) }
        var current by remember { mutableStateOf<String?>(null) }

        val context = LocalContext.current
        DisposableEffect(profileName) {
            context.findActivity()?.let { CoverDisplay.present(it) }
            onDispose { CoverDisplay.dismiss() }
        }

        LaunchedEffect(profileName) {
            val initial = store.coverLayout(profileName)
            buttons = initial
            enabled = store.coverEnabled(profileName)
            CoverGamepadBus.setLayout(initial)
        }

        fun applyLayout(next: List<CoverButton>) {
            buttons = next
            CoverGamepadBus.setLayout(next)
        }

        GridBackground(GamepadLayout.SNAP_GRID.toFloat())

        buttons.forEach { b ->
            val side = b.size * w
            DraggableItem(
                x = b.x * w,
                y = b.y * h,
                width = side,
                height = side,
                focusShape = RoundedCornerShape(16.dp),
                onTap = { current = b.name },
                onDragEnd = { left, top ->
                    val (sx, sy) = GamepadLayout.snapCenterToGrid(left, top, side, side)
                    val maxX = 1 - b.size
                    val maxY = 1 - (b.size * w) / h
                    applyLayout(
                        buttons.map {
                            if (it.name != b.name) {
                                it
                            } else {
                                it.copy(
                                    x = (sx / w).coerceIn(0.0, maxOf(0.0, maxX)),
                                    y = (sy / h).coerceIn(0.0, maxOf(0.0, maxY)),
                                )
                            }
                        },
                    )
                },
                modifier = Modifier.alpha(if (b.show) 1f else 0.35f),
            ) {
                val shape = RoundedCornerShape(16.dp)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(side.dp)
                        .background(Palette.accent.copy(alpha = 0.14f), shape)
                        .border(1.5.dp, Palette.accent, shape),
                ) {
                    Text(b.label, color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .zIndex(10f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                Switch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        store.setCoverEnabled(profileName, it)
                    },
                    modifier = Modifier.tvFocusRing(),
                )
                Text(
                    stringResource(R.string.gamepad_enable_cover_controls),
                    color = Palette.text,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { applyLayout(GamepadProfileStore.defaultCoverLayout()) },
                    modifier = Modifier.padding(start = 6.dp).tvFocusRing(),
                ) { Text(stringResource(R.string.gamepad_reset)) }
                Button(
                    onClick = {
                        store.saveCoverLayout(profileName, buttons)
                        CoverGamepadBus.setLayout(buttons)
                        onClose()
                    },
                    modifier = Modifier.padding(start = 6.dp).tvFocusRing(),
                ) { Text(stringResource(R.string.gamepad_save)) }
                TextButton(
                    onClick = {
                        // Discard unsaved edits: the cover goes back to the saved layout.
                        CoverGamepadBus.setLayout(store.coverLayout(profileName))
                        onClose()
                    },
                    modifier = Modifier.padding(start = 6.dp).tvFocusRing(),
                ) { Text(stringResource(R.string.gamepad_back)) }
            }
        }

        val selected = buttons.firstOrNull { it.name == current }
        if (selected != null) {
            EditorDialog(onDismiss = { current = null }) {
                SectionTitle("${stringResource(R.string.gamepad_size)}: ${String.format(Locale.US, "%.2f", selected.size)}")
                SnapSlider(
                    value = selected.size,
                    min = 0.08,
                    max = 0.35,
                    step = 0.01,
                    onChange = { size -> applyLayout(buttons.map { if (it.name == selected.name) it.copy(size = size) else it }) },
                )
                BoolSection(
                    title = stringResource(R.string.gamepad_show_title),
                    value = selected.show,
                    onChange = { show -> applyLayout(buttons.map { if (it.name == selected.name) it.copy(show = show) else it }) },
                    falseLabel = stringResource(R.string.gamepad_hide),
                    trueLabel = stringResource(R.string.gamepad_show),
                    trueFirst = true,
                )
                CloseButton(stringResource(R.string.gamepad_close)) { current = null }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
