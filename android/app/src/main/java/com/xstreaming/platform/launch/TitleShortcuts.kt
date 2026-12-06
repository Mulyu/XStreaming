package com.xstreaming.platform.launch

import android.app.Activity
import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import com.xstreaming.app.NativeMainActivity
import com.xstreaming.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * "Add to home screen" for a title: a pinned launcher shortcut that opens
 * the title straight into its stream. Kotlin counterpart of
 * TitleShortcutManagerModule.addTitleShortcut (same shortcut ids, intent and
 * icon treatment), with no RN bridge.
 */
class TitleShortcuts(
    context: Context,
    private val http: OkHttpClient,
) {
    private val appContext = context.applicationContext

    sealed class Result {
        /** The launcher accepted the request; it may still ask the user to confirm. */
        data class Requested(val shortcutId: String) : Result()

        /** The launcher can't pin shortcuts (or is on API < 26). */
        object Unsupported : Result()

        /** The launch is missing the id its provider needs. */
        object MissingId : Result()

        data class Failed(val message: String?) : Result()
    }

    fun isSupported(): Boolean =
        appContext.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true

    suspend fun requestPin(
        launch: TitleLaunch,
        target: Class<out Activity> = NativeMainActivity::class.java,
    ): Result {
        val manager = appContext.getSystemService(ShortcutManager::class.java)
        if (manager == null || !manager.isRequestPinShortcutSupported) return Result.Unsupported
        val shortcutId = launch.shortcutId ?: return Result.MissingId
        val label = launch.titleName.ifEmpty { DEFAULT_LABEL }

        // Downloading the artwork is the slow part; fall back to the app icon.
        val icon = withContext(Dispatchers.IO) { launch.iconUrl.takeIf { it.isNotEmpty() }?.let(::loadIcon) }
            ?: Icon.createWithResource(appContext, R.mipmap.ic_launcher)

        return try {
            val info = ShortcutInfo.Builder(appContext, shortcutId)
                .setShortLabel(label)
                .setLongLabel(label)
                .setIcon(icon)
                .setIntent(TitleLaunchIntents.build(appContext, launch.copy(titleName = label), target))
                .build()
            if (manager.requestPinShortcut(info, null)) {
                Result.Requested(shortcutId)
            } else {
                Result.Failed("Launcher did not accept shortcut request")
            }
        } catch (e: Exception) {
            Result.Failed(e.message)
        }
    }

    private fun loadIcon(url: String): Icon? = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val bitmap = response.body?.byteStream()?.use { BitmapFactory.decodeStream(it) } ?: return null
            // An adaptive bitmap is masked edge to edge by the launcher; a plain
            // one gets inset with a ring of background around it.
            Icon.createWithAdaptiveBitmap(cropCenterSquare(bitmap, ICON_SIZE_PX))
        }
    } catch (e: Throwable) {
        null
    }

    private fun cropCenterSquare(src: Bitmap, target: Int): Bitmap {
        val size = minOf(src.width, src.height)
        val cropped = Bitmap.createBitmap(src, (src.width - size) / 2, (src.height - size) / 2, size, size)
        if (cropped !== src) src.recycle()
        if (cropped.width == target && cropped.height == target) return cropped
        val scaled = Bitmap.createScaledBitmap(cropped, target, target, true)
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    private companion object {
        const val ICON_SIZE_PX = 288
        const val DEFAULT_LABEL = "AnyStreaming"
    }
}
