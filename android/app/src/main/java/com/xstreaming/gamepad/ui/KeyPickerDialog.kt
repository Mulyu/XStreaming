package com.xstreaming.gamepad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xstreaming.R
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.gamepad.model.PickableKey
import com.xstreaming.gamepad.model.VirtualKeys

/** Port of features/virtual-keyboard/ui/KeyPicker.tsx: pick a keyboard key for a GFN key button. */
@Composable
fun KeyPickerDialog(onDismiss: () -> Unit, onSelect: (PickableKey) -> Unit) {
    val categories = VirtualKeys.Category.values().toList()
    var categoryIndex by remember { mutableStateOf(0) }
    val accent = Palette.Provider.gfn
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Palette.scrim.copy(alpha = 0.98f),
            contentColor = Palette.text,
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .widthIn(max = 640.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.gamepad_add_a_key),
                        color = Palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.tvFocusBold()) {
                        Text(stringResource(R.string.gamepad_close), color = Palette.textSoft)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                ) {
                    categories.forEachIndexed { index, cat ->
                        val selected = index == categoryIndex
                        val shape = RoundedCornerShape(14.dp)
                        Box(
                            modifier = Modifier
                                .tvFocusBold(shape)
                                .background(if (selected) accent.copy(alpha = 0.22f) else Palette.white.copy(alpha = 0.06f), shape)
                                .border(1.dp, if (selected) accent else Palette.outline, shape)
                                .clickable { categoryIndex = index }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(categoryLabel(cat)),
                                color = if (selected) accent else Palette.textSoft,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 260.dp),
                ) {
                    items(VirtualKeys.keys(categories[categoryIndex]), key = { "${it.vk}-${it.label}" }) { k ->
                        val shape = RoundedCornerShape(8.dp)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .tvFocusBold(shape)
                                .background(Palette.white.copy(alpha = 0.06f), shape)
                                .border(1.dp, Palette.text.copy(alpha = 0.16f), shape)
                                .clickable { onSelect(k) }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(text = k.label, color = Palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun categoryLabel(cat: VirtualKeys.Category): Int = when (cat) {
    VirtualKeys.Category.LETTERS -> R.string.gamepad_cat_letters
    VirtualKeys.Category.NUMBERS -> R.string.gamepad_cat_numbers
    VirtualKeys.Category.MODIFIERS -> R.string.gamepad_cat_modifiers
    VirtualKeys.Category.NAVIGATION -> R.string.gamepad_cat_navigation
    VirtualKeys.Category.FUNCTION -> R.string.gamepad_cat_function
    VirtualKeys.Category.EDITING -> R.string.gamepad_cat_editing
}
