package com.example.vpn.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.vpn.core.XrayCoreAdapterImpl
import com.example.vpn.core.XrayCoreEvents
import com.example.vpn.crypto.ConfigCrypto
import com.example.vpn.data.ServerRepository
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.parser.VpnLinkParser
import com.example.vpn.parser.XrayConfigBuilder
import com.example.vpn.security.DeviceIdManager
import com.example.vpn.security.SecurityGuard
import com.example.vpn.ssh.SlowDnsManager
import com.example.vpn.ssh.SshTunnelManager
import com.example.vpn.zivpn.ZivpnManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class XrayVpnService : VpnService() {

  companion object {
    const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
    const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
    const val EXTRA_SERVER_JSON = "extra_server_json"

    private const val CHANNEL_ID = "pao_tunnel_vpn_channel"
    private const val NOTIFICATION_ID = 1001

    fun startVpn(context: Context, server: VpnServer) {
      val intent =
        Intent(context, XrayVpnService::class.java).apply {
          action = ACTION_CONNECT
          putExtra(EXTRA_SERVER_JSON, VpnLinkParser.toStorageJson(listOf(server)))
        }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }

    fun stopVpn(context: Context) {
      val intent =
        Intent(context, XrayVpnService::class.java).apply { action = ACTION_DISCONNECT }
      context.startService(intent)
    }
  }

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var vpnInterface: ParcelFileDescriptor? = null
  private var statsJob: Job? = null
  private var coreJob: Job? = null

  override fun onCreate() {
    super.onCreate()
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_DISCONNECT -> {
        disconnectAndStop()
        return START_NOT_STICKY
      }
      ACTION_CONNECT -> {
        val rawJson = intent.getStringExtra(EXTRA_SERVER_JSON).orEmpty()
        val server = VpnLinkParser.fromStorageJson(rawJson).firstOrNull()
        if (server == null) {
          VpnStateHolder.setDisconnected("Invalid server configuration.")
          stopSelf()
          return START_NOT_STICKY
        }
        startForegroundNotification(server.name, connecting = true)
        connectServer(server)
        return START_STICKY
      }
      else -> return START_NOT_STICKY
    }
  }

  private fun connectServer(server: VpnServer) {
    coreJob?.cancel()
    statsJob?.cancel()

    VpnStateHolder.setConnecting(server.id, server.name)

    coreJob =
      serviceScope.launch {
        runCatching {
            XrayCoreAdapterImpl.stop()
            SshTunnelManager.stop()
            SlowDnsManager.stop()
            ZivpnManager.stop()
            runCatching { vpnInterface?.close() }
            vpnInterface = null

            val threat = SecurityGuard.inspectDevice(applicationContext)
            if (threat != null) {
              error(threat.message)
            }

            val currentDeviceId = DeviceIdManager.getDeviceId(applicationContext)
            if (ConfigCrypto.isConfigExpired(server)) {
              error(ConfigCrypto.CONFIG_EXPIRED_ERROR)
            }
            if (!DeviceIdManager.isAuthorizedForDevice(server.lockedDeviceId, currentDeviceId)) {
              error(DeviceIdManager.DEVICE_MISMATCH_ERROR)
            }

            VpnDebugLogStore.append(
              "VPN",
              "Connecting ${server.name} (${server.protocol.name}, slowDns=${server.isSlowDns})",
            )

            if (!XrayCoreAdapterImpl.isCoreAvailable) {
              error(
                "Xray Core (libv2ray.aar) is not bundled in this local preview build. Build the APK via GitHub Actions to include AndroidLibXrayLite."
              )
            }

            runCatching {
              Os.setenv("xray.vless.allow_insecure", "1", true)
              Os.setenv("XRAY_VLESS_ALLOW_INSECURE", "1", true)
              Os.setenv("xray.vless.allowInsecure", "true", true)
              Os.setenv("XRAY_VLESS_ALLOWINSECURE", "true", true)
            }
            XrayCoreAdapterImpl.initCoreEnv(filesDir.absolutePath)

            val isSsh = server.protocol == VpnProtocol.SSH
            val isSlowDns = server.isSlowDns
            val isZivpn = server.protocol == VpnProtocol.ZIVPN
            if (isSsh) {
              if (isSlowDns) {
                SlowDnsManager.start(applicationContext, server).getOrThrow()
              }
              SshTunnelManager.start(server, SshTunnelManager.DEFAULT_LOCAL_SOCKS_PORT)
                .getOrThrow()
            } else if (isZivpn) {
              ZivpnManager.start(applicationContext, server, ZivpnManager.LOCAL_SOCKS_PORT)
                .getOrThrow()
            }

            val dnsPreset = ServerRepository(applicationContext).getDnsPreset()
            val tunPfd =
              Builder()
                .setSession(server.name)
                .setMtu(1500)
                .addAddress("172.19.0.1", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(dnsPreset.primaryDns)
                .addDnsServer(dnsPreset.secondaryDns)
                .apply {
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setMetered(false)
                  }
                  runCatching { addDisallowedApplication(packageName) }
                    .onSuccess {
                      VpnDebugLogStore.append(
                        "VPN",
                        "Excluded $packageName from TUN (UDP loop prevention active)",
                      )
                    }
                    .onFailure { err ->
                      VpnDebugLogStore.append(
                        "VPN-WARN",
                        "addDisallowedApplication($packageName) failed: ${err.message}",
                      )
                    }
                }
                .establish()
                ?: error("Failed to establish Android VPN interface.")

            vpnInterface = tunPfd
            val localSocksPort =
              if (isZivpn) ZivpnManager.LOCAL_SOCKS_PORT else SshTunnelManager.DEFAULT_LOCAL_SOCKS_PORT
            val configJson =
              XrayConfigBuilder.buildConfig(
                server = server,
                enableTunInbound = true,
                sshLocalSocksPort = localSocksPort,
              )

            val result =
              XrayCoreAdapterImpl.start(
                configJson = configJson,
                tunFd = tunPfd.fd,
                events =
                  object : XrayCoreEvents {
                    override fun onCoreStarted() {
                      VpnDebugLogStore.append("Xray", "Core started for ${server.name}")
                      VpnStateHolder.setConnected(
                        serverId = server.id,
                        serverName = server.name,
                        connectedAtElapsedMs = SystemClock.elapsedRealtime(),
                      )
                      startForegroundNotification(server.name, connecting = false)
                      startTrafficPolling(isSsh, isSlowDns, isZivpn)
                    }

                    override fun onCoreStopped() {
                      VpnDebugLogStore.append("Xray", "Core stopped")
                      statsJob?.cancel()
                    }

                    override fun onCoreLog(code: Long, message: String) {
                      VpnDebugLogStore.append("Xray:$code", message)
                    }
                  },
              )

            result.getOrThrow()

            // Ensure connected state is reflected if startLoop returns synchronously
            if (XrayCoreAdapterImpl.isRunning &&
              VpnStateHolder.state.value.connectionState !=
                com.example.vpn.model.VpnConnectionState.CONNECTED
            ) {
              VpnStateHolder.setConnected(
                serverId = server.id,
                serverName = server.name,
                connectedAtElapsedMs = SystemClock.elapsedRealtime(),
              )
              startForegroundNotification(server.name, connecting = false)
              startTrafficPolling(isSsh, isSlowDns, isZivpn)
            }
          }
          .onFailure { error ->
            val errMsg = error.message ?: error.javaClass.simpleName
            VpnDebugLogStore.append("ERROR", errMsg)
            val zivpnDiag =
              if (server.protocol == VpnProtocol.ZIVPN) {
                ZivpnManager.buildCurrentDiagnosticSnapshot(errMsg)
              } else {
                null
              }
            runCatching { vpnInterface?.close() }
            vpnInterface = null
            XrayCoreAdapterImpl.stop()
            SshTunnelManager.stop()
            SlowDnsManager.stop()
            ZivpnManager.stop()
            VpnStateHolder.setDisconnected(
              errorMessage = "Connection Failed",
              zivpnDiagnosticError = zivpnDiag,
            )
            stopForegroundCompat()
            stopSelf()
          }
      }
  }

  private fun startTrafficPolling(isSsh: Boolean, isSlowDns: Boolean, isZivpn: Boolean) {
    statsJob?.cancel()
    statsJob =
      serviceScope.launch {
        while (
          isActive &&
            XrayCoreAdapterImpl.isRunning &&
            (!isSsh || SshTunnelManager.isRunning) &&
            (!isSlowDns || SlowDnsManager.isRunning) &&
            (!isZivpn || ZivpnManager.isRunning)
        ) {
          val (up, down) =
            if (isSsh) {
              SshTunnelManager.queryTrafficDelta()
            } else {
              XrayCoreAdapterImpl.queryTrafficDelta()
            }
          VpnStateHolder.updateTrafficStats(up, down)
          delay(1000L)
        }
        if (
          isActive &&
            ((isSsh && !SshTunnelManager.isRunning) ||
              (isSlowDns && !SlowDnsManager.isRunning) ||
              (isZivpn && !ZivpnManager.isRunning))
        ) {
          val diag =
            if (isZivpn && !ZivpnManager.isRunning) {
              val msg = "ZIVPN Hysteria process stopped unexpectedly during session."
              VpnDebugLogStore.append("ERROR", msg)
              ZivpnManager.buildCurrentDiagnosticSnapshot(msg)
            } else {
              null
            }
          disconnectAndStop("Connection Failed", zivpnDiagnosticError = diag)
        }
      }
  }

  private fun disconnectAndStop(
    errorMessage: String? = null,
    zivpnDiagnosticError: String? = null,
  ) {
    VpnStateHolder.setDisconnecting()
    statsJob?.cancel()
    coreJob?.cancel()
    serviceScope.launch {
      XrayCoreAdapterImpl.stop()
      SshTunnelManager.stop()
      SlowDnsManager.stop()
      ZivpnManager.stop()
      runCatching { vpnInterface?.close() }
      vpnInterface = null
      VpnStateHolder.setDisconnected(
        errorMessage = errorMessage,
        zivpnDiagnosticError = zivpnDiagnosticError,
      )
      stopForegroundCompat()
      stopSelf()
    }
  }

  override fun onRevoke() {
    disconnectAndStop()
    super.onRevoke()
  }

  override fun onDestroy() {
    statsJob?.cancel()
    coreJob?.cancel()
    XrayCoreAdapterImpl.stop()
    SshTunnelManager.stop()
    SlowDnsManager.stop()
    ZivpnManager.stop()
    runCatching { vpnInterface?.close() }
    vpnInterface = null
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java)
      val channel =
        NotificationChannel(
            CHANNEL_ID,
            getString(R.string.vpn_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          )
          .apply {
            description = getString(R.string.vpn_notification_channel_desc)
            setShowBadge(false)
          }
      manager.createNotificationChannel(channel)
    }
  }

  private fun startForegroundNotification(serverName: String, connecting: Boolean) {
    val notification = buildNotification(serverName, connecting)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun buildNotification(serverName: String, connecting: Boolean): Notification {
    val openIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    val disconnectIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, XrayVpnService::class.java).apply { action = ACTION_DISCONNECT },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    val title =
      if (connecting) "Connecting to $serverName…" else "PAO Tunnel · $serverName"
    val content =
      if (connecting) "Initializing Xray Core TUN interface" else "Traffic protected via Xray Core"

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(title)
      .setContentText(content)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openIntent)
      .addAction(
        android.R.drawable.ic_menu_close_clear_cancel,
        getString(R.string.vpn_notification_disconnect),
        disconnectIntent,
      )
      .build()
  }

  private fun stopForegroundCompat() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION") stopForeground(true)
    }
  }
}
