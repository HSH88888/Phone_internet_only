package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.CapLevel
import com.hsh.phoneinternet.core.CapMath
import com.hsh.phoneinternet.core.CapUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapMathTest {

    private val mb = 1024L * 1024L

    @Test
    fun `MB 입력`() {
        assertEquals(300L, CapMath.toMb("300", CapUnit.MB))
        assertEquals(0L, CapMath.toMb("0", CapUnit.MB))
    }

    @Test
    fun `GB 입력은 MB 로 환산`() {
        assertEquals(1536L, CapMath.toMb("1.5", CapUnit.GB))
        assertEquals(2048L, CapMath.toMb("2", CapUnit.GB))
    }

    @Test
    fun `빈 값이나 글자는 null`() {
        assertNull(CapMath.toMb("", CapUnit.MB))
        assertNull(CapMath.toMb("   ", CapUnit.MB))
        assertNull(CapMath.toMb("abc", CapUnit.MB))
        assertNull(CapMath.toMb("-3", CapUnit.MB))
        assertNull(CapMath.toMb("1.2.3", CapUnit.GB))
    }

    @Test
    fun `한도가 없으면 비율은 0, 단계는 OFF`() {
        assertEquals(0f, CapMath.ratio(100 * mb, 0), 0.0001f)
        assertEquals(CapLevel.OFF, CapMath.level(100 * mb, 0))
    }

    @Test
    fun `비율은 0과 1 사이로 잘린다`() {
        assertEquals(0.5f, CapMath.ratio(512 * mb, 1024), 0.0001f)
        assertEquals(1f, CapMath.ratio(2048 * mb, 1024), 0.0001f)
        assertEquals(0f, CapMath.ratio(-100, 1024), 0.0001f)
    }

    @Test
    fun `한도의 80퍼센트를 넘으면 주의, 100퍼센트면 초과`() {
        assertEquals(CapLevel.SAFE, CapMath.level(100 * mb, 1024))
        assertEquals(CapLevel.WARNING, CapMath.level(820 * mb, 1024))
        assertEquals(CapLevel.EXCEEDED, CapMath.level(1024 * mb, 1024))
        assertEquals(CapLevel.EXCEEDED, CapMath.level(2000 * mb, 1024))
    }

    @Test
    fun `남은 양은 0 아래로 내려가지 않는다`() {
        assertEquals(524 * mb, CapMath.remainingBytes(500 * mb, 1024))
        assertEquals(0L, CapMath.remainingBytes(2000 * mb, 1024))
    }

    @Test
    fun `바이트 환산`() {
        assertEquals(mb, CapMath.capBytes(1))
        assertEquals(1024 * 1024L * 1024L, CapMath.capBytes(1024))
    }
}
