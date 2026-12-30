package com.xstreaming.gamepad.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.gamepad.model.LayoutJson.bool
import com.xstreaming.gamepad.model.LayoutJson.double
import com.xstreaming.gamepad.model.LayoutJson.intExact

/** A foldable cover-screen button. Position and size are fractions of the cover. */
data class CoverButton(
    val name: String,
    val label: String,
    val x: Double,
    val y: Double,
    val size: Double,
    val show: Boolean,
    val raw: JsonObject? = null,
)

/** Swipe-aim settings of one profile (features/controller-customization touchProfile.ts). */
data class SwipeConfig(
    val sensitivity: Int = 0,
    val invertY: Boolean = false,
    /** 1 = while LT held, 2 = while LB held, 3 = either, 4 = always. */
    val activation: Int = 4,
    val acceleration: Int = 0,
)

/**
 * Gyro aim was removed and nothing reads or writes this any more. Kept only to
 * document the stored "user.profileSensor" shape, which is left untouched.
 */
data class SensorConfig(
    /** 0 = off, 1 = this device, 2 = the controller's own gyroscope. */
    val mode: Int = 0,
    val activation: Int = 1,
    val sensitivityX: Int = 15000,
    val sensitivityY: Int = 15000,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val swapXY: Boolean = false,
)

/**
 * The touch-controller profiles, stored exactly where and how the RN app
 * stores them (same MMKV keys and JSON), so both apps share one set:
 * - "user.vgamepad": profile name -> button layout
 * - "user.profileSwipe" / "user.profileJoystick" / "user.profileSensor" /
 *   "user.profileCover": profile name -> per-profile setting
 * - "user.coverLayout": profile name -> cover buttons
 * - "user.gameProfiles": the games that have their own profile
 *
 * There is one default profile (edited from Settings) and each game gets its
 * own copy of it the first time it is launched.
 */
class GamepadProfileStore(private val store: KeyValueStore) {

    // --- layouts (virtualGamepadLayout.ts) ---

    private fun readLayouts(): JsonObject = LayoutJson.parseObject(safeGet(LAYOUT_KEY)) ?: JsonObject()

    /** The saved layout of [profile], or null when it has none (the default layout applies). */
    fun layout(profile: String): List<ButtonConfig>? = LayoutJson.layoutFrom(readLayouts().get(profile))

    /**
     * Saves [buttons]. [surface] is the dp size of the screen they were laid out on; it is kept
     * (under its own key, so the layout's stored shape is unchanged) so the layout can be fitted
     * to another screen size later. Without it the layout is played as saved.
     */
    fun saveLayout(profile: String, buttons: List<ButtonConfig>, surface: Pair<Double, Double>? = null) {
        val all = readLayouts()
        all.add(profile, LayoutJson.layoutToJson(buttons))
        safePut(LAYOUT_KEY, all.toString())
        val refs = readMap(LAYOUT_REF_KEY)
        if (surface != null && surface.first > 0 && surface.second > 0) {
            refs.add(
                profile,
                JsonObject().apply {
                    addProperty("w", surface.first)
                    addProperty("h", surface.second)
                },
            )
        } else {
            refs.remove(profile)
        }
        writeMap(LAYOUT_REF_KEY, refs)
    }

    /** The screen size (dp) the saved layout of [profile] was made on, or null when unknown. */
    fun layoutSurface(profile: String): Pair<Double, Double>? {
        val o = entry(LAYOUT_REF_KEY, profile)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val w = o.double("w") ?: return null
        val h = o.double("h") ?: return null
        return if (w > 0 && h > 0) w to h else null
    }

    private fun copyLayout(from: String, to: String) {
        val all = readLayouts()
        val layout = all.get(from)
        val refs = readMap(LAYOUT_REF_KEY)
        if (layout != null && layout.isJsonArray) {
            all.add(to, layout.deepCopy())
            safePut(LAYOUT_KEY, all.toString())
            val ref = refs.get(from)
            if (ref != null) refs.add(to, ref.deepCopy()) else refs.remove(to)
            writeMap(LAYOUT_REF_KEY, refs)
        } else if (all.has(to)) {
            all.remove(to)
            safePut(LAYOUT_KEY, all.toString())
            refs.remove(to)
            writeMap(LAYOUT_REF_KEY, refs)
        }
    }

    // --- per-profile settings (touchProfile.ts) ---

    private fun readMap(key: String): JsonObject = LayoutJson.parseObject(safeGet(key)) ?: JsonObject()

    private fun writeMap(key: String, map: JsonObject) = safePut(key, map.toString())

    private fun entry(key: String, profile: String): JsonElement? = readMap(key).get(profile)

