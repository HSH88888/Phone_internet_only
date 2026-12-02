package com.hsh.phoneinternet.data

import android.content.Context
import androidx.core.content.edit

/**
 * 앱 설정과 방화벽 상태를 한 곳에 저장한다.
 * 서비스와 화면이 같은 SharedPreferences 를 보므로, 화면을 다시 열어도 상태가 이어진다.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var allowedPackage: String?
        get() = prefs.getString(KEY_ALLOWED_PACKAGE, null)
        set(value) = prefs.edit { putString(KEY_ALLOWED_PACKAGE, value) }

    var allowedLabel: String?
        get() = prefs.getString(KEY_ALLOWED_LABEL, null)
        set(value) = prefs.edit { putString(KEY_ALLOWED_LABEL, value) }

    /** 서비스가 살아 있는 프로세스 번호. 화면이 서비스 생존을 확인할 때 쓴다. */
    var servicePid: Int
        get() = prefs.getInt(KEY_SERVICE_PID, 0)
        set(value) = prefs.edit { putInt(KEY_SERVICE_PID, value) }

    /** "Wi-Fi에 연결되면 잠시 멈춤" */
    var pauseOnWifi: Boolean
        get() = prefs.getBoolean(KEY_PAUSE_WIFI, true)
        set(value) = prefs.edit { putBoolean(KEY_PAUSE_WIFI, value) }

    /** 사용자가 방화벽을 켜 두기를 원하는가. */
    var firewallDesired: Boolean
        get() = prefs.getBoolean(KEY_DESIRED, false)
        set(value) = prefs.edit { putBoolean(KEY_DESIRED, value) }

    /** 서비스가 살아 있는가(서비스가 직접 기록). */
    var serviceRunning: Boolean
        get() = prefs.getBoolean(KEY_RUNNING, false)
        set(value) = prefs.edit { putBoolean(KEY_RUNNING, value) }

    /** 지금 Wi-Fi 때문에 멈춰 있는가(서비스가 직접 기록). */
    var pausedByWifi: Boolean
        get() = prefs.getBoolean(KEY_PAUSED, false)
        set(value) = prefs.edit { putBoolean(KEY_PAUSED, value) }

    /** 방화벽을 세우지 못했을 때 이유. 없으면 null. */
    var firewallError: String?
        get() = prefs.getString(KEY_ERROR, null)
        set(value) = prefs.edit { putString(KEY_ERROR, value) }

    /** 하루 한도(MB). 0 이면 한도 없음. */
    var capMb: Long
        get() = prefs.getLong(KEY_CAP_MB, 0L)
        set(value) = prefs.edit { putLong(KEY_CAP_MB, value) }

    /** 한도 입력칸에 쓰던 단위("MB" / "GB"). */
    var capUnit: String
        get() = prefs.getString(KEY_CAP_UNIT, "GB") ?: "GB"
        set(value) = prefs.edit { putString(KEY_CAP_UNIT, value) }

    var capText: String
        get() = prefs.getString(KEY_CAP_TEXT, "") ?: ""
        set(value) = prefs.edit { putString(KEY_CAP_TEXT, value) }

    private companion object {
        const val NAME = "data_one_prefs"
        const val KEY_ALLOWED_PACKAGE = "allowed_package"
        const val KEY_ALLOWED_LABEL = "allowed_label"
        const val KEY_PAUSE_WIFI = "pause_on_wifi"
        const val KEY_DESIRED = "firewall_desired"
        const val KEY_RUNNING = "service_running"
        const val KEY_PAUSED = "paused_by_wifi"
        const val KEY_ERROR = "firewall_error"
        const val KEY_CAP_MB = "cap_mb"
        const val KEY_CAP_UNIT = "cap_unit"
        const val KEY_CAP_TEXT = "cap_text"
        const val KEY_SERVICE_PID = "service_pid"
    }
}
