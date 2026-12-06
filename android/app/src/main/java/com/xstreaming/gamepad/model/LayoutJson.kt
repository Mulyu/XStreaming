package com.xstreaming.gamepad.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/**
 * Reads and writes the RN app's JSON shapes for layouts, macro steps and
 * cover buttons. Lenient like the JS side (`Number(x) || 0`, `!!flag`), and
 * every field this app does not know is written back unchanged.
 */
internal object LayoutJson {
    fun parse(raw: String?): JsonElement? {
        if (raw.isNullOrEmpty()) return null
        return try {
            JsonParser.parseString(raw)
        } catch (e: Exception) {
            null
        }
    }

    /** A JSON object that is not an array (JS `typeof === 'object' && !Array.isArray`). */
    fun parseObject(raw: String?): JsonObject? = parse(raw)?.takeIf { it.isJsonObject }?.asJsonObject

    fun num(value: Double): JsonPrimitive =
        if (GamepadLayout.isWhole(value)) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

    // --- loose readers, JS semantics ---

    fun JsonObject.double(key: String): Double? {
        val e = get(key) ?: return null
        if (!e.isJsonPrimitive) return null
        val p = e.asJsonPrimitive
        return when {
            p.isNumber -> p.asDouble
            p.isString -> p.asString.trim().toDoubleOrNull()
            p.isBoolean -> if (p.asBoolean) 1.0 else 0.0
            else -> null
        }
    }

    fun JsonObject.bool(key: String): Boolean? {
        val e = get(key) ?: return null
        if (e.isJsonNull) return null
        if (!e.isJsonPrimitive) return true
        val p = e.asJsonPrimitive
        return when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> p.asDouble != 0.0 && !p.asDouble.isNaN()
            p.isString -> p.asString.isNotEmpty()
            else -> null
        }
    }

    fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    /** A strict integer read for enum-like values (`[1,2,3,4].includes(v)`). */
    fun JsonElement?.intExact(): Int? {
        if (this == null || !isJsonPrimitive || !asJsonPrimitive.isNumber) return null
        val d = asDouble
        return if (d == Math.floor(d) && !d.isInfinite()) d.toInt() else null
    }

    // --- buttons ---

    fun buttonFrom(obj: JsonObject): ButtonConfig? {
        val name = obj.string("name") ?: return null
        return ButtonConfig(
            name = name,
            x = obj.double("x")?.takeIf { !it.isNaN() } ?: 0.0,
            y = obj.double("y")?.takeIf { !it.isNaN() } ?: 0.0,
            scale = obj.double("scale"),
            show = obj.bool("show"),
            width = obj.double("width"),
            height = obj.double("height"),
            turbo = obj.bool("turbo"),
            holdToggle = obj.bool("holdToggle"),
            macroSteps = obj.get("macroSteps")?.takeIf { it.isJsonArray }?.asJsonArray?.let(::stepsFrom),
            kind = obj.string("kind"),
            keyVk = obj.double("keyVk")?.toInt(),
            keyLabel = obj.string("keyLabel"),
            macroLoopEnabled = obj.bool("macroLoopEnabled"),
            macroLoopIntervalMs = obj.double("macroLoopIntervalMs")?.toInt(),
            raw = obj,
        )
    }

    /** A saved layout; null when it is not an array (callers then use the default). */
    fun layoutFrom(element: JsonElement?): List<ButtonConfig>? {
        if (element == null || !element.isJsonArray) return null
        return element.asJsonArray.mapNotNull { e -> e.takeIf { it.isJsonObject }?.asJsonObject?.let(::buttonFrom) }
    }

    fun buttonToJson(b: ButtonConfig): JsonObject {
        val o = b.raw?.deepCopy() ?: JsonObject()
        o.addProperty("name", b.name)
        o.add("x", num(b.x))
        o.add("y", num(b.y))
        b.scale?.let { o.add("scale", num(it)) }
        b.show?.let { o.addProperty("show", it) }
        b.width?.let { o.add("width", num(it)) }
        b.height?.let { o.add("height", num(it)) }
        b.turbo?.let { o.addProperty("turbo", it) }
        b.holdToggle?.let { o.addProperty("holdToggle", it) }
        b.macroSteps?.let { o.add("macroSteps", stepsToJson(it)) }
        b.kind?.let { o.addProperty("kind", it) }
        b.keyVk?.let { o.addProperty("keyVk", it) }
        b.keyLabel?.let { o.addProperty("keyLabel", it) }
        b.macroLoopEnabled?.let { o.addProperty("macroLoopEnabled", it) }
        b.macroLoopIntervalMs?.let { o.addProperty("macroLoopIntervalMs", it) }
        return o
    }

    fun layoutToJson(buttons: List<ButtonConfig>): JsonArray =
        JsonArray().also { arr -> buttons.forEach { arr.add(buttonToJson(it)) } }

    // --- macro steps ---

    fun stepFrom(obj: JsonObject, fallbackButton: String): MacroStep {
        val buttons: List<String> = when {
            obj.get("buttons")?.isJsonArray == true ->
                obj.getAsJsonArray("buttons").mapNotNull { e ->
                    e.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                }
            obj.string("button") != null -> listOf(obj.string("button")!!)
            else -> emptyList()
        }
        return GamepadLayout.normalizeStepFields(
            type = obj.string("type"),
            buttons = buttons,
            stick = obj.string("stick"),
            x = obj.double("x"),
            y = obj.double("y"),
            durationMs = obj.double("durationMs"),
            waitAfterMs = obj.double("waitAfterMs"),
            fallbackButton = fallbackButton,
        )
    }

    fun stepsFrom(arr: JsonArray): List<MacroStep> =
        arr.map { e -> stepFrom(if (e.isJsonObject) e.asJsonObject else JsonObject(), "A") }

    fun stepToJson(s: MacroStep): JsonObject = JsonObject().apply {
        addProperty("type", s.type)
        add("buttons", JsonArray().also { a -> s.buttons.forEach { a.add(it) } })
        addProperty("stick", s.stick)
        add("x", num(s.x))
        add("y", num(s.y))
        addProperty("durationMs", s.durationMs)
        addProperty("waitAfterMs", s.waitAfterMs)
    }

    fun stepsToJson(steps: List<MacroStep>): JsonArray =
        JsonArray().also { a -> steps.forEach { a.add(stepToJson(it)) } }

    // --- cover buttons ---

    fun coverFrom(obj: JsonObject): CoverButton? {
        val name = obj.string("name") ?: return null
        return CoverButton(
            name = name,
            label = obj.string("label") ?: name,
            x = obj.double("x") ?: 0.0,
            y = obj.double("y") ?: 0.0,
            size = obj.double("size") ?: 0.18,
            show = obj.bool("show") ?: false,
            raw = obj,
        )
    }

    fun coverToJson(b: CoverButton): JsonObject {
        val o = b.raw?.deepCopy() ?: JsonObject()
        o.addProperty("name", b.name)
        o.addProperty("label", b.label)
        o.add("x", num(b.x))
        o.add("y", num(b.y))
        o.add("size", num(b.size))
        o.addProperty("show", b.show)
        return o
    }
}
