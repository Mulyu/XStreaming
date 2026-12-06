package com.xstreaming.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.core.ui.tvFocusRing

/** Dim fill for a provider a title is listed on but not owned on (LibraryView's DIM_BADGE_BG). */
internal val DimBadgeBg = Palette.text.copy(alpha = 0.3f)

/** One labelled filter pill (LibraryView's FilterChip). */
@Composable
internal fun FilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    big: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    val fg = if (active) Palette.onAccent else Palette.textSoft
    Row(
        modifier = modifier
            .tvFocusBold(shape)
            .clip(shape)
            .background(if (active) Palette.accent else Palette.surfaceHigh)
            .clickable(role = Role.Button, onClick = onClick)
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
        if (trailingIcon != null) Icon(trailingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
    }
}

/** A round icon-only button with a TV focus ring. */
@Composable
internal fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Palette.text,
    background: Color = Palette.surfaceHigh,
    size: Dp = 36.dp,
) {
    Box(
        modifier = modifier
            .tvFocusRing(CircleShape)
            .sizeIn(minWidth = size, minHeight = size)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

/** The square "X" / "N" provider mark: lit in the service colour when owned there, dimmed otherwise. */
@Composable
internal fun ProviderBadge(
    letter: String,
    color: Color,
    owned: Boolean,
    size: Dp = 18.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(4.dp))
            .background(if (owned) color else DimBadgeBg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter,
            color = if (owned) Palette.white else Palette.textSoft,
            fontSize = (size.value * 0.6f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
