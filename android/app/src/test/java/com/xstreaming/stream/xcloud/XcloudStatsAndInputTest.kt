package com.xstreaming.stream.xcloud

import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadControl
import com.xstreaming.input.GamepadFrame
import org.junit.Assert.assertEquals
import org.junit.Test

class XcloudStatsAndInputTest {
    @Test
    fun statsComputeBitrateDecodeAndRtt() {
        val tracker = XcloudStatsTracker()
        fun video(t: Double, bytes: Double, decode: Double, frames: Double) = XcloudStatSample(
            "inbound-rtp",
            t,
            mapOf(
                "kind" to "video", "frameWidth" to 1280L, "frameHeight" to 720L, "framesPerSecond" to 60.0,
                "packetsLost" to 1L, "packetsReceived" to 99L, "bytesReceived" to bytes,
                "totalDecodeTime" to decode, "framesDecoded" to frames,
            ),
        )
        val pair = XcloudStatSample("candidate-pair", 0.0, mapOf("state" to "succeeded", "currentRoundTripTime" to 0.025))

        val first = tracker.update(listOf(video(0.0, 0.0, 0.0, 0.0), pair))
        assertEquals(1280, first.widthPx)
        assertEquals(1.0, first.packetLossPercent, 1e-9)
        assertEquals(25.0, first.rttMs, 1e-9)

        // 1 s later: 1,000,000 bytes -> 8000 kbps; 60 frames in 0.3 s -> 5 ms each.
        val second = tracker.update(listOf(video(1_000_000.0, 1_000_000.0, 0.3, 60.0)))
        assertEquals(8000.0, second.bitrateKbps, 1e-6)
        assertEquals(5.0, second.decodeMs, 1e-6)
    }

    @Test
    fun decodeCorrectionMatchesTheRnClient() {
        assertEquals(10.0, XcloudStatsTracker.correctedDecodeMs(10.0), 0.0)
        assertEquals(5.0, XcloudStatsTracker.correctedDecodeMs(25.0), 0.0)
        assertEquals(25.0, XcloudStatsTracker.correctedDecodeMs(60.0), 0.0)
    }

    @Test
    fun gamepadFrameMapsButtonsAndAxes() {
        val frame = GamepadFrame(index = 1, buttons = GamepadButtons.A or GamepadButtons.NEXUS, leftY = -1f, rightTrigger = 0.5f)
        val x = frame.toXcloud()
        assertEquals(1, x.gamepadIndex)
        assertEquals(1, x.a)
        assertEquals(1, x.nexus)
        assertEquals(0, x.b)
        assertEquals(-1.0, x.leftThumbYAxis, 0.0)
        assertEquals(0.5, x.rightTrigger, 0.0)
    }

    @Test
    fun keyInputMergesIntoPadZero() {
        val pads = XcloudPadState()
        assertEquals(listOf(0), pads.snapshot().map { it.gamepadIndex })
        pads.setPad(GamepadFrame(index = 0, buttons = GamepadButtons.B))
        pads.setPad(GamepadFrame(index = 1))
        val pressed = pads.press(GamepadControl.A, true)
        assertEquals(listOf(0, 1), pressed.map { it.gamepadIndex })
        assertEquals(1, pressed[0].a)
        assertEquals(1, pressed[0].b)
        assertEquals(1.0, pads.press(GamepadControl.LEFT_TRIGGER, true)[0].leftTrigger, 0.0)
        val cleared = pads.clearKeys()
        assertEquals(0, cleared[0].a)
        assertEquals(1, cleared[0].b)
        assertEquals(0.0, cleared[0].leftTrigger, 0.0)
    }
}
