package com.example.vpn.zivpn

import android.content.Context
import com.example.vpn.model.VpnServer
import com.example.vpn.service.VpnDebugLogStore
import com.example.vpn.ssh.SlowDnsManager
import com.example.vpn.ssh.SystemDnsDetector
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

object ZivpnManager {

  const val LOCAL_SOCKS_HOST = "127.0.0.1"
  const val LOCAL_SOCKS_PORT = 10808
  const val DEFAULT_PORT_RANGE = "6000-19999"
  const val DEFAULT_OBFS = "hu``hqbs"
  const val DEFAULT_RECV_WINDOW = 2
  const val RECV_WINDOW_CONN_MULTIPLIER = 1_048_576L
  const val RECV_WINDOW_MULTIPLIER = 4_194_304L
  private const val CONFIG_FILE_NAME = "zivpn_config.json"

  private val processRef = AtomicReference<Process?>(null)
  private val configFileRef = AtomicReference<File?>(null)
  private val outputLines = ArrayList<String>()
  @Volatile
  var lastDiagnosticReport: String = ""
    private set

  val isRunning: Boolean
    get() = processRef.get()?.isAlive == true

  fun isIpLiteral(host: String): Boolean {
    val clean = host.trim().removePrefix("[").removeSuffix("]")
    if (clean.isEmpty()) return false
    val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    if (ipv4.matches(clean)) {
      return clean.split(".").all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
    }
    return clean.contains(":")
  }

  fun formatServerSpec(host: String, portRange: String): String {
    val cleanHost = host.trim()
    val hostPart =
      if (cleanHost.contains(":") && !cleanHost.startsWith("[")) "[$cleanHost]" else cleanHost
    val cleanPorts = portRange.trim().ifBlank { DEFAULT_PORT_RANGE }
    return "$hostPart:$cleanPorts"
  }

  fun buildConfigJson(
    server: VpnServer,
    socksPort: Int = LOCAL_SOCKS_PORT,
    resolvedHostOverride: String? = null,
    resolverEndpoint: String? = null,
  ): String {
    val cleanOriginalHost = server.address.trim()
    val targetHost = resolvedHostOverride?.trim()?.takeIf { it.isNotEmpty() } ?: cleanOriginalHost
    val serverSpec = formatServerSpec(targetHost, server.effectiveZivpnPortRange)
    val cleanPassword = server.password.trim()
    val effectiveObfs = server.effectiveZivpnObfs
    val upMbps = server.zivpnUpMbps.coerceIn(1, 10_000)
    val downMbps = server.zivpnDownMbps.coerceIn(1, 10_000)
    val recvWindow = server.effectiveZivpnRecvWindow
    val recvWindowConnBytes = recvWindow.toLong() * RECV_WINDOW_CONN_MULTIPLIER
    val recvWindowBytes = recvWindow.toLong() * RECV_WINDOW_MULTIPLIER

    return buildString {
      appendLine("{")
      appendLine("  \"server\": \"${escapeJson(serverSpec)}\",")
      appendLine("  \"protocol\": \"udp\",")
      if (cleanOriginalHost.isNotEmpty() && !isIpLiteral(cleanOriginalHost)) {
        appendLine("  \"server_name\": \"${escapeJson(cleanOriginalHost)}\",")
      }
      appendLine("  \"obfs\": \"${escapeJson(effectiveObfs)}\",")
      if (cleanPassword.isNotEmpty()) {
        appendLine("  \"auth_str\": \"${escapeJson(cleanPassword)}\",")
      }
      appendLine("  \"up_mbps\": $upMbps,")
      appendLine("  \"down_mbps\": $downMbps,")
      appendLine("  \"recv_window_conn\": $recvWindowConnBytes,")
      appendLine("  \"recv_window\": $recvWindowBytes,")
      appendLine("  \"insecure\": true,")
      appendLine("  \"retry\": 1,")
      appendLine("  \"retry_interval\": 1,")
      appendLine("  \"handshake_timeout\": 6,")
      if (!resolverEndpoint.isNullOrBlank()) {
        appendLine("  \"resolver\": \"${escapeJson(resolverEndpoint)}\",")
      }
      appendLine("  \"socks5\": {")
      appendLine("    \"listen\": \"$LOCAL_SOCKS_HOST:$socksPort\"")
      appendLine("  }")
      append("}")
    }
  }

