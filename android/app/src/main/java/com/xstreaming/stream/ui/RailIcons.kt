package com.xstreaming.stream.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The glyphs of the in-stream control rail (the RN rail used MDI icons).
 * material-icons-extended is deliberately not a dependency (APK size), so the
 * few glyphs missing from icons-core are drawn here from 24dp Material path
 * data. Each [ImageVector] is built lazily once and cached.
 */
internal object RailIcons {
    val Close: ImageVector get() = Icons.Filled.Close
    val Edit: ImageVector get() = Icons.Filled.Edit

    val InputOff: ImageVector by lazy {
        icon(
            "InputOff",
            "M14.59,8L12,10.59 9.41,8 8,9.41 10.59,12 8,14.59 9.41,16 12,13.41 14.59,16 16,14.59 13.41,12 16,9.41z" +
                "M12,2C6.47,2 2,6.47 2,12s4.47,10 10,10 10,-4.47 10,-10S17.53,2 12,2z" +
                "M12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z",
            evenOdd = true,
        )
    }
    val Gamepad: ImageVector by lazy {
        icon(
            "Gamepad",
            "M21,6H3c-1.1,0 -2,0.9 -2,2v8c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2z" +
                "M11,13H8v3H6v-3H3v-2h3V8h2v3h3v2z" +
                "M15.5,15c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z" +
                "M19,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S18.17,9 19,9s1.5,0.67 1.5,1.5S19.83,12 19,12z",
            evenOdd = true,
        )
    }
    val Mouse: ImageVector by lazy {
        icon(
            "Mouse",
            "M13,1.07V9h7c0,-4.08 -3.05,-7.44 -7,-7.93z" +
                "M4,15c0,4.42 3.58,8 8,8s8,-3.58 8,-8v-4H4v4z" +
                "M11,1.07C7.05,1.56 4,4.92 4,9h7V1.07z",
        )
    }
    val Touch: ImageVector by lazy {
        icon(
            "Touch",
            "M9,11.24V7.5C9,6.12 10.12,5 11.5,5S14,6.12 14,7.5v3.74c1.21,-0.81 2,-2.18 2,-3.74C16,5.01 13.99,3 11.5,3S7,5.01 7,7.5c0,1.56 0.79,2.93 2,3.74z" +
                "M18.84,15.87l-4.54,-2.26c-0.17,-0.07 -0.35,-0.11 -0.54,-0.11H13v-6c0,-0.83 -0.67,-1.5 -1.5,-1.5S10,6.67 10,7.5v10.74l-3.43,-0.72c-0.08,-0.01 -0.15,-0.03 -0.24,-0.03 -0.31,0 -0.59,0.13 -0.79,0.33l-0.79,0.8 4.94,4.94c0.27,0.27 0.65,0.44 1.06,0.44h6.79c0.75,0 1.33,-0.55 1.44,-1.28l0.75,-5.27c0.01,-0.07 0.02,-0.14 0.02,-0.2 0,-0.62 -0.38,-1.16 -0.91,-1.38z",
        )
    }
    val Vibration: ImageVector by lazy { icon("Vibration", VIBRATION) }
    val VibrationOff: ImageVector by lazy {
        // The vibration glyph with a diagonal slash.
        icon("VibrationOff", "$VIBRATION M3.27,2L2,3.27 20.73,22 22,20.73z")
    }
    val Keyboard: ImageVector by lazy {
        icon(
            "Keyboard",
            "M20,5L4,5c-1.1,0 -1.99,0.9 -1.99,2L2,17c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2L22,7c0,-1.1 -0.9,-2 -2,-2z" +
                "M11,8h2v2h-2L11,8z M11,11h2v2h-2v-2z M8,8h2v2L8,10L8,8z M8,11h2v2L8,13v-2z M7,13L5,13v-2h2v2z M7,10L5,10L5,8h2v2z" +
                "M16,17L8,17v-2h8v2z M16,13h-2v-2h2v2z M16,10h-2L14,8h2v2z M19,13h-2v-2h2v2z M19,10h-2L17,8h2v2z",
            evenOdd = true,
        )
    }
    val Mic: ImageVector by lazy { icon("Mic", MIC) }
    val MicOff: ImageVector by lazy { icon("MicOff", "$MIC M3.27,2L2,3.27 20.73,22 22,20.73z") }
    val Volume: ImageVector by lazy {
        icon(
            "Volume",
            "M3,9v6h4l5,5V4L7,9H3z M16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02z" +
                "M14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z",
        )
    }
    val Chart: ImageVector by lazy {
        icon("Chart", "M3.5,18.49l6,-6.01 4,4L22,6.92l-1.41,-1.41 -7.09,7.97 -4,-4L2,16.99z")
    }
    val Image: ImageVector by lazy {
        icon(
            "Image",
            "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2z" +
                "M8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z",
            evenOdd = true,
        )
    }
    val AlignTop: ImageVector by lazy { icon("AlignTop", "M8,11h3v10h2V11h3l-4,-4 -4,4z M4,3v2h16V3H4z") }
    val AlignCenter: ImageVector by lazy {
        icon("AlignCenter", "M8,19h3v4h2v-4h3l-4,-4 -4,4z M16,5h-3V1h-2v4H8l4,4 4,-4z M4,11v2h16v-2H4z")
    }
    val AlignBottom: ImageVector by lazy { icon("AlignBottom", "M16,13h-3V3h-2v10H8l4,4 4,-4z M4,19v2h16v-2H4z") }
    val AspectRatio: ImageVector by lazy {
        icon(
            "AspectRatio",
            "M19,12h-2v3h-3v2h5v-5z M7,9h3L10,7L5,7v5h2L7,9z" +
                "M21,3L3,3c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2L23,5c0,-1.1 -0.9,-2 -2,-2z" +
                "M21,19.01L3,19.01L3,4.99h18v14.02z",
            evenOdd = true,
        )
    }
    val AutoFix: ImageVector by lazy {
        icon(
            "AutoFix",
            "M7.5,5.6L10,7 8.6,4.5 10,2 7.5,3.4 5,2l1.4,2.5L5,7z M19.5,15.4L17,14l1.4,2.5L17,19l2.5,-1.4L22,19l-1.4,-2.5L22,14z" +
                "M22,2l-2.5,1.4L17,2l1.4,2.5L17,7l2.5,-1.4L22,7l-1.4,-2.5z" +
                "M13.34,12.78l2.44,-2.44c0.39,-0.39 0.39,-1.02 0,-1.41l-1.17,-1.17c-0.39,-0.39 -1.02,-0.39 -1.41,0l-2.44,2.44 -8.1,8.1c-0.39,0.39 -0.39,1.02 0,1.41l1.17,1.17c0.39,0.39 1.02,0.39 1.41,0l8.1,-8.1z",
        )
    }

