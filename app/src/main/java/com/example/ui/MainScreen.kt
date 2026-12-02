package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AmberConnecting
import com.example.ui.theme.CoralDisconnect
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.DeepNavySurface
import com.example.ui.theme.ElevatedSlateCard
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletUdp
import com.example.vpn.crypto.ConfigCrypto
import com.example.vpn.model.SshTunnelMode
import com.example.vpn.model.TrafficStats
import com.example.vpn.model.VpnConnectionState
import com.example.vpn.model.VpnDnsPreset
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.parser.ConfigUriReader
import com.example.vpn.parser.VpnLinkParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
  uiState: MainUiState,
  onUpdateServers: () -> Unit,
  onSelectServer: (VpnServer) -> Unit,
  onPingSelected: () -> Unit,
  onConnectClick: () -> Unit,
  onDisconnectClick: () -> Unit,
  onOpenImportDialog: () -> Unit,
  onEditServer: (VpnServer) -> Unit,
  onCloseImportDialog: () -> Unit,
  onOpenExportDialog: (VpnServer) -> Unit,
  onCloseExportDialog: () -> Unit,
  onImportLink: (String) -> Unit,
  onAddSshServer: (
    name: String,
    host: String,
    port: Int,
    username: String,
    password: String,
    payload: String,
    httpProxy: String,
    sshTunnelMode: SshTunnelMode,
    slowDnsServerIp: String,
    slowDnsNameserver: String,
    slowDnsPublicKey: String,
    editingServerId: String?,
  ) -> Unit,
  onAddZivpnServer: (
    name: String,
    host: String,
    portRange: String,
    password: String,
    obfs: String,
    upMbps: Int,
    downMbps: Int,
    recvWindow: Int,
    editingServerId: String?,
  ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  onDeleteCustomServer: (String) -> Unit,
  onShowMessage: (String) -> Unit,
  onDismissMessage: () -> Unit,
  onDismissVersionUpdate: (Int) -> Unit = {},
  onDismissSecurityWarning: () -> Unit = {},
  onDismissHardwareLockError: () -> Unit = {},
  onOpenSettings: () -> Unit = {},
  onCloseSettings: () -> Unit = {},
  onToggleAutoSync: (Boolean) -> Unit = {},
  onSelectDnsPreset: (VpnDnsPreset) -> Unit = {},
  onAdminSecretTap: () -> Unit = {},
  onSubmitAdminPassword: (String) -> Unit = {},
  onDismissAdminPasswordDialog: () -> Unit = {},
  onLockAdminMode: () -> Unit = {},
  onOpenDebugLogs: () -> Unit = {},
  onCloseDebugLogs: () -> Unit = {},
  onClearDebugLogs: () -> Unit = {},
) {
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val coroutineScope = rememberCoroutineScope()
  var showDeviceIdDialog by remember { mutableStateOf(false) }
  val runtime = uiState.runtimeState

  val importVipFileLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
      if (uri != null) {
        ConfigUriReader.readTextFromUri(context, uri)
          .onSuccess { text -> onImportLink(text) }
          .onFailure { err ->
            onShowMessage(err.message ?: "Selected config file is empty or unreadable.")
          }
      }
    }

  BackHandler(enabled = drawerState.isOpen) {
    coroutineScope.launch { drawerState.close() }
  }

  LaunchedEffect(uiState.statusBannerMessage) {
    val msg = uiState.statusBannerMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      onDismissMessage()
    }
  }

  val accentColor by
    animateColorAsState(
      targetValue =
        when (runtime.connectionState) {
          VpnConnectionState.CONNECTED -> EmeraldShield
          VpnConnectionState.CONNECTING,
          VpnConnectionState.DISCONNECTING -> AmberConnecting
          VpnConnectionState.ERROR -> CoralDisconnect
          VpnConnectionState.DISCONNECTED -> CyanPulse
        },
      animationSpec = tween(450),
      label = "accentColor",
    )

  ModalNavigationDrawer(
    drawerState = drawerState,
    scrimColor = ObsidianBg.copy(alpha = 0.72f),
    drawerContent = {
      PaoNavigationDrawerSheet(
        deviceId = uiState.deviceId,
        isAdminMode = uiState.isAdminMode,
        onLogoOrVersionTap = onAdminSecretTap,
        onLockAdminMode = {
          coroutineScope.launch { drawerState.close() }
          onLockAdminMode()
        },
        onImportVipConfig = {
          coroutineScope.launch { drawerState.close() }
          importVipFileLauncher.launch(arrayOf("*/*"))
        },
        onExportVipConfig = {
          coroutineScope.launch { drawerState.close() }
          val exportTarget =
            uiState.selectedServer?.takeUnless { it.isLocked }
              ?: uiState.servers.firstOrNull { !it.isLocked }
          if (exportTarget != null) {
            onOpenExportDialog(exportTarget)
          } else {
            onShowMessage("Select or add an unlocked server first to export a VIP config.")
          }
        },
        onShowDeviceId = {
          coroutineScope.launch { drawerState.close() }
          showDeviceIdDialog = true
        },
        onOpenSettings = {
          coroutineScope.launch { drawerState.close() }
          onOpenSettings()
        },
        onOpenDebugLogs = {
          coroutineScope.launch { drawerState.close() }
          onOpenDebugLogs()
        },
        onCheckUpdates = {
          coroutineScope.launch { drawerState.close() }
          onUpdateServers()
        },
        onOpenTelegram = {
          coroutineScope.launch { drawerState.close() }
          openExternalUrl(context, TELEGRAM_CHANNEL_URL, onShowMessage)
        },
        onOpenFacebook = {
          coroutineScope.launch { drawerState.close() }
          openExternalUrl(context, FACEBOOK_PAGE_URL, onShowMessage)
        },
      )
    },
  ) {
    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = ObsidianBg,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = {
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.navigationBarsPadding())
      },
    ) { innerPadding ->
      Box(
        modifier =
          Modifier.fillMaxSize()
            .padding(innerPadding)
            .background(
              Brush.verticalGradient(
                colors = listOf(ObsidianBg, Color(0xFF0A1120), ObsidianBg),
              )
            )
      ) {
        // Subtle atmospheric ambient glow behind center hero
        Canvas(modifier = Modifier.fillMaxSize()) {
          drawCircle(
            brush =
              Brush.radialGradient(
                colors =
                  listOf(
                    accentColor.copy(
                      alpha =
                        if (runtime.connectionState == VpnConnectionState.CONNECTED) 0.16f else 0.08f
                    ),
                    Color.Transparent,
                  ),
                center = Offset(size.width / 2f, size.height * 0.52f),
                radius = size.minDimension * 0.72f,
              ),
            center = Offset(size.width / 2f, size.height * 0.52f),
            radius = size.minDimension * 0.72f,
          )
        }

        Column(
          modifier =
            Modifier.fillMaxSize()
              .statusBarsPadding()
              .navigationBarsPadding()
              .widthIn(max = 560.dp)
              .align(Alignment.Center)
              .padding(horizontal = 20.dp, vertical = 14.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          // 1. Top Bar with Menu Icon + App Brand + 'Update Servers' button at top-right
          TopHeaderBar(
            isUpdating = uiState.isUpdatingServers,
            coreAvailable = runtime.coreAvailable,
            onOpenMenu = { coroutineScope.launch { drawerState.open() } },
            onUpdateServers = onUpdateServers,
          )

        // Persistent Remote Announcement / Notice Marquee Banner right under Header
        AnimatedVisibility(
          visible = uiState.remoteNotice.isNotBlank(),
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          RemoteNoticeMarqueeBanner(
            notice = uiState.remoteNotice,
            version = uiState.remoteVersion,
            modifier = Modifier.padding(top = 12.dp),
          )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 2. Server Selection Dropdown Card
        ServerSelectorDropdown(
          servers = uiState.servers,
          selectedServer = uiState.selectedServer,
          isPinging = uiState.isPinging,
          isAdminMode = uiState.isAdminMode,
          lastUpdatedMs = uiState.lastUpdatedMs,
          onSelectServer = onSelectServer,
          onPingSelected = onPingSelected,
          onOpenImportDialog = onOpenImportDialog,
          onEditServer = onEditServer,
          onOpenExportDialog = onOpenExportDialog,
          onCopyServer = { server ->
            if (!server.isLocked) {
              copyToClipboard(context, VpnLinkParser.toShareUri(server, locked = false))
              onShowMessage("Copied ${server.protocol.displayName} link for ${server.name}")
            }
          },
          onDeleteCustomServer = onDeleteCustomServer,
          onOpenDeviceIdDialog = { showDeviceIdDialog = true },
        )

        val activeVipServer =
          runtime.activeServerId?.let { activeId -> uiState.servers.firstOrNull { it.id == activeId } }
            ?: uiState.selectedServer
        val vipExpiryEpochMs = activeVipServer?.expiresAtEpochMs ?: 0L
        AnimatedVisibility(
          visible = vipExpiryEpochMs > 0L,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          VipExpirationBadge(
            expiresAtEpochMs = vipExpiryEpochMs,
            modifier = Modifier.padding(top = 10.dp),
          )
        }

        // 3. Center Hero Circular Connect / Disconnect Button
        Box(
          modifier = Modifier.weight(1f).fillMaxWidth(),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularPowerButton(
              connectionState = runtime.connectionState,
              accentColor = accentColor,
              onClick = {
                when (runtime.connectionState) {
                  VpnConnectionState.CONNECTED,
                  VpnConnectionState.CONNECTING -> onDisconnectClick()
                  VpnConnectionState.DISCONNECTED,
                  VpnConnectionState.ERROR -> onConnectClick()
                  VpnConnectionState.DISCONNECTING -> Unit
                }
              },
            )

            Spacer(modifier = Modifier.height(22.dp))

            ConnectionStatusSummary(
              connectionState = runtime.connectionState,
              connectedAtElapsedMs = runtime.connectedAtElapsedMs,
              activeServerName = runtime.activeServerName ?: uiState.selectedServer?.name,
              statusNote = runtime.statusNote,
              accentColor = accentColor,
            )
          }
        }

        // 4. Buyer Hardware / Device ID Quick Card with one-tap Copy ID
        if (uiState.deviceId.isNotBlank()) {
          DeviceIdQuickCard(
            deviceId = uiState.deviceId,
            onCopyId = {
              copyToClipboard(context, uiState.deviceId)
              onShowMessage("Copied Device ID: ${uiState.deviceId}")
            },
            onOpenDialog = { showDeviceIdDialog = true },
          )
          Spacer(modifier = Modifier.height(10.dp))
        }

        // 5. Bottom Live Telemetry Strip
        TelemetryBottomStrip(
          trafficStats = runtime.trafficStats,
          selectedServer = uiState.selectedServer,
          isConnected = runtime.connectionState == VpnConnectionState.CONNECTED,
        )

          Spacer(modifier = Modifier.height(6.dp))
        }
      }
    }
  }

  if (uiState.showImportDialog) {
    AddServerDialog(
      editingServer = uiState.editingServer,
      onDismiss = onCloseImportDialog,
      onImportLink = onImportLink,
      onAddSshServer = onAddSshServer,
      onAddZivpnServer = onAddZivpnServer,
      isAdminMode = uiState.isAdminMode,
      onExportServer = { server -> onOpenExportDialog(server) },
    )
  }

  val exportingServer = uiState.exportingServer
  if (uiState.isAdminMode && exportingServer != null && !exportingServer.isLocked) {
    ExportConfigDialog(
      server = exportingServer,
      onDismiss = onCloseExportDialog,
      onCopyUri = { uri, isLocked ->
        copyToClipboard(context, uri)
        val label = if (isLocked) "locked paolock://" else exportingServer.protocol.displayName
        onShowMessage("Copied $label link for ${exportingServer.name}")
      },
      onShareUri = { uri, title ->
        shareText(context, uri, title)
      },
      onShowMessage = onShowMessage,
    )
  }

  val versionUpdate = uiState.versionUpdateDialog
  if (versionUpdate != null) {
    AlertDialog(
      onDismissRequest = { onDismissVersionUpdate(versionUpdate.version) },
      containerColor = ElevatedSlateCard,
      titleContentColor = TextPrimary,
      textContentColor = TextSecondary,
      icon = {
        Icon(
          imageVector = Icons.Rounded.Campaign,
          contentDescription = "Server Update Notice",
          tint = CyanPulse,
          modifier = Modifier.size(30.dp),
        )
      },
      title = {
        Text(
          text = "Server Updated! (Version ${versionUpdate.version})",
          style = MaterialTheme.typography.titleLarge,
          color = TextPrimary,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (versionUpdate.notice.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = DeepNavySurface,
              border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = versionUpdate.notice,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                modifier = Modifier.padding(12.dp).testTag("version_update_notice_text"),
              )
            }
          }
          Text(
            text = "${versionUpdate.serverCount} servers synced and ready to connect.",
            style = MaterialTheme.typography.labelMedium,
            color = EmeraldShield,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = { onDismissVersionUpdate(versionUpdate.version) },
          colors = ButtonDefaults.buttonColors(containerColor = CyanPulse, contentColor = ObsidianBg),
          modifier = Modifier.testTag("version_update_ok_button"),
        ) {
          Text("OK", style = MaterialTheme.typography.labelLarge)
        }
      },
    )
  }

  val securityWarning = uiState.securityWarning
  if (securityWarning != null) {
    AlertDialog(
      onDismissRequest = onDismissSecurityWarning,
      containerColor = ElevatedSlateCard,
      titleContentColor = CoralDisconnect,
      textContentColor = TextPrimary,
      icon = {
        Icon(
          imageVector = Icons.Rounded.GppBad,
          contentDescription = securityWarning.title,
          tint = CoralDisconnect,
          modifier = Modifier.size(32.dp),
        )
      },
      title = {
        Text(
          text = securityWarning.title,
          style = MaterialTheme.typography.titleLarge,
          color = CoralDisconnect,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = securityWarning.message,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            modifier = Modifier.testTag("security_warning_message"),
          )
          if (securityWarning.details.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = DeepNavySurface,
              border = BorderStroke(1.dp, CoralDisconnect.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = securityWarning.details.joinToString("\n") { "• $it" },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = TextSecondary,
                modifier = Modifier.padding(10.dp),
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = onDismissSecurityWarning,
          colors = ButtonDefaults.buttonColors(containerColor = CoralDisconnect, contentColor = ObsidianBg),
          modifier = Modifier.testTag("security_warning_ok_button"),
        ) {
          Text("OK", style = MaterialTheme.typography.labelLarge)
        }
      },
    )
  }

  val hardwareLockError = uiState.hardwareLockError
  if (hardwareLockError != null) {
    AlertDialog(
      onDismissRequest = onDismissHardwareLockError,
      containerColor = ElevatedSlateCard,
      titleContentColor = CoralDisconnect,
      textContentColor = TextPrimary,
      icon = {
        Icon(
          imageVector = Icons.Rounded.Lock,
          contentDescription = "Device Lock Mismatch",
          tint = CoralDisconnect,
          modifier = Modifier.size(30.dp),
        )
      },
      title = {
        Text(
          text = "Device Locked Config",
          style = MaterialTheme.typography.titleLarge,
          color = CoralDisconnect,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = hardwareLockError,
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary,
            modifier = Modifier.testTag("hardware_lock_error_message"),
          )
          if (uiState.deviceId.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = DeepNavySurface,
              border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "YOUR DEVICE ID",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                  )
                  Text(
                    text = uiState.deviceId,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = CyanPulse,
                  )
                }
                TextButton(
                  onClick = {
                    copyToClipboard(context, uiState.deviceId)
                    onShowMessage("Copied Device ID: ${uiState.deviceId}")
                  },
                  modifier = Modifier.testTag("hardware_lock_copy_id_button"),
                ) {
                  Text("Copy ID", color = CyanPulse)
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = onDismissHardwareLockError,
          colors = ButtonDefaults.buttonColors(containerColor = CoralDisconnect, contentColor = ObsidianBg),
          modifier = Modifier.testTag("hardware_lock_ok_button"),
        ) {
          Text("OK", style = MaterialTheme.typography.labelLarge)
        }
      },
    )
  }

  if (showDeviceIdDialog && uiState.deviceId.isNotBlank()) {
    AlertDialog(
      onDismissRequest = { showDeviceIdDialog = false },
      containerColor = ElevatedSlateCard,
      titleContentColor = CyanPulse,
      textContentColor = TextPrimary,
      icon = {
        Icon(
          imageVector = Icons.Rounded.Fingerprint,
          contentDescription = "My Device ID",
          tint = CyanPulse,
          modifier = Modifier.size(32.dp),
        )
      },
      title = {
        Text(
          text = "My Device ID",
          style = MaterialTheme.typography.titleLarge,
          color = CyanPulse,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "Share this unique Hardware ID with the seller to receive a VIP config locked for your device.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
          )
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = DeepNavySurface,
            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = uiState.deviceId,
              fontFamily = JetBrainsMonoFamily,
              fontWeight = FontWeight.Bold,
              fontSize = 20.sp,
              letterSpacing = 1.2.sp,
              color = TextPrimary,
              textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp).testTag("device_id_dialog_value"),
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            copyToClipboard(context, uiState.deviceId)
            onShowMessage("Copied Device ID: ${uiState.deviceId}")
            showDeviceIdDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = CyanPulse, contentColor = ObsidianBg),
          modifier = Modifier.testTag("device_id_dialog_copy_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Copy ID", style = MaterialTheme.typography.labelLarge)
        }
      },
      dismissButton = {
        TextButton(onClick = { showDeviceIdDialog = false }) {
          Text("Close", color = TextSecondary)
        }
      },
    )
  }

  if (uiState.showSettingsDialog) {
    SettingsDialog(
      autoSyncOnLaunch = uiState.autoSyncOnLaunch,
      dnsPreset = uiState.dnsPreset,
      coreAvailable = runtime.coreAvailable,
      deviceId = uiState.deviceId,
      isAdminMode = uiState.isAdminMode,
      onToggleAutoSync = onToggleAutoSync,
      onSelectDnsPreset = onSelectDnsPreset,
      onVersionTap = onAdminSecretTap,
      onLockAdminMode = onLockAdminMode,
      onOpenDebugLogs = onOpenDebugLogs,
      onDismiss = onCloseSettings,
    )
  }

  if (uiState.showAdminPasswordDialog) {
    AdminPasswordDialog(
      errorMessage = uiState.adminPasswordError,
      onSubmit = onSubmitAdminPassword,
      onDismiss = onDismissAdminPasswordDialog,
    )
  }

  if (uiState.isAdminMode && uiState.showDebugLogsDialog) {
    DebugLogsDialog(
      logs = uiState.debugLogs,
      onCopyLogs = { logText ->
        copyToClipboard(context, logText)
        onShowMessage("Copied developer logs")
      },
      onClearLogs = onClearDebugLogs,
      onDismiss = onCloseDebugLogs,
    )
  }
}

