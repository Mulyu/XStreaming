package com.xstreaming.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xstreaming.R
import com.xstreaming.app.AppContainer
import com.xstreaming.auth.GfnAccountState
import com.xstreaming.catalog.CatalogState
import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.GfnVariant
import com.xstreaming.catalog.SteamPriceClient
import com.xstreaming.catalog.SteamPriceInfo
import com.xstreaming.catalog.isOwned
import com.xstreaming.core.ui.Palette
import com.xstreaming.core.ui.rememberIsTelevision
import com.xstreaming.core.ui.tvFocusBold
import com.xstreaming.core.ui.tvFocusRing
import com.xstreaming.core.ui.tvFocusRow
import com.xstreaming.platform.PlatformModule
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.platform.launch.TitleShortcuts
import com.xstreaming.settings.ui.GfnSignInDialog
import com.xstreaming.stream.StreamRequest
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Port of src/pages/library-title-detail: the title's art and facts, and
 * the "Play on" list (Xbox Cloud Gaming, GeForce NOW per store) whose rows
 * launch the stream and remember the choice. A wishlisted title outside
 * every catalog shows the stores it can be bought from instead.
 *
 * Not ported (no data source in the Kotlin catalog yet): Microsoft Store
 * price / rating / Game Pass inclusion, the store's features, trailer and
 * screenshots, GFN's own detail text, and the Steam rating line.
 */
