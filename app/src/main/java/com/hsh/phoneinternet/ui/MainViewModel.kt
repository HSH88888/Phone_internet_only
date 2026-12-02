package com.hsh.phoneinternet.ui

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Process
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hsh.phoneinternet.core.AppEntry
import com.hsh.phoneinternet.core.AppFilter
import com.hsh.phoneinternet.core.CapMath
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.FirewallPolicy
import com.hsh.phoneinternet.core.FirewallStatus
import com.hsh.phoneinternet.core.TrafficCounters
import com.hsh.phoneinternet.data.InstalledAppsRepository
import com.hsh.phoneinternet.data.SettingsStore
import com.hsh.phoneinternet.data.UsageStatsRepository
import com.hsh.phoneinternet.vpn.SingleAppVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 화면에 그대로 보여 줄 사용량 묶음. */
data class UsageUi(
    val deviceToday: Long? = null,
    val deviceMonth: Long? = null,
    val appToday: Long? = null,
    val appMonth: Long? = null,
    val sessionDevice: TrafficCounters = TrafficCounters.ZERO,
    val sessionApp: Long? = null,
    val usageAccess: Boolean = false,
)

data class UiState(
    val apps: List<AppEntry> = emptyList(),
    val filteredApps: List<AppEntry> = emptyList(),
    val query: String = "",
    val loadingApps: Boolean = true,
    val selectedPackage: String? = null,
    val selectedLabel: String? = null,
    val status: FirewallStatus = FirewallStatus.OFF,
    val running: Boolean = false,
    val tunActive: Boolean = false,
    val pauseOnWifi: Boolean = true,
    val vpnPermissionReady: Boolean = false,
    val notificationsAllowed: Boolean = true,
    val usage: UsageUi = UsageUi(),
    val capMb: Long = 0L,
    val capText: String = "",
    val capUnit: CapUnit = CapUnit.GB,
    val message: String? = null,
    val showPicker: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore(app)
    private val usageRepo = UsageStatsRepository(app)
    private val appsRepo = InstalledAppsRepository(app)
    private val iconCache = HashMap<String, ImageBitmap?>()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private var deviceBaseline: TrafficCounters = TrafficCounters.ZERO
    private var appBaseline: Long? = null
    private var ticker: Job? = null
    private var refreshing = false

    init {
        _state.value = _state.value.copy(
            selectedPackage = settings.allowedPackage,
            selectedLabel = settings.allowedLabel,
            pauseOnWifi = settings.pauseOnWifi,
            capMb = settings.capMb,
            capText = settings.capText,
            capUnit = CapUnit.of(settings.capUnit),
        )
        viewModelScope.launch {
            val base = withContext(Dispatchers.IO) { usageRepo.trafficCounters(null) }
            deviceBaseline = base.first
            val pkg = _state.value.selectedPackage
            if (pkg != null) {
                appBaseline = withContext(Dispatchers.IO) {
                    val uid = usageRepo.packageUid(pkg)
                    if (uid == null) null else usageRepo.trafficCounters(uid).second
                }
            }
            refreshNow()
        }
        loadApps()
        ticker = viewModelScope.launch {
            while (isActive) {
                delay(3_000)
                refreshNow()
            }
        }
    }

    // ---------------------------------------------------------------- 목록

    private fun loadApps() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { appsRepo.load() }.getOrDefault(emptyList()) }
            _state.value = _state.value.copy(
                apps = loaded,
                filteredApps = AppFilter.filter(loaded, _state.value.query),
                loadingApps = false,
            )
        }
    }

    fun iconFor(packageName: String): ImageBitmap? {
        if (iconCache.containsKey(packageName)) return iconCache[packageName]
        val icon = runCatching { appsRepo.icon(packageName) }.getOrNull()
        iconCache[packageName] = icon
        return icon
    }

    fun onQueryChange(query: String) {
        _state.value = _state.value.copy(query = query, filteredApps = AppFilter.filter(_state.value.apps, query))
    }

    fun openPicker() {
        _state.value = _state.value.copy(showPicker = true, query = "", filteredApps = _state.value.apps)
    }

    fun closePicker() {
        _state.value = _state.value.copy(showPicker = false, query = "")
    }

    fun selectApp(entry: AppEntry) {
        settings.allowedPackage = entry.packageName
        settings.allowedLabel = entry.label
        appBaseline = null
        _state.value = _state.value.copy(
            selectedPackage = entry.packageName,
            selectedLabel = entry.label,
            showPicker = false,
            query = "",
            filteredApps = _state.value.apps,
        )
        viewModelScope.launch {
            appBaseline = withContext(Dispatchers.IO) {
                val uid = usageRepo.packageUid(entry.packageName)
                if (uid == null) null else usageRepo.trafficCounters(uid).second
            }
            // 방화벽이 켜져 있으면 새 앱 기준으로 다시 세운다.
            if (_state.value.running) {
                SingleAppVpnService.start(getApplication(), entry.packageName, entry.label, _state.value.pauseOnWifi)
            }
            refreshNow()
        }
    }

    // ---------------------------------------------------------------- 방화벽

    fun hasVpnPermission(): Boolean = VpnService.prepare(getApplication()) == null

    fun enable() {
        val current = _state.value
        val pkg = current.selectedPackage
        if (pkg.isNullOrBlank()) {
            _state.value = current.copy(message = "허용할 앱을 먼저 하나 골라 주세요.")
            return
        }
        if (!hasVpnPermission()) {
            _state.value = current.copy(message = "VPN 사용을 허용해 주세요.", vpnPermissionReady = false)
            return
        }
        settings.firewallDesired = true
        settings.allowedPackage = pkg
        settings.firewallError = null
        SingleAppVpnService.start(getApplication(), pkg, current.selectedLabel, current.pauseOnWifi)
        _state.value = current.copy(status = FirewallStatus.CONNECTING, running = true, message = null)
        viewModelScope.launch {
            delay(600)
            refreshNow()
        }
    }

    fun disable() {
        settings.firewallDesired = false
        SingleAppVpnService.stop(getApplication())
        _state.value = _state.value.copy(status = FirewallStatus.OFF, running = false, tunActive = false)
        viewModelScope.launch {
            delay(400)
            refreshNow()
        }
    }

    fun onVpnPermissionResult(granted: Boolean) {
        if (granted) {
            enable()
        } else {
            _state.value = _state.value.copy(
                message = "VPN 권한을 허용해야 방화벽을 켤 수 있어요.",
                vpnPermissionReady = false,
            )
        }
    }

    fun setPauseOnWifi(enabled: Boolean) {
        settings.pauseOnWifi = enabled
        _state.value = _state.value.copy(pauseOnWifi = enabled)
        val pkg = _state.value.selectedPackage
        if (_state.value.running && pkg != null) {
            // 서비스가 새 설정으로 다시 판단하게 한다.
            SingleAppVpnService.start(getApplication(), pkg, _state.value.selectedLabel, enabled)
        }
    }

    // ---------------------------------------------------------------- 한도

    fun onCapTextChange(text: String) {
        val unit = _state.value.capUnit
        val mb = CapMath.toMb(text, unit)
        _state.value = _state.value.copy(capText = text, capMb = mb ?: _state.value.capMb)
        if (mb != null) {
            settings.capMb = mb
            settings.capText = text
        }
    }

    fun onCapUnitChange(unit: CapUnit) {
        val mb = _state.value.capMb
        val text = if (mb > 0L) {
            if (unit == CapUnit.GB) com.hsh.phoneinternet.core.Bytes.number(mb * 1024L * 1024L, 3)
            else com.hsh.phoneinternet.core.Bytes.number(mb * 1024L * 1024L, 2)
        } else {
            ""
        }
        settings.capUnit = unit.name
        settings.capText = text
        val nextMb = CapMath.toMb(text, unit) ?: 0L
        settings.capMb = nextMb
        _state.value = _state.value.copy(capUnit = unit, capText = text, capMb = nextMb)
    }

    // ---------------------------------------------------------------- 갱신

    fun refreshNow() {
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            try {
                val current = _state.value
                val snapshot = withContext(Dispatchers.IO) {
                    // 서비스가 죽었는데 흔적만 남은 경우를 정리한다.
                    val stale = settings.serviceRunning && settings.servicePid != Process.myPid()
                    if (stale) {
                        settings.serviceRunning = false
                        settings.pausedByWifi = false
                        if (!vpnNetworkActive()) settings.firewallDesired = false
                    }
                    val running = settings.firewallDesired && settings.serviceRunning && !stale
                    val pausedByWifi = running && settings.pausedByWifi
                    val tunActive = vpnNetworkActive()
                    val report = usageRepo.snapshot(current.selectedPackage, deviceBaseline, appBaseline)
                    Snapshot(
                        running = running,
                        pausedByWifi = pausedByWifi,
                        tunActive = tunActive,
                        report = report,
                        vpnReady = hasVpnPermission(),
                        notifications = notificationsAllowed(),
                        error = settings.firewallError,
                    )
                }
                val status = FirewallPolicy.status(snapshot.running, snapshot.pausedByWifi, snapshot.tunActive)
                _state.value = _state.value.copy(
                    running = snapshot.running,
                    tunActive = snapshot.tunActive,
                    status = status,
                    vpnPermissionReady = snapshot.vpnReady,
                    notificationsAllowed = snapshot.notifications,
                    usage = UsageUi(
                        deviceToday = snapshot.report.deviceTodayBytes,
                        deviceMonth = snapshot.report.deviceMonthBytes,
                        appToday = snapshot.report.appTodayBytes,
                        appMonth = snapshot.report.appMonthBytes,
                        sessionDevice = snapshot.report.sessionDevice,
                        sessionApp = snapshot.report.sessionApp,
                        usageAccess = snapshot.report.usageAccess,
                    ),
                    selectedPackage = _state.value.selectedPackage ?: settings.allowedPackage,
                    selectedLabel = _state.value.selectedLabel ?: settings.allowedLabel,
                    message = snapshot.error ?: _state.value.message,
                )
            } finally {
                refreshing = false
            }
        }
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null)
        settings.firewallError = null
    }

    private data class Snapshot(
        val running: Boolean,
        val pausedByWifi: Boolean,
        val tunActive: Boolean,
        val report: UsageStatsRepository.Report,
        val vpnReady: Boolean,
        val notifications: Boolean,
        val error: String?,
    )

    private fun vpnNetworkActive(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { network ->
            cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }

    private fun notificationsAllowed(): Boolean =
        NotificationManagerCompat.from(getApplication()).areNotificationsEnabled()
}
