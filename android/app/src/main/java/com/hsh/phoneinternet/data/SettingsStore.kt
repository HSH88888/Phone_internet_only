package com.hsh.phoneinternet.data

import android.content.Context
import com.hsh.phoneinternet.core.CapPeriod
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.DataCap

/** 사용자가 고른 설정 한 벌. 서비스와 화면이 같은 저장소를 본다. */
data class AppSettings(
    val enabled: Boolean,
    val pauseOnWifi: Boolean,
    val allowlist: Set<String>,
    val cap: DataCap?,
    /** 인터넷 유지용 최소 시스템 서비스 자동 허용(기본 켜짐). */
    val autoAllowSystemNetwork: Boolean = SettingsStore.DEFAULT_AUTO_ALLOW_SYSTEM_NETWORK,
)

/**
 * 설정 저장소(SharedPreferences).
 *
 * 허용 목록은 정렬된 CSV 문자열로 저장한다. 저장소가 단일 진실 공급원이고,
 * 값이 바뀔 때마다 엔진과 VPN 서비스에 같은 내용을 밀어 넣는다.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var pauseOnWifi: Boolean
        get() = prefs.getBoolean(KEY_PAUSE_WIFI, true)
        set(value) = prefs.edit().putBoolean(KEY_PAUSE_WIFI, value).apply()

    /**
     * 인터넷 유지용 최소 시스템 서비스 자동 허용. 기본값은 **켜짐**이다.
     *
     * 꺼져 있던 적이 없으면(저장된 값이 없으면) true를 돌려주므로,
     * 기존 사용자도 v2.0.1로 올리면 자동으로 켜진 상태가 된다.
     */
    var autoAllowSystemNetwork: Boolean
        get() = prefs.getBoolean(KEY_AUTO_ALLOW_SYSTEM, DEFAULT_AUTO_ALLOW_SYSTEM_NETWORK)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_ALLOW_SYSTEM, value).apply()

    var allowlist: Set<String>
        get() = prefs.getString(KEY_ALLOWLIST, "")
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        set(value) = prefs.edit().putString(KEY_ALLOWLIST, value.sorted().joinToString(",")).apply()

    var cap: DataCap?
        get() {
            if (!prefs.getBoolean(KEY_CAP_SET, true)) return null
            val period = CapPeriod.fromKey(prefs.getString(KEY_CAP_PERIOD, "monthly")) ?: CapPeriod.MONTHLY
            val unit = CapUnit.fromKey(prefs.getString(KEY_CAP_UNIT, "gb")) ?: CapUnit.GB
            val amount = prefs.getFloat(KEY_CAP_AMOUNT, 5.0f).toDouble()
            return DataCap.create(period, amount, unit)
        }
        set(value) {
            val editor = prefs.edit()
            if (value == null) {
                editor.putBoolean(KEY_CAP_SET, false)
            } else {
                editor.putBoolean(KEY_CAP_SET, true)
                    .putString(KEY_CAP_PERIOD, value.period.key)
                    .putString(KEY_CAP_UNIT, value.unit.key)
                    .putFloat(KEY_CAP_AMOUNT, value.amount.toFloat())
            }
            editor.apply()
        }

    fun read(): AppSettings = AppSettings(
        enabled = enabled,
        pauseOnWifi = pauseOnWifi,
        allowlist = allowlist,
        cap = cap,
        autoAllowSystemNetwork = autoAllowSystemNetwork,
    )

    fun togglePackage(packageName: String): Boolean {
        val current = allowlist
        val next = if (current.contains(packageName)) current - packageName else current + packageName
        allowlist = next
        return next.contains(packageName)
    }

    companion object {
        /** 자동 허용 기본값: 켜짐. */
        const val DEFAULT_AUTO_ALLOW_SYSTEM_NETWORK = true

        private const val PREFS = "phone_internet_settings"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_PAUSE_WIFI = "pause_on_wifi"
        private const val KEY_AUTO_ALLOW_SYSTEM = "auto_allow_system_network"
        private const val KEY_ALLOWLIST = "allowlist_csv"
        private const val KEY_CAP_SET = "cap_set"
        private const val KEY_CAP_PERIOD = "cap_period"
        private const val KEY_CAP_AMOUNT = "cap_amount"
        private const val KEY_CAP_UNIT = "cap_unit"
    }
}
