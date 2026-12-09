package com.xstreaming.gfn

import android.content.Context
import android.media.AudioAttributes
import com.xstreaming.AudioConfig
import com.xstreaming.settings.getSettings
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
    private class Built(val factory: PeerConnectionFactory, val stereo: Boolean, val adm: JavaAudioDeviceModule)

    @Volatile
    private var built: Built? = null
    private var initialized = false
    private val lock = Any()

    /**
     * The audio device module's channel count is fixed at build time, so a
     * changed stereo setting needs a new factory. get() is only called at
     * stream start (never mid-stream), so it rebuilds then. The previous
     * factory is deliberately not disposed (a finishing session may still
     * hold it); it is a one-off cost per toggle of the setting.
     */
    fun get(context: Context): PeerConnectionFactory {
        val appContext = context.applicationContext
        val stereo = effectiveStereo(appContext)
        built?.let { if (it.stereo == stereo) return it.factory }
        synchronized(lock) {
            built?.let { if (it.stereo == stereo) return it.factory }
            val (created, adm) = build(appContext, stereo)
            built = Built(created, stereo, adm)
            return created
        }
    }

    // The saved setting is the source of truth; AudioConfig mirrors it.
    private fun effectiveStereo(appContext: Context): Boolean {
        val saved = runCatching { getSettings(appContext).stereoAudio }.getOrNull()
            ?: return AudioConfig.isStereoEnabled(appContext)
        AudioConfig.setStereoEnabled(appContext, saved)
        return saved
    }

    fun eglContext(): EglBase.Context? = EglUtils.getRootEglBaseContext()

    /**
     * Mutes (true) or unmutes the microphone capture of the shared audio device. Starts muted: even
     * if the platform keeps the recorder open after the user switches the mic off, what it reads is
     * silence, never speech, until the mic is switched on again.
     */
    fun setMicrophoneMute(mute: Boolean) {
        built?.adm?.let { runCatching { it.setMicrophoneMute(mute) } }
    }

    private fun build(appContext: Context, stereoEnabled: Boolean): Pair<PeerConnectionFactory, JavaAudioDeviceModule> {
        if (!initialized) {
            Diagnostics.trace("webrtc", "factory: initialize (loads the native library)")
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions(),
            )
            initialized = true
        }

        val eglContext = EglUtils.getRootEglBaseContext()
        val lowLatency = LowLatencyDecoderConfig.isEnabled(appContext)
        Diagnostics.trace(
            "webrtc",
            "factory: shared EGL context=${eglContext != null} lowLatencyDecoder=$lowLatency " +
                "stereo=$stereoEnabled",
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
            // Logged so a log shows whether the recorder is open while the mic is off.
            .setAudioRecordStateCallback(object : JavaAudioDeviceModule.AudioRecordStateCallback {
                override fun onWebRtcAudioRecordStart() = Diagnostics.trace("webrtc", "audio record: started")
                override fun onWebRtcAudioRecordStop() = Diagnostics.trace("webrtc", "audio record: stopped")
            })
            .createAudioDeviceModule()
        adm.setMicrophoneMute(true)

        Diagnostics.trace("webrtc", "factory: creating the PeerConnectionFactory")
        val built = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
        // The module stays referenced for setMicrophoneMute; the factory holds its own native ref.
        Diagnostics.trace("webrtc", "factory: ready")
        return built to adm
    }
}
