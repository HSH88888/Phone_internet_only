package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.BlockedStats
import com.hsh.phoneinternet.core.FirewallDecision
import com.hsh.phoneinternet.core.parseKeyValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 엔진이 주는 요약을 Kotlin이 정확히 읽는지 고정한다.
 *
 * v2.0.1의 버그: 상태 요약은 `;` 로 이어진 **한 줄**인데 파서가 `\n` 으로만 나눠서
 * `state` 값이 `active;tunnel_needed=true;state_label=차단 중;reason=...` 이라는
 * 통짜 문자열이 됐고, UI 위쪽에 그 원문이 그대로 보였다. (차단 중 표시도 안 됐다)
 */
class EngineOutputTest {

    /** Rust `state::FirewallDecision::to_line()` 이 실제로 내는 모양. */
    private val activeLine =
        "state=active;tunnel_needed=true;state_label=차단 중;reason=허용 앱만 데이터 사용"

    // ---------------------------------------------------------------
    // parseKeyValue
    // ---------------------------------------------------------------

    @Test
    fun parsesSemicolonSeparatedSingleLine() {
        val values = parseKeyValue(activeLine)
        assertEquals(4, values.size)
        assertEquals("active", values["state"])
        assertEquals("true", values["tunnel_needed"])
        assertEquals("차단 중", values["state_label"])
        assertEquals("허용 앱만 데이터 사용", values["reason"])
    }

    @Test
    fun parsesNewlineSeparatedLines() {
        val values = parseKeyValue("packets=9\nbytes=540\ntcp=7\n")
        assertEquals("9", values["packets"])
        assertEquals("540", values["bytes"])
        assertEquals("7", values["tcp"])
    }

    @Test
    fun parsesMixedNewlineAndSemicolon() {
        val values = parseKeyValue(
            "state=starting;tunnel_needed=true\nstate_label=시작 중;reason=터널을 준비하는 중\n",
        )
        assertEquals("starting", values["state"])
        assertEquals("true", values["tunnel_needed"])
        assertEquals("시작 중", values["state_label"])
        assertEquals("터널을 준비하는 중", values["reason"])
    }

    @Test
    fun trimsSpacesAndCarriageReturns() {
        val values = parseKeyValue(" state = active ; state_label = 차단 중 \r\n")
        assertEquals("active", values["state"])
        assertEquals("차단 중", values["state_label"])
    }

    @Test
    fun ignoresNoiseAndEmptyKeys() {
        val values = parseKeyValue("noise\n=broken\n; ;\nkey=value\n")
        assertEquals(mapOf("key" to "value"), values)
    }

    @Test
    fun keepsEqualsSignInsideValue() {
        val values = parseKeyValue("reason=ip=1.2.3.4 차단;state=off")
        assertEquals("ip=1.2.3.4 차단", values["reason"])
        assertEquals("off", values["state"])
    }

    // ---------------------------------------------------------------
    // FirewallDecision.fromKeyValues
    // ---------------------------------------------------------------

    @Test
    fun firewallDecisionParsesActiveLine() {
        val decision = FirewallDecision.fromKeyValues(parseKeyValue(activeLine))!!
        assertEquals("active", decision.state)
        assertTrue(decision.tunnelNeeded)
        assertEquals("차단 중", decision.stateLabel)
        assertEquals("허용 앱만 데이터 사용", decision.reason)
        assertTrue(decision.isBlocking)
        // 화면에는 라벨만 나가야 한다. 원문이 새면 안 된다.
        assertFalse(decision.stateLabel.contains(";"))
        assertFalse(decision.stateLabel.contains("tunnel_needed"))
    }

    @Test
    fun firewallDecisionParsesPausedOnWifiLine() {
        val line =
            "state=paused_on_wifi;tunnel_needed=false;state_label=와이파이 · 일시정지;reason=와이파이에서는 멈추도록 설정됨"
        val decision = FirewallDecision.fromKeyValues(parseKeyValue(line))!!
        assertEquals("paused_on_wifi", decision.state)
        assertFalse(decision.tunnelNeeded)
        assertEquals("와이파이 · 일시정지", decision.stateLabel)
        assertFalse(decision.isBlocking)
    }

    @Test
    fun firewallDecisionParsesOffLine() {
        val line = "state=off;tunnel_needed=false;state_label=꺼짐;reason=사용자가 껐습니다"
        val decision = FirewallDecision.fromKeyValues(parseKeyValue(line))!!
        assertEquals("off", decision.state)
        assertEquals("꺼짐", decision.stateLabel)
        assertFalse(decision.isBlocking)
    }

    @Test
    fun firewallDecisionIsNullWithoutState() {
        assertNull(FirewallDecision.fromKeyValues(parseKeyValue("tunnel_needed=true")))
        assertNull(FirewallDecision.fromKeyValues(emptyMap()))
    }

    // ---------------------------------------------------------------
    // BlockedStats (stats() 파싱)
    // ---------------------------------------------------------------

    @Test
    fun statsLineParsesCounts() {
        val line = "packets=128\nbytes=7421\nipv4=120\nipv6=8\ntcp=90\nudp=30\n" +
            "icmp=0\nother=8\nmalformed=2\nreads=400\nread_errors=0\nblocked_human=7.4 KB\n"
        val stats = BlockedStats.fromLine(line)
        assertEquals(128L, stats.packets)
        assertEquals(7421L, stats.bytes)
        assertEquals("7.4 KB", stats.human)
    }

    @Test
    fun statsAcceptsBlockedKeyNames() {
        val stats = BlockedStats.fromLine("blocked_packets=42;blocked_bytes=1024")
        assertEquals(42L, stats.packets)
        assertEquals(1024L, stats.bytes)
    }

    @Test
    fun statsFallsBackToZero() {
        val stats = BlockedStats.fromLine("packets=?\nbytes=\n")
        assertEquals(0L, stats.packets)
        assertEquals(0L, stats.bytes)
        assertEquals(BlockedStats(), BlockedStats.fromLine(""))
    }
}
