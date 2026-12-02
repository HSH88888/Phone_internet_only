package com.hsh.phoneinternet.core

/**
 * `key=value` 항목들을 Map으로. Rust 엔진이 만든 요약을 읽을 때 쓴다.
 *
 * 엔진은 두 가지 모양으로 요약을 준다. 어느 쪽이 와도 같은 규칙으로 읽는다.
 *
 * ```text
 * state=active;tunnel_needed=true;state_label=차단 중;reason=허용 앱만 데이터 사용   (`;` 한 줄)
 * packets=128\nbytes=7421\ntcp=90                                        (`\n` 여러 줄)
 * ```
 *
 * v2.0.1까지는 `\n` 으로만 나눠서 `;` 로 이어진 상태 한 줄이 통째로 한 값이 됐고,
 * 화면 위쪽에 `active;tunnel_needed=true;...` 원문이 그대로 보였다.
 */
fun parseKeyValue(text: String): Map<String, String> {
    val values = LinkedHashMap<String, String>()
    for (piece in text.split('\n', ';')) {
        val line = piece.trim()
        if (line.isEmpty()) continue
        val index = line.indexOf('=')
        // '=' 가 없거나 키가 비어 있으면 값이 아니다. (`=broken`, 잡음 줄)
        if (index <= 0) continue
        val key = line.substring(0, index).trim()
        if (key.isEmpty()) continue
        values[key] = line.substring(index + 1).trim()
    }
    return values
}

/**
 * 엔진 통계(`stats`)에서 읽은 "지금까지 막은 패킷" 수와 바이트.
 *
 * 바이트를 사람이 읽는 문자열(`7.2 KB`)로도 함께 보여 주기 위해 [human]을 둔다.
 */
data class BlockedStats(val packets: Long = 0L, val bytes: Long = 0L) {
    val human: String get() = formatBytes(bytes)

    companion object {
        /** 엔진 통계 값들. 키 이름이 `packets`/`bytes` 든 `blocked_packets`/`blocked_bytes` 든 읽는다. */
        fun fromKeyValues(values: Map<String, String>): BlockedStats = BlockedStats(
            packets = firstLong(values, "blocked_packets", "packets"),
            bytes = firstLong(values, "blocked_bytes", "bytes"),
        )

        /** 엔진이 준 통계 원문(`key=value` 여러 줄). */
        fun fromLine(text: String): BlockedStats = fromKeyValues(parseKeyValue(text))

        private fun firstLong(values: Map<String, String>, vararg keys: String): Long {
            for (key in keys) {
                val raw = values[key]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val parsed = raw.toLongOrNull() ?: continue
                return parsed
            }
            return 0L
        }
    }
}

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