  private fun escapeJson(value: String): String {
    val sb = StringBuilder(value.length)
    for (ch in value) {
      when (ch) {
        '\\' -> sb.append("\\\\")
        '"' -> sb.append("\\\"")
        '\b' -> sb.append("\\b")
        '\u000C' -> sb.append("\\f")
        '\n' -> sb.append("\\n")
        '\r' -> sb.append("\\r")
        '\t' -> sb.append("\\t")
        else -> {
          if (ch.code < 0x20) {
            sb.append("\\u%04x".format(ch.code))
          } else {
            sb.append(ch)
          }
        }
      }
    }
    return sb.toString()
  }

  fun buildCommand(binaryPath: String, configFilePath: String): List<String> {
    return listOf(binaryPath, "client", "--no-check", "-c", configFilePath)
  }

  private fun resolveHostForAndroidGo(host: String): Pair<String?, String> {
    val cleanHost = host.trim()
    if (isIpLiteral(cleanHost)) {
      return cleanHost to "Host is already IP literal ($cleanHost)"
    }
    return runCatching {
        val addresses = InetAddress.getAllByName(cleanHost)
        val ipv4 = addresses.firstOrNull { it is Inet4Address }?.hostAddress
        val chosen = ipv4 ?: addresses.firstOrNull()?.hostAddress
        if (!chosen.isNullOrBlank()) {
          chosen to "Resolved $cleanHost -> $chosen"
        } else {
          null to "Android DNS returned no addresses for $cleanHost"
        }
      }
      .getOrElse { err ->
        null to "Android DNS failed for $cleanHost: ${err.message ?: err.javaClass.simpleName}"
      }
  }

  private fun resolveBackupDnsUri(context: Context): String {
    val detected = runCatching { SystemDnsDetector.detectSystemDns(context).dnsIp }.getOrNull()
    val rawDns = detected?.takeIf { it.isNotBlank() } ?: "8.8.8.8"
    return "udp://${SlowDnsManager.formatUdpEndpoint(rawDns)}"
  }

