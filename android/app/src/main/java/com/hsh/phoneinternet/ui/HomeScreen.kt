package com.hsh.phoneinternet.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hsh.phoneinternet.core.BlockedStats
import com.hsh.phoneinternet.core.CapLevel
import com.hsh.phoneinternet.core.CapPeriod
import com.hsh.phoneinternet.core.CapPresets
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.EssentialSystemServices
import com.hsh.phoneinternet.core.formatAmount
import com.hsh.phoneinternet.core.formatBytes
import com.hsh.phoneinternet.data.AppEntry
import java.time.LocalDate

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onPrepareVpn: (android.content.Intent) -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenMobileDataSettings: () -> Unit,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.prepareVpn.collect { intent -> onPrepareVpn(intent) }
    }
    LaunchedEffect(ui.message) {
        ui.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            // 모바일 데이터가 꺼져 있으면 "차단이 안 된다"는 오해가 생긴다. 먼저 알려 준다.
            if (ui.mobileDataEnabled == false) {
                MobileDataBanner(onOpenSettings = onOpenMobileDataSettings)
                Spacer(Modifier.height(8.dp))
            }
            StatusCard(
                ui = ui,
                onToggleEnabled = viewModel::requestEnabled,
                onTogglePauseOnWifi = viewModel::setPauseOnWifi,
                onToggleAutoAllowSystem = viewModel::setAutoAllowSystemNetwork,
            )
            Spacer(Modifier.height(8.dp))
            TabRow(selected = ui.tab, onSelect = viewModel::onTabChange)
            Spacer(Modifier.height(6.dp))
            when (ui.tab) {
                0 -> AppsTab(
                    ui = ui,
                    onSearch = viewModel::onSearchChange,
                    onShowSystem = viewModel::onShowSystemChange,
                    onToggle = viewModel::toggleApp,
                    onRefresh = viewModel::refreshApps,
                )
                1 -> CapTab(
                    ui = ui,
                    onPeriod = viewModel::setCapPeriod,
                    onUnit = viewModel::setCapUnit,
                    onAmountChange = viewModel::onCapAmountChange,
                    onApplyAmount = viewModel::applyCapAmount,
                    onPreset = viewModel::applyPreset,
                    onClearCap = viewModel::clearCap,
                    onOpenUsageAccess = onOpenUsageAccess,
                )
                else -> DiagnosticsTab(
                    ui = ui,
                    onRefresh = viewModel::refreshDiagnostics,
                    onClear = viewModel::clearDiagnostics,
                )
            }
        }
    }
}

