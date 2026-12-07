package com.xstreaming.stream

import com.xstreaming.gfn.videoCodecOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-line descriptions of a stream's steps for the app log. */
class StreamTraceTest {
    @Test fun namesTheKindOfStream() {
        assertEquals("gfn", StreamTrace.kind(StreamRequest.Gfn("1", "t")))
        assertEquals("xcloud-cloud", StreamTrace.kind(StreamRequest.XcloudCloud("1", "t")))
        assertEquals("xcloud-home", StreamTrace.kind(StreamRequest.XcloudHome("1", "t")))
    }

    @Test fun describesEveryState() {
        assertEquals("idle", StreamTrace.describe(StreamState.Idle))
        assertEquals("queued position=3", StreamTrace.describe(StreamState.Queued(position = 3)))
        assertEquals("queued position=?", StreamTrace.describe(StreamState.Queued(position = null)))
        assertEquals("connecting waiting_for_video", StreamTrace.describe(StreamState.Connecting(ConnectPhase.WAITING_FOR_VIDEO)))
        assertEquals("streaming", StreamTrace.describe(StreamState.Streaming))
        assertEquals("ended", StreamTrace.describe(StreamState.Ended()))
        assertEquals("ended: left", StreamTrace.describe(StreamState.Ended("left")))
        assertEquals("failed (retryable=false): nope", StreamTrace.describe(StreamState.Failed("nope", retryable = false)))
    }

    @Test fun listsTheVideoCodecsInTheOrderOfTheMediaLine() {
        val sdp = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=rtpmap:111 opus/48000/2\r\n" +
            "m=video 9 UDP/TLS/RTP/SAVPF 102 96 99\r\na=rtpmap:96 VP8/90000\r\na=rtpmap:102 H264/90000\r\n"
        assertEquals(listOf("H264", "VP8", "99"), videoCodecOrder(sdp))
        assertTrue(videoCodecOrder("v=0\r\nm=audio 9 RTP/AVP 0\r\n").isEmpty())
    }
}
