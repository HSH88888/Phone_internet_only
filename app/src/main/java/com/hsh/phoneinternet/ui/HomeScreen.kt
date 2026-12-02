package com.hsh.phoneinternet.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hsh.phoneinternet.core.AppEntry
import com.hsh.phoneinternet.core.Bytes
import com.hsh.phoneinternet.core.CapLevel
import com.hsh.phoneinternet.core.CapMath
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.FirewallStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 화면에서 쓰는 콜백 묶음. */
class HomeActions(
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onSelectApp: (AppEntry) -> Unit = {},
    val onOpenPicker: () -> Unit = {},
    val onClosePicker: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onPauseOnWifiChange: (Boolean) -> Unit = {},
    val onCapTextChange: (String) -> Unit = {},
    val onCapUnitChange: (CapUnit) -> Unit = {},
    val onOpenUsageAccess: () -> Unit = {},
    val onRequestVpn: () -> Unit = {},
    val onRequestNotifications: () -> Unit = {},
    val onDismissMessage: () -> Unit = {},
    val iconProvider: (String) -> ImageBitmap? = { null },
)

@Composable
fun DataOneApp(state: UiState, actions: HomeActions) {
    if (state.showPicker) {
        AppPickerScreen(state, actions)
    } else {
        HomeScreen(state, actions)
    }
}

