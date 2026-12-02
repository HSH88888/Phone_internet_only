package com.hsh.phoneinternet.core

/**
 * Rust 엔진을 안전하게 감싼다.
 *
 * - 라이브러리가 없거나(다른 ABI 등) JNI 호출이 실패해도 앱은 살아 있게 한다.
 * - 엔진이 하는 계산(허용목록, 한도, 상태)은 그대로 엔진 결과를 쓴다.
 *   Kotlin 쪽 [CapPlanner]는 입력 검증과 미리보기용이며, 엔진이 없을 때만 대신 계산한다.
 */
object NativeCore {

    val available: Boolean = runCatching { RustEngine.isLoaded() }.getOrElse { false }

    val version: String
        get() = guarded("알 수 없음") { RustEngine.version() }

    val engineInfo: String
        get() = guarded("") { RustEngine.engineInfo() }

    fun setEnabled(enabled: Boolean): Boolean = guarded(false) { RustEngine.setEnabled(enabled) }

    fun isEnabled(): Boolean = guarded(false) { RustEngine.isEnabled() }

    fun addApp(packageName: String): Boolean = guarded(false) { RustEngine.addApp(packageName) }

    fun removeApp(packageName: String): Boolean = guarded(false) { RustEngine.removeApp(packageName) }

    fun toggleApp(packageName: String): Boolean = guarded(false) { RustEngine.toggleApp(packageName) }

    fun hasApp(packageName: String): Boolean = guarded(false) { RustEngine.hasApp(packageName) }

    fun clearApps() {
        guarded(Unit) { RustEngine.clearApps() }
    }

    fun appCount(): Int = guarded(0) { RustEngine.appCount() }

    fun appsCsv(): String = guarded("") { RustEngine.appsCsv() }

    /** 엔진의 허용 목록을 주어진 목록과 정확히 같게 만든다. */
    fun syncAllowlist(packageNames: Collection<String>) {
        if (!available) return
        guarded(Unit) {
            RustEngine.clearApps()
            packageNames.forEach { pkg -> RustEngine.addApp(pkg) }
        }
    }

    fun setCap(cap: DataCap?): String = guarded("") {
        if (cap == null) {
            RustEngine.clearCap()
            "cap=none"
        } else {
            RustEngine.setCap(cap.period.key, cap.amount, cap.unit.key)
        }
    }

    fun capLine(): String = guarded("") { RustEngine.capLine() }

    fun evaluate(cap: DataCap?, usage: UsageSnapshot, year: Int, month: Int, day: Int): CapStatus {
        if (available) {
            val lines = guarded("") { RustEngine.evaluate(usage.todayBytes, usage.monthBytes, usage.sessionBytes, usage.allowedTodayBytes, year, month, day) }
            val parsed = CapStatus.fromKeyValues(parseKeyValue(lines), cap)
            if (parsed != null) return parsed
        }
        return CapPlanner.evaluate(cap, usage, year, month, day)
    }

    fun setPauseOnWifi(pause: Boolean) {
        guarded(Unit) { RustEngine.setPauseOnWifi(pause) }
    }

    fun firewallState(networkKind: Int): FirewallDecision = guarded(FirewallDecision.unknown()) {
        FirewallDecision.fromKeyValues(parseKeyValue(RustEngine.firewallState(networkKind)))
            ?: FirewallDecision.unknown()
    }

    fun startTunnel(fd: Int): Int = guarded(-99) { RustEngine.startTunnel(fd) }

    fun stopTunnel(): Int = guarded(-99) { RustEngine.stopTunnel() }

    fun tunnelRunning(): Boolean = guarded(false) { RustEngine.tunnelRunning() }

    fun stats(): Map<String, String> = guarded(emptyMap()) { parseKeyValue(RustEngine.statsLine()) }

    /** 막은 패킷 수·바이트만 숫자로. ([stats] 와 같은 원문을 [BlockedStats] 로 읽는다) */
    fun statsSummary(): BlockedStats = BlockedStats.fromKeyValues(stats())

    fun recentFlows(): List<PacketFlow> = guarded(emptyList()) {
        RustEngine.recentFlows()
            .lineSequence()
            .mapNotNull { PacketFlow.parse(it) }
            .toList()
    }

    fun resetStats() {
        guarded(Unit) { RustEngine.resetStats() }
    }

    private inline fun <T> guarded(fallback: T, block: () -> T): T =
        if (!available) fallback else runCatching(block).getOrElse { fallback }
}

/** 방화벽 상태 판단 결과(Rust `state::FirewallDecision`). */
data class FirewallDecision(
    val state: String,
    val tunnelNeeded: Boolean,
    val stateLabel: String,
    val reason: String,
) {
    val isBlocking: Boolean get() = state == "active"

    companion object {
        fun unknown() = FirewallDecision("off", false, "꺼짐", "엔진을 사용할 수 없습니다")

        fun fromKeyValues(values: Map<String, String>): FirewallDecision? {
            val state = values["state"] ?: return null
            return FirewallDecision(
                state = state,
                tunnelNeeded = values["tunnel_needed"] == "true",
                stateLabel = values["state_label"] ?: state,
                reason = values["reason"] ?: "",
            )
        }
    }
}
