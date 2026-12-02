package com.hsh.phoneinternet.core

/**
 * Rust 엔진(`libphone_internet_core.so`)의 raw JNI 함수들.
 *
 * 이름은 Rust의 `#[no_mangle] Java_com_hsh_phoneinternet_core_RustEngine_*` 와 1:1로 맞춰져 있다.
 * Kotlin `object`의 external 함수라 JNI 쪽 두 번째 인자는 jobject 인스턴스지만 ABI는 같다.
 *
 * 반드시 [NativeCore]를 통해서만 부른다. (라이브러리가 없을 때 앱이 죽지 않도록)
 */
object RustEngine {

    private var loaded = false

    init {
        System.loadLibrary("phone_internet_core")
        loaded = true
    }

    fun isLoaded(): Boolean = loaded

    external fun version(): String
    external fun engineInfo(): String
    external fun echo(text: String): String

    external fun setEnabled(enabled: Boolean): Boolean
    external fun isEnabled(): Boolean

    external fun addApp(packageName: String): Boolean
    external fun removeApp(packageName: String): Boolean
    external fun toggleApp(packageName: String): Boolean
    external fun hasApp(packageName: String): Boolean
    external fun clearApps()
    external fun appCount(): Int
    external fun appsCsv(): String

    external fun setCap(period: String, amount: Double, unit: String): String
    external fun clearCap()
    external fun capLine(): String

    /** @return `key=value` 줄 목록 (used_bytes, limit_bytes, percent, level ...) */
    external fun evaluate(
        todayBytes: Long,
        monthBytes: Long,
        sessionBytes: Long,
        allowedTodayBytes: Long,
        year: Int,
        month: Int,
        day: Int,
    ): String

    external fun setPauseOnWifi(pause: Boolean)

    /** @param networkKind 0=NONE, 1=WIFI, 2=CELLULAR, 3=OTHER */
    external fun firewallState(networkKind: Int): String

    external fun startTunnel(fd: Int): Int
    external fun stopTunnel(): Int
    external fun tunnelRunning(): Boolean

    external fun statsLine(): String
    external fun recentFlows(): String
    external fun resetStats()
}
