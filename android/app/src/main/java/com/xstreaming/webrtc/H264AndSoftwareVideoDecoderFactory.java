package com.xstreaming.webrtc;

// Copied from react-native-webrtc 124.0.5 (MIT, https://github.com/react-native-webrtc/react-native-webrtc)
// when React Native was removed; unchanged apart from the package.

import androidx.annotation.Nullable;

import com.xstreaming.core.diag.Diagnostics;

import org.webrtc.EglBase;
import org.webrtc.HardwareVideoDecoderFactory;
import org.webrtc.VideoCodecInfo;
import org.webrtc.VideoDecoder;
import org.webrtc.VideoDecoderFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * This is a custom video decoder factory for WebRTC which behaves similarly
 * to the default one in iOS. It supports the following codecs:
 *
 * - In hardware: H.264 (high, baseline)
 * - In software: VP8, VP9, AV1
 */
public class H264AndSoftwareVideoDecoderFactory implements VideoDecoderFactory {
    // H265 is deliberately not offered: the bundled libwebrtc cannot receive it (see GfnCodecSupport).
    private static final String[] HARDWARE_ONLY = {"AV1"};

    private static boolean isHardwareCodec(String name) {
        return name.equalsIgnoreCase("H264") || name.equalsIgnoreCase("AV1");
    }

    /** True when the device's hardware decoder factory advertises [name] (H265 / AV1). */
    public static boolean hardwareSupports(String name) {
        for (VideoCodecInfo info : new HardwareVideoDecoderFactory(null).getSupportedCodecs()) {
            if (info.name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private final VideoDecoderFactory hardwareVideoDecoderFactory;
    private final VideoDecoderFactory softwareVideoDecoderFactory;

    public H264AndSoftwareVideoDecoderFactory(@Nullable EglBase.Context eglContext) {
        this.hardwareVideoDecoderFactory = new HardwareVideoDecoderFactory(eglContext);
        this.softwareVideoDecoderFactory = new SoftwareVideoDecoderFactoryProxy();
    }

    @Nullable
    @Override
    public VideoDecoder createDecoder(VideoCodecInfo codecInfo) {
        // Before the call, so a native crash inside MediaCodec leaves this as the last line.
        Diagnostics.INSTANCE.trace("webrtc", "decoder: creating " + codecInfo.name);
        VideoDecoder decoder = isHardwareCodec(codecInfo.name)
                ? this.hardwareVideoDecoderFactory.createDecoder(codecInfo)
                : this.softwareVideoDecoderFactory.createDecoder(codecInfo);
        Diagnostics.INSTANCE.trace("webrtc", "decoder: create " + codecInfo.name + " -> "
                + (decoder == null ? "none" : decoder.getImplementationName()));
        return decoder;
    }

    @Override
    public VideoCodecInfo[] getSupportedCodecs() {
        List<VideoCodecInfo> codecs = new ArrayList<>();

        VideoCodecInfo h264Baseline = null;
        VideoCodecInfo h264High = null;

        VideoCodecInfo[] hwCodecs = this.hardwareVideoDecoderFactory.getSupportedCodecs();
        for (VideoCodecInfo hwCodec : hwCodecs) {
            if (hwCodec.name.equalsIgnoreCase("H264")) {
                String profileLevel = hwCodec.params.get(VideoCodecInfo.H264_FMTP_PROFILE_LEVEL_ID);
                if (profileLevel == null) {
                    continue;
                }
                if (profileLevel.equalsIgnoreCase(VideoCodecInfo.H264_CONSTRAINED_HIGH_3_1)) {
                    h264High = hwCodec;
                } else if (profileLevel.equalsIgnoreCase(VideoCodecInfo.H264_CONSTRAINED_BASELINE_3_1)) {
                    h264Baseline = hwCodec;
                }
            }
        }

        if (h264High != null) {
            codecs.add(h264High);
        }
        if (h264Baseline != null) {
            codecs.add(h264Baseline);
        }
        // H.265 / AV1 only when the device decodes them in hardware: the software AV1 decoder
        // aborts the process at game resolutions, so it is never offered.
        for (String name : HARDWARE_ONLY) {
            for (VideoCodecInfo hwCodec : hwCodecs) {
                if (hwCodec.name.equalsIgnoreCase(name)) {
                    codecs.add(hwCodec);
                    break;
                }
            }
        }
        for (VideoCodecInfo sw : this.softwareVideoDecoderFactory.getSupportedCodecs()) {
            if (!sw.name.equalsIgnoreCase("AV1") && !sw.name.equalsIgnoreCase("H265")) {
                codecs.add(sw);
            }
        }

        return codecs.toArray(new VideoCodecInfo[codecs.size()]);
    }
}