    fun swipeConfig(profile: String): SwipeConfig {
        val cfg = entry(SWIPE_KEY, profile)?.takeIf { it.isJsonObject }?.asJsonObject
        return SwipeConfig(
            sensitivity = cfg?.double("sensitivity").orZero(),
            invertY = cfg?.bool("invertY") ?: false,
            activation = cfg?.get("activation").intExact()?.takeIf { it in AIM_ACTIVATIONS } ?: 4,
            acceleration = cfg?.double("acceleration").orZero(),
        )
    }

    fun setSwipeConfig(profile: String, cfg: SwipeConfig) {
        val map = readMap(SWIPE_KEY)
        map.add(
            profile,
            JsonObject().apply {
                addProperty("sensitivity", cfg.sensitivity)
                addProperty("invertY", cfg.invertY)
                addProperty("activation", if (cfg.activation in AIM_ACTIVATIONS) cfg.activation else 4)
                addProperty("acceleration", cfg.acceleration)
            },
        )
        writeMap(SWIPE_KEY, map)
    }

    /** 0 = fixed, 1 = free; null when the profile has no override (callers use free). */
    fun joystickMode(profile: String): Int? = entry(JOYSTICK_KEY, profile).intExact()?.takeIf { it == 0 || it == 1 }

    fun setJoystickMode(profile: String, mode: Int) {
        val map = readMap(JOYSTICK_KEY)
        map.addProperty(profile, if (mode == 0) 0 else 1)
        writeMap(JOYSTICK_KEY, map)
    }

    fun sensorConfig(profile: String): SensorConfig =
        normalizeSensor(entry(SENSOR_KEY, profile)?.takeIf { it.isJsonObject }?.asJsonObject)

    fun setSensorConfig(profile: String, cfg: SensorConfig) {
        val map = readMap(SENSOR_KEY)
        map.add(profile, sensorToJson(normalizeSensor(sensorToJson(cfg))))
        writeMap(SENSOR_KEY, map)
    }

