package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.CapPeriod
import com.hsh.phoneinternet.core.CapPresets
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.parseAmountInput
import com.hsh.phoneinternet.core.parseCapInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapInputTest {

    @Test
    fun parsesPlainNumbers() {
        assertEquals(500.0, parseAmountInput("500")!!, 0.0001)
        assertEquals(1.5, parseAmountInput(" 1.5 ")!!, 0.0001)
        assertEquals(5.0, parseAmountInput("5GB")!!, 0.0001)
        assertEquals(1_000.0, parseAmountInput("1,000")!!, 0.0001)
        assertEquals(700.0, parseAmountInput("700 mb")!!, 0.0001)
    }

    @Test
    fun rejectsGarbage() {
        assertNull(parseAmountInput(""))
        assertNull(parseAmountInput("abc"))
        assertNull(parseAmountInput("0"))
        assertNull(parseAmountInput("-5"))
    }

    @Test
    fun buildsCapFromInput() {
        val monthly = parseCapInput(CapPeriod.MONTHLY, "1.5", CapUnit.GB)!!
        assertEquals(1_500_000_000L, monthly.limitBytes)
        assertEquals(CapPeriod.MONTHLY, monthly.period)

        val daily = parseCapInput(CapPeriod.DAILY, "500", CapUnit.MB)!!
        assertEquals(500_000_000L, daily.limitBytes)
        assertEquals(CapPeriod.DAILY, daily.period)

        assertNull(parseCapInput(CapPeriod.DAILY, "0", CapUnit.MB))
    }

    @Test
    fun presetsCoverMbAndGb() {
        assertEquals(listOf(100.0, 300.0, 500.0), CapPresets.forUnit(CapUnit.MB))
        assertTrue(CapPresets.forUnit(CapUnit.GB).containsAll(listOf(1.0, 2.0, 5.0, 10.0)))
        assertEquals("500 MB", CapPresets.chipLabel(500.0, CapUnit.MB))
        assertEquals("5 GB", CapPresets.chipLabel(5.0, CapUnit.GB))
    }
}
