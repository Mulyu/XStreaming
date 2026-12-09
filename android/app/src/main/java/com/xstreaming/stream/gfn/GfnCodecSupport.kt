package com.xstreaming.stream.gfn

import com.xstreaming.webrtc.H264AndSoftwareVideoDecoderFactory

/** Which GeForce NOW video codecs this device can decode in hardware (H.264 always). */
object GfnCodecSupport {
    /**
     * H.265 stays held back: the bundled libwebrtc has no H.265 RTP receive path, and an H.265
     * session crashed the app natively (SIGSEGV) seconds after connecting (log of 2026-12-09
     * 15:14, Galaxy SC-55C). AV1 is offered only with a hardware decoder: the library does have an
     * AV1 receive path, while its software (dav1d) decoder aborted the process.
     */
    const val H265_VERIFIED = false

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
            "video/hevc" -> if (H265_VERIFIED) "H265" else return false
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

    fun offeredHere(current: String): List<String> {
        // A stored H.265 is not kept visible: it is held back and runs as H.264.
        return offered(hasHardwareDecoder("video/hevc"), hasHardwareDecoder("video/av01"), if (current.equals("AV1", true)) current else "H264")
    }
}
