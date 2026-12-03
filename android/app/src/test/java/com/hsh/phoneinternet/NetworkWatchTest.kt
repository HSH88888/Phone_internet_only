package com.hsh.phoneinternet

import com.hsh.phoneinternet.data.NetworkInfo
import com.hsh.phoneinternet.data.NetworkWatch
import com.hsh.phoneinternet.data.PhysicalNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 네트워크 판별 · 전환 규칙(v2.0.3).
 *
 * v2.0.2 버그는 "VPN 이 기본 네트워크가 되면 물리 회선 변화를 못 본다" 였다.
 * 여기서는 프레임워크 값 대신 그 규칙 자체를 테스트로 고정한다.
 */
class NetworkWatchTest {

    private fun wifi(
        internet: Boolean = true,
        validated: Boolean = false,
    ) = PhysicalNetwork(wifi = true, hasInternet = internet, validated = validated)

    private fun cellular(internet: Boolean = true) =
        PhysicalNetwork(cellular = true, hasInternet = internet)

    private fun vpn() = PhysicalNetwork(vpn = true, hasInternet = true, validated = true, other = true)

    // --- 회선 판별 ---------------------------------------------------------

    @Test
    fun wifiWithInternetIsWifi_evenBeforeValidation() {
        // 막 연결된 Wi-Fi 는 VALIDATED 가 늦게 붙는다. 그것을 기다리면 차단이 계속된다.
        assertEquals(NetworkInfo.WIFI, NetworkWatch.kindOf(listOf(wifi(internet = true, validated = false))))
        assertTrue(NetworkWatch.wifiConnected(listOf(wifi(internet = true, validated = false))))
    }

    @Test
    fun vpnNetworkIsNeverTreatedAsALine() {
        // VPN 자신을 회선으로 인정하면 Wi-Fi 전환을 영원히 못 본다.
        assertEquals(NetworkInfo.NONE, NetworkWatch.kindOf(listOf(vpn())))
        assertFalse(NetworkWatch.wifiConnected(listOf(vpn())))
        assertTrue(NetworkWatch.shouldIgnore(vpn()))
        assertFalse(NetworkWatch.isPhysicalInternet(vpn()))
    }

    @Test
    fun vpnIsIgnoredWhenWifiIsAlsoPresent() {
        assertEquals(NetworkInfo.WIFI, NetworkWatch.kindOf(listOf(vpn(), wifi())))
    }

    @Test
    fun wifiWithoutInternetIsNotCounted() {
        assertEquals(NetworkInfo.NONE, NetworkWatch.kindOf(listOf(wifi(internet = false))))
        assertFalse(NetworkWatch.wifiConnected(listOf(wifi(internet = false))))
    }

    @Test
    fun validatedWifiCountsEvenIfInternetFlagIsMissing() {
        assertEquals(
            NetworkInfo.WIFI,
            NetworkWatch.kindOf(listOf(PhysicalNetwork(wifi = true, hasInternet = false, validated = true))),
        )
    }

    @Test
    fun wifiWinsOverCellular() {
        assertEquals(NetworkInfo.WIFI, NetworkWatch.kindOf(listOf(cellular(), wifi())))
        assertEquals(NetworkInfo.WIFI, NetworkWatch.kindOf(listOf(wifi(), cellular())))
    }

    @Test
    fun cellularOnlyIsCellular() {
        assertEquals(NetworkInfo.CELLULAR, NetworkWatch.kindOf(listOf(cellular())))
    }

    @Test
    fun ethernetIsOther() {
        assertEquals(
            NetworkInfo.OTHER,
            NetworkWatch.kindOf(listOf(PhysicalNetwork(other = true, hasInternet = true))),
        )
    }

    @Test
    fun nothingConnectedIsNone() {
        assertEquals(NetworkInfo.NONE, NetworkWatch.kindOf(emptyList()))
        assertEquals(NetworkInfo.NONE, NetworkWatch.kindOf(listOf(PhysicalNetwork())))
    }

    // --- 터널 필요 여부 (Rust state::decide 와 같은 규칙) -------------------

    @Test
    fun pauseOnWifiMeansNoTunnelOnWifi() {
        assertFalse(
            NetworkWatch.tunnelNeeded(
                enabled = true,
                pauseOnWifi = true,
                allowedCount = 2,
                kind = NetworkInfo.WIFI,
            ),
        )
    }

    @Test
    fun tunnelIsNeededAgainWhenWifiDropsToCellular() {
        // 와이파이가 끊기면 모바일에서 차단이 다시 시작되어야 한다.
        assertTrue(
            NetworkWatch.tunnelNeeded(
                enabled = true,
                pauseOnWifi = true,
                allowedCount = 2,
                kind = NetworkInfo.CELLULAR,
            ),
        )
        assertTrue(
            NetworkWatch.tunnelNeeded(
                enabled = true,
                pauseOnWifi = true,
                allowedCount = 2,
                kind = NetworkInfo.NONE,
            ),
        )
    }

    @Test
    fun wifiWithoutPauseKeepsBlocking() {
        assertTrue(
            NetworkWatch.tunnelNeeded(
                enabled = true,
                pauseOnWifi = false,
                allowedCount = 1,
                kind = NetworkInfo.WIFI,
            ),
        )
    }

    @Test
    fun disabledOrEmptyAllowlistNeverNeedsTunnel() {
        assertFalse(NetworkWatch.tunnelNeeded(false, true, 2, NetworkInfo.CELLULAR))
        assertFalse(NetworkWatch.tunnelNeeded(false, false, 2, NetworkInfo.CELLULAR))
        assertFalse(NetworkWatch.tunnelNeeded(true, false, 0, NetworkInfo.CELLULAR))
    }

    @Test
    fun outOfSyncDetectsBothDirections() {
        // 와이파이가 연결됐는데 터널이 열려 있음 → 어긋남(차단이 계속되는 버그)
        assertTrue(NetworkWatch.outOfSync(needed = false, running = true))
        // 와이파이가 끊겼는데 터널이 없음 → 어긋남(다시 시작되지 않는 버그)
        assertTrue(NetworkWatch.outOfSync(needed = true, running = false))
        assertFalse(NetworkWatch.outOfSync(needed = true, running = true))
        assertFalse(NetworkWatch.outOfSync(needed = false, running = false))
    }

    @Test
    fun wifiToCellularToWifiSequence() {
        // 실제 전환 순서: 와이파이 → (끊김) → 모바일 → (다시) 와이파이
        val steps = listOf(
            listOf(wifi()) to NetworkInfo.WIFI,
            listOf(cellular()) to NetworkInfo.CELLULAR,
            listOf(wifi()) to NetworkInfo.WIFI,
        )
        for ((networks, expected) in steps) {
            assertEquals(expected, NetworkWatch.kindOf(networks))
        }

        val needs = steps.map { (networks, _) ->
            NetworkWatch.tunnelNeeded(true, true, 1, NetworkWatch.kindOf(networks))
        }
        assertEquals(listOf(false, true, false), needs)
    }
}