@Composable
private fun RemoteNoticeMarqueeBanner(
  notice: String,
  version: Int,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = DeepNavySurface,
    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f)),
    modifier = modifier.fillMaxWidth().testTag("remote_notice_banner"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = Icons.Rounded.Campaign,
        contentDescription = "Server Notice",
        tint = CyanPulse,
        modifier = Modifier.size(18.dp),
      )
      if (version > 0) {
        Spacer(modifier = Modifier.width(8.dp))
        Box(
          modifier =
            Modifier.clip(RoundedCornerShape(6.dp))
              .background(CyanPulse.copy(alpha = 0.16f))
              .border(1.dp, CyanPulse.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
              .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
          Text(
            text = "v$version",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = CyanPulse,
          )
        }
      }
      Spacer(modifier = Modifier.width(10.dp))
      Text(
        text = notice,
        style = MaterialTheme.typography.bodyMedium,
        color = TextPrimary,
        maxLines = 1,
        modifier =
          Modifier.weight(1f)
            .basicMarquee(iterations = Int.MAX_VALUE, velocity = 42.dp)
            .testTag("remote_notice_text"),
      )
    }
  }
}

@Composable
private fun VipExpirationBadge(
  expiresAtEpochMs: Long,
  modifier: Modifier = Modifier,
) {
  var nowMs by remember(expiresAtEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }

  LaunchedEffect(expiresAtEpochMs) {
    while (true) {
      nowMs = System.currentTimeMillis()
      delay(1_000L)
    }
  }

  val status = ConfigCrypto.formatVipRemaining(expiresAtEpochMs, nowMs) ?: return
  val iconTint =
    when {
      status.isExpired -> CoralDisconnect
      status.isExpiringSoon -> AmberConnecting
      else -> EmeraldShield
    }
  val borderColor =
    when {
      status.isExpired -> CoralDisconnect.copy(alpha = 0.65f)
      status.isExpiringSoon -> CoralDisconnect.copy(alpha = 0.55f)
      else -> EmeraldShield.copy(alpha = 0.42f)
    }
  val backgroundBrush =
    if (status.isExpiringSoon) {
      Brush.horizontalGradient(
        colors = listOf(AmberConnecting.copy(alpha = 0.2f), CoralDisconnect.copy(alpha = 0.22f))
      )
    } else {
      Brush.horizontalGradient(
        colors = listOf(EmeraldShield.copy(alpha = 0.14f), CyanPulse.copy(alpha = 0.10f))
      )
    }

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .background(backgroundBrush)
        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
        .padding(horizontal = 12.dp, vertical = 9.dp)
        .testTag("vip_expiration_badge"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Icon(
        imageVector = if (status.isExpiringSoon) Icons.Rounded.WarningAmber else Icons.Rounded.Schedule,
        contentDescription = "VIP Expiration",
        tint = iconTint,
        modifier = Modifier.size(17.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = status.text,
        style = MaterialTheme.typography.labelMedium.copy(
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.SemiBold,
        ),
        color = if (status.isExpiringSoon) CoralDisconnect else EmeraldShield,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("vip_expiration_text"),
      )
    }
  }
}

