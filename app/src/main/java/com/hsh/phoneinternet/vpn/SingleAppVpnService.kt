package com.hsh.phoneinternet.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hsh.phoneinternet.MainActivity
import com.hsh.phoneinternet.R
import com.hsh.phoneinternet.core.FirewallPolicy
import com.hsh.phoneinternet.core.FirewallStatus
import com.hsh.phoneinternet.data.SettingsStore
import kotlin.concurrent.thread

/**
 * 앱 하나만 인터넷을 쓰게 하는 로컬 VPN 방화벽.
 *
 * 동작 원리:
 *  - VpnService 로 TUN(10.88.0.2)을 열고 0.0.0.0/0, ::/0 를 이 터널로 끌어온다.
 *  - 허용 앱은 addDisallowedApplication 으로 터널에서 빼 둔다. → 허용 앱만 진짜 인터넷으로 나간다.
 *  - 나머지 앱의 패킷은 터널로 들어오고, 우리는 그 패킷을 아무 데도 보내지 않고 버린다.
 *    (DNS 요청도 같이 버려지므로 사실상 인터넷이 막힌다.)
 *  - 패킷을 읽기만 하고 되돌려 주지 않으므로 CPU·배터리 부담이 아주 작다.
 */
class SingleAppVpnService : VpnService() {

    private lateinit var settings: SettingsStore

    private val handler by lazy { Handler(Looper.getMainLooper()) }

    private var tun: ParcelFileDescriptor? = null
    private var drainThread: Thread? = null
    private var establishedFor: String? = null
    private var registered = false
    private var lastNotificationText: String? = null