  @Synchronized
  fun start(
    context: Context,
    server: VpnServer,
    socksPort: Int = LOCAL_SOCKS_PORT,
  ): Result<Unit> {
    stop()
    lastDiagnosticReport = ""
    synchronized(outputLines) { outputLines.clear() }

    var binarySummary = ""
    var commandSummary = ""
    var dnsSummary = ""

    return runCatching {
      require(server.address.trim().isNotEmpty()) { "ZIVPN UDP Server Host / IP is required." }
      require(server.password.trim().isNotEmpty()) { "ZIVPN UDP Password is required." }

      val nativeDir = context.applicationInfo.nativeLibraryDir
      val hysteriaFile = File(nativeDir, "libhysteria.so")
      val uzFile = File(nativeDir, "libuz.so")
      val binaryFile =
        when {
          hysteriaFile.exists() -> hysteriaFile
          uzFile.exists() -> uzFile
          else -> hysteriaFile
        }
      if (!binaryFile.exists()) {
        val availableSos =
          File(nativeDir)
            .listFiles()
            ?.joinToString(", ") { "${it.name}(${it.length()}B)" }
            ?.ifBlank { "none" }
            ?: "dir-unreadable"
        binarySummary =
          "nativeLibraryDir=$nativeDir | libhysteria.so exists=${hysteriaFile.exists()} (${hysteriaFile.length()}B) | libuz.so exists=${uzFile.exists()} (${uzFile.length()}B) | found=[$availableSos]"
        VpnDebugLogStore.append("ZIVPN-BIN", binarySummary)
        error("ZIVPN binary missing. $binarySummary")
      }

      if (!binaryFile.canExecute()) {
        runCatching { binaryFile.setExecutable(true, false) }
      }
      binarySummary =
        "Binary: ${binaryFile.absolutePath} (exists=${binaryFile.exists()}, size=${binaryFile.length()} bytes, exec=${binaryFile.canExecute()})"
      VpnDebugLogStore.append("ZIVPN-BIN", binarySummary)

      val (resolvedIp, dnsNote) = resolveHostForAndroidGo(server.address)
      val backupResolver = resolveBackupDnsUri(context)
      dnsSummary = "$dnsNote | resolver=$backupResolver"
      VpnDebugLogStore.append("ZIVPN-DNS", dnsSummary)

      val configFile = File(context.cacheDir, CONFIG_FILE_NAME)
      val configJson =
        buildConfigJson(
          server = server,
          socksPort = socksPort,
          resolvedHostOverride = resolvedIp,
          resolverEndpoint = backupResolver,
        )
      configFile.writeText(configJson, StandardCharsets.UTF_8)
      runCatching {
        configFile.setReadable(false, false)
        configFile.setReadable(true, true)
      }
      configFileRef.set(configFile)

      val command = buildCommand(binaryFile.absolutePath, configFile.absolutePath)
      commandSummary = command.joinToString(" ")
      VpnDebugLogStore.append("ZIVPN-CMD", commandSummary)

      val process =
        ProcessBuilder(command)
          .directory(context.cacheDir)
          .redirectErrorStream(true)
          .start()
      processRef.set(process)

      val logThread =
        Thread(
            {
              runCatching {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                  var line: String?
                  while (reader.readLine().also { line = it } != null) {
                    val text = line.orEmpty()
                    VpnDebugLogStore.append("ZIVPN", text)
                    synchronized(outputLines) {
                      if (outputLines.size >= 120) {
                        outputLines.removeAt(0)
                      }
                      outputLines.add(text)
                    }
                  }
                }
              }
            },
            "pao-zivpn-log",
          )
          .apply {
            isDaemon = true
            start()
          }

      waitForLocalSocksReady(process, logThread, socksPort)
    }.onFailure { err ->
      lastDiagnosticReport =
        buildDiagnosticSnapshot(
          binarySummary = binarySummary,
          dnsSummary = dnsSummary,
          commandSummary = commandSummary,
          errorReason = err.message ?: err.javaClass.simpleName,
        )
      VpnDebugLogStore.append("ZIVPN-FAIL", err.message ?: err.javaClass.simpleName)
      stop()
    }
  }

  fun buildCurrentDiagnosticSnapshot(errorReason: String): String {
    return if (lastDiagnosticReport.isNotBlank()) {
      lastDiagnosticReport
    } else {
      buildDiagnosticSnapshot(
        binarySummary = "",
        dnsSummary = "",
        commandSummary = "",
        errorReason = errorReason,
      )
    }
  }

  private fun buildDiagnosticSnapshot(
    binarySummary: String,
    dnsSummary: String,
    commandSummary: String,
    errorReason: String,
  ): String {
    val lines = synchronized(outputLines) { outputLines.toList() }
    return buildString {
      appendLine("Error: $errorReason")
      if (binarySummary.isNotBlank()) appendLine(binarySummary)
      if (dnsSummary.isNotBlank()) appendLine("DNS: $dnsSummary")
      if (commandSummary.isNotBlank()) appendLine("Command: $commandSummary")
      appendLine("--- Hysteria Output (${lines.size} lines) ---")
      if (lines.isEmpty()) {
        appendLine("(no stdout/stderr output captured)")
      } else {
        lines.forEach { appendLine(it) }
      }
    }.trim()
  }

  private fun waitForLocalSocksReady(process: Process, logThread: Thread, socksPort: Int) {
    val deadlineMs = System.currentTimeMillis() + 15_000L
    while (System.currentTimeMillis() < deadlineMs) {
      if (!process.isAlive) {
        runCatching { logThread.join(400L) }
        val exitCode = runCatching { process.exitValue() }.getOrDefault(-1)
        val details = synchronized(outputLines) { outputLines.joinToString("\n").trim() }
        throw IOException(
          if (details.isNotEmpty()) "Hysteria exited ($exitCode):\n$details"
          else "Hysteria process exited unexpectedly (code $exitCode) with no output."
        )
      }
      val ready =
        runCatching {
            Socket().use { socket ->
              socket.connect(InetSocketAddress(LOCAL_SOCKS_HOST, socksPort), 200)
            }
            true
          }
          .getOrDefault(false)
      if (ready) return
      Thread.sleep(100L)
    }
    val partialOutput = synchronized(outputLines) { outputLines.joinToString("\n").trim() }
    throw IOException(
      buildString {
        append("Timed out (15s) waiting for ZIVPN SOCKS5 on $LOCAL_SOCKS_HOST:$socksPort.")
        if (partialOutput.isNotEmpty()) {
          append("\nOutput so far:\n")
          append(partialOutput)
        }
      }
    )
  }

  @Synchronized
  fun stop() {
    val proc = processRef.getAndSet(null)
    if (proc != null) {
      runCatching {
        proc.destroy()
        if (!proc.waitFor(300L, TimeUnit.MILLISECONDS)) {
          proc.destroyForcibly()
        }
      }
    }
    val configFile = configFileRef.getAndSet(null)
    runCatching { configFile?.delete() }
  }
}