@Composable
private fun TopHeaderBar(
  isUpdating: Boolean,
  coreAvailable: Boolean,
  onOpenMenu: () -> Unit,
  onUpdateServers: () -> Unit,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "syncSpin")
  val rotation by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
      label = "syncAngle",
    )

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(
        onClick = onOpenMenu,
        modifier =
          Modifier.size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(ElevatedSlateCard)
            .border(1.dp, SlateOutline, RoundedCornerShape(12.dp))
            .testTag("menu_drawer_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Menu,
          contentDescription = "Open Navigation Menu",
          tint = TextPrimary,
          modifier = Modifier.size(22.dp),
        )
      }
      Spacer(modifier = Modifier.width(10.dp))
      Column {
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.titleLarge,
          color = TextPrimary,
        )
        Text(
          text = if (coreAvailable) "Xray • SSH • SlowDNS" else "SSH • SlowDNS Ready",
          style = MaterialTheme.typography.labelSmall,
          color = if (coreAvailable) EmeraldShield else TextMuted,
        )
      }
    }

    Button(
      onClick = onUpdateServers,
      enabled = !isUpdating,
      shape = RoundedCornerShape(50),
      colors =
        ButtonDefaults.buttonColors(
          containerColor = ElevatedSlateCard,
          contentColor = CyanPulse,
          disabledContainerColor = ElevatedSlateCard.copy(alpha = 0.7f),
          disabledContentColor = CyanPulse.copy(alpha = 0.7f),
        ),
      border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.35f)),
      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
      modifier = Modifier.minimumInteractiveComponentSize().testTag("update_servers_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Sync,
        contentDescription = stringResource(R.string.update_servers),
        modifier = Modifier.size(18.dp).rotate(if (isUpdating) rotation else 0f),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text =
          if (isUpdating) {
            stringResource(R.string.updating_servers)
          } else {
            stringResource(R.string.update_servers)
          },
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
      )
    }
  }
}

