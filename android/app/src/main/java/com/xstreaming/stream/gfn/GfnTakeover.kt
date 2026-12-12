package com.xstreaming.stream.gfn

/** Whether the CloudMatch session this client streams still belongs to this device. */
enum class GfnOwnership {
    /** The listing says this device owns it. */
    OURS,

    /** The listing says another device owns it now (a resume claim moved it). */
    TAKEN_OVER,

    /** Not decided: the listing failed, did not list the session, or does not say who owns it. */
    UNKNOWN,
}

/**
 * What this client may do to a GFN session it was streaming when its connection drops. A resume
 * claim from another device ends this device's stream while the session lives on for that
 * device: reconnecting to it would fight for the seat and deleting it would end the other
 * device's game, so both are only done when this device is not known to have lost it.
 */
object GfnTakeover {
    /**
     * Ownership of [sessionId] from a listing ([active] null = the listing failed). Only a
     * listed session that names its owner decides anything; "not listed" is not proof (the
     * listing is per region base) so it stays [GfnOwnership.UNKNOWN].
     */
    fun ownership(active: List<GfnActiveSession>?, sessionId: String, deviceId: String): GfnOwnership {
        val session = active?.firstOrNull { it.sessionId == sessionId } ?: return GfnOwnership.UNKNOWN
        val owner = session.ownerDeviceId ?: return GfnOwnership.UNKNOWN
        return if (owner == deviceId) GfnOwnership.OURS else GfnOwnership.TAKEN_OVER
    }

    /** A dropped stream is only re-signalled when the session is not known to be another device's. */
    fun mayReconnect(ownership: GfnOwnership): Boolean = ownership != GfnOwnership.TAKEN_OVER

    /**
     * Whether leaving the stream deletes the session. [connectionLost]: the peer connection was
     * down (dropped, reconnecting or ended after a drop) when the stream was left. Unknown
     * ownership deletes only for a healthy stream the user is plainly leaving; after a drop it
     * could be the other device's game, and an abandoned session just times out on its own.
     */
    fun shouldDelete(ownership: GfnOwnership, connectionLost: Boolean): Boolean = when (ownership) {
        GfnOwnership.OURS -> true
        GfnOwnership.TAKEN_OVER -> false
        GfnOwnership.UNKNOWN -> !connectionLost
    }
}
