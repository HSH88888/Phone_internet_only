package com.hsh.phoneinternet.data

/**
 * 안드로이드 `NetworkCapabilities` 하나를 프레임워크 없이 옮긴 값.
 *
 * 단위 테스트에서 `android.jar` 스텁(모든 값이 기본값)에 기대지 않고
 * 네트워크 판별 규칙을 그대로 검증하려고 따로 둔다. (v2.0.3)
 */
data class PhysicalNetwork(
    /** `TRANSPORT_WIFI` */
    val wifi: Boolean = false,
    /** `TRANSPORT_CELLULAR` */
    val cellular: Boolean = false,
    /** Wi-Fi·모바일이 아닌 실제 회선(이더넷·블루투스 등) */
    val other: Boolean = false,
    /** `NET_CAPABILITY_INTERNET` */
    val hasInternet: Boolean = false,
    /** `NET_CAPABILITY_VALIDATED` — 막 연결된 Wi-Fi 에서는 잠시 늦게 붙는다 */
    val validated: Boolean = false,
    /** `TRANSPORT_VPN` — 우리 터널 자신 */
    val vpn: Boolean = false,
)

/**
 * 네트워크 판별 규칙(순수 함수만).
 *
 * v2.0.2까지의 버그: `registerDefaultNetworkCallback` 은 **기본 네트워크 하나**만 알려 주는데,
 * VPN 터널이 켜져 있으면 기본 네트워크가 VPN 자신이 된다. 그래서 그 상태에서 Wi-Fi 를
 * 연결해도 `onAvailable`/`onLost` 가 제대로 오지 않았고, 와이파이 일시정지가 걸리지 않아
 * 차단이 그대로 남았다. 또 회선이 VPN 으로 바뀌면 Wi-Fi 를 못 봐서 "다시 시작"도 안 됐다.
 *
 * 그래서 v2.0.3에서는
 * 1. VPN을 뺀 실제 회선만 감시하고(`isPhysicalInternet`),
 * 2. 판별은 프레임워크 값이 아니라 이 규칙으로 하고(테스트로 고정),
 * 3. 서비스는 콜백이 놓친 변화도 주기적으로 다시 확인한다.
 *
 * 판별에는 `NET_CAPABILITY_VALIDATED`를 **요구하지 않는다**. 막 연결된 Wi-Fi 는 검증이
 * 몇 초 늦게 붙기 때문에, 검증을 기다리면 그동안 차단이 계속된다.
 */
object NetworkWatch {

    /** VPN 자신의 이벤트인가(터널을 열고 닫을 때마다 발생하므로 무시한다). */
    fun shouldIgnore(network: PhysicalNetwork): Boolean = network.vpn

    /**
     * "인터넷이 되는 실제 회선"인가.
     *
     * VPN 은 반드시 빠진다. 터널이 켜져 있으면 VPN 이 기본 네트워크가 되므로,
     * 이를 회선으로 인정하면 Wi-Fi/모바일 전환을 영원히 못 본다.
     */
    fun isPhysicalInternet(network: PhysicalNetwork): Boolean =
        !network.vpn && (network.hasInternet || network.validated)

    /** 지금 Wi-Fi 로 인터넷이 되는가(와이파이 일시정지 판단용). */
    fun wifiConnected(networks: List<PhysicalNetwork>): Boolean =
        networks.any { isPhysicalInternet(it) && it.wifi }

    /**
     * 여러 회선 중 방화벽이 봐야 할 하나를 고른다. **Wi-Fi 우선**, 다음 모바일, 다음 기타.
     * (Wi-Fi 와 모바일이 동시에 잡히면 사용자가 의도한 쪽은 Wi-Fi 다)
     */
    fun kindOf(networks: List<PhysicalNetwork>): NetworkInfo {
        var cellular = false
        var other = false
        for (network in networks) {
            if (!isPhysicalInternet(network)) continue
            when {
                network.wifi -> return NetworkInfo.WIFI
                network.cellular -> cellular = true
                else -> other = true
            }
        }
        return when {
            cellular -> NetworkInfo.CELLULAR
            other -> NetworkInfo.OTHER
            else -> NetworkInfo.NONE
        }
    }

    /**
     * 지금 터널(VPN)이 필요한가. Rust 엔진 `state::decide` 와 같은 규칙이다.
     * (서비스와 화면이 **같은 함수**로 판단해 서로 어긋나지 않게 한다)
     */
    fun tunnelNeeded(
        enabled: Boolean,
        pauseOnWifi: Boolean,
        allowedCount: Int,
        kind: NetworkInfo,
    ): Boolean = enabled && allowedCount > 0 && !(pauseOnWifi && kind == NetworkInfo.WIFI)

    /** 지금 필요한 상태와 실제 동작이 어긋났는가. */
    fun outOfSync(needed: Boolean, running: Boolean): Boolean = needed != running
}
