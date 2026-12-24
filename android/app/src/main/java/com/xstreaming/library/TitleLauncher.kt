package com.xstreaming.library

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.catalog.CatalogStore
import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.GfnVariant
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.stream.StreamRequest

/**
 * Port of src/features/launch-title: turns a catalog title plus a chosen
 * provider into a [StreamRequest], remembering the choice so the next tap on
 * the title in the Library goes straight to the stream.
 */
object TitleLauncher {

    /** What a launch produces: the stream to open and the entry for the recent list / widget. */
    data class Launch(val request: StreamRequest, val recent: TitleLaunch)

    /**
     * Whether a remembered [preference] still resolves to something [title]
     * offers today (isPreferenceAvailable): a store link can disappear.
     */
    fun isPreferenceAvailable(title: CatalogTitle, preference: CatalogPreference): Boolean =
        when (preference) {
            CatalogPreference.Xcloud -> title.xcloud != null
            is CatalogPreference.Gfn -> title.gfn?.variants?.any {
                it.store == preference.store && it.appId == preference.gfnId
            } == true
        }

    /** The stream [preference] starts for [title], or null when that provider can't stream it. */
    fun plan(title: CatalogTitle, preference: CatalogPreference): Launch? = when (preference) {
        CatalogPreference.Xcloud -> planXcloud(title)
        is CatalogPreference.Gfn -> {
            val variant = title.gfn?.variants?.firstOrNull {
                it.appId == preference.gfnId && it.store == preference.store
            }
            planGfn(title, variant ?: GfnVariant(appId = preference.gfnId, store = preference.store, title = title.title))
        }
    }

    /** The id an xCloud stream of [title] launches with (the key its per-game stream settings are stored under). */
    fun xcloudStreamingId(title: CatalogTitle): String? {
        val entry = title.xcloud ?: return null
        return entry.streamingId?.trim()?.takeIf { it.isNotEmpty() } ?: streamingIdOf(entry.raw)
    }

    private fun planXcloud(title: CatalogTitle): Launch? {
        val entry = title.xcloud ?: return null
        val raw = entry.raw
        val streamingId = entry.streamingId?.trim()?.takeIf { it.isNotEmpty() }
            ?: streamingIdOf(raw)
            ?: return null
        val productId = productIdOf(raw) ?: entry.productId
        val name = (raw["ProductTitle"] as? String)?.takeIf { it.isNotEmpty() } ?: title.title
        val poster = artUrl(raw, "Image_Poster")
        return Launch(
            request = StreamRequest.XcloudCloud(titleId = streamingId, title = name, posterUrl = poster),
            recent = TitleLaunch.xcloud(
                productId = productId,
                titleName = (raw["ProductTitle"] as? String).orEmpty(),
                iconUrl = poster ?: artUrl(raw, "Image_Tile").orEmpty(),
                titleId = streamingId,
                xCloudTitleId = (raw["XCloudTitleId"] as? String).orEmpty(),
            ),
        )
    }

    private fun planGfn(title: CatalogTitle, variant: GfnVariant): Launch? {
        if (variant.appId.isEmpty()) return null
        return Launch(
            request = StreamRequest.Gfn(appId = variant.appId, title = title.title),
            recent = TitleLaunch.gfn(
                appId = variant.appId,
                store = variant.store,
                titleName = title.title,
                iconUrl = title.imageUrl.orEmpty(),
            ),
        )
    }

    /** The pinned-shortcut payload for a GFN variant (its own art first, as in addGfnShortcut). */
    fun gfnShortcut(title: CatalogTitle, variant: GfnVariant): TitleLaunch =
        TitleLaunch.gfn(
            appId = variant.appId,
            store = variant.store,
            titleName = title.title,
            iconUrl = variant.imageUrl ?: title.imageUrl.orEmpty(),
        )

    // ---- raw xCloud item helpers (shortcut.ts) ----

    fun productIdOf(raw: Map<String, Any?>): String? =
        listOf("productId", "ProductId", "ProductID").firstNotNullOfOrNull { key ->
            (raw[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }

    fun streamingIdOf(raw: Map<String, Any?>): String? =
        listOf("titleId", "XCloudTitleId").firstNotNullOfOrNull { key ->
            (raw[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }

    /** `https:` + raw[field].URL, the protocol-relative art URLs xCloud hands out. */
    fun artUrl(raw: Map<String, Any?>, field: String): String? {
        val url = ((raw[field] as? Map<*, *>)?.get("URL") as? String)?.takeIf { it.isNotEmpty() } ?: return null
        return if (url.startsWith("//")) "https:$url" else url
    }

    /** The public Microsoft Store page (storePrice.ts's getStoreUrl). */
    fun xboxStoreUrl(productId: String) = "https://www.xbox.com/games/store/-/$productId"

    fun steamStoreUrl(appId: String) = "https://store.steampowered.com/app/$appId"

    /**
     * Saves the raw xCloud item under its product id in `user.titleShortcuts`
     * (saveTitleShortcutSnapshot), so a shortcut or widget tile can still
     * resolve the title when the catalog cache no longer has it.
     */
    fun saveShortcutSnapshot(store: KeyValueStore, raw: Map<String, Any?>) {
        val productId = productIdOf(raw) ?: return
        try {
            val map = store.getString(SHORTCUT_SNAPSHOTS_KEY)
                ?.let { runCatching { JsonParser.parseString(it) }.getOrNull() }
                ?.takeIf { it.isJsonObject }?.asJsonObject
                ?: JsonObject()
            val value = CatalogStore.gson.toJsonTree(raw)
            map.add(productId, value)
            map.add(productId.uppercase(), value)
            store.putString(SHORTCUT_SNAPSHOTS_KEY, CatalogStore.gson.toJson(map))
        } catch (e: Exception) {
            // Only costs a later shortcut tap its offline fallback.
        }
    }

    /** Shared with the RN app (features/launch-title/model/shortcut.ts); never rename. */
    const val SHORTCUT_SNAPSHOTS_KEY = "user.titleShortcuts"
}
