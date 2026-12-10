package com.xstreaming.gamepad.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.xstreaming.core.ui.PadSkin
import com.xstreaming.core.ui.Palette
import kotlin.math.min

/**
 * Draws the pad in one skin. A control's chrome (its outline, fill and icon) is drawn on a canvas
 * the size of its touch box; its text label is a separate Text that uses [labelColor], [labelFont]
 * and [labelWeight]. Sticks are drawn from a socket [center] with the cap at [cap].
 */
internal interface PadSkinPainter {
    val skin: PadSkin
    val labelFont: FontFamily?
    val labelWeight: FontWeight

    fun labelColor(shape: PadShape, pressed: Boolean): Color

    fun button(scope: DrawScope, name: String, pressed: Boolean)

    fun stick(scope: DrawScope, center: Offset, outer: Float, cap: Offset, capRadius: Float, active: Boolean)
}

internal object PadSkinPainters {
    /** The painter for [skin], or null for [PadSkin.STANDARD], which keeps the bundled artwork. */
    fun of(skin: PadSkin): PadSkinPainter? = when (skin) {
        PadSkin.STANDARD -> null
        PadSkin.DARK_METAL -> DarkMetalPainter
        PadSkin.LINE -> LinePainter
        PadSkin.KEYCAP -> KeycapPainter
    }
}

// ---- Shared drawing helpers ----

private fun roundStroke(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.shortSide(): Float = min(size.width, size.height)

private fun DrawScope.drawIcon(icon: PadIcon, c: Offset, r: Float, color: Color, width: Float) {
    val stroke = roundStroke(width)
    when (icon) {
        PadIcon.VIEW -> {
            val side = r * 0.55f
            val corner = CornerRadius(r * 0.1f)
            drawRoundRect(color, Offset(c.x - r * 0.39f, c.y - r * 0.28f), Size(side, side), corner, style = stroke)
            drawRoundRect(color, Offset(c.x - r * 0.17f, c.y - r * 0.5f), Size(side, side), corner, style = stroke)
        }
        PadIcon.MENU -> for (k in -1..1) {
            val y = c.y + k * r * 0.33f
            drawLine(color, Offset(c.x - r * 0.44f, y), Offset(c.x + r * 0.44f, y), width, StrokeCap.Round)
        }
        PadIcon.XBOX -> drawCircle(color, r * 0.39f, c, style = stroke)
    }
}

/** A filled triangle in a D-pad arm's box, pointing the arm's way. */
private fun DrawScope.drawArrow(dir: PadDirection, c: Offset, m: Float, color: Color) {
    val tip = Offset(c.x + dir.dx * m * 0.28f, c.y + dir.dy * m * 0.28f)
    val base = Offset(c.x - dir.dx * m * 0.02f, c.y - dir.dy * m * 0.02f)
    val px = -dir.dy * m * 0.2f
    val py = dir.dx * m * 0.2f
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(base.x + px, base.y + py)
        lineTo(base.x - px, base.y - py)
        close()
    }
    drawPath(path, color)
}

/** An outlined triangle, centred in a D-pad arm's circle, pointing the arm's way. */
private fun DrawScope.drawTriangleOutline(dir: PadDirection, c: Offset, m: Float, color: Color, width: Float) {
    val half = m * 0.15f
    val tip = Offset(c.x + dir.dx * half * 1.15f, c.y + dir.dy * half * 1.15f)
    val base = Offset(c.x - dir.dx * half * 0.85f, c.y - dir.dy * half * 0.85f)
    val px = -dir.dy * half * 1.05f
    val py = dir.dx * half * 1.05f
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(base.x + px, base.y + py)
        lineTo(base.x - px, base.y - py)
        close()
    }
    drawPath(path, color, style = roundStroke(width))
}

private fun DrawScope.glowCircle(color: Color, c: Offset, r: Float) {
    drawCircle(color.copy(alpha = 0.10f), r * 1.22f, c)
    drawCircle(color.copy(alpha = 0.16f), r * 1.12f, c)
    drawCircle(color.copy(alpha = 0.24f), r * 1.05f, c)
}

