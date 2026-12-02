package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.AppEntry
import com.hsh.phoneinternet.core.AppFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterTest {

    private val apps = listOf(
        AppEntry("com.kakao.talk", "카카오톡"),
        AppEntry("com.nhn.android.search", "네이버"),
        AppEntry("com.android.chrome", "Chrome"),
        AppEntry("com.hsh.phoneinternet", "한앱 데이터"),
    )

    @Test
    fun `검색어가 비면 전부 보여 준다`() {
        assertEquals(apps, AppFilter.filter(apps, ""))
        assertEquals(apps, AppFilter.filter(apps, "   "))
    }

    @Test
    fun `한글 이름으로 찾기`() {
        val found = AppFilter.filter(apps, "카카오")
        assertEquals(1, found.size)
        assertEquals("com.kakao.talk", found.first().packageName)
    }

    @Test
    fun `영문 이름은 대소문자를 가리지 않는다`() {
        val found = AppFilter.filter(apps, "chrome")
        assertEquals(1, found.size)
        assertEquals("Chrome", found.first().label)
    }

    @Test
    fun `패키지명 일부로도 찾기`() {
        val found = AppFilter.filter(apps, "nhn")
        assertEquals(1, found.size)
        assertEquals("com.nhn.android.search", found.first().packageName)
    }

    @Test
    fun `없는 말이면 빈 목록`() {
        assertTrue(AppFilter.filter(apps, "존재하지않는앱").isEmpty())
    }
}
