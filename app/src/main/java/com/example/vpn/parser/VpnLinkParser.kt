package com.example.vpn.parser

import android.util.Base64
import com.example.vpn.crypto.ConfigCrypto
import com.example.vpn.model.RemoteSyncResult
import com.example.vpn.model.SshTunnelMode
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.security.DeviceIdManager
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

object VpnLinkParser {

  fun parseRemoteSyncPayload(payload: String): RemoteSyncResult {
    val trimmed = payload.trim()
    val servers = parseServersPayload(trimmed)
    var version = 0
    var notice = ""
    if (trimmed.startsWith("{")) {
      runCatching {
        val root = JSONObject(trimmed)
        version = parseVersionNumber(root)
        notice =
          firstNonBlank(
            root.optString("notice"),
            root.optString("announcement"),
            root.optString("message"),
          )
      }
    }
    return RemoteSyncResult(
      servers = servers,
      version = version,
      notice = notice,
    )
  }

  private fun parseVersionNumber(root: JSONObject): Int {
    if (!root.has("version")) return 0
    val rawVal = root.opt("version")
    return when (rawVal) {
      is Number -> rawVal.toInt().coerceAtLeast(0)
      is String -> rawVal.trim().removePrefix("v").removePrefix("V").toIntOrNull()?.coerceAtLeast(0) ?: 0
      else -> 0
    }
  }

  fun parseServersPayload(payload: String): List<VpnServer> {
    val trimmed = payload.trim()
    if (trimmed.isEmpty()) return emptyList()

    // 1. Try JSON Array or JSON Object
    if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
      val jsonParsed = parseJsonServers(trimmed)
      if (jsonParsed.isNotEmpty()) {
        return jsonParsed.distinctBy { it.id }
      }
    }

    // 2. Try plain lines of vless:// / vmess://
    val directLines = parseUriLines(trimmed)
    if (directLines.isNotEmpty()) {
      return directLines.distinctBy { it.id }
    }

    // 3. Try Base64-decoded subscription lines
    val decoded = decodeBase64Flexible(trimmed)
    if (decoded != null) {
      if (decoded.trim().startsWith("[") || decoded.trim().startsWith("{")) {
        val decodedJson = parseJsonServers(decoded.trim())
        if (decodedJson.isNotEmpty()) return decodedJson.distinctBy { it.id }
      }
      val decodedLines = parseUriLines(decoded)
      if (decodedLines.isNotEmpty()) return decodedLines.distinctBy { it.id }
    }

