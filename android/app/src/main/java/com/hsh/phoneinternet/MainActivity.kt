package com.hsh.phoneinternet

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.hsh.phoneinternet.data.MobileData
import com.hsh.phoneinternet.data.UsageRepository
import com.hsh.phoneinternet.ui.HomeScreen
import com.hsh.phoneinternet.ui.MainViewModel
import com.hsh.phoneinternet.ui.theme.DataOneTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val prepareLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onVpnPrepared(result.resultCode == RESULT_OK)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 알림을 거부해도 차단은 동작한다. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        setContent {
            DataOneTheme {
                HomeScreen(
                    viewModel = viewModel,
                    onPrepareVpn = { intent -> runCatching { prepareLauncher.launch(intent) } },
                    onOpenUsageAccess = {
                        runCatching { startActivity(UsageRepository.usageAccessIntent(this)) }
                    },
                    onOpenMobileDataSettings = {
                        runCatching { startActivity(MobileData.settingsIntent(this)) }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 복귀 시: 스위치만 켜져 있고 VPN이 죽어 있으면 다시 띄운다(v2.0.2).
        viewModel.onResumed()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
