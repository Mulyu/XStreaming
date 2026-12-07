package com.xstreaming.core.diag

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.xstreaming.AppDebugLog
import java.io.File
import java.io.IOException

/**
 * Saves the app log to the device ("Download logs" in Settings): the Downloads
 * folder through MediaStore on API 29+ (no storage permission), and the file
 * picker (ACTION_CREATE_DOCUMENT, driven by the caller) below that.
 */
object LogDownload {
    private const val FILE_PREFIX = "xstreaming_app_debug_"
    private const val MIME_TYPE = "text/plain"

    /** True when [saveToDownloads] works here; otherwise the caller asks the user for a place to save. */
    fun canSaveDirectly(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= Build.VERSION_CODES.Q

    fun fileName(nowMillis: Long): String = "$FILE_PREFIX$nowMillis.log"

    /** The log text with secrets masked, or null when there is nothing to save yet. */
    fun redactedLog(context: Context): String? {
        // Older lines and other writers (AppUpdater) bypass Diagnostics: redact again on the way out.
        val text = LogSanitizer.redact(AppDebugLog.read(context))
        return text.takeIf { it.isNotBlank() }
    }

    /**
     * Writes [text] into the Downloads folder as [name] (API 29+) and returns the name it
     * ended up with (MediaStore renames on a collision). Throws [IOException] on failure.
     */
    // Lint can't see that the caller checks canSaveDirectly(); the check() below also enforces it.
    @SuppressLint("NewApi")
    fun saveToDownloads(context: Context, name: String, text: String): String {
        check(canSaveDirectly()) { "MediaStore.Downloads needs API 29" }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create $name in Downloads")
        try {
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not open $name for writing")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            // Don't leave a half-written, hidden pending entry behind.
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        val savedName = runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return savedName ?: name
    }

    /** Writes [text] to a document the user picked (API < 29 fallback). Throws [IOException] on failure. */
    fun saveToUri(context: Context, uri: Uri, text: String) {
        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not open the chosen file for writing")
        } catch (e: Throwable) {
            // Don't leave an empty or truncated document in the folder the user chose.
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw e
        }
    }

    /** Removes the copies the earlier share-sheet version left under `cache/exports/`. */
    fun deleteLegacyShareCopies(context: Context) {
        val dir = File(context.cacheDir, "exports")
        if (dir.isDirectory) dir.deleteRecursively()
    }
}
