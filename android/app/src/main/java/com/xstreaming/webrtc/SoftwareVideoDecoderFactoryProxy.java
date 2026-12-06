package com.xstreaming.webrtc;

// Copied from react-native-webrtc 124.0.5 (MIT, https://github.com/react-native-webrtc/react-native-webrtc)
// when React Native was removed; unchanged apart from the package.

import androidx.annotation.Nullable;

import org.webrtc.SoftwareVideoDecoderFactory;
import org.webrtc.VideoCodecInfo;
import org.webrtc.VideoDecoder;
import org.webrtc.VideoDecoderFactory;

/**
 * Helper proxy factory for the software codecs. Starting with M111 SoftwareVideoDecoderFactory
 * cannot be instantiated before the PeerConnectionFactory has been initialized because it
 * relies on JNI. This proxy factory lazy initializes it.
 */
public class SoftwareVideoDecoderFactoryProxy implements VideoDecoderFactory {
    private VideoDecoderFactory factory;

    private synchronized VideoDecoderFactory getFactory() {
        if (factory == null) {
            factory = new SoftwareVideoDecoderFactory();
        }

        return factory;
    }

    @Nullable
    @Override
    public VideoDecoder createDecoder(VideoCodecInfo videoCodecInfo) {
        return getFactory().createDecoder(videoCodecInfo);
    }

    @Override
    public VideoCodecInfo[] getSupportedCodecs() {
        return getFactory().getSupportedCodecs();
    }
}