private fun DrawScope.glowRound(color: Color, topLeft: Offset, size: Size, corner: Float) {
    val m = min(size.width, size.height)
    for ((grow, alpha) in listOf(0.10f to 0.10f, 0.05f to 0.16f, 0.02f to 0.24f)) {
        val g = m * grow
        drawRoundRect(
            color.copy(alpha = alpha),
            Offset(topLeft.x - g, topLeft.y - g),
            Size(size.width + 2 * g, size.height + 2 * g),
            CornerRadius(corner + g),
        )
    }
}

/** A bar (shoulder/trigger) outline: round on top, nearly square at the bottom. */
private fun barPath(left: Float, top: Float, right: Float, bottom: Float, topCorner: Float, bottomCorner: Float): Path {
    val round = RoundRect(
        Rect(left, top, right, bottom),
        topLeft = CornerRadius(topCorner),
        topRight = CornerRadius(topCorner),
        bottomRight = CornerRadius(bottomCorner),
        bottomLeft = CornerRadius(bottomCorner),
    )
    return Path().apply { addRoundRect(round) }
}

// ---- Dark metal: round machined buttons that glow ruby when pressed ----

private object DarkMetalPainter : PadSkinPainter {
    private val m = Palette.PadMetal

    override val skin = PadSkin.DARK_METAL
    override val labelFont: FontFamily = FontFamily.Monospace
    override val labelWeight = FontWeight.Medium

    override fun labelColor(shape: PadShape, pressed: Boolean): Color = when {
        pressed -> Palette.white
        shape == PadShape.BAR || shape == PadShape.SMALL -> m.label
        else -> m.glyph
    }

    override fun button(scope: DrawScope, name: String, pressed: Boolean): Unit = with(scope) {
        val side = shortSide()
        val c = center
        when (PadSkinSpec.shape(name)) {
            PadShape.FACE, PadShape.SMALL -> {
                val r = side * 0.42f
                if (pressed) glowCircle(m.lit, c, r)
                val light = Offset(c.x - r * 0.3f, c.y - r * 0.4f)
                val fill = if (pressed) {
                    Brush.radialGradient(0f to m.litHi, 0.55f to m.litMid, 1f to m.litLo, center = light, radius = r * 1.6f)
                } else {
                    Brush.radialGradient(0f to m.faceHi, 0.6f to m.faceMid, 1f to m.faceLo, center = light, radius = r * 1.6f)
                }
                drawCircle(fill, r, c)
                drawCircle(if (pressed) m.lit else m.rim, r, c, style = Stroke(side * 0.04f))
                drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.78f, c, style = Stroke(1f))
                PadSkinSpec.icon(name)?.let {
                    drawIcon(it, c, r, if (pressed) Palette.white else m.label, side * 0.045f)
                }
            }
            PadShape.DPAD -> {
                val inset = side * 0.06f
                val topLeft = Offset(inset, inset)
                val box = Size(size.width - 2 * inset, size.height - 2 * inset)
                val corner = side * 0.18f
                if (pressed) glowRound(m.lit, topLeft, box, corner)
                drawRoundRect(
                    Brush.verticalGradient(listOf(m.barTop, m.barBottom), startY = 0f, endY = size.height),
                    topLeft, box, CornerRadius(corner),
                )
                drawRoundRect(
                    if (pressed) m.lit else m.barRim, topLeft, box, CornerRadius(corner),
                    style = Stroke(side * 0.03f),
                )
                PadSkinSpec.direction(name)?.let { drawArrow(it, c, side, if (pressed) Palette.white else m.arrow) }
            }
            PadShape.BAR -> {
                val bar = barPath(side * 0.04f, side * 0.2f, size.width - side * 0.04f, side * 0.8f, side * 0.22f, side * 0.08f)
                if (pressed) {
                    drawPath(bar, m.lit.copy(alpha = 0.2f), style = Stroke(side * 0.12f))
                }
                drawPath(bar, Brush.verticalGradient(listOf(m.barTop, m.barBottom), startY = side * 0.2f, endY = side * 0.8f))
                drawPath(bar, if (pressed) m.lit else m.barRim, style = Stroke(side * 0.03f))
            }
            else -> Unit
        }
    }

    override fun stick(scope: DrawScope, center: Offset, outer: Float, cap: Offset, capRadius: Float, active: Boolean): Unit =
        with(scope) {
            val rings = PadSkinSpec.stickRings
            drawCircle(m.socketRing.copy(alpha = 0.8f), outer, center, style = Stroke(outer * 0.04f))
            val well = outer * rings.well
            drawCircle(Brush.radialGradient(listOf(m.wellHi, m.wellLo), center = center, radius = well), well, center)
            drawCircle(m.wellRim, well, center, style = Stroke(outer * 0.05f))
            drawCircle(if (active) m.lit else m.wellRing, outer * rings.inner, center, style = Stroke(outer * 0.04f))
            if (active) glowCircle(m.lit, cap, capRadius)
            val light = Offset(cap.x - capRadius * 0.25f, cap.y - capRadius * 0.35f)
            drawCircle(
                Brush.radialGradient(
                    0f to m.capHi, 0.55f to m.capMid, 1f to m.capLo,
                    center = light, radius = capRadius * 1.5f,
                ),
                capRadius, cap,
            )
            drawCircle(if (active) m.lit else m.rim, capRadius, cap, style = Stroke(capRadius * 0.06f))
            drawCircle(Color.Black.copy(alpha = 0.7f), capRadius * 0.56f, cap, style = Stroke(capRadius * 0.06f))
        }
}

