package com.hsh.phoneinternet

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hsh.phoneinternet.ui.DataOneApp
import com.hsh.phoneinternet.ui.HomeActions
import com.hsh.phoneinternet.ui.MainViewModel
import com.hsh.phoneinternet.ui.theme.DataOneTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            viewModel.onVpnPermissionResult(result.resultCode == Activity.RESULT_OK)
        }

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) openNotificationSettings()
            viewModel.refreshNow()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            DataOneTheme {
                DataOneApp(
                    state = state,
                    actions = HomeActions(
                        onStart = { startFirewall() },
                        onStop = { viewModel.disable() },
                        onSelectApp = { viewModel.selectApp(it) },
                        onOpenPicker = { viewModel.openPicker() },
                        onClosePicker = { viewModel.closePicker() },
                        onQueryChange = { viewModel.onQueryChange(it) },
                        onPauseOnWifiChange = { viewModel.setPauseOnWifi(it) },
                        onCapTextChange = { viewModel.onCapTextChange(it) },
                        onCapUnitChange = { viewModel.onCapUnitChange(it) },
                        onOpenUsageAccess = { openUsageAccess() },
                        onRequestVpn = { startFirewall() },
                        onRequestNotifications = { requestNotifications() },
                        onDismissMessage = { viewModel.dismissMessage() },
                        iconProvider = { viewModel.iconFor(it) },
                    ),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshNow()
    }

    /** VPN 권한이 없으면 시스템 확인 창을 띄우고, 있으면 바로 켠다. */
    private fun startFirewall() {
        val prepare = runCatching { VpnService.prepare(this) }.getOrNull()
        if (prepare != null) {
            runCatching { vpnPermissionLauncher.launch(prepare) }
                .onFailure { viewModel.onVpnPermissionResult(false) }
        } else {
            viewModel.enable()
        }
    }

    private fun openUsageAccess() {
        val candidates = listOf(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
    }

    private fun requestNotifications() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            runCatching { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                .onFailure { openNotificationSettings() }
        } else {
            openNotificationSettings()
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        if (runCatching { startActivity(intent) }.isFailure) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }
}