@Composable
private fun HomeScreen(state: UiState, actions: HomeActions) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            Text(
                text = "한앱 데이터",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "데이터를 얼마 썼는지 세고, 고른 앱 하나만 인터넷을 쓰게 합니다.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            StatusCard(state, actions)
            Spacer(Modifier.height(12.dp))
            UsageCard(state, actions)
            Spacer(Modifier.height(12.dp))
            CapCard(state, actions)
            Spacer(Modifier.height(12.dp))
            PermissionCard(state, actions)

            if (state.message != null) {
                Spacer(Modifier.height(12.dp))
                MessageCard(state.message.orEmpty(), actions.onDismissMessage)
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "· 방화벽은 VPN을 한 번만 거쳐 가는 방식이라 루팅이 필요 없습니다.\n" +
                    "· Wi-Fi는 막지 않고 모바일 데이터만 다룹니다. 다른 VPN 앱과는 함께 켤 수 없습니다.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatusCard(state: UiState, actions: HomeActions) {
    val status = state.status
    val accent = when (status) {
        FirewallStatus.BLOCKING -> MaterialTheme.colorScheme.secondary
        FirewallStatus.PAUSED_WIFI -> Color(0xFFFFC46B)
        FirewallStatus.CONNECTING -> MaterialTheme.colorScheme.primary
        FirewallStatus.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = when (status) {
        FirewallStatus.BLOCKING -> "차단 중"
        FirewallStatus.PAUSED_WIFI -> "Wi-Fi라 잠시 멈춤"
        FirewallStatus.CONNECTING -> "연결 준비 중"
        FirewallStatus.OFF -> "꺼짐"
    }

    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(accent),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (state.running) "방화벽 켜짐" else "방화벽 꺼짐",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(14.dp))
        AllowedAppRow(state, actions)
        Spacer(Modifier.height(14.dp))

        if (state.running) {
            OutlinedButton(
                onClick = actions.onStop,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("차단 중지", fontSize = 15.sp)
            }
        } else {
            Button(
                onClick = actions.onStart,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.selectedPackage != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            ) {
                Text(
                    text = if (state.selectedPackage != null) "이 앱만 데이터 쓰게 하기" else "먼저 앱을 하나 골라 주세요",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Wi-Fi에 연결되면 잠시 멈춤", fontSize = 14.sp)
                Text(
                    "집·회사 Wi-Fi에서는 막지 않고, 모바일 데이터에서만 차단합니다.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.pauseOnWifi, onCheckedChange = actions.onPauseOnWifiChange)
        }
    }
}

@Composable
private fun AllowedAppRow(state: UiState, actions: HomeActions) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.selectedPackage != null) {
            AppIcon(state.selectedPackage, actions.iconProvider, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("허용된 앱 1개", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = state.selectedLabel ?: state.selectedPackage,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("허용된 앱", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("아직 고르지 않았어요", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        TextButton(onClick = actions.onOpenPicker) {
            Text(if (state.selectedPackage == null) "앱 고르기" else "바꾸기")
        }
    }
}

@Composable
private fun UsageCard(state: UiState, actions: HomeActions) {
    val usage = state.usage
    val appLabel = state.selectedLabel ?: "고른 앱"
    AppCard {
        Text("오늘 모바일 데이터", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        if (usage.usageAccess && usage.deviceToday != null) {
            Text(
                text = Bytes.format(usage.deviceToday),
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        } else {
            Text(
                text = "권한 필요",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "사용정보 접근을 허용하면 기기·앱별 사용량이 정확히 보여요.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = actions.onOpenUsageAccess, shape = RoundedCornerShape(12.dp)) {
                Text("사용정보 접근 허용하기", fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(10.dp))

        UsageRow("$appLabel · 오늘", valueOrDash(usage.appToday, usage.usageAccess))
        UsageRow("$appLabel · 이번 달", valueOrDash(usage.appMonth, usage.usageAccess))
        UsageRow("기기 전체 · 이번 달", valueOrDash(usage.deviceMonth, usage.usageAccess))
        UsageRow("앱을 연 뒤 (모바일)", Bytes.format(usage.sessionDevice.total))
        UsageRow(
            "$appLabel · 앱을 연 뒤 (전체 통신)",
            usage.sessionApp?.let { Bytes.format(it) } ?: "-",
            hint = "이 값은 TrafficStats 기준이라 Wi-Fi 사용도 함께 들어갑니다.",
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "기준 시각 " + clockText(),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun valueOrDash(value: Long?, hasAccess: Boolean): String = when {
    !hasAccess -> "-"
    value == null -> "-"
    else -> Bytes.format(value)
}

@Composable
private fun clockText(): String {
    val now = java.time.LocalTime.now()
    return String.format(java.util.Locale.US, "%02d:%02d", now.hour, now.minute)
}

@Composable
private fun UsageRow(label: String, value: String, hint: String? = null) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (hint != null) {
            Text(text = hint, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CapCard(state: UiState, actions: HomeActions) {
    val used = if (state.usage.usageAccess) state.usage.deviceToday else null
    val ratio = if (used != null) CapMath.ratio(used, state.capMb) else 0f
    val level = if (used != null) CapMath.level(used, state.capMb) else CapLevel.OFF
    val barColor = when (level) {
        CapLevel.EXCEEDED -> MaterialTheme.colorScheme.error
        CapLevel.WARNING -> Color(0xFFFFC46B)
        else -> MaterialTheme.colorScheme.primary
    }

    AppCard {
        Text("하루 한도", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.capText,
                onValueChange = actions.onCapTextChange,
                label = { Text("용량") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            UnitChip("MB", state.capUnit == CapUnit.MB) { actions.onCapUnitChange(CapUnit.MB) }
            Spacer(Modifier.width(6.dp))
            UnitChip("GB", state.capUnit == CapUnit.GB) { actions.onCapUnitChange(CapUnit.GB) }
        }
        Spacer(Modifier.height(10.dp))
        ProgressBar(ratio, barColor)
        Spacer(Modifier.height(8.dp))
        val text = when {
            state.capMb <= 0L -> "한도를 정하면 오늘 사용량이 얼마나 찼는지 보여 줍니다."
            used == null -> "사용정보 접근을 허용하면 한도 대비 사용량이 보입니다."
            level == CapLevel.EXCEEDED -> "한도를 넘었어요 · " + Bytes.format(used) + " / " + Bytes.format(CapMath.capBytes(state.capMb))
            else -> Bytes.format(used) + " / " + Bytes.format(CapMath.capBytes(state.capMb)) +
                " · 남은 " + Bytes.format(CapMath.remainingBytes(used, state.capMb))
        }
        Text(text = text, fontSize = 12.sp, color = barColor)
    }
}

// CapCard 는 화면 조작을 HomeActions 로만 받는다.

@Composable
private fun UnitChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProgressBar(fraction: Float, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(5.dp))
                .background(color),
        )
    }
}

@Composable
private fun PermissionCard(state: UiState, actions: HomeActions) {
    AppCard {
        Text("준비 상태", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        PermissionRow(
            title = "VPN 권한",
            detail = "방화벽을 켤 때 한 번 허용하면 됩니다.",
            ok = state.vpnPermissionReady,
            actionText = "확인",
            onAction = actions.onRequestVpn,
        )
        PermissionRow(
            title = "사용정보 접근",
            detail = "기기·앱별 데이터 사용량을 읽습니다.",
            ok = state.usage.usageAccess,
            actionText = "설정 열기",
            onAction = actions.onOpenUsageAccess,
        )
        PermissionRow(
            title = "알림",
            detail = "차단 중임을 알림으로 보여 줍니다.",
            ok = state.notificationsAllowed,
            actionText = "허용",
            onAction = actions.onRequestNotifications,
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    detail: String,
    ok: Boolean,
    actionText: String,
    onAction: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(if (ok) "✓" else "!", fontSize = 15.sp, color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!ok) {
            TextButton(onClick = onAction) { Text(actionText, fontSize = 12.sp) }
        } else {
            Text("완료", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun MessageCard(message: String, onDismiss: () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1520)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                fontSize = 12.sp,
                color = Color(0xFFFFB4B4),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("확인", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun AppCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun AppIcon(packageName: String, iconProvider: (String) -> ImageBitmap?, size: Dp) {
    val icon by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = withContext(Dispatchers.IO) { iconProvider(packageName) }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

@Composable
private fun AppPickerScreen(state: UiState, actions: HomeActions) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 18.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("허용할 앱 고르기", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "이 앱 하나만 모바일 데이터를 쓸 수 있습니다.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = actions.onClosePicker) { Text("닫기") }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.query,
                    onValueChange = actions.onQueryChange,
                    placeholder = { Text("앱 이름이나 패키지명으로 찾기") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
        }

        if (state.loadingApps) {
            Text(
                "앱 목록을 불러오는 중…",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            ) {
                items(state.filteredApps, key = { it.packageName }) { entry ->
                    AppRow(
                        entry = entry,
                        selected = entry.packageName == state.selectedPackage,
                        iconProvider = actions.iconProvider,
                        onClick = { actions.onSelectApp(entry) },
                    )
                }
                item {
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    entry: AppEntry,
    selected: Boolean,
    iconProvider: (String) -> ImageBitmap?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        AppIcon(entry.packageName, iconProvider, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.label, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                entry.packageName,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        RadioButton(selected = selected, onClick = onClick)
    }
}
