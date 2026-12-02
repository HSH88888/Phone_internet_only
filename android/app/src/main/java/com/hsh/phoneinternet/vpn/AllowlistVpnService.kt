package com.hsh.phoneinternet.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hsh.phoneinternet.MainActivity
import com.hsh.phoneinternet.R
import com.hsh.phoneinternet.core.EssentialSystemServices
import com.hsh.phoneinternet.core.NativeCore
import com.hsh.phoneinternet.core.TunnelSync
import com.hsh.phoneinternet.data.SettingsStore
import com.hsh.phoneinternet.data.InstalledAppsRepository

/**
 * 여러 앱을 허용하는 VPN 방화벽 서비스.
 *
 * 동작 원리(중요):
 * - 사용자가 고른 앱들은 `addDisallowedApplication`으로 **VPN에서 제외**한다.
 *   → 그 앱들은 VPN을 우회해 통신사 데이터/와이파이를 정상적으로 쓴다.
 * - 나머지 앱들의 패킷만 TUN으로 들어오고, 순수 러스트 엔진이 **그대로 버린다**.
 *   → 허용하지 않은 앱만 데이터가 막힌다.
 *
 * v1.0에서 허용한 앱까지 막혔던 원인은 반대 방향(`addAllowedApplication`)으로
 * 묶었기 때문일 가능성이 크다. 여기서는 절대 `addAllowedApplication`을 쓰지 않는다.
 *
 * 추가로 삼성 One UI에서 자주 문제가 되는 부분을 직접 처리한다.
 * - VPN에 DNS 서버와 IPv4/IPv6 주소·라우트를 모두 넣어 "DNS 없음" 상태를 만들지 않는다.
 * - `setUnderlyingNetworks`로 실제 인터넷 회선을 알려 준다.
 * - 허용 목록이 바뀌면 **정렬된 집합 비교**로 즉시 터널을 다시 만든다.
 * - `addDisallowedApplication`이 실패한 패키지는 숨기지 않고 화면에 보여 준다.
 */
