package com.xstreaming.library.detail

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.xstreaming.app.AppContainer
import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.TitleDetails
import com.xstreaming.catalog.TitleDetailsModule
import com.xstreaming.catalog.TitleRefs
import com.xstreaming.chart.RatingInfo
import com.xstreaming.chart.StorePrice
import com.xstreaming.chart.StorePriceCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private fun marketLanguage(container: AppContainer): StorePrice.MarketLanguage {
    val region = Locale.getDefault().country.takeIf { Regex("^[A-Za-z]{2}$").matches(it) }
    return StorePrice.deriveMarketLanguage(container.settings.settings.value.preferredGameLanguage, region)
}

/**
 * The merged store details of [title]: what the repository saved at once, then the fresh result.
 * Null until either arrives (and for good when nothing could be fetched).
 */
@Composable
internal fun rememberTitleDetails(container: AppContainer, title: CatalogTitle, refs: TitleRefs): State<TitleDetails?> {
    val repository = remember(container) { TitleDetailsModule.get(container) }
    val state = remember(title.key) { mutableStateOf<TitleDetails?>(null) }
    LaunchedEffect(title.key, refs) {
        val cached = withContext(Dispatchers.IO) { runCatching { repository.cached(title.key) }.getOrNull() }
        if (cached != null) state.value = cached
        val region = marketLanguage(container)
        val loaded = try {
            repository.load(title, region.market, region.language, refs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (loaded != null && !(loaded.isEmpty && cached != null)) state.value = loaded
    }
    return state
}

/** The Microsoft Store star rating the Store chart's price sweep saved for [productId], if any. */
@Composable
internal fun rememberXboxRating(container: AppContainer, productId: String?): State<RatingInfo?> {
    val state = remember(productId) { mutableStateOf<RatingInfo?>(null) }
    LaunchedEffect(productId) {
        if (productId.isNullOrEmpty()) return@LaunchedEffect
        state.value = withContext(Dispatchers.IO) {
            runCatching {
                val cache = StorePriceCache(container.keyValueStore).fresh(marketLanguage(container).market)
                cache?.ratings?.let { StorePrice.lookup(it, productId) }
            }.getOrNull()
        }
    }
    return state
}

/** Whether the activity is resumed (the slideshow stops while another screen or app is on top). */
@Composable
internal fun rememberResumed(): Boolean {
    val owner = LocalLifecycleOwner.current
    var resumed by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/** True on a metered connection (mobile data, or a Wi-Fi marked metered); unknown counts as metered. */
internal fun isActiveNetworkMetered(context: Context): Boolean =
    runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.isActiveNetworkMetered
    }.getOrDefault(true)

/** False when the user turned system animations off (developer options or accessibility): then nothing moves by itself. */
internal fun animationsEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }.getOrDefault(true)

@Composable
internal fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) { animationsEnabled(context) }
}
