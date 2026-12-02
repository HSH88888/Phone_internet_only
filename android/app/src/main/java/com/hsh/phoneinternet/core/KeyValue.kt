package com.hsh.phoneinternet.core

/** `key=value` 줄들을 Map으로. Rust 엔진이 만든 요약을 읽을 때 쓴다. */
fun parseKeyValue(text: String): Map<String, String> =
    text.lineSequence()
        .filter { it.contains('=') }
        .mapNotNull { line ->
            val index = line.indexOf('=')
            val key = line.substring(0, index).trim()
            val value = line.substring(index + 1).trim()
            if (key.isEmpty()) null else key to value
        }
        .toMap()

/** TUN으로 들어온 패킷 한 줄: `proto|v4|src|sport|dst|dport|len` */
data class PacketFlow(
    val protocol: String,
    val version: String,
    val source: String,
    val sourcePort: Int,
    val destination: String,
    val destinationPort: Int,
    val length: Int,
) {
    val isTcpOrUdp: Boolean get() = protocol == "tcp" || protocol == "udp"

    /** `ConnectivityManager.getConnectionOwnerUid`에 넘길 IPPROTO 값. */
    val protocolNumber: Int
        get() = when (protocol) {
            "tcp" -> 6
            "udp" -> 17
            "icmp" -> 1
            "icmpv6" -> 58
            else -> 0
        }

    val summary: String
        get() = if (isTcpOrUdp) {
            "$protocol $source:$sourcePort → $destination:$destinationPort"
        } else {
            "$protocol $source → $destination"
        }

    companion object {
        fun parse(line: String): PacketFlow? {
            val parts = line.split('|')
            if (parts.size != 7) return null
            return PacketFlow(
                protocol = parts[0],
                version = parts[1],
                source = parts[2],
                sourcePort = parts[3].toIntOrNull() ?: 0,
                destination = parts[4],
                destinationPort = parts[5].toIntOrNull() ?: 0,
                length = parts[6].toIntOrNull() ?: 0,
            )
        }
    }
}
