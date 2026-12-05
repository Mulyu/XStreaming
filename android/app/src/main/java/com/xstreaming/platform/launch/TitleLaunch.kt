package com.xstreaming.platform.launch

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.stream.StreamRequest

/**
 * Everything needed to relaunch one title directly from outside the app: a
 * pinned shortcut, a home-screen widget tile, or the "recently played" list.
 *
 * Same fields and JSON shape as the RN side's RecentLaunch / the payload of
 * buildShortcutRequest() (src/features/launch-title/model), because both
 * apps read and write the same "user.recentLaunches" MMKV key and the same
 * widget SharedPreferences. Never rename a field.
 */
data class TitleLaunch(
    val provider: String,
    val titleName: String,
    val iconUrl: String = "",
    val productId: String? = null,
    val titleId: String? = null,
    val xCloudTitleId: String? = null,
    val gfnAppId: String? = null,
    val gfnStore: String? = null,
) {
    val isGfn: Boolean get() = provider == PROVIDER_GFN

    /**
     * GFN needs only the app id to stream. xCloud does not: the stream needs
     * the catalog title (resolved from [productId] by the library), so this
     * returns null for xCloud and the caller opens the title detail instead.
     */
    fun toStreamRequestOrNull(): StreamRequest? =
        if (isGfn && !gfnAppId.isNullOrEmpty()) StreamRequest.Gfn(gfnAppId, titleName) else null

    /** Provider-prefixed id, the same one TitleShortcutManagerModule pins with. */
    val shortcutId: String?
        get() = when {
            isGfn -> gfnAppId?.takeIf { it.isNotEmpty() }?.let { "title-detail-gfn-$it" }
            else -> productId?.takeIf { it.isNotEmpty() }?.let { "title-detail-xcloud-$it" }
        }

    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("provider", provider)
        productId?.let { addProperty("productId", it) }
        titleId?.let { addProperty("titleId", it) }
        xCloudTitleId?.let { addProperty("xCloudTitleId", it) }
        gfnAppId?.let { addProperty("gfnAppId", it) }
        gfnStore?.let { addProperty("gfnStore", it) }
        addProperty("titleName", titleName)
        addProperty("iconUrl", iconUrl)
    }

    companion object {
        const val PROVIDER_XCLOUD = "xcloud"
        const val PROVIDER_GFN = "gfn"

        fun xcloud(
            productId: String,
            titleName: String,
            iconUrl: String = "",
            titleId: String? = null,
            xCloudTitleId: String? = null,
        ) = TitleLaunch(
            provider = PROVIDER_XCLOUD,
            titleName = titleName.ifEmpty { productId },
            iconUrl = iconUrl,
            productId = productId,
            titleId = titleId,
            xCloudTitleId = xCloudTitleId,
        )

        fun gfn(appId: String, store: String, titleName: String, iconUrl: String = "") = TitleLaunch(
            provider = PROVIDER_GFN,
            titleName = titleName,
            iconUrl = iconUrl,
            gfnAppId = appId,
            gfnStore = store,
        )

        fun fromJson(json: JsonObject): TitleLaunch? {
            fun str(key: String): String? =
                json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            val provider = str("provider")?.takeIf { it.isNotEmpty() } ?: PROVIDER_XCLOUD
            return TitleLaunch(
                provider = provider,
                titleName = str("titleName").orEmpty(),
                iconUrl = str("iconUrl").orEmpty(),
                productId = str("productId"),
                titleId = str("titleId"),
                xCloudTitleId = str("xCloudTitleId"),
                gfnAppId = str("gfnAppId"),
                gfnStore = str("gfnStore"),
            )
        }

        /** Lenient: anything that isn't a JSON array of objects reads as empty, like the RN side. */
        fun listFromJson(raw: String?): List<TitleLaunch> {
            if (raw.isNullOrEmpty()) return emptyList()
            return try {
                val element = JsonParser.parseString(raw)
                if (!element.isJsonArray) return emptyList()
                element.asJsonArray.mapNotNull { item ->
                    if (item.isJsonObject) fromJson(item.asJsonObject) else null
                }
            } catch (e: Exception) {
                emptyList()
            }
        }

        fun listToJson(list: List<TitleLaunch>): String =
            JsonArray().apply { list.forEach { add(it.toJson()) } }.toString()
    }
}
