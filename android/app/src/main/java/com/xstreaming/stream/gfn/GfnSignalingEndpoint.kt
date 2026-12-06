package com.xstreaming.stream.gfn

/**
 * Picks the WebRTC signaling endpoint out of a CloudMatch session's
 * connectionInfo[]. Port of features/gfn-session/lib/signalingEndpoint.ts
 * (itself from OpenNOW's select_webrtc_endpoint).
 *
 * A session can list several usage=14 entries: the WebRTC signaling one
 * (wss/https or a bare path) and a native-client one (appLevelProtocol 1/6,
 * or an rtsp(s) URL). Connecting to the native one opens fine but never sends
 * an offer, so prefer the WebRTC entries and only fall back to the others.
 */
data class GfnConnectionInfo(
    val ip: List<String> = emptyList(),
    val port: Int? = null,
    val usage: Int? = null,
    val resourcePath: String? = null,
    val appLevelProtocol: Int? = null,
)

data class GfnSignalingEndpoint(
    /** wss://host[:port]/path/ -- the nvst sign_in URL is built on top of it. */
    val url: String,
    /** Address of the game server (the connection's ip, else the URL's host). */
    val serverIp: String,
    /** Index into connectionInfo[] of the entry that was chosen. */
    val index: Int,
)

object GfnSignalingEndpoints {
    const val USAGE_SIGNALING = 14
    const val USAGE_NATIVE_SIGNALING = 16

    private fun firstIp(connection: GfnConnectionInfo): String? =
        connection.ip.firstOrNull()?.takeIf { it.isNotEmpty() }

    private fun isRtsp(resource: String): Boolean =
        resource.startsWith("rtsp://") || resource.startsWith("rtsps://")

    private fun isNativeProtocol(c: GfnConnectionInfo): Boolean =
        c.appLevelProtocol == 1 || c.appLevelProtocol == 6

    private fun isUnspecifiedIp(host: String): Boolean =
        host == "0.0.0.0" || host == "::" || host == "[::]"

    private fun withBrackets(host: String): String =
        if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    // "host:port" or "[v6]:port" authority -> bare host, no port.
    private fun hostOfAuthority(authority: String): String {
        if (authority.startsWith("[")) {
            val end = authority.indexOf(']')
            return if (end > 0) authority.substring(0, end + 1) else ""
        }
        return authority.substringBefore(':')
    }

    private fun isValidAuthority(authority: String): Boolean =
        authority.isNotEmpty() && authority.none { it.isWhitespace() || it == '@' }

    private fun authorityOf(rest: String): String =
        rest.split('/', '?', '#').first()

    internal fun endpointUrl(connection: GfnConnectionInfo): String? {
        val usage = connection.usage
        if (usage != USAGE_SIGNALING && usage != USAGE_NATIVE_SIGNALING) {
            return null
        }
        val resource = connection.resourcePath?.takeIf { it.isNotEmpty() } ?: "/nvst/"

        if (isRtsp(resource)) {
            // rtsps://host:48322 is the native descriptor; the WebRTC
            // signaling service lives on the same host at the default wss port.
            val rest = resource.substring(resource.indexOf("://") + 3)
            val host = hostOfAuthority(authorityOf(rest))
            if (!isValidAuthority(host) || host.startsWith(".")) {
                return null
            }
            return "wss://$host/nvst/"
        }

        if (resource.startsWith("wss://") || resource.startsWith("https://")) {
            val rest = resource.substring(resource.indexOf("://") + 3)
            if (!isValidAuthority(authorityOf(rest)) || resource.contains('#')) {
                return null
            }
            return "wss://$rest"
        }

        if (!resource.startsWith("/") || resource.contains("://")) {
            return null
        }
        val ip = firstIp(connection)
        if (ip == null || isUnspecifiedIp(ip)) {
            return null
        }
        var authority = withBrackets(ip)
        val native = usage == USAGE_NATIVE_SIGNALING || isNativeProtocol(connection)
        val port = connection.port
        if (!native && port != null) {
            if (port < 1 || port > 65535) {
                return null
            }
            if (port != 443) {
                authority = "$authority:$port"
            }
        }
        return "wss://$authority$resource"
    }

    private fun hostOfUrl(url: String): String =
        hostOfAuthority(authorityOf(url.removePrefix("wss://"))).removePrefix("[").removeSuffix("]")

    private fun isWebRtcFirst(c: GfnConnectionInfo): Boolean {
        val resource = c.resourcePath ?: ""
        return resource.startsWith("wss://") ||
            resource.startsWith("https://") ||
            (c.usage == USAGE_SIGNALING && !isNativeProtocol(c) && !isRtsp(resource))
    }

    fun select(connections: List<GfnConnectionInfo>): GfnSignalingEndpoint? {
        val indexed = connections.withIndex().toList()
        val ordered = indexed.filter { isWebRtcFirst(it.value) } +
            indexed.filter { it.value.usage == USAGE_SIGNALING } +
            indexed.filter { it.value.usage == USAGE_NATIVE_SIGNALING }
        for ((index, connection) in ordered) {
            val url = endpointUrl(connection) ?: continue
            return GfnSignalingEndpoint(url, firstIp(connection) ?: hostOfUrl(url), index)
        }
        return null
    }

    /** One line per connection, for the on-device log when a stream stalls. */
    fun describe(connections: List<GfnConnectionInfo>, chosen: GfnSignalingEndpoint?): String {
        val lines = connections.mapIndexed { i, c ->
            val ip = if (c.ip.isEmpty()) "-" else c.ip.joinToString(",")
            "${if (i == chosen?.index) ">" else " "}[$i] usage=${c.usage ?: "?"}" +
                " proto=${c.appLevelProtocol ?: "-"} ip=$ip port=${c.port ?: "-"}" +
                " path=${c.resourcePath ?: "-"}"
        }
        return "${lines.joinToString("\n")}\n=> ${chosen?.url ?: "no WebRTC endpoint"}"
    }
}