@Composable
private fun TabRow(selected: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf("허용 앱", "데이터 한도", "진단")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tabs.forEachIndexed { index, label ->
            val isSelected = selected == index
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(index) },
            ) {
                // 탭 높이를 10dp → 7dp로 줄여 앱 목록에 세로 공간을 넘긴다(v2.0.5).
                Text(
                    text = label,
                    modifier = Modifier.padding(vertical = 7.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontSize = 13.sp,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun MobileDataBanner(onOpenSettings: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                "모바일 데이터가 꺼져 있어요",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                "이 상태에서는 허용한 앱도 인터넷을 쓸 수 없어서, 차단이 안 되는 것처럼 보일 수 있어요.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onOpenSettings,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 14.dp,
                    vertical = 6.dp,
                ),
            ) {
                Text("모바일 데이터 설정 열기", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun StatusCard(
    ui: UiState,
    onToggleEnabled: (Boolean) -> Unit,
    onTogglePauseOnWifi: (Boolean) -> Unit,
    onToggleAutoAllowSystem: (Boolean) -> Unit,
) {
    val status = ui.vpn
    val active = status.running && status.decision?.state == "active"
    // 스위치는 켜져 있는데 VPN이 실제로 돌고 있지 않은 상태(권한 획득 실패·서비스 종료·중단).
    // 와이파이 일시정지처럼 설정대로 멈춘 경우(tunnel_needed=false)는 정상이라 제외한다.
    val enabledButStopped = ui.enabled && !status.running && status.decision?.tunnelNeeded != false
    val accent = when {
        active -> MaterialTheme.colorScheme.primary
        enabledButStopped -> MaterialTheme.colorScheme.error
        status.error != null -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // 초록(강조) 점은 실제로 터널/차단이 돌고 있을 때만 켜진다. 그 외에는 회색/빨강.
    val title = when {
        enabledButStopped && status.stateLabel == "꺼짐" -> "중지됨"
        else -> status.stateLabel
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // v2.0.5: 상단 카드를 한 화면에 앱이 많이 보이도록 컴팩트하게 재배치했다.
        //  - 상태 줄(점·제목·스위치)은 그대로, 설명 문구는 한 줄 요약으로
        //  - 두 설정은 한 줄짜리 행으로, 긴 설명은 "?"를 누를 때만 펼진다.
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)) {
            Row(
                modifier = Modifier.heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = accent,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Switch(checked = ui.enabled, onCheckedChange = onToggleEnabled)
            }
            val blocked = if (ui.stats.isNotEmpty()) BlockedStats.fromKeyValues(ui.stats) else null
            Text(
                text = "허용 앱 ${ui.selected.size}개 · 나머지 차단" +
                    (blocked?.let { " · 막은 패킷 ${it.packets}개 · ${it.human}" } ?: ""),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 17.dp, end = 8.dp, bottom = 2.dp),
            )
            if (enabledButStopped) {
                Text(
                    "스위치는 켜져 있지만 VPN이 동작하지 않아 지금은 차단되지 않아요.",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 17.dp, end = 8.dp, bottom = 2.dp),
                )
            }
            if (!ui.nativeAvailable) {
                Text(
                    "차단 엔진(.so)을 불러오지 못했어요. 앱을 다시 설치해 주세요.",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 17.dp, end = 8.dp, bottom = 2.dp),
                )
            }
            status.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 17.dp, end = 8.dp, bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            CompactToggle(
                title = "와이파이에서 멈추기",
                detail = "와이파이에 연결되면 차단을 잠시 꺼요. (모바일 데이터로 바뀌면 다시 켜져요)",
                checked = ui.pauseOnWifi,
                onCheckedChange = onTogglePauseOnWifi,
            )
            CompactToggle(
                title = "시스템 서비스 자동 허용",
                detail = "Google Play 서비스·NetworkStack 같은 기본 연결 서비스가 같이 통과해야 " +
                    "고른 앱도 인터넷이 돼요. 설치된 것만 자동으로 넣어요.",
                checked = ui.autoAllowSystemNetwork,
                onCheckedChange = onToggleAutoAllowSystem,
            )
        }
    }
}

/**
 * 제목 한 줄 + 스위치. 긴 설명은 오른쪽 "?"를 누를 때만 아래에 펼친다(v2.0.5).
 * 설명을 늘 보여 주면 상단 카드가 화면 절반을 먹어 앱 목록이 가려졌다.
 */
