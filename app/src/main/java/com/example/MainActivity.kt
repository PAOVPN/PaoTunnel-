package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainScreen
import com.example.ui.MainViewModel
import com.example.ui.theme.PaoTunnelTheme

class MainActivity : ComponentActivity() {

  private val pendingIncomingIntent = mutableStateOf<Intent?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) {
      pendingIncomingIntent.value = intent
    }
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )
    setContent {
      PaoTunnelTheme {
        val viewModel: MainViewModel = viewModel()
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val incomingIntent = pendingIncomingIntent.value

        LaunchedEffect(incomingIntent) {
          if (incomingIntent != null) {
            handleIncomingConfigIntent(incomingIntent, viewModel)
            pendingIncomingIntent.value = null
          }
        }

        DisposableEffect(lifecycleOwner, viewModel) {
          val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
              viewModel.syncOnAppForegroundIfNeeded()
            }
          }
          lifecycleOwner.lifecycle.addObserver(observer)
          onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val vpnPermissionLauncher =
          rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
              viewModel.startSelectedVpn(context)
            }
          }

        val notificationPermissionLauncher =
          rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
              vpnPermissionLauncher.launch(prepareIntent)
            } else {
              viewModel.startSelectedVpn(context)
            }
          }

        val initiateVpnConnect: () -> Unit = {
          if (viewModel.verifySecurityBeforeConnect(context) &&
            viewModel.verifyHardwareLockBeforeConnect(uiState.selectedServer)
          ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
              ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
              notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
              val prepareIntent = VpnService.prepare(context)
              if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
              } else {
                viewModel.startSelectedVpn(context)
              }
            }
          }
        }

        MainScreen(
          uiState = uiState,
          onUpdateServers = { viewModel.updateServers() },
          onSelectServer = { server -> viewModel.selectServer(server, context) },
          onPingSelected = { viewModel.pingSelectedServer() },
          onConnectClick = initiateVpnConnect,
          onDisconnectClick = { viewModel.disconnectVpn(context) },
          onOpenImportDialog = { viewModel.openImportDialog() },
          onEditServer = { server -> viewModel.openEditServerDialog(server) },
          onCloseImportDialog = { viewModel.closeImportDialog() },
          onOpenExportDialog = { server -> viewModel.openExportDialog(server) },
          onCloseExportDialog = { viewModel.closeExportDialog() },
          onImportLink = { link -> viewModel.importCustomServer(link) },
          onAddSshServer = { name, host, port, username, password, payload, httpProxy, tunnelMode, dnsIp, nsDomain, pubKey, editingId ->
            viewModel.addSshServer(
              name = name,
              host = host,
              port = port,
              username = username,
              password = password,
              payload = payload,
              httpProxy = httpProxy,
              sshTunnelMode = tunnelMode,
              slowDnsServerIp = dnsIp,
              slowDnsNameserver = nsDomain,
              slowDnsPublicKey = pubKey,
              editingServerId = editingId,
            )
          },
          onAddZivpnServer = { name, host, portRange, password, obfs, upMbps, downMbps, recvWindow, editingId ->
            viewModel.addZivpnServer(
              name = name,
              host = host,
              portRange = portRange,
              password = password,
              obfs = obfs,
              upMbps = upMbps,
              downMbps = downMbps,
              recvWindow = recvWindow,
              editingServerId = editingId,
            )
          },
          onDeleteCustomServer = { id -> viewModel.deleteCustomServer(id) },
          onShowMessage = { msg -> viewModel.showBannerMessage(msg) },
          onDismissMessage = { viewModel.dismissBannerMessage() },
          onDismissVersionUpdate = { version -> viewModel.dismissVersionUpdateDialog(version) },
          onDismissSecurityWarning = { viewModel.dismissSecurityWarning() },
          onDismissHardwareLockError = { viewModel.dismissHardwareLockError() },
          onOpenSettings = { viewModel.openSettingsDialog() },
          onCloseSettings = { viewModel.closeSettingsDialog() },
          onToggleAutoSync = { enabled -> viewModel.setAutoSyncOnLaunch(enabled) },
          onSelectDnsPreset = { preset -> viewModel.setDnsPreset(preset) },
          onAdminSecretTap = { viewModel.onSecretAdminTap() },
          onSubmitAdminPassword = { password -> viewModel.submitAdminPassword(password) },
          onDismissAdminPasswordDialog = { viewModel.dismissAdminPasswordDialog() },
          onLockAdminMode = { viewModel.lockAdminMode() },
          onOpenDebugLogs = { viewModel.openDebugLogsDialog() },
          onCloseDebugLogs = { viewModel.closeDebugLogsDialog() },
          onClearDebugLogs = { viewModel.clearDebugLogs() },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    pendingIncomingIntent.value = intent
  }

  private fun handleIncomingConfigIntent(intent: Intent, viewModel: MainViewModel) {
    if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
      return
    }
    when (intent.action) {
      Intent.ACTION_VIEW -> {
        val dataUri = intent.data ?: return
        viewModel.importConfigFromUri(dataUri)
      }
      Intent.ACTION_SEND -> {
        val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (streamUri != null) {
          viewModel.importConfigFromUri(streamUri)
        } else {
          val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
          if (!sharedText.isNullOrBlank()) {
            viewModel.importCustomServer(sharedText)
          }
        }
      }
    }
  }
}