// ---- Line art: outlines only, filled lightly where pressed ----

private object LinePainter : PadSkinPainter {
    private val ink = Palette.white
    private const val FILL = 0.28f

    override val skin = PadSkin.LINE
    override val labelFont: FontFamily? = null
    override val labelWeight = FontWeight.Medium

    override fun labelColor(shape: PadShape, pressed: Boolean): Color = ink.copy(alpha = if (pressed) 1f else 0.9f)

    override fun button(scope: DrawScope, name: String, pressed: Boolean): Unit = with(scope) {
        val side = shortSide()
        val c = center
        val width = side * 0.045f
        val outline = ink.copy(alpha = if (pressed) 1f else 0.8f)
        when (PadSkinSpec.shape(name)) {
            PadShape.FACE, PadShape.SMALL -> {
                val r = side * 0.4f
                if (pressed) drawCircle(ink.copy(alpha = FILL), r, c)
                drawCircle(outline, r, c, style = roundStroke(width))
                PadSkinSpec.icon(name)?.let { drawIcon(it, c, r, labelColor(PadShape.SMALL, pressed), width) }
            }
            PadShape.DPAD -> {
                val r = side * 0.4f
                if (pressed) drawCircle(ink.copy(alpha = FILL), r, c)
                drawCircle(outline, r, c, style = roundStroke(width))
                PadSkinSpec.direction(name)?.let { drawTriangleOutline(it, c, side, outline, width) }
            }
            PadShape.BAR -> {
                val top = side * 0.22f
                val height = side * 0.56f
                val left = side * 0.04f
                val box = Size(size.width - 2 * left, height)
                val corner = CornerRadius(height / 2)
                if (pressed) drawRoundRect(ink.copy(alpha = FILL), Offset(left, top), box, corner)
                drawRoundRect(ink.copy(alpha = if (pressed) 1f else 0.7f), Offset(left, top), box, corner, style = roundStroke(width))
            }
            else -> Unit
        }
    }

    override fun stick(scope: DrawScope, center: Offset, outer: Float, cap: Offset, capRadius: Float, active: Boolean): Unit =
        with(scope) {
            val width = outer * 0.03f
            drawCircle(ink.copy(alpha = 0.5f), outer, center, style = roundStroke(width))
            if (active) drawCircle(ink.copy(alpha = FILL), capRadius, cap)
            drawCircle(ink.copy(alpha = 0.9f), capRadius, cap, style = roundStroke(width))
            drawCircle(ink.copy(alpha = 0.9f), capRadius * 0.12f, cap)
        }
}

