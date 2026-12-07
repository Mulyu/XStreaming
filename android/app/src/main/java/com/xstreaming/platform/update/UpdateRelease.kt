package com.xstreaming.platform.update

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** A newer build that can be installed. */
data class UpdateInfo(
    val remoteBuild: Int,
    val currentBuild: Int,
    /** Release notes with Markdown markers stripped, ready for a dialog. */
    val notes: String,
    /** GitHub release page, for "Manual download". */
    val pageUrl: String,
    /** The APK this device should install; null if the release has none for it. */
    val apkUrl: String?,
    val apkName: String?,
)

/**
 * Pure release logic, ported from src/shared/lib/updater.ts.
 *
 * Distribution uses one rolling "latest" pre-release whose tag never
 * changes, so the tag can't say whether a build is new. The CI build number
 * in the release name ("Latest APK (build <n>)") is compared with this
 * app's own build number instead.
 *
 * New here: when the release carries per-ABI APKs (S11 splits the APK by
 * ABI), the one for this device's ABI is picked, and the universal APK is
 * the fallback. A release with only the universal APK behaves exactly as
 * the RN updater does.
 */
object UpdateRelease {
    private val BUILD_NUMBER = Regex("build\\s+(\\d+)", RegexOption.IGNORE_CASE)
    private val PROD_ASSET = Regex("(prod|release)", RegexOption.IGNORE_CASE)

    /** Longest first, so "x86_64" is never read as "x86". */
    private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    data class Asset(val name: String, val url: String)

    /** What the release feed says about this build. */
    sealed class Result {
        data class Newer(val info: UpdateInfo) : Result()

        /** The feed is fine and has nothing newer (or no release at all). */
        object UpToDate : Result()

        /** The feed can't be used: not JSON, no build number, or a newer build with no APK for this device. */
        object Unreadable : Result()
    }

    /**
     * @param releasesJson the body of GET /repos/{owner}/{repo}/releases
     * @param currentBuild this app's CI build number (0 for local builds)
     * @param deviceAbis Build.SUPPORTED_ABIS, most preferred first
     * @return null when there's nothing newer, or the response can't be read
     */
    fun parse(releasesJson: String, currentBuild: Int, deviceAbis: List<String>): UpdateInfo? =
        (evaluate(releasesJson, currentBuild, deviceAbis) as? Result.Newer)?.info

    /** [parse], keeping "nothing newer" apart from "couldn't tell" (a manual check must not claim the former for the latter). */
    fun evaluate(releasesJson: String, currentBuild: Int, deviceAbis: List<String>): Result {
        val releases = try {
            JsonParser.parseString(releasesJson)
        } catch (e: Exception) {
            return Result.Unreadable
        }
        if (!releases.isJsonArray) return Result.Unreadable
        val list = releases.asJsonArray.filter { it.isJsonObject }.map { it.asJsonObject }
        if (list.isEmpty()) return Result.UpToDate
        // Prefer the rolling "latest" release; fall back to the newest one.
        val release = list.firstOrNull { it.str("tag_name") == "latest" } ?: list.first()

        val remoteBuild = BUILD_NUMBER.find(release.str("name").orEmpty())
            ?.groupValues?.get(1)?.toIntOrNull() ?: return Result.Unreadable
        if (remoteBuild <= currentBuild) return Result.UpToDate

        val assets = release.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.filter { it.isJsonObject }
            ?.mapNotNull { asset ->
                val obj = asset.asJsonObject
                val name = obj.str("name") ?: return@mapNotNull null
                Asset(name, obj.str("browser_download_url").orEmpty())
            }
            .orEmpty()
        // The RN updater offers nothing when there's no APK at all; same here.
        val apk = pickApk(assets, deviceAbis) ?: return Result.Unreadable

        return Result.Newer(
            UpdateInfo(
                remoteBuild = remoteBuild,
                currentBuild = currentBuild,
                notes = formatNotes(release.str("body").orEmpty()),
                pageUrl = release.str("html_url").orEmpty(),
                apkUrl = apk.url.takeIf { it.isNotEmpty() },
                apkName = apk.name,
            ),
        )
    }

    /**
     * Per-ABI APK for the first ABI the device supports, else the universal
     * APK (no ABI in its name), preferring a prod/release one like the RN
     * updater. Null if the only APKs are for ABIs this device can't run.
     */
    fun pickApk(assets: List<Asset>, deviceAbis: List<String>): Asset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        for (abi in deviceAbis) {
            apks.firstOrNull { abiOf(it.name) == abi }?.let { return it }
        }
        val universal = apks.filter { abiOf(it.name) == null }
        return universal.firstOrNull { PROD_ASSET.containsMatchIn(it.name) } ?: universal.firstOrNull()
    }

    /** The ABI a file name is built for, or null for a universal APK. */
    fun abiOf(fileName: String): String? {
        val name = fileName.lowercase()
        return KNOWN_ABIS.firstOrNull { abi ->
            var from = 0
            var found = false
            while (!found) {
                val at = name.indexOf(abi, from)
                if (at < 0) break
                val before = name.getOrNull(at - 1)
                val after = name.getOrNull(at + abi.length)
                found = isBoundary(before) && isBoundary(after)
                from = at + 1
            }
            found
        }
    }

    // "_" counts as a separator ("app_x86_64.apk"); "x86" can't match inside
    // "x86_64" because the longer ABI is tried first.
    private fun isBoundary(c: Char?): Boolean = c == null || !c.isLetterOrDigit()

    /** Strips the Markdown the CI release body uses, as the RN updater does. */
    fun formatNotes(md: String): String {
        if (md.isEmpty()) return ""
        return md
            .replace(Regex("##\\s"), "")
            .replace("\r\n---\r\n", "\n")
            .replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)"), "$1")
            .replace("\r\n", "\n")
            .replace(Regex("^-\\s", RegexOption.MULTILINE), "• ")
    }

    private fun JsonObject.str(key: String): String? {
        val element: JsonElement = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isString) element.asString else null
    }
}
