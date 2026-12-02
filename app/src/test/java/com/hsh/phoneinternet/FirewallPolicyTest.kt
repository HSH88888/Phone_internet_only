package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.FirewallPolicy
import com.hsh.phoneinternet.core.FirewallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirewallPolicyTest {

    @Test
    fun `꺼져 있으면 OFF`() {
        assertEquals(FirewallStatus.OFF, FirewallPolicy.status(false, false, false))
        assertEquals(FirewallStatus.OFF, FirewallPolicy.status(false, true, true))
    }

    @Test
    fun `터널이 서 있으면 차단 중`() {
        assertEquals(FirewallStatus.BLOCKING, FirewallPolicy.status(true, false, true))
    }

    @Test
    fun `Wi-Fi 로 멈춘 상태`() {
        assertEquals(FirewallStatus.PAUSED_WIFI, FirewallPolicy.status(true, true, false))
    }

    @Test
    fun `켰지만 아직 터널이 없으면 연결 준비 중`() {
        assertEquals(FirewallStatus.CONNECTING, FirewallPolicy.status(true, false, false))
    }

    @Test
    fun `모바일에서는 Wi-Fi 멈춤 설정과 상관없이 터널을 세운다`() {
        assertTrue(FirewallPolicy.shouldTunnel(onWifi = false, pauseOnWifi = true))
        assertTrue(FirewallPolicy.shouldTunnel(onWifi = false, pauseOnWifi = false))
    }

    @Test
    fun `Wi-Fi 에서는 설정에 따라 멈춘다`() {
        assertFalse(FirewallPolicy.shouldTunnel(onWifi = true, pauseOnWifi = true))
        assertTrue(FirewallPolicy.shouldTunnel(onWifi = true, pauseOnWifi = false))
    }

    @Test
    fun `허용 앱이 바뀌면 터널을 다시 세운다`() {
        assertTrue(FirewallPolicy.needsRebuild("com.a", "com.b", tunActive = true))
        assertFalse(FirewallPolicy.needsRebuild("com.a", "com.a", tunActive = true))
        assertFalse(FirewallPolicy.needsRebuild("com.a", "com.b", tunActive = false))
    }

    @Test
    fun `켜려면 VPN 권한과 허용 앱이 모두 필요하다`() {
        assertTrue(FirewallPolicy.canEnable(vpnPermissionReady = true, allowedPackage = "com.kakao.talk"))
        assertFalse(FirewallPolicy.canEnable(vpnPermissionReady = false, allowedPackage = "com.kakao.talk"))
        assertFalse(FirewallPolicy.canEnable(vpnPermissionReady = true, allowedPackage = null))
        assertFalse(FirewallPolicy.canEnable(vpnPermissionReady = true, allowedPackage = " "))
    }
}
