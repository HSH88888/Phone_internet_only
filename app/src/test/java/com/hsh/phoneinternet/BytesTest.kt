package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.Bytes
import org.junit.Assert.assertEquals
import org.junit.Test

class BytesTest {

    @Test
    fun `0 이하는 0 B`() {
        assertEquals("0 B", Bytes.format(0))
        assertEquals("0 B", Bytes.format(-100))
    }

    @Test
    fun `1024 이하는 바이트 단위`() {
        assertEquals("1 B", Bytes.format(1))
        assertEquals("512 B", Bytes.format(512))
        assertEquals("1023 B", Bytes.format(1023))
    }

    @Test
    fun `KB 단위는 소수 한 자리까지만`() {
        assertEquals("1 KB", Bytes.format(1024))
        assertEquals("1.5 KB", Bytes.format(1536))
    }

    @Test
    fun `MB 단위`() {
        assertEquals("1 MB", Bytes.format(1024L * 1024))
        assertEquals("15.3 MB", Bytes.format(15L * 1024 * 1024 + 300L * 1024))
    }

    @Test
    fun `GB 단위는 소수 두 자리`() {
        assertEquals("1.5 GB", Bytes.format(1536L * 1024 * 1024))
        assertEquals("1.24 GB", Bytes.format(1331439861L))
    }

    @Test
    fun `한도 입력칸에 넣을 숫자는 단위를 뺀 값`() {
        assertEquals("1.5", Bytes.number(1536L * 1024 * 1024, 3))
        assertEquals("300", Bytes.number(300L * 1024 * 1024, 2))
        assertEquals("0", Bytes.number(0, 3))
    }
}
