package com.xstreaming.platform.launch

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.xstreaming.RecentTitlesWidget
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.core.ui.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * The "recently played" list and the home-screen widget that shows it.
 * Kotlin counterpart of src/features/launch-title/model/recentLaunches.ts:
 * same MMKV key, same JSON shape, same widget storage, so the RN app and the
 * Kotlin app see one list while both exist.
 *
 * Call [record] on every launch path (title detail, shortcut, widget).
 */
class RecentLaunches(
    context: Context,
    private val store: KeyValueStore,
) {
    private val appContext = context.applicationContext

    fun read(): List<TitleLaunch> = TitleLaunch.listFromJson(store.getString(STORE_KEY))

    /**
     * Moves [launch] to the front of the list, saves it, and redraws the
     * widget. The artwork download runs on [Dispatchers.IO]; the list and
     * the first redraw happen before it, so a slow network never delays them.
     */
    suspend fun record(launch: TitleLaunch) {
        val next = RecentList.push(read(), launch)
        store.putString(STORE_KEY, TitleLaunch.listToJson(next))
        syncWidget(next)
    }

    private suspend fun syncWidget(items: List<TitleLaunch>) = withContext(Dispatchers.IO) {
        val array = try {
            JSONArray(TitleLaunch.listToJson(items.take(RecentTitlesWidget.MAX_ITEMS)))
        } catch (e: Exception) {
            return@withContext
        }
        // The RN side passes palette.textDim for empty slots; same colour here.
        RecentTitlesWidget.save(appContext, array, Palette.textDim.toArgb())
        RecentTitlesWidget.updateAll(appContext)
        if (RecentTitlesWidget.ensureIcons(appContext, array)) {
            RecentTitlesWidget.updateAll(appContext)
        }
        RecentTitlesWidget.pruneIcons(appContext, array)
    }

    companion object {
        /** Shared with RN; never rename. */
        const val STORE_KEY = "user.recentLaunches"
    }
}
