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
