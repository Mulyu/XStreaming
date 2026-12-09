package com.xstreaming.stream.gfn

import com.xstreaming.webrtc.H264AndSoftwareVideoDecoderFactory

/** Which GeForce NOW video codecs this device can decode in hardware (H.264 always). */
object GfnCodecSupport {
    /**
     * H.265 / AV1 are held back: a session answered with H.265 crashed the app natively (SIGSEGV,
     * null dereference) a few seconds after connecting, before the decoder was even created (log of
     * 2026-12-09 15:14, Galaxy SC-55C). Until the receive path is proven on device they are neither
     * offered nor used; whatever is stored falls back to H.264.
     */
    const val H26X_AV1_VERIFIED = false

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
        if (!H26X_AV1_VERIFIED) return false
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

    fun offeredHere(current: String): List<String> {
        // With the codecs held back there is nothing to choose: H.264 only, whatever is stored.
        if (!H26X_AV1_VERIFIED) return listOf("H264")
        return offered(hasHardwareDecoder("video/hevc"), hasHardwareDecoder("video/av01"), current)
    }
}
