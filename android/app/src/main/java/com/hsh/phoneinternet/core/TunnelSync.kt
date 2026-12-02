package com.hsh.phoneinternet.core

/**
 * 터널을 다시 만들어야 하는지 판단한다.
 *
 * v1.0의 문제: 허용 앱을 바꿔도 예전 목록으로 만들어진 터널이 그대로 남아
 * 새로 허용한 앱이 계속 막혔다. 그래서 지금 터널이 만들어진 목록(정렬된 전체 집합)과
 * 원하는 목록을 **통째로 비교**하고, 하나라도 다르면 즉시 다시 만든다.
 */
object TunnelSync {

    /** VPN에 넘길 정렬된 패키지 목록. */
    fun desired(allowlist: Set<String>): List<String> =
        allowlist.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()

    /** 터널을 다시 만들어야 하는가. */
    fun needsRebuild(establishedFor: List<String>?, desired: List<String>): Boolean =
        establishedFor == null || establishedFor != desired

    /** 새로 추가된 패키지(진단용). */
    fun added(establishedFor: List<String>, desired: List<String>): List<String> =
        desired.filterNot { establishedFor.contains(it) }

    /** 빠진 패키지(진단용). */
    fun removed(establishedFor: List<String>, desired: List<String>): List<String> =
        establishedFor.filterNot { desired.contains(it) }
}
