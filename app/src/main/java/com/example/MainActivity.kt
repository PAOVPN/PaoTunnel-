package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainScreen
import com.example.ui.MainViewModel
import com.example.ui.theme.PaoTunnelTheme
import com.example.vpn.ads.StartIoAdManager
import com.example.vpn.ads.UnityAdsManager
import com.example.vpn.data.VpnTimeManager
import com.startapp.sdk.adsbase.StartAppAd
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private var rewardedVideo: StartAppAd? = null
  @Volatile private var adLoadCancelled: Boolean = false
  private var latestViewModel: MainViewModel? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    UnityAdsManager.initializeAndPreload(this)
    StartIoAdManager.initialize(this)
    lifecycleScope.launch {
      delay(2000L)
      if (!isFinishing && !isDestroyed && rewardedVideo == null) {
        rewardedVideo =
          StartIoAdManager.createAndPreloadRewardedVideo(this@MainActivity) {
            latestViewModel?.grantRewardedAdTime(VpnTimeManager.REWARD_AD_SECONDS)
          }
      }
    }
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )
    setContent {
      PaoTunnelTheme {
        val viewModel: MainViewModel = viewModel()
        latestViewModel = viewModel
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current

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
          if (viewModel.verifySecurityBeforeConnect(context)) {
            if (!viewModel.verifyTimeQuotaBeforeConnect()) {
              Toast.makeText(context, VpnTimeManager.OUT_OF_TIME_MESSAGE, Toast.LENGTH_LONG).show()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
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

        val showStartIoFallback: () -> Unit = {
          StartIoAdManager.showOrLoadRewardedVideo(
            activity = this@MainActivity,
            preloadedAd = rewardedVideo,
            onAdInstanceUpdated = { updated -> rewardedVideo = updated },
            onLoadingChanged = { loading -> viewModel.setRewardedAdLoading(loading) },
            onRewardEarned = { viewModel.grantRewardedAdTime(VpnTimeManager.REWARD_AD_SECONDS) },
            onAdFailedToast = { _ -> },
            isCancelled = { adLoadCancelled },
          )
        }

        val triggerWatchAd: () -> Unit = {
          adLoadCancelled = false
          UnityAdsManager.showRewardedAdOrFallback(
            activity = this@MainActivity,
            onLoadingChanged = { loading -> viewModel.setRewardedAdLoading(loading) },
            onRewardEarned = { viewModel.grantRewardedAdTime(VpnTimeManager.REWARD_AD_SECONDS) },
            onFallbackToStartIo = showStartIoFallback,
          )
        }

        MainScreen(
          uiState = uiState,
          onUpdateServers = { viewModel.updateServers() },
          onSelectServer = { server -> viewModel.selectServer(server, context) },
          onPingSelected = { viewModel.pingSelectedServer() },
          onConnectClick = initiateVpnConnect,
          onDisconnectClick = { viewModel.disconnectVpn(context) },
          onWatchAdClick = triggerWatchAd,
          onCancelAdLoading = {
            adLoadCancelled = true
            viewModel.setRewardedAdLoading(false)
          },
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
          onDeleteCustomServer = { id -> viewModel.deleteCustomServer(id) },
          onShowMessage = { msg -> viewModel.showBannerMessage(msg) },
          onDismissMessage = { viewModel.dismissBannerMessage() },
          onDismissVersionUpdate = { version -> viewModel.dismissVersionUpdateDialog(version) },
          onDismissSecurityWarning = { viewModel.dismissSecurityWarning() },
          onDismissOutOfTime = { viewModel.dismissOutOfTimeDialog() },
        )
      }
    }
  }
}
