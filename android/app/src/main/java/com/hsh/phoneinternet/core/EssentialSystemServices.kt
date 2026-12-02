package com.hsh.phoneinternet.core

/**
 * "인터넷 유지용 최소 시스템 서비스" 목록.
 *
 * 이 앱은 허용하지 않은 앱의 패킷을 TUN으로 받아 전부 버려서 데이터를 막는다.
 * 그런데 안드로이드에서 앱 하나만 인터넷을 쓰게 하려 해도, 그 앱이 **인터넷을 쓰려면**
 * 구글 플레이 서비스·NetworkStack·WebView·다운로드 관리자 같은 **시스템 연결 서비스**가
 * 같이 통신할 수 있어야 한다. 이들이 TUN으로 들어와 버려지면 허용한 앱까지
 * "인터넷 없음"처럼 보이거나 로그인·푸시·다운로드가 실패한다(삼성 One UI에서 특히).
 *
 * 그래서 v2.0.1부터는 이 목록에 있는 패키지 중 **기기에 설치된 것만** 골라
 * VPN 예외(addDisallowedApplication)에 자동으로 넣는다. 설치되지 않은 것은
 * 조용히 건너뛰고 오류로 보고하지 않는다.
 *
 * 절대 자동으로 넣지 않는 것:
 * - `com.android.vending` (Play 스토어) — 사용자가 직접 고르지 않으면 계속 막는다.
 * - 그 밖의 모든 사용자 앱 — 같은 이유.
 */
object EssentialSystemServices {

    /** 시스템 서비스 한 줄(패키지 이름 + 화면에 보여 줄 이름). */
    data class Service(val packageName: String, val label: String)

    /** 자동 허용 후보(요구 사항에 정해진 9개, 순서 고정). */
    val ALL: List<Service> = listOf(
        Service("com.google.android.gms", "Google Play 서비스"),
        Service("com.google.android.gsf", "Google 서비스 프레임워크"),
        Service("com.android.networkstack", "NetworkStack"),
        Service("com.google.android.networkstack", "Google NetworkStack"),
        Service("com.android.captiveportallogin", "Captive Portal 로그인"),
        Service("com.google.android.captiveportallogin", "Google Captive Portal 로그인"),
        Service("com.android.providers.downloads", "다운로드 관리자"),
        Service("com.google.android.webview", "Android System WebView"),
        Service("com.android.webview", "WebView"),
    )

    /** 패키지 이름만(순서 고정). */
    val PACKAGES: List<String> = ALL.map { it.packageName }

    /** 화면 표시용 이름. 목록에 없으면 패키지 이름 그대로. */
    fun labelOf(packageName: String): String =
        ALL.firstOrNull { it.packageName == packageName }?.label ?: packageName

    /**
     * 기기에 설치된 것만 골라 정렬해 돌려준다.
     *
     * @param isInstalled 패키지 설치 여부를 알려 주는 함수(테스트에서 가짜로 바꿀 수 있게 분리).
     */
    fun installed(isInstalled: (String) -> Boolean): List<String> =
        PACKAGES.filter { isInstalled(it) }.sorted()

    /**
     * 설정이 켜져 있을 때 실제로 VPN에서 빼야 하는 시스템 패키지 목록.
     * 꺼져 있으면 빈 목록(아무것도 자동 허용하지 않는다).
     */
    fun resolve(enabled: Boolean, isInstalled: (String) -> Boolean): List<String> =
        if (enabled) installed(isInstalled) else emptyList()
}
