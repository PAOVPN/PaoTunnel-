package com.example.vpn.zivpn

import android.content.Context
import com.example.vpn.model.VpnServer
import com.example.vpn.service.VpnDebugLogStore
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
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
  private val outputTail = StringBuilder()

  val isRunning: Boolean
    get() = processRef.get()?.isAlive == true

  fun buildConfigJson(
    server: VpnServer,
    socksPort: Int = LOCAL_SOCKS_PORT,
  ): String {
    val cleanPassword = server.password.trim()
    val effectiveObfs = server.effectiveZivpnObfs
    val upMbps = server.zivpnUpMbps.coerceIn(1, 10_000)
    val downMbps = server.zivpnDownMbps.coerceIn(1, 10_000)
    val recvWindow = server.effectiveZivpnRecvWindow
    val recvWindowConnBytes = recvWindow.toLong() * RECV_WINDOW_CONN_MULTIPLIER
    val recvWindowBytes = recvWindow.toLong() * RECV_WINDOW_MULTIPLIER

    return buildString {
      appendLine("{")
      appendLine("  \"server\": \"${escapeJson(server.effectiveZivpnServerSpec)}\",")
      appendLine("  \"protocol\": \"udp\",")
      appendLine("  \"obfs\": \"${escapeJson(effectiveObfs)}\",")
      if (cleanPassword.isNotEmpty()) {
        appendLine("  \"auth_str\": \"${escapeJson(cleanPassword)}\",")
      }
      appendLine("  \"up_mbps\": $upMbps,")
      appendLine("  \"down_mbps\": $downMbps,")
      appendLine("  \"recv_window_conn\": $recvWindowConnBytes,")
      appendLine("  \"recv_window\": $recvWindowBytes,")
      appendLine("  \"insecure\": true,")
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

  @Synchronized
  fun start(
    context: Context,
    server: VpnServer,
    socksPort: Int = LOCAL_SOCKS_PORT,
  ): Result<Unit> {
    stop()
    return runCatching {
      require(server.address.trim().isNotEmpty()) { "ZIVPN UDP Server Host / IP is required." }
      require(server.password.trim().isNotEmpty()) { "ZIVPN UDP Password is required." }

      val nativeDir = context.applicationInfo.nativeLibraryDir
      val binaryFile = File(nativeDir, "libhysteria.so")
      if (!binaryFile.exists()) {
        error("Hysteria UDP binary (libhysteria.so) not found in native library directory.")
      }
      if (!binaryFile.canExecute()) {
        runCatching { binaryFile.setExecutable(true, false) }
      }

      val configFile = File(context.cacheDir, CONFIG_FILE_NAME)
      val configJson = buildConfigJson(server, socksPort)
      configFile.writeText(configJson, StandardCharsets.UTF_8)
      runCatching {
        configFile.setReadable(false, false)
        configFile.setReadable(true, true)
      }
      configFileRef.set(configFile)

      val command = buildCommand(binaryFile.absolutePath, configFile.absolutePath)
      VpnDebugLogStore.append(
        "ZIVPN",
        "Starting Hysteria UDP client: server=${server.effectiveZivpnServerSpec} recvWin=${server.effectiveZivpnRecvWindow} socks5=$LOCAL_SOCKS_HOST:$socksPort",
      )
      synchronized(outputTail) { outputTail.clear() }

      val process =
        ProcessBuilder(command)
          .directory(context.cacheDir)
          .redirectErrorStream(true)
          .start()
      processRef.set(process)

      Thread(
          {
            runCatching {
              BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                  val text = line.orEmpty()
                  VpnDebugLogStore.append("ZIVPN", text)
                  synchronized(outputTail) {
                    if (outputTail.length > 2048) {
                      outputTail.delete(0, outputTail.length - 1024)
                    }
                    outputTail.append(text).append('\n')
                  }
                }
              }
            }
          },
          "pao-zivpn-log",
        )
        .apply { isDaemon = true }
        .start()

      waitForLocalSocksReady(process, socksPort)
    }.onFailure {
      stop()
    }
  }

  private fun waitForLocalSocksReady(process: Process, socksPort: Int) {
    val deadlineMs = System.currentTimeMillis() + 10_000L
    while (System.currentTimeMillis() < deadlineMs) {
      if (!process.isAlive) {
        val exitCode = runCatching { process.exitValue() }.getOrDefault(-1)
        val details = synchronized(outputTail) { outputTail.toString().trim() }
        throw IOException(
          if (details.isNotEmpty()) "ZIVPN failed ($exitCode): $details"
          else "ZIVPN Hysteria process exited unexpectedly ($exitCode)."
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
    throw IOException("Timed out waiting for ZIVPN SOCKS5 proxy on $LOCAL_SOCKS_HOST:$socksPort.")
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
