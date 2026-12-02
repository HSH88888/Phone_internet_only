package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.TunnelSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 허용 목록이 바뀌면 터널을 다시 만들어야 한다는 규칙(v1.0 버그 수정)을 고정한다.
 */
class TunnelSyncTest {

    @Test
    fun desiredIsSortedAndDeduped() {
        val desired = TunnelSync.desired(setOf("com.z.app", "com.a.app", " com.a.app "))
        assertEquals(listOf("com.a.app", "com.z.app"), desired)
    }

    @Test
    fun rebuildWhenListDiffers() {
        val established = listOf("com.a.app")
        assertTrue(TunnelSync.needsRebuild(established, listOf("com.a.app", "com.pickle.android")))
        assertTrue(TunnelSync.needsRebuild(established, emptyList()))
        assertTrue(TunnelSync.needsRebuild(null, established))
    }

    @Test
    fun noRebuildWhenSameSet() {
        val established = listOf("com.a.app", "com.pickle.android")
        // 순서가 달라도 같은 집합이면 다시 만들지 않는다.
        assertFalse(TunnelSync.needsRebuild(established, TunnelSync.desired(setOf("com.pickle.android", "com.a.app"))))
    }

    @Test
    fun effectiveMergesUserAppsAndSystemServices() {
        val user = TunnelSync.desired(setOf("com.pickle.android"))
        val system = listOf("com.android.networkstack", "com.google.android.gms")
        assertEquals(
            listOf("com.android.networkstack", "com.google.android.gms", "com.pickle.android"),
            TunnelSync.effective(user, system),
        )
        // 자동 허용이 꺼져 있으면 사용자 앱만 남는다.
        assertEquals(user, TunnelSync.effective(user, emptyList()))
        // 겹치는 패키지는 한 번만.
        assertEquals(
            listOf("com.google.android.gms"),
            TunnelSync.effective(listOf("com.google.android.gms"), listOf("com.google.android.gms")),
        )
    }

    /**
     * 자동 허용 스위치를 껐다 켜면 터널을 다시 만들어야 한다.
     * (establishedFor 를 사용자 앱만으로 비교하면 스위치 변경이 반영되지 않는다.)
     */
    @Test
    fun rebuildWhenAutoAllowToggles() {
        val user = TunnelSync.desired(setOf("com.pickle.android"))
        val system = listOf("com.google.android.gms")
        val establishedWith = TunnelSync.effective(user, system)
        val establishedWithout = TunnelSync.effective(user, emptyList())

        assertTrue(TunnelSync.needsRebuild(establishedWith, establishedWithout))
        assertTrue(TunnelSync.needsRebuild(establishedWithout, establishedWith))
        assertFalse(TunnelSync.needsRebuild(establishedWith, TunnelSync.effective(user, system)))
    }

    @Test
    fun reportsAddedAndRemoved() {
        val established = listOf("com.a.app", "com.b.app")
        val desired = listOf("com.b.app", "com.pickle.android")
        assertEquals(listOf("com.pickle.android"), TunnelSync.added(established, desired))
        assertEquals(listOf("com.a.app"), TunnelSync.removed(established, desired))
    }
}
