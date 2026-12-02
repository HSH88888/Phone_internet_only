package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.EssentialSystemServices
import com.hsh.phoneinternet.data.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "인터넷 유지용 최소 시스템 서비스 자동 허용" 규칙을 고정한다.
 *
 * - 기본값은 켜짐
 * - 설치된 것만, 조용히 골라진다(미설치는 오류가 아니다)
 * - Play 스토어(com.android.vending)는 자동 허용 목록에 절대 없다
 */
class EssentialSystemServicesTest {

    @Test
    fun defaultIsOn() {
        assertTrue(SettingsStore.DEFAULT_AUTO_ALLOW_SYSTEM_NETWORK)
    }

    @Test
    fun listHasTheNineRequiredPackages() {
        assertEquals(
            listOf(
                "com.google.android.gms",
                "com.google.android.gsf",
                "com.android.networkstack",
                "com.google.android.networkstack",
                "com.android.captiveportallogin",
                "com.google.android.captiveportallogin",
                "com.android.providers.downloads",
                "com.google.android.webview",
                "com.android.webview",
            ),
            EssentialSystemServices.PACKAGES,
        )
        assertEquals(9, EssentialSystemServices.ALL.size)
    }

    @Test
    fun playStoreIsNeverAutoAllowed() {
        assertFalse(EssentialSystemServices.PACKAGES.contains("com.android.vending"))
        val installed = EssentialSystemServices.installed { true }
        assertFalse(installed.contains("com.android.vending"))
    }

    @Test
    fun onlyInstalledPackagesAreSelected() {
        val present = setOf(
            "com.google.android.gms",
            "com.android.networkstack",
            "com.google.android.webview",
            "com.android.vending",
        )
        val selected = EssentialSystemServices.installed { it in present }
        assertEquals(
            listOf(
                "com.android.networkstack",
                "com.google.android.gms",
                "com.google.android.webview",
            ),
            selected,
        )
    }

    @Test
    fun nothingSelectedWhenOff() {
        assertTrue(EssentialSystemServices.resolve(enabled = false) { true }.isEmpty())
        assertEquals(
            listOf("com.google.android.gms"),
            EssentialSystemServices.resolve(enabled = true) { it == "com.google.android.gms" },
        )
    }

    @Test
    fun labelsAreReadable() {
        assertEquals("Google Play 서비스", EssentialSystemServices.labelOf("com.google.android.gms"))
        assertEquals("알 수 없는 앱", EssentialSystemServices.labelOf("알 수 없는 앱"))
    }
}
