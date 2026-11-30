package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import android.content.pm.PackageInfo
import com.example.vpn.model.VpnProtocol
import com.example.vpn.parser.VpnLinkParser
import com.example.vpn.parser.XrayConfigBuilder
import com.example.vpn.security.SecurityGuard
import com.example.vpn.security.ThreatType
import java.nio.charset.StandardCharsets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read app name string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PAO Tunnel", appName)
  }

  @Test
  fun `parse vless reality link and generate valid xray config`() {
    val uri =
      "vless://11111111-2222-3333-4444-555555555555@sg.example.com:443?encryption=none&security=reality&sni=www.google.com&fp=chrome&pbk=testPublicKey&sid=abcd&type=tcp&flow=xtls-rprx-vision#SG%20Node"
    val server = VpnLinkParser.parseUri(uri, isCustom = true)
    assertNotNull(server)
    server!!
    assertEquals("SG Node", server.name)
    assertEquals(VpnProtocol.VLESS, server.protocol)
    assertEquals("sg.example.com", server.address)
    assertEquals(443, server.port)
    assertEquals("reality", server.tlsMode)
    assertEquals("xtls-rprx-vision", server.flow)

    val config = JSONObject(XrayConfigBuilder.buildConfig(server, enableTunInbound = true))
    val outbounds = config.getJSONArray("outbounds")
    assertEquals("vless", outbounds.getJSONObject(0).getString("protocol"))
    assertEquals("tun", config.getJSONArray("inbounds").getJSONObject(0).getString("protocol"))
  }

  @Test
  fun `parse vmess link and servers json formats`() {
    val vmessJson =
      JSONObject()
        .apply {
          put("v", "2")
          put("ps", "JP Tokyo WS")
          put("add", "jp.example.com")
          put("port", "443")
          put("id", "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
          put("aid", "0")
          put("net", "ws")
          put("type", "none")
          put("host", "cdn.example.com")
          put("path", "/ws")
          put("tls", "tls")
        }
        .toString()
    val vmessLink =
      "vmess://" +
        Base64.encodeToString(vmessJson.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    val serversPayload =
      """
      {
        "servers": [
          {"name": "Tokyo Custom", "url": "$vmessLink"},
          {"name": "US Direct", "protocol": "vless", "address": "us.example.com", "port": 8443, "id": "12345678-1234-1234-1234-123456789012", "network": "ws", "security": "tls", "sni": "us.example.com", "path": "/vless"}
        ]
      }
      """
        .trimIndent()

    val parsed = VpnLinkParser.parseServersPayload(serversPayload)
    assertEquals(2, parsed.size)
    assertEquals("Tokyo Custom", parsed[0].name)
    assertEquals(VpnProtocol.VMESS, parsed[0].protocol)
    assertEquals("ws", parsed[0].network)
    assertEquals("US Direct", parsed[1].name)
    assertEquals(VpnProtocol.VLESS, parsed[1].protocol)
    assertTrue(XrayConfigBuilder.buildConfig(parsed[0]).contains("\"protocol\": \"vmess\""))
  }

  @Test
  fun `build valid xray configs for port 80 plain vless and port 443 tls vless`() {
    val port80Uri =
      "vless://11111111-2222-3333-4444-555555555555@example.com:80?encryption=none&security=none&type=ws&host=example.com&path=%2Fws#Port80"
    val port443Uri =
      "vless://11111111-2222-3333-4444-555555555555@example.com:443?encryption=none&security=tls&sni=example.com&type=ws&host=example.com&path=%2Fws#Port443"

    val s80 = VpnLinkParser.parseUri(port80Uri)!!
    val s443 = VpnLinkParser.parseUri(port443Uri)!!

    val cfg80 = JSONObject(XrayConfigBuilder.buildConfig(s80))
    val outbound80 = cfg80.getJSONArray("outbounds").getJSONObject(0)
    val vnext80 = outbound80.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
    assertEquals("example-com.local", vnext80.getString("address"))
    assertEquals("example.com", cfg80.getJSONObject("dns").getJSONObject("hosts").getString("example-com.local"))
    val stream80 = outbound80.getJSONObject("streamSettings")
    assertEquals("none", stream80.getString("security"))
    assertEquals("UseIP", stream80.getJSONObject("sockopt").getString("domainStrategy"))
    assertFalse(stream80.has("tlsSettings"))

    val cfg443 = JSONObject(XrayConfigBuilder.buildConfig(s443))
    val stream443 = cfg443.getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings")
    assertEquals("tls", stream443.getString("security"))
    assertFalse(stream443.getJSONObject("tlsSettings").has("allowInsecure"))
  }

  @Test
  fun `convert public ipv4 address to private local domain when vless security is none or empty and map dns hosts`() {
    val ipPort80Uri =
      "vless://11111111-2222-3333-4444-555555555555@157.85.103.29:80?encryption=none&security=&type=ws&host=bug.example.com&path=%2Fws#IP80"
    val ipPort443Uri =
      "vless://11111111-2222-3333-4444-555555555555@157.85.103.29:443?encryption=none&security=tls&sni=bug.example.com&type=ws&host=bug.example.com&path=%2Fws#IP443"

    val s80 = VpnLinkParser.parseUri(ipPort80Uri)!!
    assertEquals("none", s80.tlsMode)
    val cfg80 = JSONObject(XrayConfigBuilder.buildConfig(s80))
    val dnsHosts80 = cfg80.getJSONObject("dns").getJSONObject("hosts")
    assertEquals("157.85.103.29", dnsHosts80.getString("157-85-103-29.local"))

    val outbound80 = cfg80.getJSONArray("outbounds").getJSONObject(0)
    val vnext80 = outbound80.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
    assertEquals("157-85-103-29.local", vnext80.getString("address"))
    val stream80 = outbound80.getJSONObject("streamSettings")
    assertEquals("UseIP", stream80.getJSONObject("sockopt").getString("domainStrategy"))
    val wsHost80 = stream80.getJSONObject("wsSettings").getJSONObject("headers").getString("Host")
    assertEquals("bug.example.com", wsHost80)

    val s443 = VpnLinkParser.parseUri(ipPort443Uri)!!
    val cfg443 = JSONObject(XrayConfigBuilder.buildConfig(s443))
    assertFalse(cfg443.getJSONObject("dns").has("hosts"))
    val vnext443 =
      cfg443
        .getJSONArray("outbounds")
        .getJSONObject(0)
        .getJSONObject("settings")
        .getJSONArray("vnext")
        .getJSONObject(0)
    assertEquals("157.85.103.29", vnext443.getString("address"))
  }

  @Test
  fun `create ssh server parse ssh uri and build tun2socks socks5 xray config`() {
    val sshServer =
      VpnLinkParser.createSshServer(
        name = "SG SSH 443",
        host = "157.85.103.29",
        port = 443,
        username = "pao_user",
        password = "secret_pw",
        payload = "GET / HTTP/1.1[crlf]Host: bug.example.com[crlf]Upgrade: websocket[crlf][crlf]",
      )

    assertEquals(VpnProtocol.SSH, sshServer.protocol)
    assertEquals("pao_user · PAYLOAD", sshServer.transportSummary)

    val roundTripped = VpnLinkParser.fromStorageJson(VpnLinkParser.toStorageJson(listOf(sshServer))).first()
    assertEquals("pao_user", roundTripped.username)
    assertEquals("secret_pw", roundTripped.password)
    assertTrue(roundTripped.payload.contains("Upgrade: websocket"))

    val parsedUri = VpnLinkParser.parseUri("ssh://alice:pass123@ssh.example.com:22#My%20SSH")!!
    assertEquals(VpnProtocol.SSH, parsedUri.protocol)
    assertEquals("My SSH", parsedUri.name)
    assertEquals("alice", parsedUri.username)
    assertEquals("pass123", parsedUri.password)
    assertEquals(22, parsedUri.port)

    val config = JSONObject(XrayConfigBuilder.buildConfig(sshServer, enableTunInbound = true, sshLocalSocksPort = 10808))
    val inbounds = config.getJSONArray("inbounds")
    assertEquals(1, inbounds.length())
    assertEquals("tun", inbounds.getJSONObject(0).getString("protocol"))

    val proxyOutbound = config.getJSONArray("outbounds").getJSONObject(0)
    assertEquals("proxy", proxyOutbound.getString("tag"))
    assertEquals("socks", proxyOutbound.getString("protocol"))
    val socksTarget = proxyOutbound.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
    assertEquals("127.0.0.1", socksTarget.getString("address"))
    assertEquals(10808, socksTarget.getInt("port"))

    val formattedPayload =
      com.example.vpn.ssh.SshPayloadHelper.formatPayload(
        "CONNECT [host_port] [protocol][crlf]Host: [host][crlf][crlf]",
        "157.85.103.29",
        443,
      )
    assertEquals("CONNECT 157.85.103.29:443 HTTP/1.1\r\nHost: 157.85.103.29\r\n\r\n", formattedPayload)
  }

  @Test
  fun `parse and export ssh link with proxy and base64 payload and mixed subscription`() {
    val rawPayload = "GET / HTTP/1.1[crlf]Host: bug.example.com[crlf]Upgrade: websocket[crlf][crlf]"
    val b64Payload =
      Base64.encodeToString(
        rawPayload.toByteArray(StandardCharsets.UTF_8),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
      )
    val sshLink =
      "ssh://pao_user:pass%40123@157.85.103.29:443?proxy=104.16.0.1%3A80&payload=$b64Payload#Myanmar%20SSH"

    val parsedSsh = VpnLinkParser.parseUri(sshLink, isCustom = true)!!
    assertEquals(VpnProtocol.SSH, parsedSsh.protocol)
    assertEquals("Myanmar SSH", parsedSsh.name)
    assertEquals("157.85.103.29", parsedSsh.address)
    assertEquals(443, parsedSsh.port)
    assertEquals("pao_user", parsedSsh.username)
    assertEquals("pass@123", parsedSsh.password)
    assertEquals("104.16.0.1", parsedSsh.sshProxyHost)
    assertEquals(80, parsedSsh.sshProxyPort)
    assertEquals("104.16.0.1:80", parsedSsh.sshProxyDisplay)
    assertEquals(rawPayload, parsedSsh.payload)

    val exportedUri = VpnLinkParser.toSshUri(parsedSsh)
    assertTrue(exportedUri.startsWith("ssh://pao_user:"))
    val reparsed = VpnLinkParser.parseUri(exportedUri, isCustom = true)!!
    assertEquals(parsedSsh.address, reparsed.address)
    assertEquals(parsedSsh.port, reparsed.port)
    assertEquals(parsedSsh.username, reparsed.username)
    assertEquals(parsedSsh.password, reparsed.password)
    assertEquals(parsedSsh.sshProxyDisplay, reparsed.sshProxyDisplay)
    assertEquals(parsedSsh.payload, reparsed.payload)
    assertEquals(parsedSsh.name, reparsed.name)

    val mixedSubscription =
      """
      vless://11111111-2222-3333-4444-555555555555@sg.example.com:443?encryption=none&security=tls#V2Ray%20SG
      $sshLink
      """
        .trimIndent()
    val subServers = VpnLinkParser.parseServersPayload(mixedSubscription)
    assertEquals(2, subServers.size)
    assertEquals(VpnProtocol.VLESS, subServers[0].protocol)
    assertEquals(VpnProtocol.SSH, subServers[1].protocol)
    assertEquals("104.16.0.1:80", subServers[1].sshProxyDisplay)
  }

  @Test
  fun `parse remote sync payload extracts version notice and servers`() {
    val json =
      """
      {
        "version": 2,
        "notice": "Dtac Free နှင့် StarLink Bypass ဖိုင်အသစ်များ ထည့်ပေးထားပါသည်",
        "servers": [
          "vless://11111111-2222-3333-4444-555555555555@sg.example.com:443?encryption=none&security=tls#SG%20Node"
        ]
      }
      """
        .trimIndent()

    val result = VpnLinkParser.parseRemoteSyncPayload(json)
    assertEquals(2, result.version)
    assertEquals("Dtac Free နှင့် StarLink Bypass ဖိုင်အသစ်များ ထည့်ပေးထားပါသည်", result.notice)
    assertEquals(1, result.servers.size)
  }

  @Test
  fun `security guard blocks connection when packet sniffer package is installed`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertNull(SecurityGuard.inspectDevice(context))

    val shadowPm = Shadows.shadowOf(context.packageManager)
    val pkgInfo = PackageInfo().apply { packageName = "com.guoshi.httpcanary" }
    shadowPm.installPackage(pkgInfo)

    val threat = SecurityGuard.inspectDevice(context)
    assertNotNull(threat)
    assertEquals(ThreatType.PACKET_SNIFFER, threat!!.type)
    assertEquals("Security Warning: Packet Sniffer detected!", threat.message)
  }

  @Test
  fun `zivpnManager builds valid hysteria udp json and xray routes to 10808`() {
    val server =
      VpnLinkParser.createZivpnServer(
        name = "SG ZIVPN",
        host = "157.85.103.29",
        portRange = "6000-19999",
        password = "zivpn_secret_pass",
        obfs = "zivpn_obfs",
        upMbps = 100,
        downMbps = 100,
        isCustom = true,
      )

    assertEquals(VpnProtocol.ZIVPN, server.protocol)
    assertEquals(6000, server.port)
    assertEquals("6000-19999", server.effectiveZivpnPortRange)
    assertEquals("157.85.103.29:6000-19999", server.effectiveZivpnServerSpec)
    assertEquals("ZIVPN UDP • Protected Config", server.homeDisplaySubtitle)

    val hyJson = JSONObject(com.example.vpn.zivpn.ZivpnManager.buildConfigJson(server, 10808))
    assertEquals("157.85.103.29:6000-19999", hyJson.getString("server"))
    assertEquals("udp", hyJson.getString("protocol"))
    assertEquals("zivpn_secret_pass", hyJson.getString("auth_str"))
    assertEquals("zivpn_obfs", hyJson.getString("obfs"))
    assertEquals(100, hyJson.getInt("up_mbps"))
    assertEquals(100, hyJson.getInt("down_mbps"))
    assertEquals(2_097_152L, hyJson.getLong("recv_window_conn"))
    assertEquals(8_388_608L, hyJson.getLong("recv_window"))
    assertTrue(hyJson.getBoolean("insecure"))
    assertEquals("127.0.0.1:10808", hyJson.getJSONObject("socks5").getString("listen"))

    val defaultObfsServer = server.copy(zivpnObfs = "")
    val hyDefaultObfsJson = JSONObject(com.example.vpn.zivpn.ZivpnManager.buildConfigJson(defaultObfsServer))
    assertEquals("hu``hqbs", hyDefaultObfsJson.getString("obfs"))

    assertEquals(
      listOf("/data/app/lib/arm64/libhysteria.so", "client", "--no-check", "-c", "/cache/zivpn_config.json"),
      com.example.vpn.zivpn.ZivpnManager.buildCommand("/data/app/lib/arm64/libhysteria.so", "/cache/zivpn_config.json"),
    )

    val xrayJson =
      JSONObject(
        XrayConfigBuilder.buildConfig(
          server = server,
          enableTunInbound = true,
          sshLocalSocksPort = com.example.vpn.zivpn.ZivpnManager.LOCAL_SOCKS_PORT,
        )
      )
    val inbounds = xrayJson.getJSONArray("inbounds")
    assertEquals(1, inbounds.length())
    assertEquals("tun-in", inbounds.getJSONObject(0).getString("tag"))

    val proxyOutbound = xrayJson.getJSONArray("outbounds").getJSONObject(0)
    assertEquals("proxy", proxyOutbound.getString("tag"))
    assertEquals("socks", proxyOutbound.getString("protocol"))
    val socksServer = proxyOutbound.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
    assertEquals("127.0.0.1", socksServer.getString("address"))
    assertEquals(10808, socksServer.getInt("port"))
  }
}
