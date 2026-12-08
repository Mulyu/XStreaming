package com.xstreaming.stream.gfn

import com.xstreaming.webrtc.H264AndSoftwareVideoDecoderFactory

/** Which GeForce NOW video codecs this device can decode in hardware (H.264 always). */
object GfnCodecSupport {
    /** The codecs to offer: H.264 plus whichever of H.265/AV1 the device decodes, and [current] so a stored choice stays visible. */
    fun offered(hevc: Boolean, av1: Boolean, current: String): List<String> =
        GfnSettingsMapping.GFN_CODECS.filter {
            it == "H264" || (it == "H265" && hevc) || (it == "AV1" && av1) || it.equals(current, ignoreCase = true)
        }

    /**
     * True when the stream's own decoder factory offers [mime] in hardware: the same list the
     * WebRTC negotiation uses, so an option shown here is one the answer can really pick.
     */
    fun hasHardwareDecoder(mime: String): Boolean {
        val name = when (mime.lowercase()) {
            "video/hevc" -> "H265"
            "video/av01" -> "AV1"
            else -> return false
        }
        return runCatching {
            H264AndSoftwareVideoDecoderFactory.hardwareSupports(name)
        }.getOrDefault(false)
    }

    /** [codec] when this device can decode it in hardware, else H.264. */
    fun usable(codec: String): String = when (codec.uppercase()) {
        "H265" -> if (hasHardwareDecoder("video/hevc")) "H265" else "H264"
        "AV1" -> if (hasHardwareDecoder("video/av01")) "AV1" else "H264"
        else -> "H264"
    }

    fun offeredHere(current: String): List<String> =
        offered(hasHardwareDecoder("video/hevc"), hasHardwareDecoder("video/av01"), current)
}
