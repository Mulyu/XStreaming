package com.xstreaming.catalog

/** Store descriptions arrive as HTML (Steam) or plain text with entities; the screen shows plain text. */
internal object HtmlText {
    private val BLOCK = Regex("<\\s*(br|/p|/div|/h[1-6]|/ul|/ol)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val LIST_ITEM = Regex("<\\s*li\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val DROPPED = Regex("<\\s*(script|style|video|iframe)\\b[^>]*>[\\s\\S]*?</\\s*\\1\\s*>", RegexOption.IGNORE_CASE)

    // A tag starts with a letter, "/" or "!": a "<" in plain text ("press < to go back") is not one.
    private val TAG = Regex("<[a-zA-Z/!][^>]*>")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);")
    private val SPACES = Regex("[ \\t\\u00A0]+")
    private val BLANK_LINES = Regex("\\n{3,}")
    private val NAMED = mapOf("nbsp" to " ", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "amp" to "&",
        "trade" to "™", "reg" to "®", "copy" to "©", "hellip" to "…",
        "mdash" to "—", "ndash" to "–", "lsquo" to "‘", "rsquo" to "’",
        "ldquo" to "“", "rdquo" to "”", "bull" to "•",
    )

    fun plain(html: String?): String? {
        if (html.isNullOrBlank()) return null
        var text = DROPPED.replace(html, "")
        text = LIST_ITEM.replace(text, "\n- ")
        text = BLOCK.replace(text, "\n")
        text = TAG.replace(text, "")
        text = decode(text)
        text = text.lines().joinToString("\n") { SPACES.replace(it, " ").trim() }
        text = BLANK_LINES.replace(text, "\n\n").trim()
        return text.takeIf { it.isNotEmpty() }
    }

    // One left-to-right pass, so "&amp;#39;" is the text "&#39;", not an apostrophe.
    private fun decode(text: String): String = ENTITY.replace(text) { m ->
        val body = m.groupValues[1]
        when {
            body.startsWith("#x") || body.startsWith("#X") -> codePoint(body.drop(2).toIntOrNull(16), m.value)
            body.startsWith("#") -> codePoint(body.drop(1).toIntOrNull(), m.value)
            else -> NAMED[body] ?: m.value
        }
    }

    private fun codePoint(code: Int?, original: String): String =
        if (code != null && code >= 0x20 && Character.isValidCodePoint(code) && code !in 0xD800..0xDFFF) String(Character.toChars(code)) else original
}