@Composable
private fun ServerSelectorDropdown(
  servers: List<VpnServer>,
  selectedServer: VpnServer?,
  isPinging: Boolean,
  isAdminMode: Boolean,
  lastUpdatedMs: Long?,
  onSelectServer: (VpnServer) -> Unit,
  onPingSelected: () -> Unit,
  onOpenImportDialog: () -> Unit,
  onEditServer: (VpnServer) -> Unit,
  onOpenExportDialog: (VpnServer) -> Unit,
  onCopyServer: (VpnServer) -> Unit,
  onDeleteCustomServer: (String) -> Unit,
  onOpenDeviceIdDialog: () -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "SERVER NODE (${servers.size})",
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
      )
      if (lastUpdatedMs != null) {
        val formatted = remember(lastUpdatedMs) {
          SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(lastUpdatedMs))
        }
        Text(
          text = "Synced $formatted",
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
      }
    }

    Spacer(modifier = Modifier.height(4.dp))

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val dropdownWidth = maxWidth
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = DeepNavySurface,
        border = BorderStroke(1.dp, SlateOutline),
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { expanded = true }
            .testTag("server_dropdown_button"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (selectedServer != null) {
            ServerFlagAvatar(server = selectedServer, size = 40.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                  text = selectedServer.name,
                  style = MaterialTheme.typography.titleMedium,
                  color = TextPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false),
                )
                if (selectedServer.isLocked) {
                  Spacer(modifier = Modifier.width(6.dp))
                  Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Locked config",
                    tint = AmberConnecting,
                    modifier = Modifier.size(15.dp).testTag("selected_locked_icon"),
                  )
                }
              }
              Spacer(modifier = Modifier.height(3.dp))
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                  text = selectedServer.homeDisplaySubtitle,
                  style = MaterialTheme.typography.labelSmall,
                  color = TextSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false).testTag("selected_server_subtitle"),
                )
                Spacer(modifier = Modifier.width(6.dp))
                ProtocolBadge(protocol = selectedServer.protocol)
              }
            }
            if (selectedServer.latencyMs != null) {
              LatencyPill(latencyMs = selectedServer.latencyMs)
              Spacer(modifier = Modifier.width(4.dp))
            }
            IconButton(
              onClick = onPingSelected,
              enabled = !isPinging,
              modifier = Modifier.size(40.dp).testTag("ping_server_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.NetworkCheck,
                contentDescription = stringResource(R.string.test_ping),
                tint = if (isPinging) AmberConnecting else CyanPulse,
                modifier = Modifier.size(20.dp),
              )
            }
            if (isAdminMode && !selectedServer.isLocked) {
              IconButton(
                onClick = { onOpenExportDialog(selectedServer) },
                modifier = Modifier.size(40.dp).testTag("selected_share_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Share,
                  contentDescription = "Share or export config",
                  tint = EmeraldShield,
                  modifier = Modifier.size(19.dp),
                )
              }
            }
          } else {
            Icon(
              imageVector = Icons.Rounded.Public,
              contentDescription = null,
              tint = CyanPulse,
              modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.no_servers_title),
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
              )
              Text(
                text = stringResource(R.string.no_servers_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Icon(
            imageVector =
              if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.select_server),
            tint = TextSecondary,
            modifier = Modifier.size(24.dp),
          )
        }
      }

      DropdownMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        modifier =
          Modifier.width(dropdownWidth)
            .heightIn(max = 360.dp)
            .background(ElevatedSlateCard)
            .border(1.dp, SlateOutline, RoundedCornerShape(12.dp))
            .testTag("server_dropdown_menu"),
      ) {
        if (servers.isEmpty()) {
          DropdownMenuItem(
            text = {
              Text(
                text = "No servers yet — tap Update Servers or Import Link",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            },
            onClick = { expanded = false },
          )
        } else {
          servers.forEach { server ->
            val isSelected = server.id == selectedServer?.id
            DropdownMenuItem(
              text = {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  ServerFlagAvatar(server = server, size = 36.dp)
                  Spacer(modifier = Modifier.width(10.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Text(
                        text = server.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isSelected) EmeraldShield else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                      )
                      if (server.isLocked) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(
                          imageVector = Icons.Rounded.Lock,
                          contentDescription = "Locked config",
                          tint = AmberConnecting,
                          modifier = Modifier.size(14.dp),
                        )
                      }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Text(
                        text = server.homeDisplaySubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      ProtocolBadge(protocol = server.protocol)
                    }
                  }
                  if (server.latencyMs != null) {
                    LatencyPill(latencyMs = server.latencyMs)
                    Spacer(modifier = Modifier.width(6.dp))
                  }
                  if (isSelected) {
                    Icon(
                      imageVector = Icons.Rounded.CheckCircle,
                      contentDescription = "Selected",
                      tint = EmeraldShield,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  if (!server.isLocked) {
                    if (isAdminMode) {
                      IconButton(
                        onClick = {
                          expanded = false
                          onOpenExportDialog(server)
                        },
                        modifier = Modifier.size(36.dp).testTag("dropdown_share_button"),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.Share,
                          contentDescription = "Share or export config",
                          tint = EmeraldShield,
                          modifier = Modifier.size(17.dp),
                        )
                      }
                    }
                    IconButton(
                      onClick = {
                        expanded = false
                        onCopyServer(server)
                      },
                      modifier = Modifier.size(36.dp).testTag("dropdown_copy_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy config link",
                        tint = CyanPulse,
                        modifier = Modifier.size(17.dp),
                      )
                    }
                    if (server.protocol == VpnProtocol.SSH || server.protocol == VpnProtocol.ZIVPN) {
                      IconButton(
                        onClick = {
                          expanded = false
                          onEditServer(server)
                        },
                        modifier = Modifier.size(36.dp).testTag("dropdown_edit_ssh_button"),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.Tune,
                          contentDescription = "Edit server config",
                          tint = if (server.protocol == VpnProtocol.ZIVPN) VioletUdp else AmberConnecting,
                          modifier = Modifier.size(17.dp),
                        )
                      }
                    }
                  }
                  if (server.isCustom) {
                    IconButton(
                      onClick = { onDeleteCustomServer(server.id) },
                      modifier = Modifier.size(36.dp),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete custom server",
                        tint = CoralDisconnect,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                }
              },
              onClick = {
                expanded = false
                onSelectServer(server)
              },
            )
          }
        }

        HorizontalDivider(color = SlateOutline)

        DropdownMenuItem(
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.AddLink,
              contentDescription = null,
              tint = CyanPulse,
            )
          },
          text = {
            Text(
              text = stringResource(R.string.import_link),
              style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
              color = CyanPulse,
            )
          },
          onClick = {
            expanded = false
            onOpenImportDialog()
          },
          modifier = Modifier.testTag("import_link_menu_item"),
        )

        DropdownMenuItem(
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Fingerprint,
              contentDescription = null,
              tint = EmeraldShield,
            )
          },
          text = {
            Text(
              text = "My Device ID",
              style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
              color = EmeraldShield,
            )
          },
          onClick = {
            expanded = false
            onOpenDeviceIdDialog()
          },
          modifier = Modifier.testTag("my_device_id_menu_item"),
        )
      }
    }
  }
}