@Composable
internal fun TitleDetailScreen(
    container: AppContainer,
    titleKey: String,
    onPlay: (StreamRequest) -> Unit,
    onBack: () -> Unit,
) {
    val library = remember(container) { LibraryModule.get(container) }
    val store = library.store
    val context = LocalContext.current
    val isTv = rememberIsTelevision()
    val scope = rememberCoroutineScope()

    LaunchedEffect(library) { library.refreshOnce() }

    val catalogState by container.catalog.state.collectAsState()
    val revision by library.revision.collectAsState()
    val gfnAccount by container.auth.gfn.collectAsState()

    val catalogTitle: CatalogTitle? = remember(catalogState, titleKey) { container.catalog.find(titleKey) }
    val wishlistEntry = remember(revision, titleKey) { store.wishlist().firstOrNull { it.key == titleKey } }
    val title = catalogTitle ?: wishlistEntry?.let { LibraryList.wishlistStub(it).title }

    if (title == null) {
        Column(Modifier.fillMaxSize().background(Palette.bg)) {
            RoundIconButton(
                Icons.Filled.ArrowBack,
                stringResource(R.string.library_close),
                onBack,
                Modifier.padding(16.dp),
            )
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (catalogState is CatalogState.Loading) {
                    CircularProgressIndicator(color = Palette.accent)
                } else {
                    Text(stringResource(R.string.library_no_results), color = Palette.textSoft)
                }
            }
        }
        return
    }

    val owned = title.isOwned
    val isFavorite = remember(revision, titleKey) { store.isFavorite(titleKey) }
    val isWishlisted = wishlistEntry != null
    val preference = remember(revision, titleKey) { store.preference(titleKey) }
    val storeOnly = catalogTitle == null || (title.xcloud == null && title.gfn == null)
    val refs = wishlistEntry?.refs

    // Steam prices for every GFN store variant on Steam (and the wishlist's own Steam ref).
    val steamIds = remember(title, refs) {
        (title.gfn?.variants.orEmpty().mapNotNull { it.steamAppId } + listOfNotNull(refs?.steam))
            .filter { it.isNotEmpty() }
            .distinct()
    }
    var steamPrices by remember(steamIds) { mutableStateOf<Map<String, SteamPriceInfo>>(emptyMap()) }
    LaunchedEffect(steamIds) {
        if (steamIds.isEmpty()) return@LaunchedEffect
        val cc = Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"
        steamPrices = SteamPriceClient.fetchPrices(steamIds, cc)
    }

    // A GFN launch waiting on the sign-in dialog.
    var pendingGfn by remember { mutableStateOf<CatalogPreference.Gfn?>(null) }
    var gfnExpanded by rememberSaveable { mutableStateOf(false) }
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }

    fun play(choice: CatalogPreference) {
        val playable = catalogTitle ?: return
        library.launch(playable, choice)?.let(onPlay)
    }

    fun playGfn(variant: GfnVariant) {
        val choice = CatalogPreference.Gfn(store = variant.store, gfnId = variant.appId)
        if (gfnAccount !is GfnAccountState.SignedIn) {
            pendingGfn = choice
            return
        }
        play(choice)
    }

    fun toggleSave() {
        if (owned) {
            store.setFavorite(titleKey, !isFavorite)
        } else if (isWishlisted) {
            store.removeFromWishlist(titleKey)
        } else {
            store.addToWishlist(WishlistLogic.entryFor(title, System.currentTimeMillis()))
        }
        library.changed()
    }

    val shortcutsSupported = remember(isTv) { !isTv && PlatformModule.get(container).shortcuts.isSupported() }
    val shortcutTexts = ShortcutTexts(
        requested = stringResource(R.string.library_shortcut_requested),
        unavailable = stringResource(R.string.library_shortcut_unavailable),
        failed = stringResource(R.string.library_shortcut_failed),
    )
    fun addShortcut(launch: TitleLaunch?) {
        scope.launch {
            val result = launch?.let { PlatformModule.get(container).shortcuts.requestPin(it) }
                ?: TitleShortcuts.Result.MissingId
            val message = when (result) {
                is TitleShortcuts.Result.Requested -> shortcutTexts.requested
                TitleShortcuts.Result.Unsupported -> shortcutTexts.unavailable
                TitleShortcuts.Result.MissingId -> shortcutTexts.failed
                is TitleShortcuts.Result.Failed ->
                    listOfNotNull(shortcutTexts.failed, result.message).joinToString(": ")
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    val linkFailed = stringResource(R.string.library_store_link_failed)
    fun openUrl(url: String) = openExternal(context, url, linkFailed)

    val raw = title.xcloud?.raw.orEmpty()
    val developer = rawText(raw, "DeveloperName", "developerName")
    val publisher = rawText(raw, "PublisherName", "publisherName")
        ?: title.gfn?.variants?.firstNotNullOfOrNull { it.publisher?.takeIf(String::isNotBlank) }
    val description = rawText(raw, "ProductDescription", "ShortDescription", "Description")

    Box(Modifier.fillMaxSize().background(Palette.bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Hero(
                imageUrl = TitleLauncher.artUrl(raw, "Image_Hero")
                    ?: TitleLauncher.artUrl(raw, "Image_BoxArt")
                    ?: title.imageUrl,
                isTv = isTv,
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .padding(horizontal = if (isTv) 48.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            title.title,
                            color = Palette.text,
                            fontSize = if (isTv) 28.sp else 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (title.genres.isNotEmpty()) {
                            Text(
                                title.genres.take(3).joinToString(" · "),
                                color = Palette.textSoft,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val saveOn = if (owned) isFavorite else isWishlisted
                    val saveLabel = stringResource(
                        when {
                            owned && saveOn -> R.string.library_favorite_remove
                            owned -> R.string.library_favorite_add
                            saveOn -> R.string.library_wishlist_remove
                            else -> R.string.library_wishlist_add
                        },
                    )
                    RoundIconButton(
                        icon = when {
                            owned && saveOn -> Icons.Filled.Favorite
                            owned -> Icons.Filled.FavoriteBorder
                            saveOn -> Icons.Filled.Check
                            else -> Icons.Filled.Add
                        },
                        contentDescription = saveLabel,
                        onClick = ::toggleSave,
                        tint = if (saveOn) Palette.sale else Palette.text,
                        size = 44.dp,
                    )
                }

                if (developer != null || publisher != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        developer?.let { MetaColumn(stringResource(R.string.library_developer), it) }
                        publisher?.let { MetaColumn(stringResource(R.string.library_publisher), it) }
                    }
                }

                if (storeOnly) {
                    StoreOnlySection(
                        productId = refs?.xbox,
                        steamAppId = refs?.steam,
                        steamPrice = refs?.steam?.let { steamPrices[it] },
                        snapshot = wishlistEntry?.snapshot,
                        onOpen = ::openUrl,
                    )
                } else {
                    SectionLabel(stringResource(R.string.library_play_on))
                    title.xcloud?.let { xcloud ->
                        val productId = TitleLauncher.productIdOf(xcloud.raw) ?: xcloud.productId
                        ProviderRow(
                            letter = "X",
                            color = Palette.Provider.xbox,
                            lit = xcloud.hasEntitlement,
                            name = "Xbox Cloud Gaming",
                            sub = stringResource(
                                if (xcloud.hasEntitlement) R.string.library_included_game_pass else R.string.library_view_details,
                            ),
                            remembered = preference == CatalogPreference.Xcloud,
                            storeUrl = productId.takeIf { it.isNotEmpty() }?.let(TitleLauncher::xboxStoreUrl),
                            onStore = ::openUrl,
                            onShortcut = if (shortcutsSupported) {
                                {
                                    // Keep the raw item so the shortcut still resolves after the catalog drops it.
                                    library.scope.launch {
                                        TitleLauncher.saveShortcutSnapshot(container.keyValueStore, xcloud.raw)
                                    }
                                    addShortcut(TitleLauncher.plan(title, CatalogPreference.Xcloud)?.recent)
                                }
                            } else {
                                null
                            },
                            trailing = Icons.Filled.KeyboardArrowRight,
                            onClick = { play(CatalogPreference.Xcloud) },
                        )
                    }
                    title.gfn?.let { gfn ->
                        val variants = gfn.variants
                        val sole = variants.singleOrNull()
                        val soleSteam = sole?.takeIf { !it.owned }?.steamAppId?.let { steamPrices[it] }
                        ProviderRow(
                            letter = "N",
                            color = Palette.Provider.gfn,
                            lit = variants.any { it.owned },
                            name = "GeForce NOW",
                            sub = if (sole == null) {
                                stringResource(R.string.library_store_count, variants.size)
                            } else {
                                sole.store
                            },
                            price = soleSteam,
                            remembered = preference is CatalogPreference.Gfn,
                            storeUrl = sole?.steamAppId?.takeIf { it.isNotEmpty() }?.let(TitleLauncher::steamStoreUrl),
                            onStore = ::openUrl,
                            onShortcut = if (shortcutsSupported && sole != null) {
                                { addShortcut(TitleLauncher.gfnShortcut(title, sole)) }
                            } else {
                                null
                            },
                            trailing = when {
                                sole != null -> Icons.Filled.KeyboardArrowRight
                                gfnExpanded -> Icons.Filled.KeyboardArrowUp
                                else -> Icons.Filled.KeyboardArrowDown
                            },
                            onClick = {
                                if (sole != null) playGfn(sole) else gfnExpanded = !gfnExpanded
                            },
                        )
                        if (sole == null && gfnExpanded) {
                            val ownedLabel = stringResource(R.string.library_gfn_owned)
                            variants.forEach { variant ->
                                VariantRow(
                                    variant = variant,
                                    ownedLabel = ownedLabel,
                                    price = variant.takeIf { !it.owned }?.steamAppId?.let { steamPrices[it] },
                                    remembered = (preference as? CatalogPreference.Gfn)?.let {
                                        it.store == variant.store && it.gfnId == variant.appId
                                    } == true,
                                    onOpen = ::openUrl,
                                    onShortcut = if (shortcutsSupported) {
                                        { addShortcut(TitleLauncher.gfnShortcut(title, variant)) }
                                    } else {
                                        null
                                    },
                                    onClick = { playGfn(variant) },
                                )
                            }
                        }
                    }
                    if (preference != null && TitleLauncher.isPreferenceAvailable(title, preference)) {
                        Text(stringResource(R.string.library_remembered_choice), color = Palette.textDim, fontSize = 12.sp)
                    }
                }

                if (description != null) {
                    SectionLabel(stringResource(R.string.library_description))
                    Text(
                        description,
                        color = Palette.textSoft,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(if (descriptionExpanded) R.string.library_collapse else R.string.library_expand),
                        color = Palette.accent,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .tvFocusBold(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) { descriptionExpanded = !descriptionExpanded }
                            .padding(vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(32.dp))
            }
        }

        RoundIconButton(
            icon = Icons.Filled.ArrowBack,
            contentDescription = stringResource(R.string.library_close),
            onClick = onBack,
            modifier = Modifier.padding(12.dp),
            background = Palette.scrim.copy(alpha = 0.6f),
            size = 40.dp,
        )
    }

    pendingGfn?.let { choice ->
        GfnSignInDialog(
            onDismiss = { pendingGfn = null },
            onSignedIn = {
                pendingGfn = null
                container.auth.reload()
                play(choice)
            },
        )
    }
}

private class ShortcutTexts(val requested: String, val unavailable: String, val failed: String)

@Composable
private fun Hero(imageUrl: String?, isTv: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (isTv) 21f / 7f else 16f / 9f)
            .background(Palette.surface),
    ) {
        if (imageUrl != null) {
            RemoteImage(url = imageUrl, modifier = Modifier.fillMaxSize(), maxPx = 1280)
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.bg)),
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        color = Palette.textDim,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun MetaColumn(label: String, value: String) {
    Column {
        Text(label, color = Palette.textDim, fontSize = 12.sp)
        Text(value, color = Palette.text, fontSize = 14.sp)
    }
}

@Composable
private fun ProviderMark(letter: String, color: Color, lit: Boolean) {
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (lit) color.copy(alpha = 0.18f) else DimBadgeBg),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, color = if (lit) color else Palette.textSoft, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ProviderRow(
    letter: String,
    color: Color,
    lit: Boolean,
    name: String,
    sub: String,
    remembered: Boolean,
    storeUrl: String?,
    onStore: (String) -> Unit,
    onShortcut: (() -> Unit)?,
    trailing: ImageVector,
    onClick: () -> Unit,
    price: SteamPriceInfo? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .tvFocusRow(shape)
            .clip(shape)
            .background(Palette.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProviderMark(letter, color, lit)
        Column(Modifier.weight(1f)) {
            Text(name, color = if (lit) Palette.text else Palette.textSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Palette.textSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            price?.let { PriceLine(it) }
        }
        if (remembered) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        RowActions(storeUrl, onStore, onShortcut)
        Icon(trailing, contentDescription = null, tint = Palette.textSoft, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun VariantRow(
    variant: GfnVariant,
    ownedLabel: String,
    price: SteamPriceInfo?,
    remembered: Boolean,
    onOpen: (String) -> Unit,
    onShortcut: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp)
            .tvFocusRow(shape)
            .clip(shape)
            .background(Palette.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (variant.owned) Palette.Provider.gfn.copy(alpha = 0.18f) else DimBadgeBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                variant.store.take(2).uppercase(),
                color = if (variant.owned) Palette.Provider.gfn else Palette.textSoft,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(variant.store, color = if (variant.owned) Palette.text else Palette.textSoft, fontSize = 14.sp)
            if (variant.owned) {
                Text(ownedLabel, color = Palette.Provider.gfn, fontSize = 12.sp)
            } else {
                price?.let { PriceLine(it) }
            }
        }
        if (remembered) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Palette.Provider.gfn, modifier = Modifier.size(18.dp))
        }
        RowActions(variant.steamAppId?.takeIf { it.isNotEmpty() }?.let(TitleLauncher::steamStoreUrl), onOpen, onShortcut)
    }
}

@Composable
private fun RowActions(storeUrl: String?, onStore: (String) -> Unit, onShortcut: (() -> Unit)?) {
    if (storeUrl != null) {
        SmallAction(Icons.Filled.Share, stringResource(R.string.library_store_prices)) { onStore(storeUrl) }
    }
    if (onShortcut != null) {
        SmallAction(Icons.Filled.Add, stringResource(R.string.library_add_shortcut), onShortcut)
    }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .tvFocusRing(shape)
            .size(32.dp)
            .clip(shape)
            .background(Palette.surfaceHigh)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Palette.textSoft, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun PriceLine(price: SteamPriceInfo) {
    val sale = price.discountPercent > 0
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            formatMinor(price.final, price.currencyCode),
            color = if (sale) Palette.sale else Palette.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (sale) {
            Text(
                formatMinor(price.initial, price.currencyCode),
                color = Palette.textDim,
                fontSize = 12.sp,
                textDecoration = TextDecoration.LineThrough,
            )
            Text("-${price.discountPercent}%", color = Palette.sale, fontSize = 12.sp)
        }
    }
}

@Composable
private fun StoreOnlySection(
    productId: String?,
    steamAppId: String?,
    steamPrice: SteamPriceInfo?,
    snapshot: WishlistSnapshot?,
    onOpen: (String) -> Unit,
) {
    SectionLabel(stringResource(R.string.library_store_prices))
    Text(stringResource(R.string.library_not_streamable), color = Palette.textSoft, fontSize = 13.sp)
    // The saved price only stands in when the title has a single store (as in RN).
    val onlyOne = listOf(productId, steamAppId).count { !it.isNullOrEmpty() } == 1
    if (!productId.isNullOrEmpty()) {
        StoreRow(
            letter = "X",
            color = Palette.Provider.xbox,
            name = "Microsoft Store",
            price = snapshot?.takeIf { onlyOne }?.price,
            was = snapshot?.takeIf { onlyOne && (it.discountPercent ?: 0) > 0 }?.originalPrice,
            onClick = { onOpen(TitleLauncher.xboxStoreUrl(productId)) },
        )
    }
    if (!steamAppId.isNullOrEmpty()) {
        val sale = (steamPrice?.discountPercent ?: snapshot?.takeIf { onlyOne }?.discountPercent ?: 0) > 0
        StoreRow(
            letter = "N",
            color = Palette.Provider.gfn,
            name = "Steam",
            price = steamPrice?.let { formatMinor(it.final, it.currencyCode) } ?: snapshot?.takeIf { onlyOne }?.price,
            was = if (!sale) null else steamPrice?.let { formatMinor(it.initial, it.currencyCode) }
                ?: snapshot?.takeIf { onlyOne }?.originalPrice,
            onClick = { onOpen(TitleLauncher.steamStoreUrl(steamAppId)) },
        )
    }
}

@Composable
private fun StoreRow(letter: String, color: Color, name: String, price: String?, was: String?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .tvFocusRow(shape)
            .clip(shape)
            .background(Palette.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProviderMark(letter, color, lit = true)
        Column(Modifier.weight(1f)) {
            Text(name, color = Palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (price != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(price, color = if (was != null) Palette.sale else Palette.text, fontSize = 13.sp)
                    if (was != null) {
                        Text(was, color = Palette.textDim, fontSize = 12.sp, textDecoration = TextDecoration.LineThrough)
                    }
                }
            }
        }
        Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textSoft, modifier = Modifier.size(20.dp))
    }
}

/** The first non-blank string among [keys] of an xCloud item. */
private fun rawText(raw: Map<String, Any?>, vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key -> (raw[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }

/**
 * A Steam price (Steam's API gives every currency in hundredths, even yen)
 * in the device's number format (storePrice.ts's formatPrice).
 */
internal fun formatMinor(amount: Long, currencyCode: String): String = try {
    val currency = Currency.getInstance(currencyCode)
    val digits = currency.defaultFractionDigits.coerceAtLeast(0)
    NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        this.currency = currency
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(amount / 100.0)
} catch (e: IllegalArgumentException) {
    "${amount / 100.0} $currencyCode"
}

/** Opens [url] in the browser or the store's app; a toast when nothing can. */
private fun openExternal(context: Context, url: String, failed: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
    }
}
