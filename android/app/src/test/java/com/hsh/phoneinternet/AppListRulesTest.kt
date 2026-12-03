package com.hsh.phoneinternet

import com.hsh.phoneinternet.data.AppEntry
import com.hsh.phoneinternet.data.AppListRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 허용 앱 목록에 무엇을 넣을지 정하는 규칙(v2.0.4).
 *
 * v2.0.3까지는 런처 아이콘(`CATEGORY_LAUNCHER`)이 없는 일반 설치 앱을 목록에서 뺐기
 * 때문에, 사용자가 설치한 앱이 "앱 제한기에 안 보인다"는 문제가 있었다.
 */
class AppListRulesTest {

    private val self = "com.hsh.phoneinternet"

    @Test
    fun userAppWithoutLauncherIsListed() {
        // 런처 아이콘 없이 백그라운드 서비스로만 도는 앱도 일반 설치 앱이면 보여야 한다.
        assertTrue(
            AppListRules.include(
                packageName = "com.example.bot",
                selfPackage = self,
                isSystem = false,
                includeSystem = false,
            ),
        )
    }

    @Test
    fun userAppIsListedInBothModes() {
        for (includeSystem in listOf(true, false)) {
            assertTrue(
                AppListRules.include("com.example.chat", self, isSystem = false, includeSystem = includeSystem),
            )
        }
    }

    @Test
    fun systemAppOnlyWhenAsked() {
        assertFalse(AppListRules.include("com.android.systemui", self, isSystem = true, includeSystem = false))
        assertTrue(AppListRules.include("com.android.systemui", self, isSystem = true, includeSystem = true))
    }

    @Test
    fun ownPackageIsNeverListed() {
        for (includeSystem in listOf(true, false)) {
            assertFalse(AppListRules.include(self, self, isSystem = false, includeSystem = includeSystem))
        }
    }

    @Test
    fun userAppsComeFirstAndAreSortedByLabel() {
        val entries = listOf(
            AppEntry("com.android.settings", "설정", isSystem = true, uid = 1000),
            AppEntry("com.example.zeta", "Zeta", isSystem = false, uid = 10_100),
            AppEntry("com.example.alpha", "alpha", isSystem = false, uid = 10_101),
            AppEntry("com.android.phone", "전화", isSystem = true, uid = 1001),
        )
        val sorted = AppListRules.sort(entries)

        assertEquals(
            listOf("com.example.alpha", "com.example.zeta", "com.android.settings", "com.android.phone"),
            sorted.map { it.packageName },
        )
        assertFalse(sorted.first().isSystem)
    }
}