class AllowlistVpnService : VpnService() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var appsRepository: InstalledAppsRepository

    private var tunnel: ParcelFileDescriptor? = null
    private var establishedFor: List<String> = emptyList()
    private var disallowed: List<String> = emptyList()
    private var autoBypassed: List<String> = emptyList()
    private var disallowedFailed: Map<String, String> = emptyMap()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        appsRepository = InstalledAppsRepository(this)
        createNotificationChannel()
        registerNetworkCallback()
        Log.i(TAG, "서비스 생성")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Log.i(TAG, "onStartCommand action=$action")
        when (action) {
            ACTION_STOP -> {
                shutdown("사용자가 껐습니다")
                return START_NOT_STICKY
            }
            else -> {
                startForegroundSafely()
                applySettings()
            }
        }
        // 시스템이 죽여도 다시 살아나 설정을 복원한다.
        return START_STICKY
    }

    override fun onRevoke() {
        Log.w(TAG, "onRevoke: 다른 VPN이 켜졌거나 권한이 회수됨")
        VpnState.update {
            it.copy(
                running = false,
                stateLabel = "중지됨",
                error = "다른 VPN 앱이 켜져 차단이 중지되었어요.",
            )
        }
        shutdown("onRevoke")
        super.onRevoke()
    }

    override fun onDestroy() {
        closeTunnel("onDestroy")
        unregisterNetworkCallback()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // 설정 적용
    // ------------------------------------------------------------------

    private fun applySettings() {
        if (!NativeCore.available) {
            // .so 로딩 실패는 "차단이 안 되는" 것처럼 보이므로 숨기지 않고 알린다.
            VpnState.update {
                it.copy(
                    running = false,
                    stateLabel = "엔진 오류",
                    error = "차단 엔진(.so)을 불러오지 못했어요. 앱을 다시 설치해 주세요.",
                )
            }
            updateNotification("엔진 오류", 0)
            return
        }
        val settings = settingsStore.read()
        NativeCore.setPauseOnWifi(settings.pauseOnWifi)
        NativeCore.setEnabled(settings.enabled)
        NativeCore.syncAllowlist(settings.allowlist)
        NativeCore.setCap(settings.cap)

        val networkKind = currentNetworkKind()
        val decision = NativeCore.firewallState(networkKind.rustIndex)
        val allowedCount = settings.allowlist.size

        if (!settings.enabled) {
            closeTunnel("꺼짐")
            VpnState.update {
                it.copy(
                    running = false,
                    stateLabel = decision.stateLabel,
                    decision = decision,
                    allowedCount = allowedCount,
                    autoAllowSystemNetwork = settings.autoAllowSystemNetwork,
                    error = null,
                )
            }
            shutdown("사용자가 껐습니다")
            return
        }

        if (allowedCount == 0) {
            closeTunnel("허용 앱 없음")
            VpnState.update {
                it.copy(
                    running = false,
                    stateLabel = "대기",
                    decision = decision,
                    allowedCount = 0,
                    error = "허용할 앱을 하나 이상 선택해 주세요.",
                )
            }
            shutdown("허용 앱이 없습니다")
            return
        }

        if (!decision.tunnelNeeded) {
            // 와이파이 일시정지 등: 터널만 닫고 서비스는 살려 둔다.
            // (서비스를 죽이면 와이파이가 끊겨 모바일로 돌아왔을 때 아무도 다시 켜지 않는다)
            closeTunnel(decision.reason)
            VpnState.update {
                it.copy(
                    running = false,
                    stateLabel = decision.stateLabel,
                    decision = decision,
                    allowedCount = allowedCount,
                    autoAllowSystemNetwork = settings.autoAllowSystemNetwork,
                    error = null,
                    networkLabel = networkKind.label,
                )
            }
            updateNotification(decision.stateLabel, allowedCount)
            return
        }

        val desired = TunnelSync.desired(settings.allowlist)
        // 인터넷 유지용 시스템 서비스는 "설치된 것만" 고른다. 설치 안 된 것은 조용히 빠진다.
        val systemDesired = EssentialSystemServices.resolve(
            settings.autoAllowSystemNetwork,
        ) { appsRepository.isInstalled(it) }
        // 터널이 실제로 무엇을 빼고 만들어졌는지는 이 **전체 목록**으로 비교한다.
        // 그래야 자동 허용 스위치를 껐다 켜도 터널이 다시 만들어진다.
        val effective = TunnelSync.effective(desired, systemDesired)
        val needsRebuild = tunnel == null || TunnelSync.needsRebuild(establishedFor, effective)
        Log.i(
            TAG,
            "applySettings desired=$desired system=$systemDesired effective=$effective " +
                "establishedFor=$establishedFor rebuild=$needsRebuild",
        )

        if (needsRebuild) {
            rebuildTunnel(desired, systemDesired, settings.autoAllowSystemNetwork, decision, networkKind)
        } else {
            applyUnderlyingNetworks()
            VpnState.update {
                it.copy(
                    running = true,
                    stateLabel = decision.stateLabel,
                    decision = decision,
                    allowedCount = allowedCount,
                    disallowed = disallowed,
                    autoBypassed = autoBypassed,
                    autoAllowSystemNetwork = settings.autoAllowSystemNetwork,
                    failed = disallowedFailed,
                    error = null,
                    networkLabel = networkKind.label,
                )
            }
            updateNotification(decision.stateLabel, allowedCount)
        }
    }

    private fun rebuildTunnel(
        desiredUsers: List<String>,
        desiredSystem: List<String>,
        autoAllow: Boolean,
        decision: com.hsh.phoneinternet.core.FirewallDecision,
        networkKind: com.hsh.phoneinternet.data.NetworkInfo,
    ) {
        // 원하는 전체 목록(사용자 앱 + 자동 허용 시스템 서비스).
        // 이 전체 목록으로 "무엇을 빼고 터널을 만들었는지"를 비교한다.
        val desired = TunnelSync.effective(desiredUsers, desiredSystem)
        closeTunnel("터널 재구성")

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(MTU)
            .setBlocking(false)
            .addAddress(IPV4_ADDRESS, 32)
            .addRoute("0.0.0.0", 0)
            .addAddress(IPV6_ADDRESS, 128)
            .addRoute("::", 0)
            .addDnsServer(DNS_V4_PRIMARY)
            .addDnsServer(DNS_V4_SECONDARY)
            .addDnsServer(DNS_V6)

        builder.allowFamily(android.system.OsConstants.AF_INET)
        builder.allowFamily(android.system.OsConstants.AF_INET6)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        val added = mutableListOf<String>()
        val autoAdded = mutableListOf<String>()
        val failed = linkedMapOf<String, String>()

        // 1) 사용자가 고른 앱들 → VPN에서 제외 (이 앱들만 데이터를 쓴다)
        //    실패는 숨기지 않고 진단 화면에 보여 준다.
        for (packageName in desiredUsers) {
            if (!appsRepository.isInstalled(packageName)) {
                failed[packageName] = "설치되어 있지 않음"
                continue
            }
            try {
                builder.addDisallowedApplication(packageName)
                added += packageName
            } catch (notFound: PackageManager.NameNotFoundException) {
                failed[packageName] = "패키지를 찾을 수 없음"
            } catch (other: Throwable) {
                failed[packageName] = other.message ?: other.javaClass.simpleName
            }
        }

        // 2) 인터넷 유지용 시스템 서비스 → VPN에서 제외 (설치된 것만, 실패는 조용히 넘어감)
        for (packageName in desiredSystem) {
            if (packageName in added || packageName in autoAdded) continue
            if (!appsRepository.isInstalled(packageName)) {
                // 설치되지 않은 패키지는 오류가 아니므로 조용히 건너뛴다.
                Log.d(TAG, "자동 허용 건너뜀(미설치): $packageName")
                continue
            }
            try {
                builder.addDisallowedApplication(packageName)
                autoAdded += packageName
            } catch (error: Throwable) {
                // 시스템 패키지는 사용자 앱이 아니므로 오류로 보고하지 않고 로그만 남긴다.
                Log.w(TAG, "자동 허용 실패(무시): $packageName", error)
            }
        }

        // 3) 이 앱 자신도 제외 (자기 트래픽이 TUN으로 들어와 막히면 진단/통계가 이상해진다)
        if (packageName !in added && packageName !in autoAdded) {
            runCatching { builder.addDisallowedApplication(packageName) }
        }

        Log.i(TAG, "addDisallowed user=$added auto=$autoAdded failed=$failed")

        val descriptor = try {
            builder.establish()
        } catch (error: Throwable) {
            Log.e(TAG, "establish 실패", error)
            null
        }

        if (descriptor == null) {
            VpnState.update {
                it.copy(
                    running = false,
                    stateLabel = "오류",
                    decision = decision,
                    allowedCount = desiredUsers.size,
                    disallowed = added,
                    autoBypassed = autoAdded,
                    autoAllowSystemNetwork = autoAllow,
                    failed = failed,
                    error = "VPN 터널을 만들지 못했어요. 다른 VPN 앱이 켜져 있으면 끄고 다시 시도해 주세요.",
                    networkLabel = networkKind.label,
                )
            }
            updateNotification("오류", desiredUsers.size)
            return
        }

        tunnel = descriptor
        establishedFor = desired
        disallowed = added
        autoBypassed = autoAdded
        disallowedFailed = failed

        val result = NativeCore.startTunnel(descriptor.fd)
        Log.i(TAG, "Rust TUN 루프 시작 결과=$result (fd=${descriptor.fd})")
        if (result != 0) {
            closeTunnel("Rust 루프 시작 실패")
            VpnState.update {
                it.copy(
                    running = false,
                    stateLabel = "오류",
                    decision = decision,
                    allowedCount = desiredUsers.size,
                    disallowed = added,
                    autoBypassed = autoAdded,
                    autoAllowSystemNetwork = autoAllow,
                    failed = failed,
                    error = "차단 엔진을 시작하지 못했어요 (code=$result).",
                    networkLabel = networkKind.label,
                )
            }
            updateNotification("오류", desiredUsers.size)
            return
        }

        applyUnderlyingNetworks()

        // 터널을 만든 직후 상태를 다시 판단해 화면에 알린다.
        VpnState.update {
            it.copy(
                running = true,
                stateLabel = decision.stateLabel,
                decision = decision,
                allowedCount = desiredUsers.size,
                disallowed = added,
                autoBypassed = autoAdded,
                autoAllowSystemNetwork = autoAllow,
                failed = failed,
                error = if (failed.isEmpty()) null else "VPN에서 제외하지 못한 앱: ${failed.keys.joinToString()}",
                networkLabel = networkKind.label,
            )
        }
        updateNotification(decision.stateLabel, desiredUsers.size)
    }

    private fun closeTunnel(reason: String) {
        if (tunnel != null) {
            Log.i(TAG, "터널 닫기: $reason")
            NativeCore.stopTunnel()
        }
        runCatching { tunnel?.close() }
        tunnel = null
        establishedFor = emptyList()
        // 닫힌 뒤에는 진단 화면에 "제외됨"이 남아 있으면 안 된다.
        disallowed = emptyList()
        autoBypassed = emptyList()
        disallowedFailed = emptyMap()
    }

    private fun applyUnderlyingNetworks() {
        val cm = ContextCompat.getSystemService(this, ConnectivityManager::class.java) ?: return
        val underlying = runCatching {
            cm.allNetworks.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        }.getOrNull()
        try {
            setUnderlyingNetworks(if (underlying == null) null else arrayOf(underlying))
            Log.i(TAG, "setUnderlyingNetworks=${underlying?.toString() ?: "null(시스템 기본)"}")
        } catch (error: Throwable) {
            Log.w(TAG, "setUnderlyingNetworks 실패", error)
        }
    }

    // ------------------------------------------------------------------
    // 네트워크 감시
    // ------------------------------------------------------------------

    private fun currentNetworkKind(): com.hsh.phoneinternet.data.NetworkInfo {
        val cm = ContextCompat.getSystemService(this, ConnectivityManager::class.java)
            ?: return com.hsh.phoneinternet.data.NetworkInfo.NONE
        var fallback = com.hsh.phoneinternet.data.NetworkInfo.NONE
        for (network in runCatching { cm.allNetworks }.getOrElse { emptyArray() }) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                    return com.hsh.phoneinternet.data.NetworkInfo.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                    fallback = com.hsh.phoneinternet.data.NetworkInfo.CELLULAR
                fallback == com.hsh.phoneinternet.data.NetworkInfo.NONE ->
                    fallback = com.hsh.phoneinternet.data.NetworkInfo.OTHER
            }
        }
        return fallback
    }

    private fun registerNetworkCallback() {
        val cm = ContextCompat.getSystemService(this, ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()

            override fun onLost(network: Network) = refresh()

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                refresh()

            private fun refresh() {
                handler.post { runCatching { applySettings() } }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onFailure { Log.w(TAG, "네트워크 콜백 등록 실패", it) }
        networkCallback = callback
    }

    private fun unregisterNetworkCallback() {
        val cm = ContextCompat.getSystemService(this, ConnectivityManager::class.java) ?: return
        networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        networkCallback = null
    }

    // ------------------------------------------------------------------
    // 알림
    // ------------------------------------------------------------------

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(stateLabel: String, allowedCount: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AllowlistVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText("$stateLabel · 허용 앱 ${allowedCount}개")
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notification_stop), stopIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(stateLabel: String, allowedCount: Int) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(stateLabel, allowedCount)) }
    }

    private fun startForegroundSafely() {
        val notification = buildNotification("시작 중", settingsStore.allowlist.size)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        }.onFailure { Log.w(TAG, "startForeground 실패", it) }
    }

    private fun shutdown(reason: String) {
        Log.i(TAG, "서비스 종료: $reason")
        closeTunnel(reason)
        unregisterNetworkCallback()
        updateNotification("꺼짐", 0)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "AllowlistVpnService"
        const val ACTION_START = "com.hsh.phoneinternet.action.START"
        const val ACTION_STOP = "com.hsh.phoneinternet.action.STOP"
        const val ACTION_UPDATE = "com.hsh.phoneinternet.action.UPDATE"
        private const val CHANNEL_ID = "firewall_status"
        private const val NOTIFICATION_ID = 1001

        private const val MTU = 1500
        private const val IPV4_ADDRESS = "10.111.222.1"
        private const val IPV6_ADDRESS = "fd00:1:fd00:1:fd00:1:fd00:1"
        private const val DNS_V4_PRIMARY = "1.1.1.1"
        private const val DNS_V4_SECONDARY = "8.8.8.8"
        private const val DNS_V6 = "2606:4700:4700::1111"

        /** 방화벽 켜기/다시 적용. */
        fun start(context: Context) {
            val intent = Intent(context, AllowlistVpnService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        /** 허용 목록/설정이 바뀌었을 때 즉시 반영. */
        fun refresh(context: Context) {
            val intent = Intent(context, AllowlistVpnService::class.java).setAction(ACTION_UPDATE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AllowlistVpnService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
