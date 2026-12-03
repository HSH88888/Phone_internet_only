package com.hsh.phoneinternet.data

/**
 * 허용 앱 목록에 어떤 앱을 넣을지 정하는 규칙(v2.0.4).
 *
 * v2.0.3까지는 런처(`CATEGORY_LAUNCHER`)에 아이콘이 있는 앱만 기본 목록에 넣었다.
 * 그 탓에 런처 아이콘 없이 백그라운드 서비스로만 도는 일반 설치 앱(예: 자동매매 봇,
 * 위젯만 있는 앱)이 목록에 아예 보이지 않았다. v2.0.4부터는 **설치된 일반 앱은 모두**
 * 기본 목록에 넣고, 시스템 앱만 `시스템 앱까지 보기`로 가른다.
 */
object AppListRules {

    /** 이 앱을 목록에 넣을지. 자기 자신과, 필요할 때는 시스템 앱만 뺀다. */
    fun include(
        packageName: String,
        selfPackage: String,
        isSystem: Boolean,
        includeSystem: Boolean,
    ): Boolean {
        if (packageName == selfPackage) return false
        if (isSystem && !includeSystem) return false
        return true
    }

    /** 사용자가 고르기 쉬운 순서: 일반 앱 먼저, 그 안에서는 이름 순. */
    fun sort(entries: List<AppEntry>): List<AppEntry> =
        entries.sortedWith(compareBy({ it.isSystem }, { it.label.lowercase() }))
}
