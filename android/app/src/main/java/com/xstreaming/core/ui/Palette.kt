package com.xstreaming.core.ui

import androidx.compose.ui.graphics.Color

/**
 * Kotlin port of src/shared/config/palette.ts -- the only place colours are
 * defined for native UI. Keep the two in sync until the RN side is deleted at
 * cutover (S12); after that this file is the single source of truth.
 */
object Palette {
    // Surfaces, darkest to lightest.
    val bg = Color(0xFF16161E)
    val surface = Color(0xFF1A1B26)
    val surfaceHigh = Color(0xFF24283B)
    val outline = Color(0xFF33385A)

    // Raised surfaces (cards, dialogs, menus), lowest to highest.
    object Elevation {
        val l1 = Color(0xFF1A1B26)
        val l2 = Color(0xFF1E2030)
        val l3 = Color(0xFF24283B)
        val l4 = Color(0xFF272C42)
        val l5 = Color(0xFF2B3048)
    }

    // Text. textDim is for hints and disabled labels only.
    val text = Color(0xFFC0CAF5)
    val textSoft = Color(0xFF9AA5CE)
    val textDim = Color(0xFF6C7597)

    // The one brand accent, the text on top of it, and the TV focus ring.
    val accent = Color(0xFF7AA2F7)
    val onAccent = Color(0xFF12172B)
    val accentContainer = Color(0xFF2A3C6E)
    val onAccentContainer = Color(0xFFD6E2FF)
    val focusRing = Color(0xFFB4C9FA)

    // Meaning, independent of the accent.
    val sale = Color(0xFFF7768E)
    val onSale = Color(0xFF1F0A10)
    val danger = Color(0xFFF7768E)
    val success = Color(0xFF9ECE6A)
    val warning = Color(0xFFE0AF68)
    val info = Color(0xFF7DCFFF)

    // Overlays over video / images and plain extremes.
    val scrim = Color(0xFF0B0B10)
    val white = Color(0xFFFFFFFF)
    val black = Color(0xFF000000)

    // Service identity colours (not the app accent).
    object Provider {
        val xbox = Color(0xFF3FBF3F)
        val gfn = Color(0xFF76B900)
        val gfnBright = Color(0xFFA7E04A)
    }

    // Controller artwork. Fixed because they depict a physical pad.
    object Pad {
        val a = Color(0xFF7DB700)
        val b = Color(0xFFEF4E29)
        val x = Color(0xFF009FEB)
        val y = Color(0xFFFEB504)
        val legendA = Color(0xFFA0D468)
        val legendB = Color(0xFFED5564)
        val legendX = Color(0xFF5D9CEC)
        val legendY = Color(0xFFFFCE54)
        val macro1 = Color(0xFF2E7D32)
        val macro1Down = Color(0xFF235E26)
        val macro2 = Color(0xFF1565C0)
        val macro2Down = Color(0xFF104C90)
        val macro3 = Color(0xFFEF6C00)
        val macro3Down = Color(0xFFB35100)
        val ink = Color(0xFF333333)
        val paper = Color(0xFFFFFFFF)
        val silver = Color(0xFFAAB2BC)
        val light = Color(0xFFCCD1D9)
        val steel = Color(0xFF656D78)
        val iron = Color(0xFF434A54)
    }

    /** Background for a discount badge: the provider's colour, or [sale]. */
    fun saleBadge(provider: StreamProvider?): Color = when (provider) {
        StreamProvider.XBOX -> Provider.xbox
        StreamProvider.GFN -> Provider.gfn
        null -> sale
    }
}

/** The two streaming services this app talks to. */
enum class StreamProvider { XBOX, GFN }