@Composable
private fun DeviceIdQuickCard(
  deviceId: String,
  onCopyId: () -> Unit,
  onOpenDialog: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = DeepNavySurface,
    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.34f)),
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onOpenDialog)
        .testTag("device_id_quick_card"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.weight(1f),
      ) {
        Box(
          modifier =
            Modifier.size(36.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(CyanPulse.copy(alpha = 0.14f))
              .border(1.dp, CyanPulse.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Fingerprint,
            contentDescription = "My Device ID",
            tint = CyanPulse,
            modifier = Modifier.size(20.dp),
          )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column {
          Text(
            text = "MY DEVICE ID",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
          Text(
            text = deviceId,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = CyanPulse,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("main_device_id_text"),
          )
        }
      }

      Spacer(modifier = Modifier.width(8.dp))

      Button(
        onClick = onCopyId,
        shape = RoundedCornerShape(12.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = CyanPulse.copy(alpha = 0.16f),
            contentColor = CyanPulse,
          ),
        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.minimumInteractiveComponentSize().testTag("copy_device_id_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.ContentCopy,
          contentDescription = "Copy Device ID",
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = "Copy ID",
          style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun ServerFlagAvatar(server: VpnServer, size: Dp) {
  val flagEmoji = remember(server.country, server.name) { server.resolvedFlagEmoji }
  val borderColor =
    when (server.protocol) {
      VpnProtocol.VLESS -> CyanPulse.copy(alpha = 0.40f)
      VpnProtocol.VMESS -> EmeraldShield.copy(alpha = 0.40f)
      VpnProtocol.SSH -> AmberConnecting.copy(alpha = 0.40f)
      VpnProtocol.ZIVPN -> VioletUdp.copy(alpha = 0.45f)
    }

  Box(
    modifier =
      Modifier.size(size)
        .clip(CircleShape)
        .background(ElevatedSlateCard)
        .border(1.dp, borderColor, CircleShape)
        .testTag("server_flag_avatar"),
    contentAlignment = Alignment.Center,
  ) {
    if (flagEmoji != null) {
      val emojiSize = if (size >= 40.dp) 20.sp else 18.sp
      Text(
        text = flagEmoji,
        style =
          TextStyle(
            fontFamily = FontFamily.Default,
            fontSize = emojiSize,
            lineHeight = emojiSize,
            textAlign = TextAlign.Center,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
          ),
        modifier = Modifier.testTag("server_flag_emoji"),
      )
    } else {
      Icon(
        imageVector = Icons.Rounded.Public,
        contentDescription = "Global server",
        tint = CyanPulse,
        modifier =
          Modifier.size(if (size >= 40.dp) 21.dp else 19.dp).testTag("server_globe_icon"),
      )
    }
  }
}

@Composable
private fun ProtocolBadge(protocol: VpnProtocol) {
  val fg =
    when (protocol) {
      VpnProtocol.VLESS -> CyanPulse
      VpnProtocol.VMESS -> EmeraldShield
      VpnProtocol.SSH -> AmberConnecting
      VpnProtocol.ZIVPN -> VioletUdp
    }
  val bg = fg.copy(alpha = 0.16f)
  Box(
    modifier =
      Modifier.clip(RoundedCornerShape(6.dp))
        .background(bg)
        .border(1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
        .padding(horizontal = 6.dp, vertical = 2.dp)
  ) {
    Text(
      text = protocol.displayName.uppercase(),
      style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
      color = fg,
    )
  }
}

@Composable
private fun LatencyPill(latencyMs: Long) {
  val color =
    when {
      latencyMs < 120 -> EmeraldShield
      latencyMs < 260 -> AmberConnecting
      else -> CoralDisconnect
    }
  Box(
    modifier =
      Modifier.clip(RoundedCornerShape(50))
        .background(color.copy(alpha = 0.14f))
        .padding(horizontal = 7.dp, vertical = 3.dp)
  ) {
    Text(
      text = "${latencyMs}ms",
      style = MaterialTheme.typography.labelSmall,
      color = color,
    )
  }
}

@Composable
private fun CircularPowerButton(
  connectionState: VpnConnectionState,
  accentColor: Color,
  onClick: () -> Unit,
) {
  val isConnecting = connectionState == VpnConnectionState.CONNECTING
  val isConnected = connectionState == VpnConnectionState.CONNECTED

  val infiniteTransition = rememberInfiniteTransition(label = "radarPulse")
  val pulse1 by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing)),
      label = "pulse1",
    )
  val pulse2 by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(2200, delayMillis = 900, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Restart,
        ),
      label = "pulse2",
    )

  val buttonScale by
    animateFloatAsState(
      targetValue = if (isConnected) 1.03f else 1f,
      animationSpec = spring(dampingRatio = 0.6f, stiffness = 260f),
      label = "buttonScale",
    )

  val buttonLabel =
    when (connectionState) {
      VpnConnectionState.DISCONNECTED,
      VpnConnectionState.ERROR -> stringResource(R.string.connect)
      VpnConnectionState.CONNECTING -> stringResource(R.string.connecting)
      VpnConnectionState.CONNECTED -> stringResource(R.string.disconnect)
      VpnConnectionState.DISCONNECTING -> stringResource(R.string.disconnecting)
    }

  Box(modifier = Modifier.size(240.dp), contentAlignment = Alignment.Center) {
    // Animated sonar rings
    Canvas(modifier = Modifier.fillMaxSize()) {
      val baseRadius = 92.dp.toPx()
      val maxExtra = 28.dp.toPx()

      if (isConnected || isConnecting) {
        listOf(pulse1, pulse2).forEach { progress ->
          val r = baseRadius + maxExtra * progress
          val alpha = (1f - progress) * if (isConnecting) 0.45f else 0.28f
          drawCircle(
            color = accentColor.copy(alpha = alpha),
            radius = r,
            style = Stroke(width = 2.dp.toPx()),
          )
        }
      } else {
        drawCircle(
          color = SlateOutline.copy(alpha = 0.55f),
          radius = baseRadius + 12.dp.toPx(),
          style = Stroke(width = 1.5.dp.toPx()),
        )
      }
    }

    // Main big circular Connect/Disconnect button
    Surface(
      shape = CircleShape,
      color = DeepNavySurface,
      shadowElevation = if (isConnected) 22.dp else 10.dp,
      modifier =
        Modifier.size(182.dp)
          .scale(buttonScale)
          .clip(CircleShape)
          .border(
            width = 3.dp,
            brush =
              Brush.linearGradient(
                colors =
                  listOf(
                    accentColor,
                    accentColor.copy(alpha = 0.35f),
                    accentColor,
                  )
              ),
            shape = CircleShape,
          )
          .clickable(
            enabled = connectionState != VpnConnectionState.DISCONNECTING,
            onClick = onClick,
          )
          .testTag("connect_button"),
    ) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(
              Brush.radialGradient(
                colors =
                  listOf(
                    accentColor.copy(alpha = if (isConnected) 0.22f else 0.10f),
                    DeepNavySurface,
                  )
              )
            ),
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Icon(
            imageVector = Icons.Rounded.PowerSettingsNew,
            contentDescription = buttonLabel,
            tint = accentColor,
            modifier = Modifier.size(56.dp),
          )
          Spacer(modifier = Modifier.height(10.dp))
          Text(
            text = buttonLabel,
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            letterSpacing = 1.6.sp,
            color = TextPrimary,
          )
        }
      }
    }
  }
}