@Composable
private fun CompactToggle(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    var detailOpen by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier.heightIn(min = 34.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 13.sp, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { detailOpen = !detailOpen },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "?",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        if (detailOpen) {
            Text(
                text = detail,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 46.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun AppsTab(
    ui: UiState,
    onSearch: (String) -> Unit,
    onShowSystem: (Boolean) -> Unit,
    onToggle: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        // v2.0.5: 검색창을 56dp 기본 높이의 OutlinedTextField에서 38dp 컴팩트 필드로 바꿔
        // 허용 앱 목록이 화면 아래까지 넓게 보이게 했다.
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompactSearchField(
                value = ui.search,
                onValueChange = onSearch,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            // 앱을 새로 설치했는데 목록에 안 보일 때 바로 다시 읽는 버튼(v2.0.4).
            OutlinedButton(
                onClick = onRefresh,
                enabled = !ui.refreshingApps,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(38.dp),
            ) {
                Text(
                    text = if (ui.refreshingApps) "불러오는 중" else "새로고침",
                    fontSize = 12.sp,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onShowSystem(!ui.showSystem) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = ui.showSystem,
                onCheckedChange = onShowSystem,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("시스템 앱까지 보기", fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "앱 ${ui.apps.size}개 · 허용 ${ui.selected.size}개",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (ui.loadingApps) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(ui.filteredApps, key = { it.packageName }) { entry ->
                AppRow(
                    entry = entry,
                    checked = ui.selected.contains(entry.packageName),
                    onToggle = { onToggle(entry.packageName) },
                )
            }
        }
    }
}

/** 높이가 38dp인 검색창. 글자를 넣기 전엔 "앱 검색"을 연하게 보여 준다. */
@Composable
private fun CompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.height(38.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text(
                            "앱 검색",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    innerTextField()
                },
            )
        }
    }
}

@Composable
private fun AppRow(entry: AppEntry, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(initialColor(entry.packageName)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                entry.label.take(1),
                color = Color(0xFF0B1220),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            Text(
                entry.packageName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = { onToggle() },
            modifier = Modifier.size(22.dp),
        )
    }
}

private fun initialColor(packageName: String): Color {
    val palette = listOf(
        Color(0xFF3DDC84), Color(0xFF8AB4F8), Color(0xFFFFD166),
        Color(0xFFF4978E), Color(0xFFB39DDB), Color(0xFF80CBC4),
    )
    return palette[Math.floorMod(packageName.hashCode(), palette.size)]
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CapTab(
    ui: UiState,
    onPeriod: (CapPeriod) -> Unit,
    onUnit: (CapUnit) -> Unit,
    onAmountChange: (String) -> Unit,
    onApplyAmount: () -> Unit,
    onPreset: (Double) -> Unit,
    onClearCap: () -> Unit,
    onOpenUsageAccess: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("한도 기준", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CapPeriod.entries.forEach { period ->
                        FilterChip(
                            selected = ui.capPeriod == period,
                            onClick = { onPeriod(period) },
                            label = { Text("${period.label} 기준") },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (ui.capPeriod == CapPeriod.MONTHLY) "이번 달 사용량과 비교해요"
                    else "오늘 사용량과 비교해요",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text("용량 단위", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CapUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = ui.capUnit == unit,
                            onClick = { onUnit(unit) },
                            label = { Text(unit.label) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CapPresets.forUnit(ui.capUnit).forEach { amount ->
                        FilterChip(
                            selected = ui.cap?.amount == amount && ui.cap?.unit == ui.capUnit &&
                                ui.cap?.period == ui.capPeriod,
                            onClick = { onPreset(amount) },
                            label = { Text(CapPresets.chipLabel(amount, ui.capUnit)) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = ui.capAmountText,
                        onValueChange = onAmountChange,
                        label = { Text("직접 입력 (${ui.capUnit.label})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onApplyAmount) { Text("저장") }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "현재 한도: ${ui.cap?.label ?: "없음"}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearCap) { Text("한도 없애기") }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        UsageCard(ui = ui, onOpenUsageAccess = onOpenUsageAccess)
    }
}

@Composable
private fun UsageCard(ui: UiState, onOpenUsageAccess: () -> Unit) {
    val status = ui.status
    val levelColor = levelColor(ui.level)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("사용량", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                text = when (ui.capPeriod) {
                    CapPeriod.MONTHLY -> "이번 달 ${formatBytes(ui.usage.monthBytes)} / ${status?.capLabel ?: "한도 없음"}"
                    CapPeriod.DAILY -> "오늘 ${formatBytes(ui.usage.todayBytes)} / ${status?.capLabel ?: "한도 없음"}"
                },
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { status?.fraction ?: 0f },
                color = levelColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
            Spacer(Modifier.height(6.dp))
            Row {
                Text(
                    "${String.format("%.1f", status?.percent ?: 0.0)}%",
                    fontSize = 13.sp,
                    color = levelColor,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    status?.level?.label ?: "한도 없음",
                    fontSize = 13.sp,
                    color = levelColor,
                )
            }
            Spacer(Modifier.height(12.dp))
            InfoRow("오늘 사용", formatBytes(ui.usage.todayBytes))
            InfoRow("이번 달 사용", formatBytes(ui.usage.monthBytes))
            InfoRow("허용 앱이 오늘 쓴 양", formatBytes(ui.usage.allowedTodayBytes))
            status?.let {
                InfoRow("남은 양", formatBytes(it.remainingBytes))
                if (ui.capPeriod == CapPeriod.MONTHLY) {
                    InfoRow("이번 달 하루 권장", formatBytes(it.suggestedDailyBytes))
                    InfoRow("남은 날 기준 하루", formatBytes(it.allowedPerDayBytes))
                    InfoRow("지금까지 하루 평균", formatBytes(it.dailyAverageBytes))
                } else {
                    InfoRow("오늘 남은 양", formatBytes(it.remainingBytes))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "자료: ${ui.usageSource.ifBlank { "확인 중" }}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!ui.hasUsageAccess) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "정확한 사용량을 보려면 사용 정보 접근을 허용해 주세요.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = onOpenUsageAccess) { Text("사용 정보 접근 켜기") }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 13.sp)
    }
}

@Composable
private fun DiagnosticsTab(ui: UiState, onRefresh: () -> Unit, onClear: () -> Unit) {
    val status = ui.vpn
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("VPN 제외 결과", fontWeight = FontWeight.SemiBold)
                Text(
                    "허용한 앱은 VPN에서 빠져 있어야 정상이에요.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (status.disallowed.isEmpty()) {
                    Text("아직 터널이 만들어지지 않았어요.", fontSize = 13.sp)
                } else {
                    Text("제외됨 ${status.disallowed.size}개", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                    status.disallowed.take(10).forEach { pkg ->
                        Text("· ${labelOf(ui, pkg)} ($pkg)", fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Spacer(Modifier.height(10.dp))
                Text("자동 허용된 시스템 서비스", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (!ui.autoAllowSystemNetwork) {
                    Text(
                        "설정에서 꺼 두었어요. (시스템 서비스 자동 허용)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (status.autoBypassed.isEmpty()) {
                    Text(
                        "아직 터널이 만들어지지 않았거나, 해당 서비스가 설치되어 있지 않아요.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "제외됨 ${status.autoBypassed.size}개 · 설치된 것만 자동으로 넣었어요",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    status.autoBypassed.forEach { pkg ->
                        Text(
                            "· ${EssentialSystemServices.labelOf(pkg)} ($pkg)",
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        "Play 스토어(com.android.vending)와 나머지 앱은 계속 막혀요.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status.failed.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("제외 실패 ${status.failed.size}개", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                    status.failed.forEach { (pkg, reason) ->
                        Text("· $pkg — $reason", fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "엔진 v${ui.nativeVersion} · 외부 크레이트 0개",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("TUN으로 들어온 패킷", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onRefresh) { Text("새로고침") }
                    TextButton(onClick = onClear) { Text("초기화") }
                }
                val blocked = BlockedStats.fromKeyValues(ui.stats)
                Text("${blocked.packets} 개 · ${blocked.human}", fontSize = 14.sp)
                Text(
                    "tcp ${ui.stats["tcp"] ?: 0} · udp ${ui.stats["udp"] ?: 0} · icmp ${ui.stats["icmp"] ?: 0} · v4 ${ui.stats["ipv4"] ?: 0} · v6 ${ui.stats["ipv6"] ?: 0}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                ui.flows.forEach { (flow, owner) ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text(
                            flow.summary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            owner?.let { "→ $it" } ?: "→ 앱 확인 불가",
                            fontSize = 11.sp,
                            color = if (owner != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (ui.flows.isEmpty()) {
                    Text(
                        "아직 막은 패킷이 없어요. (허용 앱만 쓰고 있거나 차단이 꺼져 있음)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun labelOf(ui: UiState, packageName: String): String =
    ui.labels[packageName] ?: packageName

@Composable
internal fun levelColor(level: CapLevel): Color = when (level) {
    CapLevel.EXCEEDED -> MaterialTheme.colorScheme.error
    CapLevel.CRITICAL -> Color(0xFFFFA726)
    CapLevel.WARNING -> Color(0xFFFFD166)
    CapLevel.OK -> MaterialTheme.colorScheme.primary
    CapLevel.UNSET -> MaterialTheme.colorScheme.onSurfaceVariant
}