    fun coverEnabled(profile: String): Boolean {
        val e = entry(COVER_KEY, profile) ?: return false
        if (e.isJsonNull) return false
        if (!e.isJsonPrimitive) return true
        val p = e.asJsonPrimitive
        return when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> p.asDouble != 0.0
            p.isString -> p.asString.isNotEmpty()
            else -> false
        }
    }

    fun setCoverEnabled(profile: String, enabled: Boolean) {
        val map = readMap(COVER_KEY)
        map.addProperty(profile, enabled)
        writeMap(COVER_KEY, map)
    }

    private fun copyTouchProfile(from: String, to: String) {
        for (key in listOf(SWIPE_KEY, JOYSTICK_KEY, SENSOR_KEY, COVER_KEY)) {
            val map = readMap(key)
            val value = map.get(from)
            if (value == null) map.remove(to) else map.add(to, value.deepCopy())
            writeMap(key, map)
        }
    }

    // --- cover layout (coverLayout.ts) ---

    private fun readCoverMap(): JsonObject {
        val parsed = LayoutJson.parse(safeGet(COVER_LAYOUT_KEY)) ?: return JsonObject()
        // Legacy: one array for the default ('') profile.
        if (parsed.isJsonArray) {
            return JsonObject().also { if (parsed.asJsonArray.size() > 0) it.add("", parsed) }
        }
        return if (parsed.isJsonObject) parsed.asJsonObject else JsonObject()
    }

    fun coverLayout(profile: String): List<CoverButton> {
        val e = readCoverMap().get(profile)
        if (e == null || !e.isJsonArray || e.asJsonArray.size() == 0) return defaultCoverLayout()
        return e.asJsonArray.mapNotNull { it.takeIf { x -> x.isJsonObject }?.asJsonObject?.let(LayoutJson::coverFrom) }
            .ifEmpty { defaultCoverLayout() }
    }

    fun saveCoverLayout(profile: String, layout: List<CoverButton>) {
        val map = readCoverMap()
        map.add(profile, JsonArray().also { a -> layout.forEach { a.add(LayoutJson.coverToJson(it)) } })
        safePut(COVER_LAYOUT_KEY, map.toString())
    }

    private fun copyCoverLayout(from: String, to: String) {
        val map = readCoverMap()
        val layout = map.get(from)
        if (layout != null && layout.isJsonArray && layout.asJsonArray.size() > 0) {
            map.add(to, layout.deepCopy())
        } else {
            map.remove(to)
        }
        safePut(COVER_LAYOUT_KEY, map.toString())
    }

    // --- profiles (gamepadProfiles.ts) ---

    /** Drops the hand-made profiles of the old scheme, once. */
    fun migrateLegacyProfiles() {
        if (!safeGet(MIGRATED_KEY).isNullOrEmpty()) return
        listOf(LAYOUT_KEY, SWIPE_KEY, JOYSTICK_KEY, SENSOR_KEY, COVER_KEY, GAME_LAST_KEY, COVER_LAYOUT_KEY, GAMES_KEY)
            .forEach(::safeRemove)
        safePut(MIGRATED_KEY, "1")
    }

    /** The default profile, for the Settings editor. */
    fun defaultProfile(): String {
        migrateLegacyProfiles()
        return DEFAULT_PROFILE
    }

    private fun readGames(): JsonObject = readMap(GAMES_KEY)

    private fun copyProfile(from: String, to: String) {
        copyLayout(from, to)
        copyTouchProfile(from, to)
        copyCoverLayout(from, to)
    }

    /** The profile a game plays with; made from the default on its first launch. */
    fun ensureGameProfile(gameKey: String): String {
        migrateLegacyProfiles()
        if (gameKey.isEmpty()) return DEFAULT_PROFILE
        val name = gameProfileName(gameKey)
        val games = readGames()
        if (games.bool(name) != true) {
            copyProfile(DEFAULT_PROFILE, name)
            games.addProperty(name, true)
            writeMap(GAMES_KEY, games)
        }
        return name
    }

    /** Throws away a game's customizations: it is made again from the default. */
    fun resetGameProfile(gameKey: String): String {
        if (gameKey.isEmpty()) return DEFAULT_PROFILE
        val name = gameProfileName(gameKey)
        copyProfile(DEFAULT_PROFILE, name)
        val games = readGames()
        games.addProperty(name, true)
        writeMap(GAMES_KEY, games)
        return name
    }

    private fun safeGet(key: String): String? = try {
        store.getString(key)
    } catch (e: Exception) {
        null
    }

    private fun safePut(key: String, value: String) {
        try {
            store.putString(key, value)
        } catch (_: Exception) {
        }
    }

    private fun safeRemove(key: String) {
        try {
            store.remove(key)
        } catch (_: Exception) {
        }
    }

    companion object {
        /** The name the default profile is stored under. */
        const val DEFAULT_PROFILE = "__default__"

        const val LAYOUT_KEY = "user.vgamepad"
        /** profile name -> {w, h}: the dp screen size its layout was saved on (added by this app). */
        const val LAYOUT_REF_KEY = "user.vgamepadSurface"
        const val SWIPE_KEY = "user.profileSwipe"
        const val JOYSTICK_KEY = "user.profileJoystick"
        const val SENSOR_KEY = "user.profileSensor"
        const val COVER_KEY = "user.profileCover"
        const val GAME_LAST_KEY = "user.gameLastProfile"
        const val COVER_LAYOUT_KEY = "user.coverLayout"
        const val GAMES_KEY = "user.gameProfiles"
        const val MIGRATED_KEY = "user.gameProfilesV1"

        private val AIM_ACTIVATIONS = setOf(1, 2, 3, 4)
        private val SENSOR_MODES = setOf(0, 1, 2)

        fun gameProfileName(gameKey: String): String = "game:$gameKey"

        /** Left half sends the R buttons, right half the L buttons (the cover faces away). */
        fun defaultCoverLayout(): List<CoverButton> = listOf(
            CoverButton("RightTrigger", "RT", 0.05, 0.12, 0.18, true),
            CoverButton("RightShoulder", "RB", 0.05, 0.55, 0.18, true),
            CoverButton("LeftTrigger", "LT", 0.77, 0.12, 0.18, true),
            CoverButton("LeftShoulder", "LB", 0.77, 0.55, 0.18, true),
        )

        private fun Double?.orZero(): Int =
            this?.takeIf { !it.isNaN() && it != 0.0 }?.let { if (GamepadLayout.isWhole(it)) it.toInt() else it.toInt() } ?: 0

        private fun normalizeSensor(cfg: JsonObject?): SensorConfig {
            val d = SensorConfig()
            return SensorConfig(
                mode = cfg?.get("mode").intExact()?.takeIf { it in SENSOR_MODES } ?: d.mode,
                activation = cfg?.get("activation").intExact()?.takeIf { it in AIM_ACTIVATIONS } ?: d.activation,
                sensitivityX = cfg?.double("sensitivityX")?.takeIf { !it.isNaN() && it != 0.0 }?.toInt() ?: d.sensitivityX,
                sensitivityY = cfg?.double("sensitivityY")?.takeIf { !it.isNaN() && it != 0.0 }?.toInt() ?: d.sensitivityY,
                invertX = cfg?.bool("invertX") ?: false,
                invertY = cfg?.bool("invertY") ?: false,
                swapXY = cfg?.bool("swapXY") ?: false,
            )
        }

        private fun sensorToJson(c: SensorConfig): JsonObject = JsonObject().apply {
            addProperty("mode", c.mode)
            addProperty("activation", c.activation)
            addProperty("sensitivityX", c.sensitivityX)
            addProperty("sensitivityY", c.sensitivityY)
            addProperty("invertX", c.invertX)
            addProperty("invertY", c.invertY)
            addProperty("swapXY", c.swapXY)
        }
    }
}