    return emptyList()
  }

  private fun parseJsonServers(jsonText: String): List<VpnServer> {
    return runCatching {
        val results = mutableListOf<VpnServer>()
        if (jsonText.startsWith("[")) {
          val array = JSONArray(jsonText)
          for (i in 0 until array.length()) {
            parseJsonArrayItem(array.opt(i))?.let { results.add(it) }
          }
        } else if (jsonText.startsWith("{")) {
          val root = JSONObject(jsonText)
          val arrayKeys =
            listOf(
              "servers",
              "server_list",
              "serverList",
              "data",
              "list",
              "nodes",
              "configs",
              "items",
              "results",
              "ssh",
              "v2ray",
              "vless",
              "vmess",
              "vpn",
              "links",
              "proxies",
            )
          var handled = false
          for (key in arrayKeys) {
            val arr = root.optJSONArray(key)
            if (arr != null) {
              handled = true
              for (i in 0 until arr.length()) {
                parseJsonArrayItem(arr.opt(i))?.let { results.add(it) }
              }
            }
          }
          if (!handled) {
            // Fallback: inspect any JSONArray field in root (e.g. "paolock", "ads_servers", etc.)
            val keys = root.keys()
            while (keys.hasNext()) {
              val arr = root.optJSONArray(keys.next())
              if (arr != null) {
                handled = true
                for (i in 0 until arr.length()) {
                  parseJsonArrayItem(arr.opt(i))?.let { results.add(it) }
                }
              }
            }
          }
          if (!handled) {
            // Check if root itself is a single server object
            parseJsonObjectServer(root)?.let { results.add(it) }
          }
        }
        results
      }
      .getOrDefault(emptyList())
  }

  private fun parseJsonArrayItem(item: Any?): VpnServer? {
    return when (item) {
      is String -> parseUri(item, isCustom = false)
      is JSONObject -> parseJsonObjectServer(item)
      else -> null
    }
  }

  private fun parseJsonObjectServer(obj: JSONObject): VpnServer? {
    val overrideName =
      firstNonBlank(
        obj.optString("name"),
        obj.optString("remarks"),
        obj.optString("ps"),
        obj.optString("title"),
        obj.optString("label"),
        obj.optString("serverName"),
      )

    val rawCountry =
      firstNonBlank(
        obj.optString("countryCode"),
        obj.optString("country_code"),
        obj.optString("country"),
        obj.optString("flag"),
        obj.optString("region"),
        obj.optString("location"),
      )

    // Case A: Object wraps a share link (including paolock://) under any known or custom key
    val prioritizedCandidates =
      listOf(
          obj.optString("url"),
          obj.optString("link"),
          obj.optString("uri"),
          obj.optString("config"),
          obj.optString("shareLink"),
          obj.optString("paolock"),
          obj.optString("locked"),
          obj.optString("vless"),
          obj.optString("vmess"),
          obj.optString("ssh"),
          obj.optString("node"),
          obj.optString("server"),
          obj.optString("raw"),
          obj.optString("value"),
          obj.optString("data"),
        )
        .map { it.trim() }
    val allFieldValues =
      buildList {
        addAll(prioritizedCandidates)
        val keys = obj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          val v = obj.opt(k)
          if (v is String) {
            add(v.trim())
          }
        }
      }
    val linkCandidate =
      allFieldValues
        .firstOrNull { candidate ->
          candidate.isNotEmpty() &&
            candidate != "null" &&
            (candidate.startsWith("vless://", ignoreCase = true) ||
              candidate.startsWith("vmess://", ignoreCase = true) ||
              candidate.startsWith("ssh://", ignoreCase = true) ||
              candidate.startsWith("zivpn://", ignoreCase = true) ||
              candidate.startsWith(ConfigCrypto.LOCKED_SCHEME, ignoreCase = true))
        }
        .orEmpty()
    if (linkCandidate.isNotEmpty()) {
      val parsed = parseUri(linkCandidate, isCustom = false)
      if (parsed != null) {
        val flag = obj.optString("flag").trim()
        val finalName =
          when {
            overrideName.isNotEmpty() && flag.isNotEmpty() && !overrideName.contains(flag) ->
              "$flag $overrideName"
            overrideName.isNotEmpty() -> overrideName
            else -> parsed.name
          }
        return parsed.copy(name = finalName, country = rawCountry.ifBlank { parsed.country })
      }
    }

    // Case B: Structured fields directly in JSON object
    val protocolStr =
      firstNonBlank(obj.optString("protocol"), obj.optString("type")).lowercase()
    val protocol =
      when (protocolStr) {
        "vless" -> VpnProtocol.VLESS
        "vmess" -> VpnProtocol.VMESS
        "ssh" -> VpnProtocol.SSH
        "zivpn", "zivpn_udp", "zivpn-udp", "hysteria" -> VpnProtocol.ZIVPN
        else -> return null
      }

    if (protocol == VpnProtocol.ZIVPN) {
      val host =
        firstNonBlank(
          obj.optString("host"),
          obj.optString("address"),
          obj.optString("add"),
          obj.optString("ip"),
          obj.optString("server"),
        )
      val portRangeRaw =
        firstNonBlank(
          obj.optString("portRange"),
          obj.optString("zivpnPortRange"),
          obj.optString("ports"),
          obj.opt("port")?.toString(),
        ).ifBlank { "6000-19999" }
      val password =
        firstNonBlank(
          obj.optString("password"),
          obj.optString("auth_str"),
          obj.optString("auth"),
          obj.optString("pass"),
        )
      val obfs =
        firstNonBlank(obj.optString("obfs"), obj.optString("zivpnObfs"))
          .ifBlank { com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS }
      val upMbps =
        parsePortValue(obj.opt("up_mbps")).takeIf { it > 0 }
          ?: parsePortValue(obj.opt("upMbps")).takeIf { it > 0 }
          ?: 100
      val downMbps =
        parsePortValue(obj.opt("down_mbps")).takeIf { it > 0 }
          ?: parsePortValue(obj.opt("downMbps")).takeIf { it > 0 }
          ?: 100
      val recvWindow =
        parsePortValue(obj.opt("recvWindow")).takeIf { it > 0 }
          ?: parsePortValue(obj.opt("recv_window_num")).takeIf { it > 0 }
          ?: parsePortValue(obj.opt("receiveWindow")).takeIf { it > 0 }
          ?: parsePortValue(obj.opt("zivpnRecvWindow")).takeIf { it > 0 }
          ?: com.example.vpn.zivpn.ZivpnManager.DEFAULT_RECV_WINDOW
      val parsedPorts = parseZivpnPortSpec(portRangeRaw) ?: return null
      if (host.isEmpty() || password.isEmpty()) return null
      val flag = obj.optString("flag").trim()
      val displayName =
        when {
          overrideName.isNotEmpty() && flag.isNotEmpty() && !overrideName.contains(flag) ->
            "$flag $overrideName"
          overrideName.isNotEmpty() -> overrideName
          else -> "ZIVPN · $host"
        }
      return createZivpnServer(
        name = displayName,
        host = host,
        portRange = parsedPorts.second,
        password = password,
        obfs = obfs,
        upMbps = upMbps,
        downMbps = downMbps,
        recvWindow = recvWindow,
        isCustom = false,
      ).copy(country = rawCountry)
    }

    if (protocol == VpnProtocol.SSH) {
      val host =
        firstNonBlank(
          obj.optString("host"),
          obj.optString("address"),
          obj.optString("add"),
          obj.optString("ip"),
          obj.optString("server"),
        )
      val port = parsePortValue(obj.opt("port")).let { if (it in 1..65535) it else 22 }
      val username = firstNonBlank(obj.optString("username"), obj.optString("user"))
      val password = firstNonBlank(obj.optString("password"), obj.optString("pass"))
      val rawPayload = obj.optString("payload").trim().let { if (it == "null") "" else decodeBase64PayloadSafely(it) }
      val proxyString =
        firstNonBlank(obj.optString("proxy"), obj.optString("httpProxy"), obj.optString("remoteProxy"))
      val (proxyHost, proxyPort) = parseProxyHostPort(proxyString, obj.optString("proxyHost"), obj.optInt("proxyPort", 0))
      val slowDnsIp =
        firstNonBlank(obj.optString("dns"), obj.optString("dnsServer"), obj.optString("slowDnsServerIp"))
      val slowDnsNs =
        firstNonBlank(obj.optString("ns"), obj.optString("nameserver"), obj.optString("nsDomain"), obj.optString("slowDnsNameserver"))
      val slowDnsKey =
        firstNonBlank(obj.optString("pubkey"), obj.optString("publicKey"), obj.optString("slowDnsPublicKey"))
      val modeStr =
        firstNonBlank(obj.optString("tunnelMode"), obj.optString("sshTunnelMode"), obj.optString("mode")).lowercase()
      val tunnelMode =
        if (modeStr.contains("slowdns") || modeStr == "dnstt" || (slowDnsNs.isNotEmpty() && slowDnsKey.isNotEmpty())) {
          SshTunnelMode.SLOW_DNS
        } else {
          SshTunnelMode.DIRECT_PAYLOAD
        }
      if (username.isEmpty() || (tunnelMode != SshTunnelMode.SLOW_DNS && (host.isEmpty() || port !in 1..65535))) return null
      val flag = obj.optString("flag").trim()
      val displayName =
        when {
          overrideName.isNotEmpty() && flag.isNotEmpty() && !overrideName.contains(flag) ->
            "$flag $overrideName"
          overrideName.isNotEmpty() -> overrideName
          tunnelMode == SshTunnelMode.SLOW_DNS -> "SlowDNS · ${slowDnsNs.ifBlank { host }}"
          else -> "SSH · $host:$port"
        }
      return createSshServer(
        name = displayName,
        host = host.ifBlank { "127.0.0.1" },
        port = port,
        username = username,
        password = password,
        payload = rawPayload,
        sshProxyHost = proxyHost,
        sshProxyPort = proxyPort,
        sshTunnelMode = tunnelMode,
        slowDnsServerIp = slowDnsIp,
        slowDnsNameserver = slowDnsNs,
        slowDnsPublicKey = slowDnsKey,
        isCustom = false,
      ).copy(country = rawCountry)
    }

    val address =
      firstNonBlank(
        obj.optString("address"),
        obj.optString("add"),
        obj.optString("host"),
        obj.optString("ip"),
        obj.optString("server"),
      )
    val port = parsePortValue(obj.opt("port"))
    val uuid = firstNonBlank(obj.optString("id"), obj.optString("uuid"))
    if (address.isEmpty() || port !in 1..65535 || uuid.isEmpty()) return null

    val network =
      firstNonBlank(obj.optString("network"), obj.optString("net"), obj.optString("transport"))
        .ifEmpty { "tcp" }
        .lowercase()
    val tlsRaw =
      firstNonBlank(obj.optString("security"), obj.optString("tls"))
        .ifEmpty { if (obj.optBoolean("tls", false)) "tls" else "none" }
        .lowercase()
    val tlsMode =
      when {
        tlsRaw == "reality" -> "reality"
        tlsRaw == "tls" || tlsRaw == "true" -> "tls"
        else -> "none"
      }
    val sni = firstNonBlank(obj.optString("sni"), obj.optString("peer"))
    val hostHeader = firstNonBlank(obj.optString("hostHeader"), obj.optString("wsHost"), obj.optString("host"))
    val path = obj.optString("path").trim()
    val flow = obj.optString("flow").trim()
    val encryption = obj.optString("encryption").trim().ifEmpty { "none" }
    val security = obj.optString("scy").trim().ifEmpty { "auto" }
    val alterId = obj.optInt("aid", 0)
    val fp = firstNonBlank(obj.optString("fp"), obj.optString("fingerprint"))
    val pbk = firstNonBlank(obj.optString("pbk"), obj.optString("publicKey"))
    val sid = firstNonBlank(obj.optString("sid"), obj.optString("shortId"))
    val spx = firstNonBlank(obj.optString("spx"), obj.optString("spiderX"))
    val alpn = obj.optString("alpn").trim()
    val serviceName = obj.optString("serviceName").trim()
    val flag = obj.optString("flag").trim()

    val displayName =
      when {
        overrideName.isNotEmpty() && flag.isNotEmpty() && !overrideName.contains(flag) ->
          "$flag $overrideName"
        overrideName.isNotEmpty() -> overrideName
        else -> "$address:$port"
      }

    val stableId = stableId("${protocol.name}|$address|$port|$uuid|$network|$tlsMode|$path|$sni")
    return VpnServer(
      id = stableId,
      name = displayName,
      protocol = protocol,
      address = address,
      port = port,
      uuid = uuid,
      alterId = alterId,
      security = security,
      network = network,
      tlsMode = tlsMode,
      sni = sni,
      host = hostHeader,
      path = path,
      flow = flow,
      encryption = encryption,
      fingerprint = fp,
      alpn = alpn,
      publicKey = pbk,
      shortId = sid,
      spiderX = spx,
      serviceName = serviceName,
      allowInsecure = obj.optBoolean("allowInsecure", false),
      rawUri = obj.toString(),
      country = rawCountry,
      isCustom = false,
    )
  }

  private fun parseUriLines(text: String): List<VpnServer> {
    return text
      .lines()
      .mapNotNull { line ->
        val cleaned = line.trim()
        if (cleaned.startsWith("vless://", ignoreCase = true) ||
          cleaned.startsWith("vmess://", ignoreCase = true) ||
          cleaned.startsWith("ssh://", ignoreCase = true) ||
          cleaned.startsWith("zivpn://", ignoreCase = true) ||
          cleaned.startsWith(ConfigCrypto.LOCKED_SCHEME, ignoreCase = true)
        ) {
          parseUri(cleaned, isCustom = false)
        } else {
          null
        }
      }
  }

  fun parseUri(uri: String, isCustom: Boolean = true): VpnServer? {
    val trimmed = uri.trim()
    return when {
      trimmed.startsWith(ConfigCrypto.LOCKED_SCHEME, ignoreCase = true) ->
        ConfigCrypto.decryptLinkToServer(trimmed, isCustom = isCustom)
      trimmed.startsWith("vless://", ignoreCase = true) -> parseVless(trimmed, isCustom)
      trimmed.startsWith("vmess://", ignoreCase = true) -> parseVmess(trimmed, isCustom)
      trimmed.startsWith("ssh://", ignoreCase = true) -> parseSsh(trimmed, isCustom)
      trimmed.startsWith("zivpn://", ignoreCase = true) -> parseZivpn(trimmed, isCustom)
      else -> null
    }
  }

  fun sanitizeSlowDnsNameserver(raw: String): String {
    return raw.trim().removePrefix("://").trim()
  }

  fun createSshServer(
    name: String,
    host: String,
    port: Int,
    username: String,
    password: String,
    payload: String,
    sshProxyHost: String = "",
    sshProxyPort: Int = 0,
    sshTunnelMode: SshTunnelMode = SshTunnelMode.DIRECT_PAYLOAD,
    slowDnsServerIp: String = "",
    slowDnsNameserver: String = "",
    slowDnsPublicKey: String = "",
    isCustom: Boolean = true,
  ): VpnServer {
    val cleanHost = host.trim().ifBlank { if (sshTunnelMode == SshTunnelMode.SLOW_DNS) "127.0.0.1" else "" }
    val cleanPort = if (port in 1..65535) port else 22
    val cleanUser = username.trim()
    val cleanPayload = if (sshTunnelMode == SshTunnelMode.SLOW_DNS) "" else payload.trim()
    val cleanProxyHost = if (sshTunnelMode == SshTunnelMode.SLOW_DNS) "" else sshProxyHost.trim()
    val cleanProxyPort = if (cleanProxyHost.isNotEmpty() && sshProxyPort in 1..65535) sshProxyPort else 0
    val cleanDnsIp = slowDnsServerIp.trim()
    val cleanNs = sanitizeSlowDnsNameserver(slowDnsNameserver)
    val cleanPubkey = slowDnsPublicKey.trim().lowercase()
    val displayName =
      name.trim().ifBlank {
        if (sshTunnelMode == SshTunnelMode.SLOW_DNS) {
          "SlowDNS · ${cleanNs.ifBlank { cleanHost }}"
        } else {
          "SSH · $cleanHost:$cleanPort"
        }
      }
    val idSeed =
      if (sshTunnelMode == SshTunnelMode.SLOW_DNS) {
        "SLOWDNS|$cleanHost|$cleanPort|$cleanUser|$cleanDnsIp|$cleanNs|$cleanPubkey"
      } else {
        "SSH|$cleanHost|$cleanPort|$cleanUser|$cleanProxyHost:$cleanProxyPort|$cleanPayload"
      }
    val id = stableId(idSeed)
    val server =
      VpnServer(
        id = id,
        name = displayName,
        protocol = VpnProtocol.SSH,
        address = cleanHost,
        port = cleanPort,
        network = if (sshTunnelMode == SshTunnelMode.SLOW_DNS) "slowdns" else "ssh",
        tlsMode =
          when {
            sshTunnelMode == SshTunnelMode.SLOW_DNS -> "dnstt"
            cleanPayload.isNotEmpty() -> "payload"
            else -> "none"
          },
        username = cleanUser,
        password = password,
        payload = cleanPayload,
        sshProxyHost = cleanProxyHost,
        sshProxyPort = cleanProxyPort,
        sshTunnelMode = sshTunnelMode,
        slowDnsServerIp = cleanDnsIp,
        slowDnsNameserver = cleanNs,
        slowDnsPublicKey = cleanPubkey,
        isCustom = isCustom,
      )
    return server.copy(rawUri = toSshUri(server))
  }

  fun toSshUri(server: VpnServer): String {
    val userPart = urlEncode(server.username)
    val passPart = urlEncode(server.password)
    val hostPart =
      if (server.address.contains(":") && !server.address.startsWith("[")) {
        "[${server.address.trim()}]"
      } else {
        server.address.trim()
      }
    val queryParts = mutableListOf<String>()
    if (server.sshTunnelMode == SshTunnelMode.SLOW_DNS) {
      queryParts.add("mode=slowdns")
      if (server.slowDnsServerIp.isNotBlank()) {
        queryParts.add("dns=${urlEncode(server.slowDnsServerIp.trim())}")
      }
      if (server.slowDnsNameserver.isNotBlank()) {
        queryParts.add("ns=${urlEncode(server.slowDnsNameserver.trim())}")
      }
      if (server.slowDnsPublicKey.isNotBlank()) {
        queryParts.add("pubkey=${urlEncode(server.slowDnsPublicKey.trim())}")
      }
    } else {
      if (server.sshProxyHost.isNotBlank() && server.sshProxyPort in 1..65535) {
        val proxyHostPort = "${server.sshProxyHost.trim()}:${server.sshProxyPort}"
        queryParts.add("proxy=${urlEncode(proxyHostPort)}")
      }
      if (server.payload.isNotBlank()) {
        val encodedPayload =
          Base64.encodeToString(
            server.payload.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
          )
        queryParts.add("payload=$encodedPayload")
      }
    }
    val querySuffix = if (queryParts.isNotEmpty()) "?${queryParts.joinToString("&")}" else ""
    val remarkSuffix = if (server.name.isNotBlank()) "#${urlEncode(server.name)}" else ""
    return "ssh://$userPart:$passPart@$hostPart:${server.port}$querySuffix$remarkSuffix"
  }

  fun toShareUri(
    server: VpnServer,
    locked: Boolean = false,
    lockedDeviceId: String = server.lockedDeviceId,
    expiresAtEpochMs: Long = server.expiresAtEpochMs,
  ): String {
    val cleanDeviceId = DeviceIdManager.normalizeHardwareId(lockedDeviceId)
    val cleanExpiry = expiresAtEpochMs.coerceAtLeast(0L)
    val shouldLock = server.isLocked || locked || cleanDeviceId.isNotEmpty() || cleanExpiry > 0L
    if (shouldLock) {
      return if (
        server.isLocked &&
          ConfigCrypto.isLockedUri(server.rawUri) &&
          cleanDeviceId == DeviceIdManager.normalizeHardwareId(server.lockedDeviceId) &&
          cleanExpiry == server.expiresAtEpochMs.coerceAtLeast(0L)
      ) {
        server.rawUri.trim()
      } else {
        ConfigCrypto.encryptServerToLink(
          server.copy(
            lockedDeviceId = cleanDeviceId,
            expiresAtEpochMs = cleanExpiry,
            isLocked = true,
          )
        )
      }
    }
    return when (server.protocol) {
      VpnProtocol.SSH -> toSshUri(server)
      VpnProtocol.ZIVPN -> toZivpnUri(server)
      VpnProtocol.VLESS ->
        if (server.rawUri.trim().startsWith("vless://", ignoreCase = true)) {
          server.rawUri.trim()
        } else {
          toVlessUri(server)
        }
      VpnProtocol.VMESS ->
        if (server.rawUri.trim().startsWith("vmess://", ignoreCase = true)) {
          server.rawUri.trim()
        } else {
          toVmessUri(server)
        }
    }
  }

  fun parseZivpnPortSpec(rawPortSpec: String): Pair<Int, String>? {
    val cleaned = rawPortSpec.replace(" ", "").trim()
    if (cleaned.isEmpty()) return null
    val segments = cleaned.split(",")
    if (segments.any { it.isEmpty() }) return null
    var firstPort: Int? = null
    val normalizedSegments = mutableListOf<String>()
    for (seg in segments) {
      if (seg.contains('-')) {
        val parts = seg.split('-')
        if (parts.size != 2) return null
        val start = parts[0].toIntOrNull() ?: return null
        val end = parts[1].toIntOrNull() ?: return null
        if (start !in 1..65535 || end !in 1..65535 || start > end) return null
        if (firstPort == null) firstPort = start
        normalizedSegments.add("$start-$end")
      } else {
        val single = seg.toIntOrNull() ?: return null
        if (single !in 1..65535) return null
        if (firstPort == null) firstPort = single
        normalizedSegments.add(single.toString())
      }
    }
    val resolvedPrimary = firstPort ?: return null
    return resolvedPrimary to normalizedSegments.joinToString(",")
  }

  fun createZivpnServer(
    name: String,
    host: String,
    portRange: String = com.example.vpn.zivpn.ZivpnManager.DEFAULT_PORT_RANGE,
    password: String,
    obfs: String = com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS,
    upMbps: Int = 100,
    downMbps: Int = 100,
    recvWindow: Int = com.example.vpn.zivpn.ZivpnManager.DEFAULT_RECV_WINDOW,
    isCustom: Boolean = true,
  ): VpnServer {
    val cleanHost = host.trim()
    val parsedPorts =
      parseZivpnPortSpec(portRange) ?: (6000 to com.example.vpn.zivpn.ZivpnManager.DEFAULT_PORT_RANGE)
    val cleanPassword = password.trim()
    val cleanObfs = obfs.trim().ifBlank { com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS }
    val cleanUp = upMbps.coerceIn(1, 10_000)
    val cleanDown = downMbps.coerceIn(1, 10_000)
    val cleanRecvWindow = recvWindow.coerceIn(1, 64)
    val displayName = name.trim().ifBlank { "ZIVPN · $cleanHost" }
    val id =
      stableId(
        "ZIVPN|$cleanHost|${parsedPorts.second}|$cleanPassword|$cleanObfs|$cleanUp|$cleanDown|$cleanRecvWindow"
      )
    val server =
      VpnServer(
        id = id,
        name = displayName,
        protocol = VpnProtocol.ZIVPN,
        address = cleanHost,
        port = parsedPorts.first,
        network = "udp",
        tlsMode = "tls",
        allowInsecure = true,
        password = cleanPassword,
        zivpnPortRange = parsedPorts.second,
        zivpnObfs = cleanObfs,
        zivpnUpMbps = cleanUp,
        zivpnDownMbps = cleanDown,
        zivpnRecvWindow = cleanRecvWindow,
        isCustom = isCustom,
      )
    return server.copy(rawUri = toZivpnUri(server))
  }

  fun toZivpnUri(server: VpnServer): String {
    val passPart = urlEncode(server.password.trim())
    val hostPart =
      if (server.address.contains(":") && !server.address.startsWith("[")) {
        "[${server.address.trim()}]"
      } else {
        server.address.trim()
      }
    val portRange = server.effectiveZivpnPortRange
    val primaryPort = if (server.port in 1..65535) server.port else 6000
    val params = mutableListOf<String>()
    params.add("portRange=${urlEncode(portRange)}")
    params.add("obfs=${urlEncode(server.effectiveZivpnObfs)}")
    params.add("up=${server.zivpnUpMbps.coerceIn(1, 10_000)}")
    params.add("down=${server.zivpnDownMbps.coerceIn(1, 10_000)}")
    params.add("recvWindow=${server.effectiveZivpnRecvWindow}")
    val remark = if (server.name.isNotBlank()) "#${urlEncode(server.name)}" else ""
    return "zivpn://$passPart@$hostPart:$primaryPort?${params.joinToString("&")}$remark"
  }

  private fun parseZivpn(uri: String, isCustom: Boolean): VpnServer? {
    val body = uri.substring("zivpn://".length)
    val fragmentSplit = body.split("#", limit = 2)
    val beforeFragment = fragmentSplit[0]
    val rawRemark = if (fragmentSplit.size > 1) urlDecode(fragmentSplit[1]) else ""

    val querySplit = beforeFragment.split("?", limit = 2)
    val authority = querySplit[0]
    val queryStr = if (querySplit.size > 1) querySplit[1] else ""
    val params = parseQueryParams(queryStr)

    val atIndex = authority.lastIndexOf('@')
    if (atIndex <= 0) return null
    val rawPassword = urlDecode(authority.substring(0, atIndex)).trim()
    val hostPortPart = authority.substring(atIndex + 1).trim()

    val (host, authorityPortSpec) =
      if (hostPortPart.startsWith("[")) {
        val closeBracket = hostPortPart.indexOf(']')
        if (closeBracket <= 1) return null
        val h = hostPortPart.substring(1, closeBracket).trim()
        val after = hostPortPart.substring(closeBracket + 1).substringBefore('/').trim()
        val pSpec = if (after.startsWith(":")) after.substring(1).trim() else ""
        h to pSpec
      } else {
        val colon = hostPortPart.lastIndexOf(':')
        if (colon > 0) {
          val h = hostPortPart.substring(0, colon).trim()
          val pSpec = hostPortPart.substring(colon + 1).substringBefore('/').trim()
          h to pSpec
        } else {
          hostPortPart.substringBefore('/').trim() to ""
        }
      }

    val rawPortSpec =
      firstNonBlank(params["portRange"], params["ports"], authorityPortSpec)
        .ifBlank { com.example.vpn.zivpn.ZivpnManager.DEFAULT_PORT_RANGE }
    val parsedPorts = parseZivpnPortSpec(rawPortSpec) ?: return null
    if (host.isEmpty() || rawPassword.isEmpty()) return null

    val obfs =
      firstNonBlank(params["obfs"], params["obfsParam"])
        .ifBlank { com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS }
    val upMbps =
      firstNonBlank(params["up"], params["up_mbps"], params["upMbps"]).toIntOrNull()?.coerceIn(1, 10_000) ?: 100
    val downMbps =
      firstNonBlank(params["down"], params["down_mbps"], params["downMbps"]).toIntOrNull()?.coerceIn(1, 10_000) ?: 100
    val recvWindow =
      firstNonBlank(params["recvWindow"], params["recv_window"], params["receiveWindow"])
        .toIntOrNull()
        ?.coerceIn(1, 64)
        ?: com.example.vpn.zivpn.ZivpnManager.DEFAULT_RECV_WINDOW

    return createZivpnServer(
      name = rawRemark,
      host = host,
      portRange = parsedPorts.second,
      password = rawPassword,
      obfs = obfs,
      upMbps = upMbps,
      downMbps = downMbps,
      recvWindow = recvWindow,
      isCustom = isCustom,
    ).copy(rawUri = uri)
  }

  private fun toVlessUri(server: VpnServer): String {
    val hostPart =
      if (server.address.contains(":") && !server.address.startsWith("[")) {
        "[${server.address.trim()}]"
      } else {
        server.address.trim()
      }
    val params = mutableListOf<String>()
    params.add("encryption=${urlEncode(server.encryption.ifBlank { "none" })}")
    params.add("security=${urlEncode(server.tlsMode.ifBlank { "none" })}")
    params.add("type=${urlEncode(server.network.ifBlank { "tcp" })}")
    if (server.sni.isNotBlank()) params.add("sni=${urlEncode(server.sni)}")
    if (server.host.isNotBlank()) params.add("host=${urlEncode(server.host)}")
    if (server.path.isNotBlank()) params.add("path=${urlEncode(server.path)}")
    if (server.flow.isNotBlank()) params.add("flow=${urlEncode(server.flow)}")
    if (server.fingerprint.isNotBlank()) params.add("fp=${urlEncode(server.fingerprint)}")
    if (server.alpn.isNotBlank()) params.add("alpn=${urlEncode(server.alpn)}")
    if (server.publicKey.isNotBlank()) params.add("pbk=${urlEncode(server.publicKey)}")
    if (server.shortId.isNotBlank()) params.add("sid=${urlEncode(server.shortId)}")
    if (server.spiderX.isNotBlank()) params.add("spx=${urlEncode(server.spiderX)}")
    if (server.serviceName.isNotBlank()) params.add("serviceName=${urlEncode(server.serviceName)}")
    if (server.allowInsecure) params.add("allowInsecure=1")
    val remark = if (server.name.isNotBlank()) "#${urlEncode(server.name)}" else ""
    return "vless://${urlEncode(server.uuid)}@$hostPart:${server.port}?${params.joinToString("&")}$remark"
  }

  private fun toVmessUri(server: VpnServer): String {
    val json =
      JSONObject().apply {
        put("v", "2")
        put("ps", server.name)
        put("add", server.address)
        put("port", server.port.toString())
        put("id", server.uuid)
        put("aid", server.alterId.toString())
        put("scy", server.security)
        put("net", server.network)
        put("type", server.headerType)
        put("host", server.host)
        put("path", if (server.network == "grpc" && server.serviceName.isNotBlank()) server.serviceName else server.path)
        put("tls", if (server.tlsMode == "tls" || server.tlsMode == "reality") server.tlsMode else "")
        if (server.sni.isNotBlank()) put("sni", server.sni)
        if (server.alpn.isNotBlank()) put("alpn", server.alpn)
        if (server.fingerprint.isNotBlank()) put("fp", server.fingerprint)
        if (server.allowInsecure) put("allowInsecure", "1")
      }
    val encoded =
      Base64.encodeToString(json.toString().toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
    return "vmess://$encoded"
  }

  fun parseProxyString(rawProxy: String): Pair<String, Int>? {
    val cleaned = rawProxy.trim()
    if (cleaned.isEmpty()) return null
    val withoutScheme =
      cleaned.removePrefix("http://").removePrefix("https://").trimEnd('/')
    parseHostPort(withoutScheme)?.let { (h, p) ->
      if (h.isNotBlank() && p in 1..65535) return h.trim() to p
    }
    if (!withoutScheme.contains(":") && withoutScheme.isNotBlank()) {
      return withoutScheme to 8080
    }
    return null
  }

  private fun parseProxyHostPort(
    proxyString: String,
    explicitHost: String,
    explicitPort: Int,
  ): Pair<String, Int> {
    parseProxyString(proxyString)?.let { return it }
    val cleanHost = explicitHost.trim().let { if (it == "null") "" else it }
    return if (cleanHost.isNotEmpty() && explicitPort in 1..65535) {
      cleanHost to explicitPort
    } else if (cleanHost.isNotEmpty()) {
      cleanHost to 8080
    } else {
      "" to 0
    }
  }

  private fun parseSsh(uri: String, isCustom: Boolean): VpnServer? {
    val body = uri.substring("ssh://".length)
    val fragmentSplit = body.split("#", limit = 2)
    val beforeFragment = fragmentSplit[0]
    val rawRemark = if (fragmentSplit.size > 1) urlDecode(fragmentSplit[1]) else ""

    val querySplit = beforeFragment.split("?", limit = 2)
    val authority = querySplit[0]
    val queryStr = if (querySplit.size > 1) querySplit[1] else ""
    val params = parseQueryParams(queryStr)

    val atIndex = authority.lastIndexOf('@')
    if (atIndex <= 0) return null
    val credentials = authority.substring(0, atIndex)
    val hostPort = authority.substring(atIndex + 1).trim()
    val colonIdx = credentials.indexOf(':')
    val username =
      if (colonIdx >= 0) urlDecode(credentials.substring(0, colonIdx)).trim()
      else urlDecode(credentials).trim()
    val password =
      if (colonIdx >= 0) urlDecode(credentials.substring(colonIdx + 1)) else ""

    val (host, port) =
      parseHostPort(hostPort)
        ?: run {
          val cleanedHost = hostPort.substringBefore('/').trim()
          if (cleanedHost.isNotBlank() && !cleanedHost.contains(":")) cleanedHost to 22 else return null
        }
    if (username.isEmpty() || host.isEmpty() || port !in 1..65535) return null

    val rawProxyParam = params["proxy"] ?: params["httpProxy"] ?: ""
    val (proxyHost, proxyPort) = parseProxyHostPort(rawProxyParam, "", 0)
    val rawPayloadParam = params["payload"].orEmpty()
    val decodedPayload = decodeBase64PayloadSafely(rawPayloadParam)
    val dnsParam = params["dns"] ?: params["dnsServer"] ?: ""
    val nsParam = params["ns"] ?: params["nameserver"] ?: ""
    val pubkeyParam = params["pubkey"] ?: params["publicKey"] ?: ""
    val modeParam = (params["mode"] ?: "").lowercase()
    val tunnelMode =
      if (modeParam == "slowdns" || modeParam == "dnstt" || (nsParam.isNotBlank() && pubkeyParam.isNotBlank())) {
        SshTunnelMode.SLOW_DNS
      } else {
        SshTunnelMode.DIRECT_PAYLOAD
      }

    val server =
      createSshServer(
        name = rawRemark,
        host = host,
        port = port,
        username = username,
        password = password,
        payload = decodedPayload,
        sshProxyHost = proxyHost,
        sshProxyPort = proxyPort,
        sshTunnelMode = tunnelMode,
        slowDnsServerIp = dnsParam,
        slowDnsNameserver = nsParam,
        slowDnsPublicKey = pubkeyParam,
        isCustom = isCustom,
      )
    return server.copy(rawUri = uri)
  }

  private fun parseVless(uri: String, isCustom: Boolean): VpnServer? {
    val body = uri.substring("vless://".length)
    val fragmentSplit = body.split("#", limit = 2)
    val beforeFragment = fragmentSplit[0]
    val rawRemark = if (fragmentSplit.size > 1) urlDecode(fragmentSplit[1]) else ""

    val querySplit = beforeFragment.split("?", limit = 2)
    val authority = querySplit[0]
    val queryStr = if (querySplit.size > 1) querySplit[1] else ""

    val atIndex = authority.indexOf('@')
    if (atIndex <= 0) return null
    val uuid = urlDecode(authority.substring(0, atIndex)).trim()
    val hostPort = authority.substring(atIndex + 1).trim()
    val (address, port) = parseHostPort(hostPort) ?: return null
    if (uuid.isEmpty() || address.isEmpty() || port !in 1..65535) return null

    val params = parseQueryParams(queryStr)
    val network = params["type"]?.trim()?.lowercase()?.ifEmpty { "tcp" } ?: "tcp"
    val securityMode = params["security"]?.trim()?.lowercase()?.ifEmpty { "none" } ?: "none"
    val sni = params["sni"] ?: params["peer"] ?: ""
    val host = params["host"] ?: ""
    val path = params["path"] ?: ""
    val headerType = params["headerType"] ?: "none"
    val flow = params["flow"] ?: ""
    val encryption = params["encryption"] ?: "none"
    val fp = params["fp"] ?: ""
    val alpn = params["alpn"] ?: ""
    val pbk = params["pbk"] ?: ""
    val sid = params["sid"] ?: ""
    val spx = params["spx"] ?: ""
    val serviceName = params["serviceName"] ?: ""
    val mode = params["mode"] ?: ""
    val allowInsecure = params["allowInsecure"] == "1" || params["allowInsecure"] == "true"

    val remarks = rawRemark.ifBlank { "VLESS · $address:$port" }
    return VpnServer(
      id = stableId("VLESS|$address|$port|$uuid|$network|$securityMode|$path|$sni|$flow"),
      name = remarks,
      protocol = VpnProtocol.VLESS,
      address = address,
      port = port,
      uuid = uuid,
      network = network,
      tlsMode = securityMode,
      sni = sni,
      host = host,
      path = path,
      headerType = headerType,
      flow = flow,
      encryption = encryption,
      fingerprint = fp,
      alpn = alpn,
      publicKey = pbk,
      shortId = sid,
      spiderX = spx,
      serviceName = serviceName,
      mode = mode,
      allowInsecure = allowInsecure,
      rawUri = uri,
      isCustom = isCustom,
    )
  }

  private fun parseVmess(uri: String, isCustom: Boolean): VpnServer? {
    val encoded = uri.substring("vmess://".length).trim()
    val jsonStr = decodeBase64Flexible(encoded) ?: return null
    val json = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null

    val address = json.optString("add").trim()
    val port = parsePortValue(json.opt("port"))
    val uuid = json.optString("id").trim()
    if (address.isEmpty() || port !in 1..65535 || uuid.isEmpty()) return null

    val remarks = json.optString("ps").trim().ifBlank { "VMess · $address:$port" }
    val alterId = json.optInt("aid", json.optString("aid").toIntOrNull() ?: 0)
    val security = json.optString("scy").trim().ifEmpty { "auto" }
    val network = json.optString("net").trim().ifEmpty { "tcp" }.lowercase()
    val headerType = json.optString("type").trim().ifEmpty { "none" }
    val host = json.optString("host").trim()
    val path = json.optString("path").trim()
    val tlsRaw = json.optString("tls").trim().lowercase()
    val tlsMode = if (tlsRaw == "tls" || tlsRaw == "reality") tlsRaw else "none"
    val sni = json.optString("sni").trim()
    val alpn = json.optString("alpn").trim()
    val fp = json.optString("fp").trim()
    val allowInsecure =
      json.optBoolean("allowInsecure", false) || json.optString("allowInsecure") == "1"

    return VpnServer(
      id = stableId("VMESS|$address|$port|$uuid|$network|$tlsMode|$path|$sni"),
      name = remarks,
      protocol = VpnProtocol.VMESS,
      address = address,
      port = port,
      uuid = uuid,
      alterId = alterId,
      security = security,
      network = network,
      tlsMode = tlsMode,
      sni = sni,
      host = host,
      path = path,
      headerType = headerType,
      fingerprint = fp,
      alpn = alpn,
      serviceName = if (network == "grpc") path else "",
      allowInsecure = allowInsecure,
      rawUri = uri,
      isCustom = isCustom,
    )
  }

  private fun parsePortValue(raw: Any?): Int =
    when (raw) {
      is Number -> raw.toInt()
      is String -> raw.trim().toIntOrNull() ?: 0
      else -> 0
    }

  private fun parseHostPort(hostPort: String): Pair<String, Int>? {
    val cleanHostPort = hostPort.substringBefore('/').trim()
    return if (cleanHostPort.startsWith("[")) {
      val closeBracket = cleanHostPort.indexOf(']')
      if (closeBracket <= 1) return null
      val host = cleanHostPort.substring(1, closeBracket).trim()
      val portPart = cleanHostPort.substring(closeBracket + 1)
      if (!portPart.startsWith(":")) return null
      val port = portPart.substring(1).trim().toIntOrNull() ?: return null
      if (port !in 1..65535) return null
      host to port
    } else {
      val colon = cleanHostPort.lastIndexOf(':')
      if (colon <= 0) return null
      val host = cleanHostPort.substring(0, colon).trim()
      val port = cleanHostPort.substring(colon + 1).trim().toIntOrNull() ?: return null
      if (port !in 1..65535) return null
      host to port
    }
  }

  private fun parseQueryParams(query: String): Map<String, String> {
    if (query.isBlank()) return emptyMap()
    val map = mutableMapOf<String, String>()
    query.split("&").forEach { pair ->
      val idx = pair.indexOf('=')
      if (idx > 0) {
        val key = urlDecode(pair.substring(0, idx))
        val value = urlDecode(pair.substring(idx + 1))
        map[key] = value
      }
    }
    return map
  }

  private fun urlEncode(value: String): String {
    return runCatching { URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20") }
      .getOrDefault(value)
  }

  private fun urlDecode(value: String): String {
    return runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }
      .getOrDefault(value)
  }

  private fun decodeBase64PayloadSafely(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    // If already looks like plain-text payload template, keep as-is
    if (trimmed.contains("[crlf]", ignoreCase = true) ||
      trimmed.contains("[host", ignoreCase = true) ||
      trimmed.contains("\n") ||
      trimmed.contains("\r") ||
      trimmed.contains(" ")
    ) {
      return trimmed
    }
    val decoded = decodeBase64Flexible(trimmed) ?: return trimmed
    val looksValidText =
      decoded.isNotEmpty() &&
        decoded.none { ch ->
          ch == '\uFFFD' || (ch.code < 0x20 && ch != '\r' && ch != '\n' && ch != '\t')
        }
    return if (looksValidText) decoded else trimmed
  }

  private fun decodeBase64Flexible(raw: String): String? {
    val sanitized = raw.trim().replace("\n", "").replace("\r", "")
    val flagsList =
      listOf(
        Base64.DEFAULT,
        Base64.URL_SAFE or Base64.NO_WRAP,
        Base64.NO_WRAP or Base64.NO_PADDING,
        Base64.URL_SAFE or Base64.NO_PADDING,
      )
    for (flags in flagsList) {
      val decoded =
        runCatching {
            String(Base64.decode(sanitized, flags), StandardCharsets.UTF_8)
          }
          .getOrNull()
      if (!decoded.isNullOrBlank()) return decoded
    }
    return null
  }

  private fun firstNonBlank(vararg values: String?): String {
    for (v in values) {
      if (!v.isNullOrBlank() && v != "null") return v.trim()
    }
    return ""
  }

  private fun stableId(seed: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(StandardCharsets.UTF_8))
    return bytes.take(12).joinToString("") { "%02x".format(it) }
  }

  fun toStorageJson(servers: List<VpnServer>): String {
    val arr = JSONArray()
    servers.forEach { s ->
      arr.put(
        JSONObject().apply {
          put("id", s.id)
          put("name", s.name)
          put("protocol", s.protocol.name)
          put("address", s.address)
          put("port", s.port)
          put("uuid", s.uuid)
          put("alterId", s.alterId)
          put("security", s.security)
          put("network", s.network)
          put("tlsMode", s.tlsMode)
          put("sni", s.sni)
          put("host", s.host)
          put("path", s.path)
          put("headerType", s.headerType)
          put("flow", s.flow)
          put("encryption", s.encryption)
          put("fingerprint", s.fingerprint)
          put("alpn", s.alpn)
          put("publicKey", s.publicKey)
          put("shortId", s.shortId)
          put("spiderX", s.spiderX)
          put("serviceName", s.serviceName)
          put("mode", s.mode)
          put("allowInsecure", s.allowInsecure)
          put("username", s.username)
          put("password", s.password)
          put("payload", s.payload)
          put("sshProxyHost", s.sshProxyHost)
          put("sshProxyPort", s.sshProxyPort)
          put("sshTunnelMode", s.sshTunnelMode.name)
          put("slowDnsServerIp", s.slowDnsServerIp)
          put("slowDnsNameserver", s.slowDnsNameserver)
          put("slowDnsPublicKey", s.slowDnsPublicKey)
          put("zivpnPortRange", s.zivpnPortRange)
          put("zivpnObfs", s.zivpnObfs)
          put("zivpnUpMbps", s.zivpnUpMbps)
          put("zivpnDownMbps", s.zivpnDownMbps)
          put("zivpnRecvWindow", s.effectiveZivpnRecvWindow)
          put("rawUri", if (s.isLocked && !ConfigCrypto.isLockedUri(s.rawUri)) "" else s.rawUri)
          put("country", s.country)
          if (s.lockedDeviceId.isNotBlank()) put("lockedDeviceId", s.lockedDeviceId)
          if (s.expiresAtEpochMs > 0L) put("expiresAtEpochMs", s.expiresAtEpochMs)
          put("isCustom", s.isCustom)
          put("isLocked", s.isLocked)
          if (s.latencyMs != null) put("latencyMs", s.latencyMs)
        }
      )
    }
    return arr.toString()
  }

  fun fromStorageJson(raw: String): List<VpnServer> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
          for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val protocol =
              runCatching { VpnProtocol.valueOf(o.optString("protocol")) }
                .getOrNull() ?: continue
            val locked = o.optBoolean("isLocked", false)
            val storedRawUri = o.optString("rawUri", "")
            val tunnelMode =
              runCatching { SshTunnelMode.valueOf(o.optString("sshTunnelMode")) }
                .getOrDefault(SshTunnelMode.DIRECT_PAYLOAD)
            add(
              VpnServer(
                id = o.optString("id"),
                name = o.optString("name"),
                protocol = protocol,
                address = o.optString("address"),
                port = o.optInt("port"),
                uuid = o.optString("uuid", ""),
                alterId = o.optInt("alterId", 0),
                security = o.optString("security", "auto"),
                network = o.optString("network", "tcp"),
                tlsMode = o.optString("tlsMode", "none").trim().lowercase().ifEmpty { "none" },
                sni = o.optString("sni", ""),
                host = o.optString("host", ""),
                path = o.optString("path", ""),
                headerType = o.optString("headerType", "none"),
                flow = o.optString("flow", ""),
                encryption = o.optString("encryption", "none"),
                fingerprint = o.optString("fingerprint", ""),
                alpn = o.optString("alpn", ""),
                publicKey = o.optString("publicKey", ""),
                shortId = o.optString("shortId", ""),
                spiderX = o.optString("spiderX", ""),
                serviceName = o.optString("serviceName", ""),
                mode = o.optString("mode", ""),
                allowInsecure = o.optBoolean("allowInsecure", false),
                username = o.optString("username", ""),
                password = o.optString("password", ""),
                payload = o.optString("payload", ""),
                sshProxyHost = o.optString("sshProxyHost", ""),
                sshProxyPort = o.optInt("sshProxyPort", 0),
                sshTunnelMode = tunnelMode,
                slowDnsServerIp = o.optString("slowDnsServerIp", ""),
                slowDnsNameserver = o.optString("slowDnsNameserver", ""),
                slowDnsPublicKey = o.optString("slowDnsPublicKey", ""),
                zivpnPortRange = o.optString("zivpnPortRange", ""),
                zivpnObfs = o.optString("zivpnObfs", ""),
                zivpnUpMbps = o.optInt("zivpnUpMbps", 100).coerceIn(1, 10_000),
                zivpnDownMbps = o.optInt("zivpnDownMbps", 100).coerceIn(1, 10_000),
                zivpnRecvWindow = o.optInt("zivpnRecvWindow", 2).coerceIn(1, 64),
                rawUri = if (locked && !ConfigCrypto.isLockedUri(storedRawUri)) "" else storedRawUri,
                country = o.optString("country", ""),
                lockedDeviceId = DeviceIdManager.normalizeHardwareId(o.optString("lockedDeviceId", "")),
                expiresAtEpochMs = o.optLong("expiresAtEpochMs", 0L).coerceAtLeast(0L),
                isCustom = o.optBoolean("isCustom", false),
                isLocked = locked,
                latencyMs = if (o.has("latencyMs")) o.optLong("latencyMs") else null,
              )
            )
          }
        }
      }
      .getOrDefault(emptyList())
  }
}
