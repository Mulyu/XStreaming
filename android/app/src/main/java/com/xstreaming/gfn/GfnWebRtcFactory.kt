package com.xstreaming.gfn

import android.content.Context
import android.media.AudioAttributes
import com.xstreaming.AudioConfig
import com.xstreaming.LowLatencyDecoderConfig
import com.xstreaming.core.diag.Diagnostics
import com.xstreaming.webrtc.EglUtils
import com.xstreaming.webrtc.H264AndSoftwareVideoDecoderFactory
import com.xstreaming.webrtc.H264AndSoftwareVideoEncoderFactory
import com.xstreaming.webrtc.LowLatencyVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.SoftwareVideoDecoderFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.VideoDecoderFactory
import org.webrtc.VideoEncoderFactory
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * One process-wide [PeerConnectionFactory], shared by both GFN
 * (GfnWebRtcClient) and xCloud (com.xstreaming.xcloud.XcloudWebRtcClient):
 * only one of them streams at a time, and one factory per process is correct
 * WebRTC practice.
 *
 * Uses the process-wide EGL context ([EglUtils.getRootEglBaseContext]) so
 * decoded frames stay renderable by [com.xstreaming.fsr.FsrVideoProcessor]'s
 * own GL context. Codecs: hardware H.264 plus the software codecs, with the
 * low-latency H.264 decoder wrapper when that setting is on (the same setup
 * the RN app's MainApplication gave react-native-webrtc).
 */
object GfnWebRtcFactory {
    @Volatile
    private var factory: PeerConnectionFactory? = null
    private val lock = Any()

    fun get(context: Context): PeerConnectionFactory {
        factory?.let { return it }
        synchronized(lock) {
            factory?.let { return it }
            val created = build(context.applicationContext)
            factory = created
            return created
        }
    }

    fun eglContext(): EglBase.Context? = EglUtils.getRootEglBaseContext()

    private fun build(appContext: Context): PeerConnectionFactory {
        Diagnostics.trace("webrtc", "factory: initialize (loads the native library)")
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions(),
        )

        val eglContext = EglUtils.getRootEglBaseContext()
        val lowLatency = LowLatencyDecoderConfig.isEnabled(appContext)
        Diagnostics.trace(
            "webrtc",
            "factory: shared EGL context=${eglContext != null} lowLatencyDecoder=$lowLatency " +
                "stereo=${AudioConfig.isStereoEnabled(appContext)}",
        )

        val encoderFactory: VideoEncoderFactory =
            if (eglContext != null) H264AndSoftwareVideoEncoderFactory(eglContext) else SoftwareVideoEncoderFactory()
        val decoderFactory: VideoDecoderFactory = when {
            eglContext == null -> SoftwareVideoDecoderFactory()
            lowLatency -> LowLatencyVideoDecoderFactory(eglContext)
            else -> H264AndSoftwareVideoDecoderFactory(eglContext)
        }
        // The codec list is only for the log: a failure to build it must not stop the stream.
        val decoders = runCatching {
            decoderFactory.supportedCodecs.joinToString { it.name + (it.params["profile-level-id"]?.let { p -> ":$p" } ?: "") }
        }.getOrElse { "unreadable (${it.javaClass.simpleName})" }
        Diagnostics.trace("webrtc", "factory: decoders=$decoders")

        val stereoEnabled = AudioConfig.isStereoEnabled(appContext)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val adm = JavaAudioDeviceModule.builder(appContext)
            .setAudioAttributes(audioAttributes)
            .setEnableVolumeLogger(false)
            .setUseLowLatency(true)
            .setUseStereoInput(stereoEnabled)
            .setUseStereoOutput(stereoEnabled)
            .createAudioDeviceModule()

        Diagnostics.trace("webrtc", "factory: creating the PeerConnectionFactory")
        val built = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
        adm.release()
        Diagnostics.trace("webrtc", "factory: ready")
        return built
    }
}
