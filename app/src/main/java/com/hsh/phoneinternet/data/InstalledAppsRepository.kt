package com.hsh.phoneinternet.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.hsh.phoneinternet.core.AppEntry

/** 설치된 앱 목록과 앱 아이콘. */
class InstalledAppsRepository(private val context: Context) {

    fun load(): List<AppEntry> {
        val pm = context.packageManager
        return pm.getInstalledApplications(0)
            .asSequence()
            .filter { it.packageName != context.packageName }
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .distinctBy { it.packageName }
            .map { info ->
                AppEntry(
                    packageName = info.packageName,
                    label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName),
                    isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                )
            }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
            .toList()
    }

    fun icon(packageName: String, sizePx: Int = 128): ImageBitmap? = runCatching {
        val drawable: Drawable = context.packageManager.getApplicationIcon(packageName)
        val bitmap: Bitmap = drawable.toBitmap(sizePx, sizePx)
        bitmap.asImageBitmap()
    }.getOrNull()

    fun hasLaunchIntent(packageName: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(packageName) != null
}