// ---- Keycap: square keys with depth that sink and light amber when pressed ----

private object KeycapPainter : PadSkinPainter {
    private val k = Palette.PadKeycap

    override val skin = PadSkin.KEYCAP
    override val labelFont: FontFamily? = null
    override val labelWeight = FontWeight.Bold

    override fun labelColor(shape: PadShape, pressed: Boolean): Color = if (pressed) k.litGlyph else k.glyph

    private fun faceBrush(pressed: Boolean, top: Float, bottom: Float): Brush =
        Brush.verticalGradient(
            listOf(if (pressed) k.litHi else k.topHi, if (pressed) k.litLo else k.topLo),
            startY = top,
            endY = bottom,
        )

    override fun button(scope: DrawScope, name: String, pressed: Boolean): Unit = with(scope) {
        val side = shortSide()
        val shape = PadSkinSpec.shape(name)
        if (shape == PadShape.STICK || shape == PadShape.UNSKINNED) return@with
        val inset = side * 0.06f
        val depth = side * PadSkinSpec.KEYCAP_DEPTH
        val sink = if (pressed) side * PadSkinSpec.KEYCAP_SINK else 0f
        val top = if (shape == PadShape.BAR) side * 0.2f else inset
        val bottom = if (shape == PadShape.BAR) side * 0.8f - depth else size.height - inset - depth
        val box = Size(size.width - 2 * inset, bottom - top)
        val corner = CornerRadius(min(box.width, box.height) * if (shape == PadShape.BAR) 0.34f else 0.28f)
        drawRoundRect(k.depth, Offset(inset, top + depth), box, corner)
        val faceTop = Offset(inset, top + sink)
        drawRoundRect(faceBrush(pressed, top + sink, bottom + sink), faceTop, box, corner)
        drawRoundRect(if (pressed) k.litRim else k.rim, faceTop, box, corner, style = Stroke(side * 0.03f))
        val faceCenter = Offset(faceTop.x + box.width / 2, faceTop.y + box.height / 2)
        val glyph = labelColor(shape, pressed)
        PadSkinSpec.direction(name)?.let { drawArrow(it, faceCenter, side, glyph) }
        PadSkinSpec.icon(name)?.let { drawIcon(it, faceCenter, side * 0.34f, glyph, side * 0.045f) }
    }

    override fun stick(scope: DrawScope, center: Offset, outer: Float, cap: Offset, capRadius: Float, active: Boolean): Unit =
        with(scope) {
            val corner = CornerRadius(outer * 0.55f)
            val topLeft = Offset(center.x - outer, center.y - outer)
            drawRoundRect(k.depth.copy(alpha = 0.85f), topLeft, Size(outer * 2, outer * 2), corner)
            drawRoundRect(k.wellRim.copy(alpha = 0.85f), topLeft, Size(outer * 2, outer * 2), corner, style = Stroke(outer * 0.03f))
            drawCircle(k.depth, capRadius, Offset(cap.x, cap.y + capRadius * 0.1f))
            val face = Offset(cap.x, cap.y + if (active) capRadius * 0.07f else -capRadius * 0.03f)
            drawCircle(faceBrush(active, face.y - capRadius, face.y + capRadius), capRadius, face)
            drawCircle(if (active) k.litRim else k.rim, capRadius, face, style = Stroke(capRadius * 0.04f))
            val plus = capRadius * 0.4f
            val mark = if (active) k.litGlyph else k.plus
            drawLine(mark, Offset(face.x - plus, face.y), Offset(face.x + plus, face.y), capRadius * 0.06f, StrokeCap.Round)
            drawLine(mark, Offset(face.x, face.y - plus), Offset(face.x, face.y + plus), capRadius * 0.06f, StrokeCap.Round)
        }
}
