package com.example.vpn.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.vpn.core.XrayCoreAdapterImpl
import com.example.vpn.crypto.ConfigCrypto
import com.example.vpn.model.SshTunnelMode
import com.example.vpn.model.VpnDnsPreset
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import android.net.Uri
import com.example.vpn.parser.ConfigUriReader
import com.example.vpn.parser.VpnLinkParser
import com.example.vpn.parser.XrayConfigBuilder
import com.example.vpn.security.DeviceIdManager
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request

internal val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(name = "pao_tunnel_prefs")

data class RemoteUpdateOutcome(
  val serverCount: Int,
  val version: Int,
  val notice: String,
  val isNewVersion: Boolean,
)

class ServerRepository(private val context: Context) {

  companion object {
    const val REMOTE_SERVERS_GITHUB_URL =
      "https://github.com/PAOVPN/PAO-TM-VPN/blob/main/pao_ads_v1.json"
    const val REMOTE_SERVERS_URL =
      "https://raw.githubusercontent.com/PAOVPN/PAO-TM-VPN/main/pao_ads_v1.json"

    fun toRawGitHubUrl(url: String): String {
      val trimmed = url.trim()
      val blobRegex = Regex("""^https?://github\.com/([^/]+)/([^/]+)/blob/(.+)$""")
      val match = blobRegex.matchEntire(trimmed)
      return if (match != null) {
        val (owner, repo, branchAndPath) = match.destructured
        "https://raw.githubusercontent.com/$owner/$repo/$branchAndPath"
      } else {
        trimmed
      }
    }

    private val KEY_REMOTE_SERVERS = stringPreferencesKey("remote_servers_json")
    private val KEY_CUSTOM_SERVERS = stringPreferencesKey("custom_servers_json")
    private val KEY_SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
    private val KEY_LAST_UPDATED_MS = longPreferencesKey("last_updated_ms")
    private val KEY_REMOTE_VERSION = intPreferencesKey("remote_version")
    private val KEY_REMOTE_NOTICE = stringPreferencesKey("remote_notice")
    private val KEY_LAST_SEEN_VERSION = intPreferencesKey("last_seen_remote_version")
    private val KEY_AUTO_SYNC_ON_LAUNCH = booleanPreferencesKey("auto_sync_on_launch")
    private val KEY_DNS_PRESET = stringPreferencesKey("vpn_dns_preset")
  }

  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()

  val remoteServersFlow: Flow<List<VpnServer>> =
    context.vpnDataStore.data.map { prefs ->
      VpnLinkParser.fromStorageJson(prefs[KEY_REMOTE_SERVERS].orEmpty())
    }

  val customServersFlow: Flow<List<VpnServer>> =
    context.vpnDataStore.data.map { prefs ->
      VpnLinkParser.fromStorageJson(prefs[KEY_CUSTOM_SERVERS].orEmpty())
    }

  val allServersFlow: Flow<List<VpnServer>> =
    combine(customServersFlow, remoteServersFlow) { custom, remote ->
      (custom + remote).distinctBy { it.id }
    }

  val selectedServerIdFlow: Flow<String?> =
    context.vpnDataStore.data.map { prefs -> prefs[KEY_SELECTED_SERVER_ID] }

  val lastUpdatedMsFlow: Flow<Long?> =
    context.vpnDataStore.data.map { prefs -> prefs[KEY_LAST_UPDATED_MS] }

  val remoteVersionFlow: Flow<Int> =
    context.vpnDataStore.data.map { prefs -> prefs[KEY_REMOTE_VERSION] ?: 0 }

  val remoteNoticeFlow: Flow<String> =
    context.vpnDataStore.data.map { prefs -> prefs[KEY_REMOTE_NOTICE].orEmpty() }

  val autoSyncOnLaunchFlow: Flow<Boolean> =
    context.vpnDataStore.data.map { prefs -> prefs[KEY_AUTO_SYNC_ON_LAUNCH] ?: true }

  val dnsPresetFlow: Flow<VpnDnsPreset> =
    context.vpnDataStore.data.map { prefs ->
      runCatching { VpnDnsPreset.valueOf(prefs[KEY_DNS_PRESET].orEmpty()) }
        .getOrDefault(VpnDnsPreset.CLOUDFLARE)
    }

  suspend fun setAutoSyncOnLaunch(enabled: Boolean) {
    context.vpnDataStore.edit { prefs -> prefs[KEY_AUTO_SYNC_ON_LAUNCH] = enabled }
  }

