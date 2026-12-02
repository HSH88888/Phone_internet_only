package com.hsh.phoneinternet.core

/** 방화벽이 지금 어떤 상태인지. */
enum class FirewallStatus { OFF, CONNECTING, BLOCKING, PAUSED_WIFI }

/**
 * 방화벽 상태 판단 규칙.
 * 서비스(실제 터널)와 화면(표시)이 같은 규칙을 쓰도록 한 곳에 모은다.
 */
object FirewallPolicy {

    /**
     * @param running 사용자가 방화벽을 켜 두었는지(서비스가 살아 있는지)
     * @param pausedByWifi "Wi-Fi에서는 멈춤" 상태인지
     * @param tunActive 실제 터널이 서 있는지
     */
    fun status(running: Boolean, pausedByWifi: Boolean, tunActive: Boolean): FirewallStatus = when {
        !running -> FirewallStatus.OFF
        pausedByWifi -> FirewallStatus.PAUSED_WIFI
        tunActive -> FirewallStatus.BLOCKING
        else -> FirewallStatus.CONNECTING
    }

    /** 지금 터널을 세워야 하는가. Wi-Fi인데 "Wi-Fi에서는 멈춤"이면 세우지 않는다. */
    fun shouldTunnel(onWifi: Boolean, pauseOnWifi: Boolean): Boolean = !(pauseOnWifi && onWifi)

    /** 허용 앱이 바뀌었을 때 터널을 다시 세워야 하는가. */
    fun needsRebuild(currentAllowed: String?, newAllowed: String, tunActive: Boolean): Boolean =
        tunActive && currentAllowed != newAllowed

    /** 방화벽을 켤 수 있는 조건: VPN 권한이 있고, 허용 앱 하나가 정해져 있어야 한다. */
    fun canEnable(vpnPermissionReady: Boolean, allowedPackage: String?): Boolean =
        vpnPermissionReady && !allowedPackage.isNullOrBlank()
}