@Composable
private fun ConnectionStatusSummary(
  connectionState: VpnConnectionState,
  connectedAtElapsedMs: Long?,
  activeServerName: String?,
  statusNote: String?,
  accentColor: Color,
) {
  var elapsedSeconds by remember(connectedAtElapsedMs, connectionState) { mutableLongStateOf(0L) }

  LaunchedEffect(connectedAtElapsedMs, connectionState) {
    if (connectionState == VpnConnectionState.CONNECTED && connectedAtElapsedMs != null) {
      while (true) {
        elapsedSeconds = ((SystemClock.elapsedRealtime() - connectedAtElapsedMs) / 1000L).coerceAtLeast(0L)
        delay(1000L)
      }
    } else {
      elapsedSeconds = 0L
    }
  }

  val statusText =
    when (connectionState) {
      VpnConnectionState.CONNECTED -> stringResource(R.string.status_connected)
      VpnConnectionState.CONNECTING ->
        if (!statusNote.isNullOrBlank()) statusNote else stringResource(R.string.status_connecting)
      VpnConnectionState.DISCONNECTING -> stringResource(R.string.status_disconnecting)
      VpnConnectionState.DISCONNECTED -> stringResource(R.string.status_disconnected)
      VpnConnectionState.ERROR -> "Connection Failed"
    }

  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier =
        Modifier.clip(RoundedCornerShape(50))
          .background(accentColor.copy(alpha = 0.12f))
          .border(1.dp, accentColor.copy(alpha = 0.3f), RoundedCornerShape(50))
          .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
      Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(accentColor))
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = statusText,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
        color = accentColor,
      )
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (connectionState == VpnConnectionState.CONNECTED) {
      Text(
        text = formatDuration(elapsedSeconds),
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        color = TextPrimary,
      )
      if (!activeServerName.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = activeServerName,
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    } else if (connectionState == VpnConnectionState.ERROR) {
      Text(
        text = "Please check your network and try again",
        style = MaterialTheme.typography.bodyMedium,
        color = TextSecondary,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    } else {
      Text(
        text =
          if (!activeServerName.isNullOrBlank()) {
            "Ready · $activeServerName"
          } else {
            "Select a server to begin"
          },
        style = MaterialTheme.typography.bodyMedium,
        color = TextSecondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun TelemetryBottomStrip(
  trafficStats: TrafficStats,
  selectedServer: VpnServer?,
  isConnected: Boolean,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    TelemetryCard(
      label = stringResource(R.string.upload_label),
      value = if (isConnected) formatSpeed(trafficStats.uplinkSpeedBps) else "0 B/s",
      subValue = if (isConnected) formatBytes(trafficStats.uplinkBytes) else "Total 0 B",
      icon = Icons.Rounded.ArrowUpward,
      tint = CyanPulse,
      modifier = Modifier.weight(1f),
    )
    TelemetryCard(
      label = stringResource(R.string.download_label),
      value = if (isConnected) formatSpeed(trafficStats.downlinkSpeedBps) else "0 B/s",
      subValue = if (isConnected) formatBytes(trafficStats.downlinkBytes) else "Total 0 B",
      icon = Icons.Rounded.ArrowDownward,
      tint = EmeraldShield,
      modifier = Modifier.weight(1f),
    )
    TelemetryCard(
      label = stringResource(R.string.latency_label),
      value = selectedServer?.latencyMs?.let { "$it ms" } ?: "—",
      subValue =
        when {
          selectedServer == null -> "Xray"
          selectedServer.isSlowDns -> "SlowDNS"
          else -> selectedServer.protocol.displayName
        },
      icon = Icons.Rounded.NetworkCheck,
      tint = AmberConnecting,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun TelemetryCard(
  label: String,
  value: String,
  subValue: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = DeepNavySurface,
    border = BorderStroke(1.dp, SlateOutline),
    modifier = modifier,
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = icon,
          contentDescription = label,
          tint = tint,
          modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
          maxLines = 1,
        )
      }
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = value,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
        color = TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = subValue,
        style = MaterialTheme.typography.labelSmall,
        color = TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private fun copyToClipboard(context: Context, text: String) {
  val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
  clipboard?.setPrimaryClip(ClipData.newPlainText("PAO Tunnel Link", text))
}

private fun shareText(context: Context, text: String, title: String) {
  val intent =
    Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_SUBJECT, title)
      putExtra(Intent.EXTRA_TEXT, text)
    }
  context.startActivity(Intent.createChooser(intent, "Share Config Link"))
}

private fun formatDuration(totalSeconds: Long): String {
  val hours = totalSeconds / 3600
  val minutes = (totalSeconds % 3600) / 60
  val seconds = totalSeconds % 60
  return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private fun formatBytes(bytes: Long): String {
  if (bytes < 1024) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
  val mb = kb / 1024.0
  if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
  val gb = mb / 1024.0
  return String.format(Locale.US, "%.2f GB", gb)
}

private fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"
