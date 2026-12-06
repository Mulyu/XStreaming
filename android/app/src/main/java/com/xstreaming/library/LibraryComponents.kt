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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.StreamProvider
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
    /** A count balloon after the label (the wishlist's on-sale count); hidden at 0. */
    badge: Int = 0,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(50)
    val fg = if (active) Palette.onAccent else Palette.textSoft
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .tvFocusBold(shape)
            .clip(shape)
            .background(if (active) Palette.accent else Palette.surfaceHigh)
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

/** "-NN%" on a card's top-right corner, in the colour of the service the discount is on. */
@Composable
internal fun SaleBadge(sale: Sale, big: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(if (big) 6.dp else 5.dp))
            .background(
                Palette.saleBadge(
                    when (sale.provider) {
                        SaleProvider.XBOX -> StreamProvider.XBOX
                        SaleProvider.GFN -> StreamProvider.GFN
                        null -> null
                    },
                ),
            )
            .padding(horizontal = if (big) 7.dp else 5.dp, vertical = 2.dp),
    ) {
        Text(
            text = "-${sale.percent}%",
            color = Palette.onAccent,
            fontSize = if (big) 12.sp else 10.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** The mark after the Xbox badge for a title included with Game Pass (LibraryView's CatalogMark). */
@Composable
internal fun GamePassMark(label: String, size: Dp = 18.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(4.dp))
            .background(Palette.Provider.xbox)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "GP",
            color = Palette.white,
            fontSize = (size.value * 0.45f).sp,
            fontWeight = FontWeight.Bold,
        )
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