  suspend fun setDnsPreset(preset: VpnDnsPreset) {
    context.vpnDataStore.edit { prefs -> prefs[KEY_DNS_PRESET] = preset.name }
  }

  suspend fun getDnsPreset(): VpnDnsPreset = dnsPresetFlow.first()

  suspend fun isAutoSyncEnabled(): Boolean = autoSyncOnLaunchFlow.first()

  fun hasInternetConnectivity(): Boolean {
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
          ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      }
      .getOrDefault(false)
  }

  suspend fun updateServersFromRemote(): Result<RemoteUpdateOutcome> =
    withContext(Dispatchers.IO) {
      runCatching {
        val baseRawUrl = toRawGitHubUrl(REMOTE_SERVERS_URL)
        val separator = if (baseRawUrl.contains("?")) "&" else "?"
        val freshUrl = "$baseRawUrl${separator}t=${System.currentTimeMillis()}"

        val request =
          Request.Builder()
            .url(freshUrl)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json, text/plain, */*")
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("Pragma", "no-cache")
            .build()

        val body =
          httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
              error("Server list request failed (HTTP ${response.code})")
            }
            response.body?.string().orEmpty()
          }

        val syncResult = VpnLinkParser.parseRemoteSyncPayload(body)
        val parsed = syncResult.servers
        if (parsed.isEmpty()) {
          error("No valid VLESS, VMess, SSH, ZIVPN, or paolock:// servers found in remote pao_ads_v1.json")
        }

        val now = System.currentTimeMillis()
        var isNewVersion = false
        context.vpnDataStore.edit { prefs ->
          val previousSeenVersion = prefs[KEY_LAST_SEEN_VERSION] ?: 0
          isNewVersion = syncResult.version > 0 && syncResult.version > previousSeenVersion

          // Remove all previously cached remote servers before inserting the fresh list
          prefs.remove(KEY_REMOTE_SERVERS)
          prefs[KEY_REMOTE_SERVERS] = VpnLinkParser.toStorageJson(parsed)
          prefs[KEY_LAST_UPDATED_MS] = now
          prefs[KEY_REMOTE_VERSION] = syncResult.version
          prefs[KEY_REMOTE_NOTICE] = syncResult.notice

          val currentSelected = prefs[KEY_SELECTED_SERVER_ID]
          val customIds =
            VpnLinkParser.fromStorageJson(prefs[KEY_CUSTOM_SERVERS].orEmpty()).map { it.id }.toSet()
          if (currentSelected == null ||
            (parsed.none { it.id == currentSelected } && currentSelected !in customIds)
          ) {
            prefs[KEY_SELECTED_SERVER_ID] = parsed.first().id
          }
        }
        RemoteUpdateOutcome(
          serverCount = parsed.size,
          version = syncResult.version,
          notice = syncResult.notice,
          isNewVersion = isNewVersion,
        )
      }
    }

  suspend fun markVersionSeen(version: Int) {
    if (version <= 0) return
    context.vpnDataStore.edit { prefs ->
      val current = prefs[KEY_LAST_SEEN_VERSION] ?: 0
      if (version > current) {
        prefs[KEY_LAST_SEEN_VERSION] = version
      }
    }
  }

  suspend fun selectServer(serverId: String) {
    context.vpnDataStore.edit { prefs -> prefs[KEY_SELECTED_SERVER_ID] = serverId }
  }

  suspend fun addCustomServer(uri: String): Result<VpnServer> =
    withContext(Dispatchers.IO) {
      runCatching {
        val currentDeviceId = DeviceIdManager.getDeviceId(context)
        val direct = VpnLinkParser.parseUri(uri, isCustom = true)
        if (direct != null) {
          if (ConfigCrypto.isConfigExpired(direct)) {
            error(ConfigCrypto.CONFIG_EXPIRED_ERROR)
          }
          if (!DeviceIdManager.isAuthorizedForDevice(direct.lockedDeviceId, currentDeviceId)) {
            error(DeviceIdManager.DEVICE_MISMATCH_ERROR)
          }
          saveCustomServer(direct)
          return@runCatching direct
        }
        val batch = VpnLinkParser.parseServersPayload(uri).map { it.copy(isCustom = true) }
        if (batch.isNotEmpty()) {
          val nonExpired = batch.filterNot { ConfigCrypto.isConfigExpired(it) }
          if (nonExpired.isEmpty()) {
            error(ConfigCrypto.CONFIG_EXPIRED_ERROR)
          }
          val authorized =
            nonExpired.filter { DeviceIdManager.isAuthorizedForDevice(it.lockedDeviceId, currentDeviceId) }
          if (authorized.isEmpty()) {
            error(DeviceIdManager.DEVICE_MISMATCH_ERROR)
          }
          authorized.asReversed().forEach { saveCustomServer(it) }
          return@runCatching authorized.first()
        }
        error("Invalid link or file. Please use a valid vless://, vmess://, ssh://, zivpn://, or paolock:// config.")
      }
    }

  suspend fun importConfigFromUri(uri: Uri): Result<VpnServer> =
    withContext(Dispatchers.IO) {
      val text =
        ConfigUriReader.readTextFromUri(context, uri).getOrElse { err ->
          return@withContext Result.failure(err)
        }
      addCustomServer(text)
    }

  suspend fun addSshServer(
    name: String,
    host: String,
    port: Int,
    username: String,
    password: String,
    payload: String,
    httpProxy: String = "",
    sshTunnelMode: SshTunnelMode = SshTunnelMode.DIRECT_PAYLOAD,
    slowDnsServerIp: String = "",
    slowDnsNameserver: String = "",
    slowDnsPublicKey: String = "",
    editingServerId: String? = null,
  ): Result<VpnServer> =
    withContext(Dispatchers.IO) {
      runCatching {
        val isSlowDns = sshTunnelMode == SshTunnelMode.SLOW_DNS
        val cleanHost = host.trim().ifBlank { if (isSlowDns) "127.0.0.1" else "" }
        val cleanUser = username.trim()
        require(cleanHost.isNotEmpty()) { "Host / IP is required." }
        require(port in 1..65535) { "Port must be between 1 and 65535." }
        require(cleanUser.isNotEmpty()) { "Username is required." }

        val cleanDnsIp = slowDnsServerIp.trim()
        val cleanNs = VpnLinkParser.sanitizeSlowDnsNameserver(slowDnsNameserver)
        val cleanPubkey = slowDnsPublicKey.trim().lowercase()
        if (isSlowDns) {
          require(cleanDnsIp.isNotEmpty()) { "DNS Server IP is required for SlowDNS." }
          require(cleanNs.isNotEmpty()) { "Nameserver (NS Domain) is required for SlowDNS." }
          require(
            cleanPubkey.length == 64 && cleanPubkey.all { it in '0'..'9' || it in 'a'..'f' }
          ) { "SlowDNS Public Key must be a valid 64-character hex string." }
        }

        val parsedProxy =
          if (isSlowDns || httpProxy.isBlank()) {
            "" to 0
          } else {
            VpnLinkParser.parseProxyString(httpProxy)
              ?: error("Invalid HTTP Proxy format. Use proxy_ip:proxy_port (e.g. 104.16.0.1:80).")
          }

        if (editingServerId != null) {
          val isTargetLocked =
            allServersFlow.first().any { it.id == editingServerId && it.isLocked }
          require(!isTargetLocked) { "Locked configs cannot be modified." }
        }

        val server =
          VpnLinkParser.createSshServer(
            name = name,
            host = cleanHost,
            port = port,
            username = cleanUser,
            password = password,
            payload = payload,
            sshProxyHost = parsedProxy.first,
            sshProxyPort = parsedProxy.second,
            sshTunnelMode = sshTunnelMode,
            slowDnsServerIp = cleanDnsIp,
            slowDnsNameserver = cleanNs,
            slowDnsPublicKey = cleanPubkey,
            isCustom = true,
          )
        saveCustomServer(server, replaceServerId = editingServerId)
        server
      }
    }

  suspend fun addZivpnServer(
    name: String,
    host: String,
    portRange: String,
    password: String,
    obfs: String = com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS,
    upMbps: Int = 100,
    downMbps: Int = 100,
    recvWindow: Int = com.example.vpn.zivpn.ZivpnManager.DEFAULT_RECV_WINDOW,
    editingServerId: String? = null,
  ): Result<VpnServer> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanHost = host.trim()
        val cleanPassword = password.trim()
        require(cleanHost.isNotEmpty()) { "UDP Server Host / IP is required." }
        require(cleanPassword.isNotEmpty()) { "UDP Password is required." }
        val parsedPorts =
          VpnLinkParser.parseZivpnPortSpec(portRange.ifBlank { com.example.vpn.zivpn.ZivpnManager.DEFAULT_PORT_RANGE })
            ?: error("Enter a valid port or range (e.g. 6000-19999 or 5667).")
        require(upMbps in 1..10_000) { "Upload Mbps must be between 1 and 10000." }
        require(downMbps in 1..10_000) { "Download Mbps must be between 1 and 10000." }
        require(recvWindow in 1..64) { "Receive Window must be between 1 and 64." }

        if (editingServerId != null) {
          val isTargetLocked =
            allServersFlow.first().any { it.id == editingServerId && it.isLocked }
          require(!isTargetLocked) { "Locked configs cannot be modified." }
        }

        val server =
          VpnLinkParser.createZivpnServer(
            name = name,
            host = cleanHost,
            portRange = parsedPorts.second,
            password = cleanPassword,
            obfs = obfs,
            upMbps = upMbps,
            downMbps = downMbps,
            recvWindow = recvWindow,
            isCustom = true,
          )
        saveCustomServer(server, replaceServerId = editingServerId)
        server
      }
    }

  private suspend fun saveCustomServer(server: VpnServer, replaceServerId: String? = null) {
    context.vpnDataStore.edit { prefs ->
      val existing = VpnLinkParser.fromStorageJson(prefs[KEY_CUSTOM_SERVERS].orEmpty())
      val filtered =
        existing.filterNot { it.id == server.id || (replaceServerId != null && it.id == replaceServerId) }
      val updated = listOf(server) + filtered
      prefs[KEY_CUSTOM_SERVERS] = VpnLinkParser.toStorageJson(updated)
      prefs[KEY_SELECTED_SERVER_ID] = server.id
    }
  }

  suspend fun deleteCustomServer(serverId: String) {
    context.vpnDataStore.edit { prefs ->
      val existing = VpnLinkParser.fromStorageJson(prefs[KEY_CUSTOM_SERVERS].orEmpty())
      val updated = existing.filterNot { it.id == serverId }
      prefs[KEY_CUSTOM_SERVERS] = VpnLinkParser.toStorageJson(updated)
      if (prefs[KEY_SELECTED_SERVER_ID] == serverId) {
        val remote = VpnLinkParser.fromStorageJson(prefs[KEY_REMOTE_SERVERS].orEmpty())
        val fallback = (updated + remote).firstOrNull()?.id
        if (fallback != null) {
          prefs[KEY_SELECTED_SERVER_ID] = fallback
        } else {
          prefs.remove(KEY_SELECTED_SERVER_ID)
        }
      }
    }
  }

  suspend fun updateServerLatency(serverId: String, latencyMs: Long?) {
    context.vpnDataStore.edit { prefs ->
      val remote = VpnLinkParser.fromStorageJson(prefs[KEY_REMOTE_SERVERS].orEmpty())
      if (remote.any { it.id == serverId }) {
        prefs[KEY_REMOTE_SERVERS] =
          VpnLinkParser.toStorageJson(
            remote.map { if (it.id == serverId) it.copy(latencyMs = latencyMs) else it }
          )
      }
      val custom = VpnLinkParser.fromStorageJson(prefs[KEY_CUSTOM_SERVERS].orEmpty())
      if (custom.any { it.id == serverId }) {
        prefs[KEY_CUSTOM_SERVERS] =
          VpnLinkParser.toStorageJson(
            custom.map { if (it.id == serverId) it.copy(latencyMs = latencyMs) else it }
          )
      }
    }
  }

  suspend fun measureServerLatency(server: VpnServer): Long? =
    withContext(Dispatchers.IO) {
      if (XrayCoreAdapterImpl.isRunning) {
        val delay = XrayCoreAdapterImpl.measureDelay()
        if (delay != null) return@withContext delay
      }
      if (server.protocol != VpnProtocol.SSH &&
        server.protocol != VpnProtocol.ZIVPN &&
        XrayCoreAdapterImpl.isCoreAvailable
      ) {
        val config = XrayConfigBuilder.buildConfig(server, enableTunInbound = false)
        val outboundDelay = XrayCoreAdapterImpl.measureOutboundDelay(config)
        if (outboundDelay != null) return@withContext outboundDelay
      }
      // Fallback: real TCP handshake latency to server host:port
      runCatching {
          val start = System.currentTimeMillis()
          Socket().use { socket ->
            socket.connect(InetSocketAddress(server.address, server.port), 3500)
          }
          (System.currentTimeMillis() - start).coerceAtLeast(1L)
        }
        .getOrNull()
    }

  suspend fun getServerById(serverId: String): VpnServer? {
    return allServersFlow.first().firstOrNull { it.id == serverId }
  }
}
