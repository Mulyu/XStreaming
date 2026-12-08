package com.xstreaming.chart

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.app.AppContainer
import com.xstreaming.catalog.isOwned
import com.xstreaming.core.ui.FilterPill
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.PillGroupDivider
import com.xstreaming.core.ui.PullRefreshBox
import com.xstreaming.core.ui.TabHeader
import com.xstreaming.core.ui.rememberIsTelevision
import com.xstreaming.core.ui.StreamProvider
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.core.ui.tvFocusRow
import com.xstreaming.library.RemoteImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import java.text.NumberFormat

/** Rows from the end at which the next page is asked for. */
private const val LOAD_MORE_THRESHOLD = 6

/**
 * The Store charts screen (pages/chart/index.tsx): Xbox / Steam tabs, best
 * sellers or new releases, On sale and Available filters, one row per ranked
 * title with its price, rating and genres, and a favorite (owned) or
 * wishlist (not owned) toggle.
 */
@Composable
fun ChartScreen(container: AppContainer, onOpenTitle: (key: String) -> Unit) {
    val controller = remember(container) { ChartModule.get(container) }
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    val isTv = rememberIsTelevision()

    fun open(row: StoreRow) {
        val key = controller.openKey(row)
        if (key != null) {
            onOpenTitle(key)
            return
        }
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(StoreLogic.storeUrl(row, state.provider)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: ActivityNotFoundException) {
            // No browser: nothing else to open.
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.bg)) {
        ChartHeader(state, controller, isTv)
        val rows = state.rows
        PullRefreshBox(
            refreshing = state.refreshing,
            onRefresh = controller::refresh,
            modifier = Modifier.weight(1f),
            enabled = !isTv,
        ) {
            when {
                rows.isEmpty() && (state.loading || state.loadingMore) -> CentreMessage {
                    CircularProgressIndicator(color = Palette.accent, modifier = Modifier.size(28.dp))
                    Text(stringResource(R.string.chart_loading), color = Palette.textSoft, fontSize = 13.sp)
                }
                rows.isEmpty() -> CentreMessage {
                    Icon(Icons.Filled.ShoppingCart, contentDescription = null, tint = Palette.textDim, modifier = Modifier.size(34.dp))
                    Text(stringResource(R.string.chart_empty), color = Palette.textSoft, fontSize = 13.sp)
                // An empty or failed chart has no list to pull: keep a way to retry.
                RefreshChip(state.refreshing, controller::refresh)
                }
                else -> {
                    // One scroll position per tab and chart, like the RN list remounting its data.
                    val listState = remember(state.provider, state.kind) { LazyListState() }
                    LaunchedEffect(listState, controller) {
                        snapshotFlow {
                            val info = listState.layoutInfo
                            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                            Pair(
                                info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_MORE_THRESHOLD,
                                info.totalItemsCount,
                            )
                        }
                            .distinctUntilChanged()
                            .filter { it.first }
                            .collect { controller.loadMore() }
                    }
                    // During composition (before the list measures and would crash); the write is queued.
                    remember(rows) {
                        val ids = rows.map { it.id }
                        if (ids.size != ids.toSet().size) com.xstreaming.core.diag.Diagnostics.reportDuplicateKeys("chart", ids)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp),
                    ) {
                        items(rows, key = { it.id }) { row ->
                            val key = StoreLogic.rowKey(row)
                            val owned = controller.resolve(row)?.isOwned == true
                            val saved = if (owned) key in state.favoriteKeys else key in state.wishlistKeys
                            ChartRow(
                                row = row,
                                provider = state.provider,
                                owned = owned,
                                saved = saved,
                                onOpen = { open(row) },
                                onToggleSaved = { controller.toggleSaved(row) },
                            )
                        }
                        if (state.loadingMore) {
                            item(key = "footer") {
                                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Palette.accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartHeader(state: ChartUiState, controller: ChartController, isTv: Boolean) {
    Column {
        TabHeader(title = stringResource(R.string.chart_title), isTv = isTv)
        // Provider | filters in one row, the same pill row as Library and Store.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterPill(
                label = stringResource(R.string.chart_tab_xbox),
                active = state.provider == StoreProvider.XCLOUD,
                onClick = { controller.selectProvider(StoreProvider.XCLOUD) },
                big = isTv,
                activeColor = Palette.Provider.xbox,
            )
            FilterPill(
                label = stringResource(R.string.chart_tab_steam),
                active = state.provider == StoreProvider.GFN,
                onClick = { controller.selectProvider(StoreProvider.GFN) },
                big = isTv,
                activeColor = Palette.Provider.gfn,
            )
            PillGroupDivider()
            FilterPill(
                label = stringResource(R.string.chart_best_sellers),
                active = state.kind == ChartKind.BEST,
                onClick = { controller.selectKind(ChartKind.BEST) },
                big = isTv,
                activeColor = Palette.warning.copy(alpha = 0.9f),
            )
            FilterPill(
                label = stringResource(R.string.chart_new_releases),
                active = state.kind == ChartKind.NEW,
                onClick = { controller.selectKind(ChartKind.NEW) },
                big = isTv,
                activeColor = Palette.warning.copy(alpha = 0.9f),
            )
            FilterPill(
                label = stringResource(R.string.chart_on_sale),
                active = state.saleOnly,
                onClick = controller::toggleSaleOnly,
                big = isTv,
                activeColor = Palette.sale,
            )
            if (state.provider == StoreProvider.XCLOUD) {
                FilterPill(
                    label = stringResource(R.string.chart_cloud_only),
                    active = state.cloudOnly,
                    onClick = controller::toggleCloudOnly,
                    big = isTv,
                )
            }
            FilterPill(
                label = stringResource(R.string.chart_available_only),
                active = state.availableOnly,
                onClick = controller::toggleAvailableOnly,
                big = isTv,
            )
            // A phone refreshes by pulling the list; a remote has nothing to pull.
            if (isTv) RefreshChip(state.refreshing, controller::refresh)
        }
    }
}

/** The refresh button TV keeps (a phone pulls the list instead). */
@Composable
private fun RefreshChip(refreshing: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .tvFocusBold(shape)
            .height(28.dp)
            .clip(shape)
            .background(Palette.text.copy(alpha = 0.14f))
            .clickable(role = Role.Button, enabled = !refreshing, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (refreshing) {
            CircularProgressIndicator(color = Palette.textSoft, modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
        } else {
            Icon(Icons.Filled.Refresh, contentDescription = null, tint = Palette.textSoft, modifier = Modifier.size(14.dp))
        }
        Text(stringResource(R.string.chart_refresh), color = Palette.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CentreMessage(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(bottom = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) { content() }
}

@Composable
private fun ChartRow(
    row: StoreRow,
    provider: StoreProvider,
    owned: Boolean,
    saved: Boolean,
    onOpen: () -> Unit,
    onToggleSaved: () -> Unit,
) {
    // A title outside the account's catalog: still part of the ranking, dimmed, nothing to launch.
    val dim = if (row.catalogTitle == null) 0.45f else 1f
    val rowShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRow(rowShape)
            .clip(rowShape)
            .clickable(onClick = onOpen)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "#${row.rank}",
            modifier = Modifier.width(28.dp).alpha(dim),
            color = Palette.textDim,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
        )
        val coverShape = RoundedCornerShape(8.dp)
        RemoteImage(
            url = row.imageUrl,
            modifier = Modifier.size(64.dp).clip(coverShape).background(Palette.surfaceHigh).alpha(dim),
            maxPx = 192,
        )
        Column(Modifier.weight(1f).alpha(dim), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                row.title,
                color = Palette.text,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            row.rating?.let { RatingLine(it) }
            val genres = row.genres.orEmpty().take(2)
            if (genres.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    genres.forEach { genre ->
                        val label = if (provider == StoreProvider.XCLOUD) {
                            XboxGenres.labelRes(genre)?.let { stringResource(it) } ?: genre
                        } else {
                            genre
                        }
                        Text(
                            label,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Palette.text.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            color = Palette.textSoft,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            row.price?.let { price -> PriceLine(row, price, provider) }
        }
        val label = stringResource(
            when {
                owned && saved -> R.string.chart_favorite_remove
                owned -> R.string.chart_favorite_add
                saved -> R.string.chart_wishlist_remove
                else -> R.string.chart_wishlist_add
            },
        )
        val icon = when {
            owned && saved -> Icons.Filled.Favorite
            owned -> Icons.Filled.FavoriteBorder
            saved -> BookmarkIcons.filled
            else -> BookmarkIcons.outline
        }
        val onColor = if (owned) Palette.sale else Palette.accent
        val actionShape = RoundedCornerShape(12.dp)
        Box(
            modifier = Modifier
                .tvFocusBold(actionShape)
                .size(44.dp)
                .clip(actionShape)
                .semantics {
                    contentDescription = label
                    selected = saved
                }
                .clickable(role = Role.Button, onClick = onToggleSaved),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (saved) onColor else Palette.textSoft, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun PriceLine(row: StoreRow, price: String, provider: StoreProvider) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.discountPercent?.let { pct ->
            Text(
                "-$pct%",
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Palette.saleBadge(if (provider == StoreProvider.XCLOUD) StreamProvider.XBOX else StreamProvider.GFN))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                color = Palette.onAccent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        row.originalPrice?.let {
            Text(it, color = Palette.textDim, fontSize = 11.sp, textDecoration = TextDecoration.LineThrough)
        }
        val onSale = row.originalPrice != null
        Text(
            price,
            color = if (onSale) Palette.sale else Palette.textSoft,
            fontSize = 12.sp,
            fontWeight = if (onSale) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** "★ 4.3 (1,204)" or "非常に好評 (12,345)" (StoreRatingLine). */
@Composable
private fun RatingLine(rating: StoreRating) {
    val count = rating.count?.takeIf { it > 0 }?.let { "(" + NumberFormat.getIntegerInstance().format(it) + ")" }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        when (rating) {
            is StoreRating.Stars -> {
                Icon(Icons.Filled.Star, contentDescription = null, tint = Palette.warning, modifier = Modifier.size(13.dp))
                Text(String.format(java.util.Locale.ROOT, "%.1f", rating.average), color = Palette.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            is StoreRating.Review -> {
                val color = when (rating.sentiment) {
                    StoreRating.Sentiment.POSITIVE -> Palette.info
                    StoreRating.Sentiment.MIXED -> Palette.warning
                    StoreRating.Sentiment.NEGATIVE -> Palette.sale
                }
                Text(
                    rating.label,
                    modifier = Modifier.weight(1f, fill = false),
                    color = color,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        count?.let { Text(it, color = Palette.textDim, fontSize = 11.sp) }
    }
}

/** Material's bookmark icons, which material-icons-core doesn't include. */
private object BookmarkIcons {
    val filled: ImageVector by lazy {
        icon("Bookmark", "M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z")
    }
    val outline: ImageVector by lazy {
        icon(
            "BookmarkBorder",
            "M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2zM17,18l-5,-2.18L7,18V5h10v13z",
        )
    }

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
            .build()
}
