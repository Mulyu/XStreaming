package com.xstreaming.stream.gfn

import android.media.MediaCodecList

/** Which GeForce NOW video codecs this device can decode in hardware (H.264 always). */
object GfnCodecSupport {
    /** The codecs to offer: H.264 plus whichever of H.265/AV1 the device decodes, and [current] so a stored choice stays visible. */
    fun offered(hevc: Boolean, av1: Boolean, current: String): List<String> =
        GfnSettingsMapping.GFN_CODECS.filter {
            it == "H264" || (it == "H265" && hevc) || (it == "AV1" && av1) || it.equals(current, ignoreCase = true)
        }

    fun hasHardwareDecoder(mime: String): Boolean = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android.")
        }
    }.getOrDefault(false)

    fun offeredHere(current: String): List<String> =
        offered(hasHardwareDecoder("video/hevc"), hasHardwareDecoder("video/av01"), current)
}
