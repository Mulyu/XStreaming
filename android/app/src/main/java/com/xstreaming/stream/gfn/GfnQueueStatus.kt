package com.xstreaming.stream.gfn

import kotlin.math.ceil
import kotlin.math.max

/**
 * Queue wait estimate from a CloudMatch queue position (queueStatus.ts's
 * fallback formula: about 6 s per person ahead plus 2 min to set the rig up).
 * The pre-session PrintedWaste lookup lives in settings' GfnQueueStatusApi.
 */
object GfnQueue {
    private const val SECONDS_PER_PERSON = 6
    private const val BASE_WAIT_SECONDS = 120

    fun estimateEtaMinutes(waiting: Int): Int =
        max(1, ceil((waiting * SECONDS_PER_PERSON + BASE_WAIT_SECONDS) / 60.0).toInt())
}
