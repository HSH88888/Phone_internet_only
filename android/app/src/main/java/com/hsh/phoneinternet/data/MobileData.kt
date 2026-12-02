package com.hsh.phoneinternet.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager

/**
 * 모바일 데이터(셀룰러 데이터)가 켜져 있는지 확인하고, 설정 화면을 연다.
 *
 * "차단이 안 되는 것 같다"는 오해의 흔한 원인이 **모바일 데이터가 꺼져 있는 것**이라서
 * 화면에서 먼저 알려 준다. 확인에 `READ_PHONE_STATE` 같은 런타임 권한은 쓰지 않는다.
 */
object MobileData {

    /**
     * 모바일 데이터 상태.
     *
     * `TelephonyManager.isDataEnabled` 은 `READ_PHONE_STATE`(또는 통신사 권한)를 요구하도록
     * 표시되어 있지만, 이 앱은 그 권한을 **요청하지 않는다**. 권한이 없으면 예외가 나고
     * ([runCatching] 이 삼킨 뒤) 권한이 필요 없는 `Settings.Global` 값으로 판단한다.
     * 그래서 lint 의 MissingPermission 을 의도적으로 억제한다.
     *
     * @return true=켜짐, false=꺼짐, null=확인할 수 없음(비행기 모드 등으로 값을 못 읽음)
     */
    @SuppressLint("MissingPermission")
    fun isEnabled(context: Context): Boolean? {
        // 1) Android 13(API 33)+ : TelephonyManager.isDataEnabled() — 권한 없이 쓸 수 있다.
        //    통화/모바일 데이터 하드웨어가 없는 기기(태블릿·에뮬레이터)에서는 값이 의미 없어 건너뛴다.
        val hasTelephony = runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        }.getOrDefault(false)
        if (hasTelephony && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val viaTelephony = runCatching {
                context.getSystemService(TelephonyManager::class.java)?.isDataEnabled
            }.getOrNull()
            if (viaTelephony != null) return viaTelephony
        }
        // 2) 모든 지원 버전(API 26+) : Settings.Global "mobile_data" (0=꺼짐, 1=켜짐)
        //    TelephonyManager 쪽이 막혀 있어도(제조사 구현 차이) 이 값으로 판단한다.
        val viaSettings = runCatching {
            Settings.Global.getInt(context.contentResolver, MOBILE_DATA_KEY, 1) != 0
        }.getOrNull()
        if (viaSettings != null) return viaSettings
        return null
    }

    /**
     * 모바일 데이터 설정 화면을 여는 인텐트.
     *
     * 기기마다 열 수 있는 화면이 달라서, 실제로 열리는 첫 후보를 고른다.
     * 1) 인터넷 연결 패널(API 29+): 데이터·와이파이를 한 화면에서
     * 2) 데이터 로밍 설정
     * 3) 무선 설정
     * 4) 설정 첫 화면
     */
    fun settingsIntent(context: Context): Intent {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
            }
            add(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
            add(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }
        val packageManager = context.packageManager
        return candidates.firstOrNull { intent ->
            runCatching { intent.resolveActivity(packageManager) != null }.getOrDefault(false)
        } ?: candidates.last()
    }

    private const val MOBILE_DATA_KEY = "mobile_data"
}