    @Volatile
    private var draining = false

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = schedulePolicy()
        override fun onLost(network: Network) = schedulePolicy()
    }

    private val defaultCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = schedulePolicy()
        override fun onLost(network: Network) = schedulePolicy()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            schedulePolicy()
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        createChannel()
        registerNetworkCallbacks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutDown(error = null)
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: settings.allowedPackage
                if (pkg.isNullOrBlank()) {
                    shutDown(error = "허용할 앱을 먼저 하나 골라 주세요.")
                    return START_NOT_STICKY
                }
                settings.allowedPackage = pkg
                intent.getStringExtra(EXTRA_LABEL)?.let { settings.allowedLabel = it }
                settings.pauseOnWifi = intent.getBooleanExtra(EXTRA_WIFI_PAUSE, settings.pauseOnWifi)
                settings.firewallDesired = true
                settings.firewallError = null
                startForegroundCompat()
                applyPolicy()
            }

            else -> {
                // 시스템이 서비스를 다시 띄운 경우(intent 없음)
                if (!settings.firewallDesired || settings.allowedPackage.isNullOrBlank()) {
                    shutDown(error = null)
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                applyPolicy()
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        shutDown(error = "다른 VPN 앱이 켜져 방화벽이 꺼졌어요.")
        super.onRevoke()
    }

    override fun onDestroy() {
        draining = false
        runCatching { tun?.close() }
        tun = null
        establishedFor = null
        unregisterNetworkCallbacks()
        if (::settings.isInitialized) {
            settings.serviceRunning = false
            settings.pausedByWifi = false
        }
        super.onDestroy()
    }

    // ---------------------------------------------------------------- 상태 반영

    private fun schedulePolicy() {
        handler.post { applyPolicy() }
    }

    /** 지금 네트워크 상황에 맞춰 터널을 세우거나 내린다. 메인 스레드에서만 부른다. */
    private fun applyPolicy() {
        val allowed = settings.allowedPackage
        if (allowed.isNullOrBlank() || !settings.firewallDesired) {
            shutDown(error = null)
            return
        }
        val onWifi = isOnWifi()
        settings.pausedByWifi = settings.pauseOnWifi && onWifi
        if (FirewallPolicy.shouldTunnel(onWifi, settings.pauseOnWifi)) {
            ensureTunnel(allowed)
        } else {
            closeTunnel()
        }
        if (!settings.firewallDesired) return // ensureTunnel 이 실패해 꺼진 경우
        updateNotification(allowed)
    }

    private fun ensureTunnel(allowed: String) {
        if (tun != null && establishedFor == allowed) return
        closeTunnel()
        val fd = runCatching { buildTunnel(allowed) }.getOrNull()
        if (fd == null) {
            shutDown(error = "VPN을 시작하지 못했어요. VPN 권한을 다시 허용한 뒤 켜 주세요.")
            return
        }
        tun = fd
        establishedFor = allowed
        startDrain(fd)
        settings.firewallError = null
    }

    private fun buildTunnel(allowed: String): ParcelFileDescriptor? {
        val builder = Builder()
        builder.setSession(getString(R.string.app_name) + " 방화벽")
        builder.addAddress("10.88.0.2", 32)
        builder.addRoute("0.0.0.0", 0)
        builder.setMtu(1500)
        // IPv6 는 기기·통신사에 따라 실패할 수 있어 따로 감싼다.
        runCatching {
            builder.addAddress("fd00:1:fd00:1:fd00:1:fd00:2", 128)
            builder.addRoute("::", 0)
        }
        // 허용 앱과 우리 앱은 터널을 지나지 않는다.
        val bypass = listOf(allowed, packageName).distinct()
        for (pkg in bypass) {
            try {
                builder.addDisallowedApplication(pkg)
            } catch (_: PackageManager.NameNotFoundException) {
                // 지워진 앱이면 무시
            }
        }
        return builder.establish()
    }

    private fun closeTunnel() {
        draining = false
        runCatching { tun?.close() }
        tun = null
        establishedFor = null
        drainThread?.let { runCatching { it.join(200) } }
        drainThread = null
    }

    /** 터널로 들어온 패킷을 읽어서 그냥 버린다. 아무 데도 보내지 않는다. */
    private fun startDrain(fd: ParcelFileDescriptor) {
        draining = true
        val fileDescriptor = fd.fileDescriptor
        drainThread = thread(name = "tun-drain", isDaemon = true) {
            val pollFds = arrayOf(
                StructPollfd().apply {
                    this.fd = fileDescriptor
                    events = OsConstants.POLLIN.toShort()
                },
            )
            val buffer = ByteArray(64 * 1024)
            while (draining) {
                pollFds[0].revents = 0
                val ready = try {
                    Os.poll(pollFds, 500)
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EINTR) 0 else break
                }
                if (ready <= 0) continue
                if (pollFds[0].revents.toInt() == 0) continue
                val read = try {
                    Os.read(fileDescriptor, buffer, 0, buffer.size)
                } catch (_: ErrnoException) {
                    -1
                }
                if (read < 0) break
            }
        }
    }

    private fun shutDown(error: String?) {
        if (::settings.isInitialized) {
            settings.firewallDesired = false
            settings.serviceRunning = false
            settings.pausedByWifi = false
            if (error != null) settings.firewallError = error
        }
        closeTunnel()
        stopForegroundCompat()
        stopSelf()
    }

    // ---------------------------------------------------------------- 네트워크 감지

    private fun registerNetworkCallbacks() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val wifiRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(wifiRequest, wifiCallback) }
        runCatching { cm.registerDefaultNetworkCallback(defaultCallback) }
        registered = true
    }

    private fun unregisterNetworkCallbacks() {
        if (!registered) return
        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            runCatching { cm.unregisterNetworkCallback(wifiCallback) }
            runCatching { cm.unregisterNetworkCallback(defaultCallback) }
        }
        registered = false
    }

    /** VPN 이 아닌 실제 연결 중에 Wi-Fi 가 있는가. */
    private fun isOnWifi(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@any false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    // ---------------------------------------------------------------- 알림

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "방화벽 상태",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "데이터 방화벽이 켜져 있는 동안 표시됩니다."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun startForegroundCompat() {
        val allowed = settings.allowedPackage ?: return
        val text = statusText(allowed)
        runCatching { startForeground(NOTIFICATION_ID, buildNotification(text)) }
        lastNotificationText = text
        settings.serviceRunning = true
        settings.servicePid = Process.myPid()
    }

    private fun updateNotification(allowed: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val text = statusText(allowed)
        if (text == lastNotificationText) return
        lastNotificationText = text
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    private fun statusText(allowed: String): String {
        val label = settings.allowedLabel ?: allowed
        val status = FirewallPolicy.status(
            running = true,
            pausedByWifi = settings.pausedByWifi,
            tunActive = tun != null,
        )
        return when (status) {
            FirewallStatus.BLOCKING -> "$label 만 데이터 사용 중 · 나머지 앱 차단"
            FirewallStatus.PAUSED_WIFI -> "Wi-Fi 연결이라 잠시 멈춤 · $label"
            else -> "연결 준비 중 · $label"
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "차단 중지", stopPending)
            .build()
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        const val ACTION_START = "com.hsh.phoneinternet.action.START"
        const val ACTION_STOP = "com.hsh.phoneinternet.action.STOP"
        const val EXTRA_PACKAGE = "extra_package"
        const val EXTRA_LABEL = "extra_label"
        const val EXTRA_WIFI_PAUSE = "extra_wifi_pause"

        private const val CHANNEL_ID = "firewall"
        private const val NOTIFICATION_ID = 1001

        fun startIntent(context: Context, packageName: String, label: String?, pauseOnWifi: Boolean): Intent =
            Intent(context, SingleAppVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PACKAGE, packageName)
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_WIFI_PAUSE, pauseOnWifi)
            }

        fun stopIntent(context: Context): Intent =
            Intent(context, SingleAppVpnService::class.java).apply { action = ACTION_STOP }

        fun start(context: Context, packageName: String, label: String?, pauseOnWifi: Boolean) {
            ContextCompat.startForegroundService(context, startIntent(context, packageName, label, pauseOnWifi))
        }

        fun stop(context: Context) {
            runCatching { context.startService(stopIntent(context)) }
        }
    }
}
