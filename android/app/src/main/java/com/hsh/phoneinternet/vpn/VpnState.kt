package com.hsh.phoneinternet.vpn

import com.hsh.phoneinternet.core.FirewallDecision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 서비스가 화면에 알려 주는 현재 상태(같은 프로세스 안에서 공유). */
data class VpnStatus(
    val running: Boolean = false,
    val stateLabel: String = "꺼짐",
    val decision: FirewallDecision? = null,
    val allowedCount: Int = 0,
    val disallowed: List<String> = emptyList(),
    /** 자동 허용 설정으로 VPN에서 빼 준 시스템 서비스(설치된 것만). */
    val autoBypassed: List<String> = emptyList(),
    /** 지금 다시 만든 터널에 자동 허용이 적용됐는지. */
    val autoAllowSystemNetwork: Boolean = false,
    val failed: Map<String, String> = emptyMap(),
    val error: String? = null,
    val networkLabel: String = "",
    val updatedAt: Long = 0L,
)

object VpnState {
    private val _status = MutableStateFlow(VpnStatus())
    val status: StateFlow<VpnStatus> = _status

    fun update(transform: (VpnStatus) -> VpnStatus) {
        _status.value = transform(_status.value).copy(updatedAt = System.currentTimeMillis())
    }

    fun reset() {
        _status.value = VpnStatus()
    }
}
