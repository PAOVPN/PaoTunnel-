package com.example.vpn.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.system.Os
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.vpn.core.XrayCoreAdapterImpl
import com.example.vpn.core.XrayCoreEvents
import com.example.vpn.crypto.ConfigCrypto
import com.example.vpn.data.ServerRepository
import com.example.vpn.model.VpnConnectionState
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.parser.VpnLinkParser
import com.example.vpn.parser.XrayConfigBuilder
import com.example.vpn.security.DeviceIdManager
import com.example.vpn.security.SecurityGuard
import com.example.vpn.ssh.SlowDnsManager
import com.example.vpn.ssh.SshTunnelManager
import com.example.vpn.zivpn.ZivpnManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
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

    const val MAX_RECONNECT_ATTEMPTS = 5
    private val RECONNECT_DELAYS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 12_000L, 15_000L)

    private const val CHANNEL_ID = "pao_tunnel_vpn_channel"
    private const val NOTIFICATION_ID = 1001
    private const val SERVICE_PREFS = "pao_vpn_service_state"
    private const val KEY_ACTIVE_SERVER_JSON = "active_server_json"
    private const val WAKE_LOCK_TAG = "PAOVpn::TunnelWakeLock"

    fun reconnectDelayMs(attempt: Int): Long {
      if (attempt <= 0) return RECONNECT_DELAYS_MS.first()
      val idx = (attempt - 1).coerceIn(0, RECONNECT_DELAYS_MS.lastIndex)
      return RECONNECT_DELAYS_MS[idx]
    }

    fun isFatalNonRetryableError(message: String?): Boolean {
      val msg = message.orEmpty().lowercase()
      if (msg.isEmpty()) return false
      return msg.contains("security warning") ||
        msg.contains("packet sniffer") ||
        msg.contains("root") ||
        msg.contains("expired") ||
        msg.contains("device id") ||
        msg.contains("hardware id") ||
        msg.contains("not bundled") ||
        msg.contains("binary missing") ||
        msg.contains("not found in native library") ||
        msg.contains("invalid server configuration") ||
        msg.contains("failed to establish android vpn interface")
    }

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
  private var wakeLock: PowerManager.WakeLock? = null
  private var statsJob: Job? = null
  private var coreJob: Job? = null

  private val userRequestedDisconnect = AtomicBoolean(false)
  private val isTearingDown = AtomicBoolean(false)
  private val isReconnecting = AtomicBoolean(false)
  private val hasConnectedInSession = AtomicBoolean(false)
  private val reconnectLock = Any()
  private val wakeLockMutex = Any()

  @Volatile
  private var currentServer: VpnServer? = null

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
          clearPersistedServer()
          VpnStateHolder.setDisconnected("Invalid server configuration.")
          stopSelf()
          return START_NOT_STICKY
        }
        userRequestedDisconnect.set(false)
        hasConnectedInSession.set(false)
        isReconnecting.set(false)
        currentServer = server
        persistActiveServer(rawJson)
        acquireWakeLock()
        startForegroundNotification(server.name, connecting = true)
        connectServer(server, fromStickyRestart = false)
        return START_STICKY
      }
      null -> {
        // Android restarted START_STICKY service after low-memory kill while VPN was active
        val savedJson = loadPersistedServerJson()
        val savedServer = VpnLinkParser.fromStorageJson(savedJson).firstOrNull()
        if (savedServer == null || userRequestedDisconnect.get()) {
          stopForegroundCompat()
          stopSelf()
          return START_NOT_STICKY
        }
        VpnDebugLogStore.append("VPN", "Service restarted by OS — restoring ${savedServer.name}")
        hasConnectedInSession.set(true)
        isReconnecting.set(false)
        currentServer = savedServer
        acquireWakeLock()
        startForegroundNotification(
          serverName = savedServer.name,
          connecting = true,
          statusOverride = "Restoring VPN tunnel…",
        )
        connectServer(savedServer, fromStickyRestart = true)
        return START_STICKY
      }
      else -> return START_NOT_STICKY
    }
  }

  private fun connectServer(server: VpnServer, fromStickyRestart: Boolean) {
    coreJob?.cancel()
    statsJob?.cancel()

    VpnStateHolder.setConnecting(
      serverId = server.id,
      serverName = server.name,
      statusNote = if (fromStickyRestart) "Restoring VPN tunnel…" else null,
    )

    coreJob =
      serviceScope.launch {
        val initialResult = runCatching { performSingleConnect(server) }
        initialResult
          .onSuccess {
            hasConnectedInSession.set(true)
          }
          .onFailure { error ->
            if (error is CancellationException || userRequestedDisconnect.get()) {
              return@launch
            }
            val errMsg = error.message ?: error.javaClass.simpleName
            VpnDebugLogStore.append("ERROR", errMsg)

            if (fromStickyRestart && !isFatalNonRetryableError(errMsg)) {
              runAutoReconnectLoop(server, initialReason = errMsg)
            } else {
              failAndStop(server, errMsg)
            }
          }
      }
  }

  private suspend fun performSingleConnect(server: VpnServer) {
    teardownTunnelsOnly()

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
      SshTunnelManager.start(server, SshTunnelManager.DEFAULT_LOCAL_SOCKS_PORT).getOrThrow()
    } else if (isZivpn) {
      ZivpnManager.start(applicationContext, server, ZivpnManager.LOCAL_SOCKS_PORT).getOrThrow()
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
                "Excluded $packageName from TUN (loop prevention active)",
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
              onTunnelConnected(server, isSsh, isSlowDns, isZivpn)
            }

            override fun onCoreStopped() {
              VpnDebugLogStore.append("Xray", "Core stopped")
              statsJob?.cancel()
              if (!isTearingDown.get() &&
                !userRequestedDisconnect.get() &&
                hasConnectedInSession.get()
              ) {
                triggerAutoReconnect(server, "Xray core stopped unexpectedly")
              }
            }

            override fun onCoreLog(code: Long, message: String) {
              VpnDebugLogStore.append("Xray:$code", message)
            }
          },
      )

    result.getOrThrow()

    // Ensure connected state is reflected if startLoop returns synchronously
    if (XrayCoreAdapterImpl.isRunning &&
      VpnStateHolder.state.value.connectionState != VpnConnectionState.CONNECTED
    ) {
      onTunnelConnected(server, isSsh, isSlowDns, isZivpn)
    }
  }

  private fun onTunnelConnected(
    server: VpnServer,
    isSsh: Boolean,
    isSlowDns: Boolean,
    isZivpn: Boolean,
  ) {
    hasConnectedInSession.set(true)
    isReconnecting.set(false)
    acquireWakeLock()
    VpnStateHolder.setConnected(
      serverId = server.id,
      serverName = server.name,
      connectedAtElapsedMs = SystemClock.elapsedRealtime(),
    )
    startForegroundNotification(server.name, connecting = false)
    startTrafficPolling(server, isSsh, isSlowDns, isZivpn)
  }

  private fun startTrafficPolling(
    server: VpnServer,
    isSsh: Boolean,
    isSlowDns: Boolean,
    isZivpn: Boolean,
  ) {
    statsJob?.cancel()
    statsJob =
      serviceScope.launch {
        while (
          isActive &&
            !userRequestedDisconnect.get() &&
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

        if (isActive && !userRequestedDisconnect.get() && !isTearingDown.get()) {
          val reason =
            when {
              isSlowDns && !SlowDnsManager.isRunning -> "SlowDNS resolver stopped unexpectedly"
              isSsh && !SshTunnelManager.isRunning -> "SSH tunnel connection dropped"
              isZivpn && !ZivpnManager.isRunning -> "ZIVPN Hysteria process stopped unexpectedly"
              !XrayCoreAdapterImpl.isRunning -> "Xray core stopped unexpectedly"
              else -> "Tunnel connection dropped"
            }
          VpnDebugLogStore.append("VPN-DROP", reason)
          triggerAutoReconnect(server, reason)
        }
      }
  }

  private fun triggerAutoReconnect(server: VpnServer, reason: String) {
    synchronized(reconnectLock) {
      if (userRequestedDisconnect.get() || !isReconnecting.compareAndSet(false, true)) {
        return
      }
      coreJob?.cancel()
      statsJob?.cancel()
      coreJob =
        serviceScope.launch {
          runAutoReconnectLoop(server, initialReason = reason)
        }
    }
  }

  private suspend fun runAutoReconnectLoop(server: VpnServer, initialReason: String) {
    var lastErrorMessage = initialReason
    try {
      for (attempt in 1..MAX_RECONNECT_ATTEMPTS) {
        if (userRequestedDisconnect.get()) return

        val statusLabel = "Reconnecting ($attempt/$MAX_RECONNECT_ATTEMPTS)…"
        val delayMs = reconnectDelayMs(attempt)
        VpnDebugLogStore.append(
          "VPN-RECONNECT",
          "$lastErrorMessage — $statusLabel (wait ${delayMs / 1000}s)",
        )
        VpnStateHolder.setConnecting(
          serverId = server.id,
          serverName = server.name,
          statusNote = statusLabel,
        )
        startForegroundNotification(
          serverName = server.name,
          connecting = true,
          statusOverride = statusLabel,
        )

        teardownTunnelsOnly()
        delay(delayMs)
        if (userRequestedDisconnect.get()) return

        waitForPhysicalNetworkIfOffline(maxWaitMs = 20_000L)
        if (userRequestedDisconnect.get()) return

        val attemptResult = runCatching { performSingleConnect(server) }
        if (attemptResult.isSuccess) {
          VpnDebugLogStore.append("VPN-RECONNECT", "Reconnected successfully on attempt $attempt")
          return
        }

        val err = attemptResult.exceptionOrNull()
        if (err is CancellationException || userRequestedDisconnect.get()) return
        lastErrorMessage = err?.message ?: err?.javaClass?.simpleName ?: "Reconnect failed"
        VpnDebugLogStore.append("VPN-RECONNECT", "Attempt $attempt failed: $lastErrorMessage")

        if (isFatalNonRetryableError(lastErrorMessage)) {
          break
        }
      }
    } finally {
      isReconnecting.set(false)
    }

    if (!userRequestedDisconnect.get()) {
      failAndStop(server, lastErrorMessage)
    }
  }

  private suspend fun waitForPhysicalNetworkIfOffline(maxWaitMs: Long) {
    if (hasPhysicalNetworkConnectivity()) return
    VpnDebugLogStore.append("VPN-RECONNECT", "Network offline — waiting for connection restoration…")
    val deadline = SystemClock.elapsedRealtime() + maxWaitMs
    while (!userRequestedDisconnect.get() && SystemClock.elapsedRealtime() < deadline) {
      if (hasPhysicalNetworkConnectivity()) {
        delay(600L) // brief settle delay after network handoff
        return
      }
      delay(1_000L)
    }
  }

  private fun hasPhysicalNetworkConnectivity(): Boolean {
    return runCatching {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
          ?: return false
        @Suppress("DEPRECATION")
        cm.allNetworks.any { network ->
          val caps = cm.getNetworkCapabilities(network) ?: return@any false
          !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
      }
      .getOrDefault(false)
  }

  private fun failAndStop(server: VpnServer, errMsg: String) {
    val zivpnDiag =
      if (server.protocol == VpnProtocol.ZIVPN) {
        ZivpnManager.buildCurrentDiagnosticSnapshot(errMsg)
      } else {
        null
      }
    clearPersistedServer()
    teardownTunnelsOnly()
    releaseWakeLock()
    VpnStateHolder.setDisconnected(
      errorMessage = "Connection Failed",
      zivpnDiagnosticError = zivpnDiag,
    )
    stopForegroundCompat()
    stopSelf()
  }

  private fun teardownTunnelsOnly() {
    isTearingDown.set(true)
    try {
      XrayCoreAdapterImpl.stop()
      SshTunnelManager.stop()
      SlowDnsManager.stop()
      ZivpnManager.stop()
      runCatching { vpnInterface?.close() }
      vpnInterface = null
    } finally {
      isTearingDown.set(false)
    }
  }

  private fun disconnectAndStop(
    errorMessage: String? = null,
    zivpnDiagnosticError: String? = null,
  ) {
    userRequestedDisconnect.set(true)
    isReconnecting.set(false)
    hasConnectedInSession.set(false)
    clearPersistedServer()
    VpnStateHolder.setDisconnecting()
    statsJob?.cancel()
    coreJob?.cancel()
    serviceScope.launch {
      teardownTunnelsOnly()
      releaseWakeLock()
      VpnStateHolder.setDisconnected(
        errorMessage = errorMessage,
        zivpnDiagnosticError = zivpnDiagnosticError,
      )
      stopForegroundCompat()
      stopSelf()
    }
  }

  private fun acquireWakeLock() {
    synchronized(wakeLockMutex) {
      val lock =
        wakeLock
          ?: run {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
              setReferenceCounted(false)
            }.also { wakeLock = it }
          }
      runCatching {
          if (!lock.isHeld) {
            lock.acquire()
            VpnDebugLogStore.append("VPN", "Acquired PARTIAL_WAKE_LOCK")
          }
        }
        .onFailure { err ->
          VpnDebugLogStore.append("VPN-WARN", "WakeLock acquire failed: ${err.message}")
        }
    }
  }

  private fun releaseWakeLock() {
    synchronized(wakeLockMutex) {
      runCatching {
        wakeLock?.let { lock ->
          if (lock.isHeld) {
            lock.release()
            VpnDebugLogStore.append("VPN", "Released PARTIAL_WAKE_LOCK")
          }
        }
      }
      wakeLock = null
    }
  }

  private fun persistActiveServer(serverJson: String) {
    runCatching {
      getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_ACTIVE_SERVER_JSON, serverJson)
        .apply()
    }
  }

  private fun loadPersistedServerJson(): String {
    return runCatching {
        getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
          .getString(KEY_ACTIVE_SERVER_JSON, "")
          .orEmpty()
      }
      .getOrDefault("")
  }

  private fun clearPersistedServer() {
    runCatching {
      getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
        .edit()
        .remove(KEY_ACTIVE_SERVER_JSON)
        .apply()
    }
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    if (!userRequestedDisconnect.get() && currentServer != null) {
      VpnDebugLogStore.append("VPN", "App task removed — foreground VPN service remains active")
    }
    super.onTaskRemoved(rootIntent)
  }

  override fun onRevoke() {
    disconnectAndStop()
    super.onRevoke()
  }

  override fun onDestroy() {
    statsJob?.cancel()
    coreJob?.cancel()
    teardownTunnelsOnly()
    releaseWakeLock()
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
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
          }
      manager.createNotificationChannel(channel)
    }
  }

  private fun startForegroundNotification(
    serverName: String,
    connecting: Boolean,
    statusOverride: String? = null,
  ) {
    val notification = buildNotification(serverName, connecting, statusOverride)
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

  private fun buildNotification(
    serverName: String,
    connecting: Boolean,
    statusOverride: String? = null,
  ): Notification {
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
      if (connecting) "Connecting to $serverName…" else "PAO VPN · $serverName"
    val content =
      when {
        !statusOverride.isNullOrBlank() -> statusOverride
        connecting -> "Initializing secure tunnel interface"
        else -> "Protected · Background Keep-Alive active"
      }

    val notification =
      NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(title)
        .setContentText(content)
        .setOngoing(true)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setUsesChronometer(!connecting)
        .setContentIntent(openIntent)
        .addAction(
          android.R.drawable.ic_menu_close_clear_cancel,
          getString(R.string.vpn_notification_disconnect),
          disconnectIntent,
        )
        .build()
    notification.flags =
      notification.flags or Notification.FLAG_NO_CLEAR or Notification.FLAG_ONGOING_EVENT
    return notification
  }

  private fun stopForegroundCompat() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION") stopForeground(true)
    }
  }
}
