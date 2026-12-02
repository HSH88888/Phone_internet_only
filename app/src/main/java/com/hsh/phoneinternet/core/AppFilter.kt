package com.hsh.phoneinternet.core

/** 허용 앱 후보 하나. 안드로이드 객체 없이 들고 다닐 수 있는 형태로만 담는다. */
data class AppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean = false,
)

/** 설치된 앱 목록 검색. 이름 또는 패키지명에 검색어가 들어 있으면 남긴다. */
object AppFilter {

    fun filter(apps: List<AppEntry>, query: String): List<AppEntry> {
        val q = query.trim()
        if (q.isEmpty()) return apps
        return apps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }
}
