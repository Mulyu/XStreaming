package com.xstreaming.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The chrome the four tab screens (Library, Store, Chart, Settings) share, so they read as one
 * app: the title row, the filter pill and the divider between two pill groups.
 */

/** The tallest trailing control any tab puts in its title row (a 36dp round button). */
private val TAB_HEADER_MIN_HEIGHT = 36.dp

/** The tab's title row: [title], an optional [count], then [trailing] actions pushed to the end. */
@Composable
fun TabHeader(
    title: String,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    count: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)
            // Library's header carries 36dp action buttons; Chart and Settings carry none. Without a
            // shared floor their rows were shorter and the content below sat at different heights.
            .heightIn(min = TAB_HEADER_MIN_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = Palette.text,
            fontSize = if (isTv) 24.sp else 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
        if (count != null) Text(count, color = Palette.textSoft, fontSize = 13.sp)
        trailing()
    }
}

/** The thin vertical rule between two groups of pills in one row (provider | filters). */
@Composable
fun PillGroupDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(20.dp)
            .background(Palette.outline),
    )
}

/** One labelled filter pill (LibraryView's FilterChip). */
@Composable
fun FilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    big: Boolean = false,
    /** A count balloon after the label (the wishlist's on-sale count); hidden at 0. */
    badge: Int = 0,
    enabled: Boolean = true,
    /** The fill when [active] (accent by default; a provider or chart colour elsewhere). */
    activeColor: Color = Palette.accent,
) {
    val shape = RoundedCornerShape(50)
    val fg = if (active) Palette.onAccent else Palette.textSoft
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .tvFocusBold(shape)
            .clip(shape)
            .background(if (active) activeColor else Palette.surfaceHigh)
            .semantics { selected = active }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (big) 14.dp else 11.dp, vertical = if (big) 8.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(if (big) 16.dp else 14.dp))
        Text(
            text = label,
            color = if (active) Palette.onAccent else Palette.text,
            fontSize = if (big) 15.sp else 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 16.dp, minHeight = 16.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Palette.sale)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badge > 99) "99+" else badge.toString(),
                    color = Palette.onAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (trailingIcon != null) Icon(trailingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
    }
}