    /** Stand-in for the Xbox logo (no Material glyph): a ring with an X. */
    val Nexus: ImageVector by lazy {
        icon(
            "Nexus",
            "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z" +
                "M12,4a8,8 0 1,1 0,16a8,8 0 1,1 0,-16z" +
                "M8.7,7.3L12,10.6 15.3,7.3 16.7,8.7 13.4,12 16.7,15.3 15.3,16.7 12,13.4 8.7,16.7 7.3,15.3 10.6,12 7.3,8.7z",
            evenOdd = true,
        )
    }
    val Power: ImageVector by lazy {
        icon(
            "Power",
            "M13,3h-2v10h2V3z" +
                "M17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z",
        )
    }

    private const val VIBRATION =
        "M0,15h2V9H0v6z M3,17h2V7H3v10z M22,9v6h2V9h-2z M19,17h2V7h-2v10z" +
            "M16.5,3h-9C6.67,3 6,3.67 6,4.5v15c0,0.83 0.67,1.5 1.5,1.5h9c0.83,0 1.5,-0.67 1.5,-1.5v-15c0,-0.83 -0.67,-1.5 -1.5,-1.5z" +
            "M16,19H8V5h8v14z"
    private const val MIC =
        "M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
            "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"

    private fun icon(name: String, path: String, evenOdd: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        ).build()
}
