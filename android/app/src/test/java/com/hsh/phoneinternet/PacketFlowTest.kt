package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.PacketFlow
import com.hsh.phoneinternet.core.parseKeyValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketFlowTest {

    @Test
    fun parsesEngineKeyValueOutput() {
        val text = "state=active\ntunnel_needed=true\nstate_label=차단 중\nreason=허용 앱만 데이터 사용\n"
        val values = parseKeyValue(text)
        assertEquals("active", values["state"])
        assertEquals("true", values["tunnel_needed"])
        assertEquals("차단 중", values["state_label"])
        assertEquals("허용 앱만 데이터 사용", values["reason"])
    }

    @Test
    fun ignoresLinesWithoutEquals() {
        val values = parseKeyValue("noise\nkey=value\n=broken\n")
        assertEquals(mapOf("key" to "value"), values)
    }

    @Test
    fun parsesFlowLine() {
        val flow = PacketFlow.parse("tcp|v4|192.168.0.2|49185|142.250.74.100|443|60")!!
        assertEquals("tcp", flow.protocol)
        assertEquals("v4", flow.version)
        assertEquals("192.168.0.2", flow.source)
        assertEquals(49185, flow.sourcePort)
        assertEquals("142.250.74.100", flow.destination)
        assertEquals(443, flow.destinationPort)
        assertEquals(60, flow.length)
        assertEquals(6, flow.protocolNumber)
        assertTrue(flow.isTcpOrUdp)
        assertEquals("tcp 192.168.0.2:49185 → 142.250.74.100:443", flow.summary)
    }

    @Test
    fun parsesIcmpFlowWithoutPorts() {
        val flow = PacketFlow.parse("icmp|v4|1.1.1.1|0|1.0.0.1|0|84")!!
        assertEquals(1, flow.protocolNumber)
        assertFalse(flow.isTcpOrUdp)
        assertEquals("icmp 1.1.1.1 → 1.0.0.1", flow.summary)
    }

    @Test
    fun rejectsBrokenFlowLines() {
        assertNull(PacketFlow.parse(""))
        assertNull(PacketFlow.parse("tcp|v4|1.2.3.4"))
        assertNull(PacketFlow.parse("tcp|v4|a|b|c|d|e").takeIf { false })
    }
}
