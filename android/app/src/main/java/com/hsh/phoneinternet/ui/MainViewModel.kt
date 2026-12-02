package com.hsh.phoneinternet.ui

import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hsh.phoneinternet.core.CapLevel
import com.hsh.phoneinternet.core.CapPeriod
import com.hsh.phoneinternet.core.CapStatus
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.DataCap
import com.hsh.phoneinternet.core.NativeCore
import com.hsh.phoneinternet.core.PacketFlow
import com.hsh.phoneinternet.core.UsageSnapshot
import com.hsh.phoneinternet.core.parseCapInput
import com.hsh.phoneinternet.data.AppEntry
import com.hsh.phoneinternet.data.InstalledAppsRepository
import com.hsh.phoneinternet.data.SettingsStore
import com.hsh.phoneinternet.data.UsageRepository
import com.hsh.phoneinternet.vpn.AllowlistVpnService
import com.hsh.phoneinternet.vpn.VpnState
import com.hsh.phoneinternet.vpn.VpnStatus
import java.net.InetSocketAddress
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val loadingApps: Boolean = true,
    val apps: List<AppEntry> = emptyList(),
    val selected: Set<String> = emptySet(),
    val search: String = "",
    val showSystem: Boolean = false,
    val enabled: Boolean = false,
    val pauseOnWifi: Boolean = true,
    /** 인터넷 유지용 최소 시스템 서비스 자동 허용(기본 켜짐). */
    val autoAllowSystemNetwork: Boolean = SettingsStore.DEFAULT_AUTO_ALLOW_SYSTEM_NETWORK,
    val capPeriod: CapPeriod = CapPeriod.MONTHLY,
    val capUnit: CapUnit = CapUnit.GB,
    val capAmountText: String = "5",
    val cap: DataCap? = DataCap.DEFAULT,
    val status: CapStatus? = null,
    val usage: UsageSnapshot = UsageSnapshot(),
    val usageSource: String = "",
    val hasUsageAccess: Boolean = true,
    val vpn: VpnStatus = VpnStatus(),
    val flows: List<Pair<PacketFlow, String?>> = emptyList(),
    val stats: Map<String, String> = emptyMap(),
    val message: String? = null,
    val nativeVersion: String = "?",
    val nativeAvailable: Boolean = true,
    val tab: Int = 0,
    val labels: Map<String, String> = emptyMap(),
) {
    val filteredApps: List<AppEntry>
        get() = apps.filter { entry ->
            search.isBlank() ||
                entry.label.contains(search, ignoreCase = true) ||
                entry.packageName.contains(search, ignoreCase = true)
        }

    val level: CapLevel get() = status?.level ?: CapLevel.UNSET
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val store = SettingsStore(application)
    private val appsRepository = InstalledAppsRepository(application)
    private val usageRepository = UsageRepository(application)

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val _prepareVpn = MutableSharedFlow<Intent>(extraBufferCapacity = 1)
    val prepareVpn: SharedFlow<Intent> = _prepareVpn

    init {
        val settings = store.read()
        NativeCore.setPauseOnWifi(settings.pauseOnWifi)
        NativeCore.setEnabled(settings.enabled)
        NativeCore.syncAllowlist(settings.allowlist)
        NativeCore.setCap(settings.cap)

        _ui.value = _ui.value.copy(
            enabled = settings.enabled,
            pauseOnWifi = settings.pauseOnWifi,
            autoAllowSystemNetwork = settings.autoAllowSystemNetwork,
            selected = settings.allowlist,
            cap = settings.cap,
            capPeriod = settings.cap?.period ?: CapPeriod.MONTHLY,
            capUnit = settings.cap?.unit ?: CapUnit.GB,
            capAmountText = settings.cap?.let { trimNumber(it.amount) } ?: "5",
            nativeVersion = NativeCore.version,
            nativeAvailable = NativeCore.available,
        )

        loadApps()
        observeVpnState()
        refreshUsage()
        refreshDiagnostics()
        startTicker()
    }

    private fun startTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(5_000)
                refreshUsage()
                refreshDiagnostics()
            }
        }
    }

    private fun observeVpnState() {
        viewModelScope.launch {
            VpnState.status.collect { status ->
                _ui.value = _ui.value.copy(vpn = status)
            }
        }
    }

    // ------------------------------------------------------------------
    // 앱 목록
    // ------------------------------------------------------------------

    fun loadApps() {
        viewModelScope.launch {
            val showSystem = _ui.value.showSystem
            val entries = withContext(Dispatchers.IO) { appsRepository.load(showSystem) }
            val labels = entries.associate { it.packageName to it.label }
            // 저장된 허용 목록에만 있는 앱(시스템 앱 등)도 이름을 보여 준다.
            val missing = _ui.value.selected - labels.keys
            val extra = missing.associateWith { pkg ->
                withContext(Dispatchers.IO) { appsRepository.labelOf(pkg) }
            }
            _ui.value = _ui.value.copy(
                apps = entries,
                labels = labels + extra,
                loadingApps = false,
            )
        }
    }

    fun onSearchChange(text: String) {
        _ui.value = _ui.value.copy(search = text)
    }

    fun onShowSystemChange(show: Boolean) {
        _ui.value = _ui.value.copy(showSystem = show)
        loadApps()
    }

    fun onTabChange(index: Int) {
        _ui.value = _ui.value.copy(tab = index)
        if (index == 2) refreshDiagnostics()
    }

    /**
     * 앱 허용/해제. 방화벽이 켜져 있으면 즉시 서비스에 반영해 터널을 다시 만든다.
     * (허용 목록을 바꿨는데 예전 목록으로 차단이 계속되는 것이 v1.0의 문제였다.)
     */
    fun toggleApp(packageName: String) {
        val selected = store.togglePackage(packageName)
        NativeCore.syncAllowlist(store.allowlist)
        _ui.value = _ui.value.copy(selected = store.allowlist)

        if (store.enabled) {
            if (store.allowlist.isEmpty()) {
                // 허용 앱이 0개면 모두 막히므로 차단을 멈춘다.
                AllowlistVpnService.stop(getApplication())
                store.enabled = false
                NativeCore.setEnabled(false)
                _ui.value = _ui.value.copy(
                    enabled = false,
                    message = "허용한 앱이 없어 차단을 멈췄어요.",
                )
            } else {
                AllowlistVpnService.refresh(getApplication())
            }
        }
        refreshUsage()
    }

    // ------------------------------------------------------------------
    // 방화벽 켜기/끄기
    // ------------------------------------------------------------------

    fun requestEnabled(enabled: Boolean) {
        if (!enabled) {
            store.enabled = false
            NativeCore.setEnabled(false)
            AllowlistVpnService.stop(getApplication())
            _ui.value = _ui.value.copy(enabled = false)
            return
        }
        if (store.allowlist.isEmpty()) {
            _ui.value = _ui.value.copy(message = "먼저 데이터를 쓰게 할 앱을 선택해 주세요.")
            return
        }
        val prepare = VpnService.prepare(getApplication())
        if (prepare != null) {
            _prepareVpn.tryEmit(prepare)
        } else {
            onVpnPrepared(true)
        }
    }

    fun onVpnPrepared(granted: Boolean) {
        if (!granted) {
            _ui.value = _ui.value.copy(message = "VPN 연결 권한을 허용해야 차단할 수 있어요.")
            return
        }
        store.enabled = true
        NativeCore.setEnabled(true)
        NativeCore.syncAllowlist(store.allowlist)
        AllowlistVpnService.start(getApplication())
        _ui.value = _ui.value.copy(enabled = true, message = null)
    }

    fun setPauseOnWifi(pause: Boolean) {
        store.pauseOnWifi = pause
        NativeCore.setPauseOnWifi(pause)
        _ui.value = _ui.value.copy(pauseOnWifi = pause)
        if (store.enabled) AllowlistVpnService.refresh(getApplication())
    }

    /**
     * 인터넷 유지용 최소 시스템 서비스 자동 허용 켜기/끄기.
     *
     * 켜 두면 Google Play 서비스·NetworkStack 처럼 허용한 앱이 인터넷을 쓰는 데
     * 필요한 시스템 연결 서비스가 VPN에서 함께 빠진다. 끄면 모두 다시 막힌다.
     * 방화벽이 켜져 있으면 즉시 서비스에 알려 터널을 다시 만든다.
     */
    fun setAutoAllowSystemNetwork(allow: Boolean) {
        store.autoAllowSystemNetwork = allow
        _ui.value = _ui.value.copy(
            autoAllowSystemNetwork = allow,
            message = if (allow) {
                "인터넷 유지용 시스템 서비스를 함께 허용했어요."
            } else {
                "시스템 서비스 자동 허용을 껐어요. 허용한 앱이 인터넷을 못 쓸 수 있어요."
            },
        )
        if (store.enabled) AllowlistVpnService.refresh(getApplication())
    }

    // ------------------------------------------------------------------
    // 한도 설정 (한 달 / 하루, MB / GB)
    // ------------------------------------------------------------------

    fun setCapPeriod(period: CapPeriod) {
        val cap = parseCapInput(period, _ui.value.capAmountText, _ui.value.capUnit) ?: return
        applyCap(cap.copy(period = period))
    }

    fun setCapUnit(unit: CapUnit) {
        val current = _ui.value
        if (unit == current.capUnit) return
        val amount = current.cap?.amountIn(unit)
        val text = amount?.let { trimNumber(it) } ?: current.capAmountText
        val cap = parseCapInput(current.capPeriod, text, unit)
        _ui.value = _ui.value.copy(capUnit = unit, capAmountText = text)
        if (cap != null) applyCap(cap)
    }

    fun onCapAmountChange(text: String) {
        _ui.value = _ui.value.copy(capAmountText = text)
    }

    fun applyCapAmount() {
        val state = _ui.value
        val cap = parseCapInput(state.capPeriod, state.capAmountText, state.capUnit)
        if (cap == null) {
            _ui.value = state.copy(message = "한도 값을 확인해 주세요. (예: 500, 1.5)")
            return
        }
        applyCap(cap)
    }

    fun applyPreset(amount: Double) {
        val state = _ui.value
        val cap = DataCap.create(state.capPeriod, amount, state.capUnit) ?: return
        _ui.value = state.copy(capAmountText = trimNumber(amount))
        applyCap(cap)
    }

    fun clearCap() {
        store.cap = null
        NativeCore.setCap(null)
        _ui.value = _ui.value.copy(cap = null, message = "한도를 없앴어요.")
        refreshUsage()
    }

    private fun applyCap(cap: DataCap) {
        store.cap = cap
        NativeCore.setCap(cap)
        _ui.value = _ui.value.copy(
            cap = cap,
            capPeriod = cap.period,
            capUnit = cap.unit,
            capAmountText = trimNumber(cap.amount),
            message = "${cap.label} 한도를 저장했어요.",
        )
        refreshUsage()
    }

    // ------------------------------------------------------------------
    // 사용량 · 진단
    // ------------------------------------------------------------------

    fun refreshUsage() {
        viewModelScope.launch {
            val state = _ui.value
            val result = withContext(Dispatchers.IO) { usageRepository.snapshot(state.selected) }
            val today = LocalDate.now()
            val status = NativeCore.evaluate(
                state.cap,
                result.snapshot,
                today.year,
                today.monthValue,
                today.dayOfMonth,
            )
            _ui.value = _ui.value.copy(
                usage = result.snapshot,
                status = status,
                usageSource = result.source,
                hasUsageAccess = result.hasStatsPermission,
            )
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            val flows = NativeCore.recentFlows().take(12)
            val owners = withContext(Dispatchers.IO) { flows.map { flowOwner(it) } }
            val stats = NativeCore.stats()
            _ui.value = _ui.value.copy(
                flows = flows.zip(owners),
                stats = stats,
            )
        }
    }

    fun clearDiagnostics() {
        NativeCore.resetStats()
        _ui.value = _ui.value.copy(stats = emptyMap(), flows = emptyList())
    }

    fun consumeMessage() {
        _ui.value = _ui.value.copy(message = null)
    }

    /** 차단된 흐름의 주인(UID → 패키지 이름). API 29+. */
    private fun flowOwner(flow: PacketFlow): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        if (!flow.isTcpOrUdp) return null
        return runCatching {
            val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
                ?: return null
            val local = InetSocketAddress(flow.source, flow.sourcePort)
            val remote = InetSocketAddress(flow.destination, flow.destinationPort)
            val uid = cm.getConnectionOwnerUid(flow.protocolNumber, local, remote)
            if (uid <= 0) return null
            val pm = getApplication<Application>().packageManager
            pm.getNameForUid(uid)
        }.getOrNull()
    }

    private fun trimNumber(value: Double): String =
        if (value == Math.floor(value)) "${value.toLong()}" else String.format("%.2f", value).trimEnd('0').trimEnd('.')
}
