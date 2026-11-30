package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.vpn.crypto.ConfigCrypto
import com.example.vpn.data.ServerRepository
import com.example.vpn.model.SshTunnelMode
import com.example.vpn.model.VpnConnectionState
import com.example.vpn.model.VpnDnsPreset
import com.example.vpn.model.VpnRuntimeState
import com.example.vpn.model.VpnServer
import com.example.vpn.security.AdminModeManager
import com.example.vpn.security.DeviceIdManager
import com.example.vpn.security.SecretTapTracker
import com.example.vpn.security.SecurityGuard
import com.example.vpn.security.SecurityThreat
import com.example.vpn.service.VpnDebugLogStore
import com.example.vpn.service.VpnStateHolder
import com.example.vpn.service.XrayVpnService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class VersionUpdateNotice(
  val version: Int,
  val notice: String,
  val serverCount: Int,
)

@Immutable
data class MainUiState(
  val servers: List<VpnServer> = emptyList(),
  val selectedServer: VpnServer? = null,
  val runtimeState: VpnRuntimeState = VpnRuntimeState(),
  val isUpdatingServers: Boolean = false,
  val isPinging: Boolean = false,
  val lastUpdatedMs: Long? = null,
  val remoteVersion: Int = 0,
  val remoteNotice: String = "",
  val versionUpdateDialog: VersionUpdateNotice? = null,
  val securityWarning: SecurityThreat? = null,
  val hardwareLockError: String? = null,
  val deviceId: String = "",
  val statusBannerMessage: String? = null,
  val showImportDialog: Boolean = false,
  val showSettingsDialog: Boolean = false,
  val autoSyncOnLaunch: Boolean = true,
  val dnsPreset: VpnDnsPreset = VpnDnsPreset.CLOUDFLARE,
  val editingServer: VpnServer? = null,
  val exportingServer: VpnServer? = null,
  val isAdminMode: Boolean = false,
  val showAdminPasswordDialog: Boolean = false,
  val adminPasswordError: String? = null,
  val debugLogs: List<String> = emptyList(),
  val showDebugLogsDialog: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = ServerRepository(application.applicationContext)
  private val currentDeviceId: String = DeviceIdManager.getDeviceId(application.applicationContext)
  private val adminTapTracker = SecretTapTracker(requiredTaps = 5, windowMs = 2_500L)

  private data class TransientUiState(
    val isUpdatingServers: Boolean = false,
    val isPinging: Boolean = false,
    val versionUpdateDialog: VersionUpdateNotice? = null,
    val securityWarning: SecurityThreat? = null,
    val hardwareLockError: String? = null,
    val statusBannerMessage: String? = null,
    val showImportDialog: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val editingServer: VpnServer? = null,
    val exportingServer: VpnServer? = null,
    val isAdminMode: Boolean = false,
    val showAdminPasswordDialog: Boolean = false,
    val adminPasswordError: String? = null,
    val showDebugLogsDialog: Boolean = false,
  )

  private val transientState = MutableStateFlow(TransientUiState())

  private val syncMetadataFlow =
    combine(
      repository.lastUpdatedMsFlow,
      repository.remoteVersionFlow,
      repository.remoteNoticeFlow,
      repository.autoSyncOnLaunchFlow,
      repository.dnsPresetFlow,
    ) { lastUpdatedMs, version, notice, autoSync, dnsPreset ->
      SyncMeta(lastUpdatedMs, version, notice, autoSync, dnsPreset)
    }

  private data class SyncMeta(
    val lastUpdatedMs: Long?,
    val remoteVersion: Int,
    val remoteNotice: String,
    val autoSyncOnLaunch: Boolean,
    val dnsPreset: VpnDnsPreset,
  )

  private val runtimeWithLogsFlow =
    combine(VpnStateHolder.state, VpnDebugLogStore.logs) { runtime, logs ->
      runtime to logs
    }

  val uiState: StateFlow<MainUiState> =
    combine(
        repository.allServersFlow,
        repository.selectedServerIdFlow,
        syncMetadataFlow,
        runtimeWithLogsFlow,
        transientState,
      ) { servers, selectedId, syncMeta, (runtime, debugLogs), transient ->
        val selected = servers.firstOrNull { it.id == selectedId } ?: servers.firstOrNull()
        MainUiState(
          servers = servers,
          selectedServer = selected,
          runtimeState = runtime,
          isUpdatingServers = transient.isUpdatingServers,
          isPinging = transient.isPinging,
          lastUpdatedMs = syncMeta.lastUpdatedMs,
          remoteVersion = syncMeta.remoteVersion,
          remoteNotice = syncMeta.remoteNotice,
          versionUpdateDialog = transient.versionUpdateDialog,
          securityWarning = transient.securityWarning,
          hardwareLockError = transient.hardwareLockError,
          deviceId = currentDeviceId,
          statusBannerMessage = transient.statusBannerMessage,
          showImportDialog = transient.showImportDialog,
          showSettingsDialog = transient.showSettingsDialog,
          autoSyncOnLaunch = syncMeta.autoSyncOnLaunch,
          dnsPreset = syncMeta.dnsPreset,
          editingServer = transient.editingServer,
          exportingServer = transient.exportingServer,
          isAdminMode = transient.isAdminMode,
          showAdminPasswordDialog = transient.showAdminPasswordDialog,
          adminPasswordError = transient.adminPasswordError,
          debugLogs = debugLogs,
          showDebugLogsDialog = transient.showDebugLogsDialog,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(runtimeState = VpnStateHolder.state.value, deviceId = currentDeviceId),
      )

  private var syncedThisSession = false

  init {
    autoSyncOnLaunch()
  }

  fun syncOnAppForegroundIfNeeded() {
    if (!syncedThisSession) {
      autoSyncOnLaunch()
    }
  }

  private fun autoSyncOnLaunch() {
    viewModelScope.launch {
      if (!repository.isAutoSyncEnabled()) {
        return@launch
      }
      val currentConnection = VpnStateHolder.state.value.connectionState
      if (currentConnection != VpnConnectionState.DISCONNECTED &&
        currentConnection != VpnConnectionState.ERROR
      ) {
        return@launch
      }
      if (!repository.hasInternetConnectivity()) {
        return@launch
      }
      if (transientState.value.isUpdatingServers) return@launch

      transientState.update { it.copy(isUpdatingServers = true) }
      repository
        .updateServersFromRemote()
        .onSuccess { outcome ->
          syncedThisSession = true
          transientState.update { state ->
            state.copy(
              isUpdatingServers = false,
              versionUpdateDialog =
                if (outcome.isNewVersion) {
                  VersionUpdateNotice(
                    version = outcome.version,
                    notice = outcome.notice,
                    serverCount = outcome.serverCount,
                  )
                } else {
                  state.versionUpdateDialog
                },
            )
          }
        }
        .onFailure {
          // Offline / unreachable: silently continue using cached local servers
          transientState.update { it.copy(isUpdatingServers = false) }
        }
    }
  }

  fun updateServers() {
    if (transientState.value.isUpdatingServers) return
    viewModelScope.launch {
      transientState.update { it.copy(isUpdatingServers = true, statusBannerMessage = null) }
      repository
        .updateServersFromRemote()
        .onSuccess { outcome ->
          transientState.update { state ->
            state.copy(
              isUpdatingServers = false,
              statusBannerMessage = "Updated ${outcome.serverCount} servers from repository.",
              versionUpdateDialog =
                if (outcome.isNewVersion) {
                  VersionUpdateNotice(
                    version = outcome.version,
                    notice = outcome.notice,
                    serverCount = outcome.serverCount,
                  )
                } else {
                  state.versionUpdateDialog
                },
            )
          }
        }
        .onFailure { error ->
          transientState.update {
            it.copy(
              isUpdatingServers = false,
              statusBannerMessage = error.message ?: "Failed to fetch servers.",
            )
          }
        }
    }
  }

  fun dismissVersionUpdateDialog(version: Int) {
    transientState.update { it.copy(versionUpdateDialog = null) }
    viewModelScope.launch { repository.markVersionSeen(version) }
  }

  fun verifySecurityBeforeConnect(context: Context): Boolean {
    val threat = SecurityGuard.inspectDevice(context.applicationContext) ?: return true
    transientState.update {
      it.copy(
        securityWarning = threat,
        statusBannerMessage = threat.message,
      )
    }
    return false
  }

  fun dismissSecurityWarning() {
    transientState.update { it.copy(securityWarning = null) }
  }

  fun verifyHardwareLockBeforeConnect(server: VpnServer?): Boolean {
    if (server == null) return true
    if (ConfigCrypto.isConfigExpired(server)) {
      transientState.update {
        it.copy(
          hardwareLockError = ConfigCrypto.CONFIG_EXPIRED_ERROR,
          statusBannerMessage = ConfigCrypto.CONFIG_EXPIRED_ERROR,
        )
      }
      return false
    }
    if (DeviceIdManager.isAuthorizedForDevice(server.lockedDeviceId, currentDeviceId)) return true
    transientState.update {
      it.copy(
        hardwareLockError = DeviceIdManager.DEVICE_MISMATCH_ERROR,
        statusBannerMessage = DeviceIdManager.DEVICE_MISMATCH_ERROR,
      )
    }
    return false
  }

  fun dismissHardwareLockError() {
    transientState.update { it.copy(hardwareLockError = null) }
  }

  fun openSettingsDialog() {
    transientState.update { it.copy(showSettingsDialog = true) }
  }

  fun closeSettingsDialog() {
    transientState.update { it.copy(showSettingsDialog = false) }
  }

  fun setAutoSyncOnLaunch(enabled: Boolean) {
    viewModelScope.launch { repository.setAutoSyncOnLaunch(enabled) }
  }

  fun setDnsPreset(preset: VpnDnsPreset) {
    viewModelScope.launch { repository.setDnsPreset(preset) }
  }

  fun onSecretAdminTap(nowMs: Long = System.currentTimeMillis()) {
    if (adminTapTracker.registerTap(nowMs)) {
      if (transientState.value.isAdminMode) {
        transientState.update {
          it.copy(statusBannerMessage = "Admin Mode is already unlocked.")
        }
      } else {
        transientState.update {
          it.copy(showAdminPasswordDialog = true, adminPasswordError = null)
        }
      }
    }
  }

  fun submitAdminPassword(password: String) {
    if (AdminModeManager.verifyPassword(password)) {
      transientState.update {
        it.copy(
          isAdminMode = true,
          showAdminPasswordDialog = false,
          adminPasswordError = null,
          statusBannerMessage = "Admin Mode unlocked. Export VIP Config is now visible.",
        )
      }
    } else {
      transientState.update {
        it.copy(adminPasswordError = "Incorrect password. Access denied.")
      }
    }
  }

  fun dismissAdminPasswordDialog() {
    transientState.update {
      it.copy(showAdminPasswordDialog = false, adminPasswordError = null)
    }
  }

  fun lockAdminMode() {
    adminTapTracker.reset()
    transientState.update {
      it.copy(
        isAdminMode = false,
        exportingServer = null,
        showAdminPasswordDialog = false,
        adminPasswordError = null,
        showDebugLogsDialog = false,
        statusBannerMessage = "Admin Mode locked.",
      )
    }
  }

  fun openDebugLogsDialog() {
    if (!transientState.value.isAdminMode) return
    transientState.update { it.copy(showDebugLogsDialog = true) }
  }

  fun closeDebugLogsDialog() {
    transientState.update { it.copy(showDebugLogsDialog = false) }
  }

  fun clearDebugLogs() {
    VpnDebugLogStore.clear()
  }

  fun selectServer(server: VpnServer, context: Context) {
    viewModelScope.launch {
      repository.selectServer(server.id)
      val currentRuntime = VpnStateHolder.state.value
      if (currentRuntime.connectionState == VpnConnectionState.CONNECTED &&
        currentRuntime.activeServerId != server.id
      ) {
        if (!verifySecurityBeforeConnect(context)) {
          XrayVpnService.stopVpn(context.applicationContext)
          return@launch
        }
        if (!verifyHardwareLockBeforeConnect(server)) {
          XrayVpnService.stopVpn(context.applicationContext)
          return@launch
        }
        XrayVpnService.startVpn(context.applicationContext, server)
      }
    }
  }

  fun pingSelectedServer() {
    val server = uiState.value.selectedServer ?: return
    if (transientState.value.isPinging) return
    viewModelScope.launch {
      transientState.update { it.copy(isPinging = true) }
      val latency = repository.measureServerLatency(server)
      repository.updateServerLatency(server.id, latency)
      transientState.update {
        it.copy(
          isPinging = false,
          statusBannerMessage =
            if (latency != null) {
              "${server.name}: ${latency} ms"
            } else {
              "Server timed out during latency check."
            },
        )
      }
    }
  }

  fun openImportDialog() {
    transientState.update { it.copy(showImportDialog = true, editingServer = null) }
  }

  fun openEditServerDialog(server: VpnServer) {
    if (server.isLocked) {
      transientState.update { it.copy(statusBannerMessage = "Locked configs cannot be edited.") }
      return
    }
    transientState.update { it.copy(showImportDialog = true, editingServer = server) }
  }

  fun closeImportDialog() {
    transientState.update { it.copy(showImportDialog = false, editingServer = null) }
  }

  fun openExportDialog(server: VpnServer) {
    if (!transientState.value.isAdminMode) {
      transientState.update { it.copy(statusBannerMessage = "Export VIP Config is restricted to Admin Mode.") }
      return
    }
    if (server.isLocked) {
      transientState.update { it.copy(statusBannerMessage = "Locked configs cannot be shared or exported.") }
      return
    }
    transientState.update { it.copy(exportingServer = server) }
  }

  fun closeExportDialog() {
    transientState.update { it.copy(exportingServer = null) }
  }

  fun importConfigFromUri(uri: Uri) {
    viewModelScope.launch {
      repository
        .importConfigFromUri(uri)
        .onSuccess { server ->
          val lockTag = if (server.isLocked) " (Locked)" else ""
          transientState.update {
            it.copy(
              showImportDialog = false,
              editingServer = null,
              statusBannerMessage = "Imported ${server.protocol.displayName}$lockTag: ${server.name}",
            )
          }
        }
        .onFailure { error ->
          val msg = error.message ?: "Unable to import selected config file."
          val isDeviceMismatch = msg == DeviceIdManager.DEVICE_MISMATCH_ERROR
          transientState.update {
            it.copy(
              hardwareLockError = if (isDeviceMismatch) msg else it.hardwareLockError,
              statusBannerMessage = msg,
            )
          }
        }
    }
  }

  fun importCustomServer(rawLink: String) {
    viewModelScope.launch {
      repository
        .addCustomServer(rawLink)
        .onSuccess { server ->
          val lockTag = if (server.isLocked) " (Locked)" else ""
          transientState.update {
            it.copy(
              showImportDialog = false,
              editingServer = null,
              statusBannerMessage = "Imported ${server.protocol.displayName}$lockTag: ${server.name}",
            )
          }
        }
        .onFailure { error ->
          val msg = error.message ?: "Invalid VLESS, VMess, SSH, or locked link."
          val isDeviceMismatch = msg == DeviceIdManager.DEVICE_MISMATCH_ERROR
          transientState.update {
            it.copy(
              showImportDialog = if (isDeviceMismatch) false else it.showImportDialog,
              hardwareLockError = if (isDeviceMismatch) msg else it.hardwareLockError,
              statusBannerMessage = msg,
            )
          }
        }
    }
  }

  fun addSshServer(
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
  ) {
    viewModelScope.launch {
      repository
        .addSshServer(
          name = name,
          host = host,
          port = port,
          username = username,
          password = password,
          payload = payload,
          httpProxy = httpProxy,
          sshTunnelMode = sshTunnelMode,
          slowDnsServerIp = slowDnsServerIp,
          slowDnsNameserver = slowDnsNameserver,
          slowDnsPublicKey = slowDnsPublicKey,
          editingServerId = editingServerId,
        )
        .onSuccess { server ->
          val label = if (server.isSlowDns) "SlowDNS" else "SSH"
          transientState.update {
            it.copy(
              showImportDialog = false,
              editingServer = null,
              statusBannerMessage =
                if (editingServerId != null) {
                  "Updated $label Server: ${server.name}"
                } else {
                  "Added $label Server: ${server.name}"
                },
            )
          }
        }
        .onFailure { error ->
          transientState.update {
            it.copy(statusBannerMessage = error.message ?: "Invalid SSH / SlowDNS server settings.")
          }
        }
    }
  }

  fun addZivpnServer(
    name: String,
    host: String,
    portRange: String,
    password: String,
    obfs: String,
    upMbps: Int,
    downMbps: Int,
    recvWindow: Int,
    editingServerId: String?,
  ) {
    viewModelScope.launch {
      repository
        .addZivpnServer(
          name = name,
          host = host,
          portRange = portRange,
          password = password,
          obfs = obfs,
          upMbps = upMbps,
          downMbps = downMbps,
          recvWindow = recvWindow,
          editingServerId = editingServerId,
        )
        .onSuccess { server ->
          transientState.update {
            it.copy(
              showImportDialog = false,
              editingServer = null,
              statusBannerMessage =
                if (editingServerId != null) {
                  "Updated ZIVPN UDP Server: ${server.name}"
                } else {
                  "Added ZIVPN UDP Server: ${server.name}"
                },
            )
          }
        }
        .onFailure { error ->
          transientState.update {
            it.copy(statusBannerMessage = error.message ?: "Invalid ZIVPN UDP settings.")
          }
        }
    }
  }

  fun showBannerMessage(message: String) {
    transientState.update { it.copy(statusBannerMessage = message) }
  }

  fun deleteCustomServer(serverId: String) {
    viewModelScope.launch { repository.deleteCustomServer(serverId) }
  }

  fun startSelectedVpn(context: Context) {
    if (!verifySecurityBeforeConnect(context)) {
      return
    }
    val server = uiState.value.selectedServer
    if (server == null) {
      transientState.update {
        it.copy(statusBannerMessage = "Please tap Update Servers or import a server first.")
      }
      return
    }
    if (!verifyHardwareLockBeforeConnect(server)) {
      return
    }
    VpnStateHolder.clearError()
    XrayVpnService.startVpn(context.applicationContext, server)
  }

  fun disconnectVpn(context: Context) {
    XrayVpnService.stopVpn(context.applicationContext)
  }

  fun dismissBannerMessage() {
    transientState.update { it.copy(statusBannerMessage = null) }
    VpnStateHolder.clearError()
  }
}
