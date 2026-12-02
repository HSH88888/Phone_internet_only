package com.hsh.phoneinternet.data

import android.content.Context
import android.content.Intent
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
 */
class InstalledAppsRepository(private val context: Context) {

    fun load(includeSystem: Boolean): List<AppEntry> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchable = runCatching {
            pm.queryIntentActivities(launcherIntent, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrElse { emptySet() }

        val entries = mutableListOf<AppEntry>()
        val installed = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }
            .getOrElse { emptyList() }

        for (info in installed) {
            if (info.packageName == context.packageName) continue
            val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem && !includeSystem) continue
            if (!isSystem && info.packageName !in launchable && !includeSystem) {
                // 런처에 없는 일반 앱(서비스 전용)은 기본 목록에서 뺀다.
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
        return entries.sortedWith(compareBy({ it.isSystem }, { it.label.lowercase() }))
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
