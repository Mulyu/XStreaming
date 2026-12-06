package com.xstreaming.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.xstreaming.core.data.CoreHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Cover art for the Library grid and the title detail, without an image
 * library dependency (APK size): OkHttp download, decode downsampled to the
 * size it is drawn at, and an in-memory LRU of the decoded bitmaps. OkHttp's
 * own cache, if configured, covers the bytes.
 *
 * core に上げたい: the chart screen (S4) needs the same thing.
 */
object RemoteImages {
    /** About 1/8 of the heap for decoded covers. */
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8 / 1024).toInt().coerceAtLeast(8 * 1024),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** At most a few downloads at once, so a fast scroll doesn't open dozens of sockets. */
    private val slots = List(4) { Mutex() }
    private var next = 0

    fun cached(url: String, maxPx: Int): Bitmap? = cache.get(cacheKey(url, maxPx))

    suspend fun load(url: String, maxPx: Int): Bitmap? {
        cached(url, maxPx)?.let { return it }
        val slot = synchronized(this) { slots[next++ % slots.size] }
        return slot.withLock {
            cached(url, maxPx) ?: withContext(Dispatchers.IO) {
                fetch(url, maxPx)?.also { cache.put(cacheKey(url, maxPx), it) }
            }
        }
    }

    private fun cacheKey(url: String, maxPx: Int) = "$maxPx|$url"

    private fun fetch(url: String, maxPx: Int): Bitmap? = try {
        CoreHttp.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxPx > 0 && longest / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            )
        }
    } catch (e: Throwable) {
        null
    }
}

/**
 * [url]'s image, cropped to fill [modifier]'s bounds; [placeholder] while it
 * loads, when there is no URL, or when the download fails. [maxPx] is the
 * longest side it is decoded at.
 */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    maxPx: Int = 512,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: @Composable () -> Unit = {},
) {
    val image by produceState<ImageBitmap?>(
        initialValue = url?.let { RemoteImages.cached(it, maxPx) }?.asImageBitmap(),
        url,
        maxPx,
    ) {
        // produceState's holder isn't keyed: drop the previous URL's image first.
        value = url?.let { RemoteImages.cached(it, maxPx) }?.asImageBitmap()
        if (value == null && !url.isNullOrEmpty()) {
            value = RemoteImages.load(url, maxPx)?.asImageBitmap()
        }
    }
    val bitmap = image
    if (bitmap == null) {
        Box(modifier) { placeholder() }
    } else {
        Image(bitmap = bitmap, contentDescription = null, modifier = modifier, contentScale = contentScale)
    }
}
