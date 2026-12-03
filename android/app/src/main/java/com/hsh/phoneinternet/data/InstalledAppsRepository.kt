package com.hsh.phoneinternet.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** 앱 목록 한 줄. */
data class AppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val uid: Int,
)

/**
 * 설치된 앱 목록.
 *
 * 패키지 이름을 그대로 보관한다(이름표가 아니라). VPN의
 * `addDisallowedApplication`에 넘기는 값이 패키지 이름이기 때문에 여기서 섞이면
 * 허용한 앱이 차단되는 사고가 난다.
 *
 * v2.0.4: 런처 아이콘이 없는 일반 설치 앱(서비스 전용)도 기본 목록에 보여 준다.
 * 어떤 앱을 넣을지는 [AppListRules]가 정한다.
 */
class InstalledAppsRepository(private val context: Context) {

    fun load(includeSystem: Boolean): List<AppEntry> {
        val pm = context.packageManager

        val entries = mutableListOf<AppEntry>()
        // MANIFEST에 QUERY_ALL_PACKAGES 가 있어서 설치된 앱 전체를 돌려준다.
        // (런처 인텐트 조회(queryIntentActivities)는 안드로이드 11+ 패키지 가시성에 걸려
        //  일부 앱이 빠질 수 있으므로, 목록 구성에 더 이상 쓰지 않는다.)
        val installed = runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }.getOrElse { emptyList() }

        for (info in installed) {
            val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (!AppListRules.include(
                    packageName = info.packageName,
                    selfPackage = context.packageName,
                    isSystem = isSystem,
                    includeSystem = includeSystem,
                )
            ) {
                continue
            }
            entries += AppEntry(
                packageName = info.packageName,
                label = runCatching { pm.getApplicationLabel(info).toString() }
                    .getOrElse { info.packageName },
                isSystem = isSystem,
                uid = info.uid,
            )
        }
        return AppListRules.sort(entries)
    }

    fun labelOf(packageName: String): String {
        val pm = context.packageManager
        return runCatching {
            pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrElse { packageName }
    }

    fun uidOf(packageName: String): Int? = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0).uid
    }.getOrNull()

    fun isInstalled(packageName: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0)
        true
    }.getOrElse { false }
}
