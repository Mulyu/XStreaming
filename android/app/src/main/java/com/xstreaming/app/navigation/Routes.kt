package com.xstreaming.app.navigation

import android.net.Uri
import com.xstreaming.platform.PlatformNavigation
import com.xstreaming.stream.StreamRequest

/**
 * Every route of the app shell. The route list and arguments are the
 * contract between features: they navigate only through these builders.
 */
object Routes {
    // Tabs. Library and Store are the owned / not owned halves of the library.
    const val LIBRARY = "library"
    const val STORE = "store"
    const val CHART = "chart"

    // RN LibraryTitleDetail {catalogTitle} -> by CatalogTitle.key
    const val TITLE_DETAIL = "title/{key}"
    fun titleDetail(key: String) = "title/${Uri.encode(key)}"

    // RN NativeStream {streamType, sessionId | appId, title, postUrl}
    const val STREAM = "stream?kind={kind}&id={id}&title={title}&extra={extra}"
    fun stream(request: StreamRequest) = "stream?${request.toQuery()}"

    // RN CustomGamepad, InputMapping
    const val CUSTOM_GAMEPAD = "gamepad/custom"
    const val INPUT_MAPPING = "gamepad/mapping"

    // RN NativeGameMap {button?, keyCode?}, GameMapDetail {button}
    const val GAME_MAP = "gamepad/map?button={button}&keyCode={keyCode}"
    fun gameMap(button: String? = null, keyCode: Int? = null): String =
        "gamepad/map?button=${Uri.encode(button.orEmpty())}&keyCode=${keyCode ?: -1}"

    const val GAME_MAP_DETAIL = "gamepad/map/{button}"
    fun gameMapDetail(button: String) = "gamepad/map/${Uri.encode(button)}"

    val tabs = listOf(LIBRARY, STORE, CHART, PlatformNavigation.SETTINGS_ROUTE)
}
