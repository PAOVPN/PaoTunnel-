package com.example.vpn.model

import androidx.compose.runtime.Immutable

enum class VpnProtocol(val displayName: String) {
  VLESS("VLESS"),
  VMESS("VMess"),
  SSH("SSH"),
  ZIVPN("ZIVPN UDP"),
}

enum class SshTunnelMode(val displayName: String) {
  DIRECT_PAYLOAD("Direct / Payload"),
  SLOW_DNS("SlowDNS (DNSTT)"),
}

enum class VpnConnectionState {
  DISCONNECTED,
  CONNECTING,
  CONNECTED,
  DISCONNECTING,
  ERROR,
}

enum class VpnDnsPreset(
  val label: String,
  val primaryDns: String,
  val secondaryDns: String,
) {
  CLOUDFLARE("Cloudflare (1.1.1.1)", "1.1.1.1", "8.8.8.8"),
  GOOGLE("Google (8.8.8.8)", "8.8.8.8", "8.8.4.4"),
  QUAD9("Quad9 (9.9.9.9)", "9.9.9.9", "1.1.1.1"),
  ADGUARD("AdGuard DNS", "94.140.14.14", "94.140.15.15"),
}

@Immutable
data class VpnServer(
  val id: String,
  val name: String,
  val protocol: VpnProtocol,
  val address: String,
  val port: Int,
  val uuid: String = "",
  val alterId: Int = 0,
  val security: String = "auto",
  val network: String = "tcp",
  val tlsMode: String = "none",
  val sni: String = "",
  val host: String = "",
  val path: String = "",
  val headerType: String = "none",
  val flow: String = "",
  val encryption: String = "none",
  val fingerprint: String = "",
  val alpn: String = "",
  val publicKey: String = "",
  val shortId: String = "",
  val spiderX: String = "",
  val serviceName: String = "",
  val mode: String = "",
  val allowInsecure: Boolean = false,
  val username: String = "",
  val password: String = "",
  val payload: String = "",
  val sshProxyHost: String = "",
  val sshProxyPort: Int = 0,
  val sshTunnelMode: SshTunnelMode = SshTunnelMode.DIRECT_PAYLOAD,
  val slowDnsServerIp: String = "",
  val slowDnsNameserver: String = "",
  val slowDnsPublicKey: String = "",
  val zivpnPortRange: String = "",
  val zivpnObfs: String = "",
  val zivpnUpMbps: Int = 100,
  val zivpnDownMbps: Int = 100,
  val zivpnRecvWindow: Int = 2,
  val rawUri: String = "",
  val country: String = "",
  val lockedDeviceId: String = "",
  val expiresAtEpochMs: Long = 0L,
  val isCustom: Boolean = false,
  val isLocked: Boolean = false,
  val latencyMs: Long? = null,
) {
  val resolvedFlagEmoji: String?
    get() = CountryFlagHelper.resolveFlagEmoji(countryHint = country, serverName = name)

  val sshProxyDisplay: String
    get() = if (sshProxyHost.isNotBlank() && sshProxyPort > 0) "$sshProxyHost:$sshProxyPort" else ""

  val isSlowDns: Boolean
    get() = protocol == VpnProtocol.SSH && sshTunnelMode == SshTunnelMode.SLOW_DNS

  val effectiveZivpnPortRange: String
    get() =
      zivpnPortRange.trim().ifBlank {
        if (port in 1..65535 && port != 6000) port.toString() else "6000-19999"
      }

  val effectiveZivpnObfs: String
    get() = zivpnObfs.trim().ifBlank { "hu``hqbs" }

  val effectiveZivpnRecvWindow: Int
    get() = zivpnRecvWindow.coerceIn(1, 64)

  val effectiveZivpnServerSpec: String
    get() {
      val cleanHost = address.trim()
      val hostPart =
        if (cleanHost.contains(":") && !cleanHost.startsWith("[")) "[$cleanHost]" else cleanHost
      return "$hostPart:$effectiveZivpnPortRange"
    }

  val homeDisplaySubtitle: String
    get() =
      when (protocol) {
        VpnProtocol.SSH ->
          if (sshTunnelMode == SshTunnelMode.SLOW_DNS) {
            "SlowDNS • Protected Config"
          } else {
            "SSH • Protected Config"
          }
        VpnProtocol.ZIVPN -> "ZIVPN UDP • Protected Config"
        VpnProtocol.VLESS, VpnProtocol.VMESS -> "V2Ray • Protected"
      }

  val transportSummary: String
    get() {
      if (protocol == VpnProtocol.ZIVPN) {
        return "UDP · WIN $effectiveZivpnRecvWindow · $effectiveZivpnPortRange"
      }
      if (protocol == VpnProtocol.SSH) {
        if (sshTunnelMode == SshTunnelMode.SLOW_DNS) {
          val userPrefix = if (username.isNotBlank()) "$username · " else ""
          return "${userPrefix}SLOWDNS"
        }
        val hasProxy = sshProxyHost.isNotBlank() && sshProxyPort > 0
        val hasPayload = payload.isNotBlank()
        val modeLabel =
          when {
            hasProxy && hasPayload -> "PROXY · PAYLOAD"
            hasProxy -> "HTTP PROXY"
            hasPayload -> "PAYLOAD"
            else -> "DIRECT"
          }
        val userPrefix = if (username.isNotBlank()) "$username · " else ""
        return "${userPrefix}$modeLabel"
      }
      val netLabel = network.uppercase()
      val secLabel =
        when (tlsMode.lowercase()) {
          "reality" -> "REALITY"
          "tls" -> "TLS"
          else -> "PLAIN"
        }
      return "$netLabel · $secLabel"
    }
}

@Immutable
data class TrafficStats(
  val uplinkBytes: Long = 0L,
  val downlinkBytes: Long = 0L,
  val uplinkSpeedBps: Long = 0L,
  val downlinkSpeedBps: Long = 0L,
)

@Immutable
data class VpnRuntimeState(
  val connectionState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
  val activeServerId: String? = null,
  val activeServerName: String? = null,
  val connectedAtElapsedMs: Long? = null,
  val trafficStats: TrafficStats = TrafficStats(),
  val errorMessage: String? = null,
  val statusNote: String? = null,
  val zivpnDiagnosticError: String? = null,
  val coreAvailable: Boolean = true,
)

@Immutable
data class RemoteSyncResult(
  val servers: List<VpnServer>,
  val version: Int = 0,
  val notice: String = "",
)

