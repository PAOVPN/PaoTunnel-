package com.example

import com.example.vpn.ssh.PayloadSocketFactory
import com.example.vpn.ssh.SshPayloadHelper
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.PushbackInputStream
import java.nio.charset.StandardCharsets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExampleUnitTest {

  @Before
  fun setUpTestVaultKey() {
    com.example.vpn.crypto.ConfigCrypto.testKeyProvider = {
      ByteArray(32) { idx -> ((idx * 13 + 7) and 0xFF).toByte() }
    }
  }

  @After
  fun tearDownTestVaultKey() {
    com.example.vpn.crypto.ConfigCrypto.testKeyProvider = null
  }

  @Test
  fun formatPayload_translatesAllNetModTagsAndEscapes() {
    val raw =
      "CONNECT [host_port] [protocol][crlf][crlf]" +
        "PATCH / [protocol]\\r\\nHost: [host]\\r\\nPort: [port]\\r\\nUser-Agent: [ua][lf]X-Cr: 1[cr][crlf][crlf]"

    val formatted = SshPayloadHelper.formatPayload(raw, "157.85.103.29", 443)

    val expectedFirst = "CONNECT 157.85.103.29:443 HTTP/1.1\r\n\r\n"
    val expectedSecond =
      "PATCH / HTTP/1.1\r\n" +
        "Host: 157.85.103.29\r\n" +
        "Port: 443\r\n" +
        "User-Agent: Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36\n" +
        "X-Cr: 1\r\r\n\r\n"

    assertEquals(expectedFirst + expectedSecond, formatted)
  }

  @Test
  fun splitSegments_handlesSplitTagAndConcatenatedDoubleRequestsWith100msDelay() {
    val explicitSplit =
      SshPayloadHelper.formatPayload(
        "CONNECT [host_port] [protocol][crlf][crlf][split]GET / [protocol][crlf]Host: bug.com[crlf][crlf]",
        "10.0.0.1",
        443,
      )
    val explicitSegments = SshPayloadHelper.splitSegments(explicitSplit)
    assertEquals(2, explicitSegments.size)
    assertEquals(100L, explicitSegments[0].delayAfterMs)
    assertEquals("CONNECT 10.0.0.1:443 HTTP/1.1\r\n\r\n", String(explicitSegments[0].bytes, StandardCharsets.UTF_8))
    assertEquals("GET / HTTP/1.1\r\nHost: bug.com\r\n\r\n", String(explicitSegments[1].bytes, StandardCharsets.UTF_8))

    val doubleRequestWithoutSplitTag =
      SshPayloadHelper.formatPayload(
        "CONNECT [host_port] [protocol][crlf][crlf]PATCH / [protocol][crlf]Host: bug.com[crlf]Upgrade: websocket[crlf][crlf]",
        "10.0.0.1",
        443,
      )
    val autoSegments = SshPayloadHelper.splitSegments(doubleRequestWithoutSplitTag)
    assertEquals(2, autoSegments.size)
    assertEquals(100L, autoSegments[0].delayAfterMs)
    assertEquals("CONNECT 10.0.0.1:443 HTTP/1.1\r\n\r\n", String(autoSegments[0].bytes, StandardCharsets.UTF_8))
    assertEquals(
      "PATCH / HTTP/1.1\r\nHost: bug.com\r\nUpgrade: websocket\r\n\r\n",
      String(autoSegments[1].bytes, StandardCharsets.UTF_8),
    )
  }

  @Test
  fun consumeHttpUpgradeResponses_tolerates400WithBodyThenConsumes101AndPreservesSshBanner() {
    val errorBody = "<html><a href=\"http://cf.test\">400 Bad Request</a></html>"
    val wireData =
      "HTTP/1.1 400 Bad Request\r\nServer: cloudflare\r\nContent-Length: ${errorBody.length}\r\n\r\n" +
        errorBody +
        "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n" +
        "SSH-2.0-OpenSSH_8.9p1\r\n"

    val input = PushbackInputStream(ByteArrayInputStream(wireData.toByteArray(StandardCharsets.US_ASCII)), 16 * 1024)
    PayloadSocketFactory(rawPayload = "").consumeHttpUpgradeResponses(
      socket = null,
      input = input,
      expectedRequests = 2,
    )

    val remaining = input.readBytes().toString(StandardCharsets.US_ASCII)
    assertEquals("SSH-2.0-OpenSSH_8.9p1\r\n", remaining)
  }

  @Test
  fun consumeHttpUpgradeResponses_toleratesUnframed400BodyContainingHttpUrlThenConsumes101() {
    val wireData =
      "HTTP/1.1 400 Bad Request\r\nServer: cloudflare\r\n\r\n" +
        "<html><a href=\"http://cloudflare.com\">400</a></html>" +
        "HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\n\r\n" +
        "SSH-2.0-dropbear_2022.83\r\n"

    val input = PushbackInputStream(ByteArrayInputStream(wireData.toByteArray(StandardCharsets.US_ASCII)), 16 * 1024)
    PayloadSocketFactory(rawPayload = "").consumeHttpUpgradeResponses(
      socket = null,
      input = input,
      expectedRequests = 2,
    )

    val remaining = input.readBytes().toString(StandardCharsets.US_ASCII)
    assertEquals("SSH-2.0-dropbear_2022.83\r\n", remaining)
  }

  @Test
  fun consumeHttpUpgradeResponses_handles200OkFollowedDirectlyBySshBanner() {
    val wireData =
      "HTTP/1.1 200 Connection established\r\n\r\n" +
        "SSH-2.0-OpenSSH_9.0\r\n"

    val input = PushbackInputStream(ByteArrayInputStream(wireData.toByteArray(StandardCharsets.US_ASCII)), 16 * 1024)
    PayloadSocketFactory(rawPayload = "").consumeHttpUpgradeResponses(
      socket = null,
      input = input,
      expectedRequests = 2,
    )

    val remaining = input.readBytes().toString(StandardCharsets.US_ASCII)
    assertEquals("SSH-2.0-OpenSSH_9.0\r\n", remaining)
  }

  @Test
  fun consumeHttpUpgradeResponses_throwsWhenOnlyErrorStatusReturned() {
    val wireData = "HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\n\r\nForbidden"
    val input = PushbackInputStream(ByteArrayInputStream(wireData.toByteArray(StandardCharsets.US_ASCII)), 16 * 1024)

    val ex =
      assertThrows(IOException::class.java) {
        PayloadSocketFactory(rawPayload = "").consumeHttpUpgradeResponses(
          socket = null,
          input = input,
          expectedRequests = 1,
        )
      }
    assertTrue(ex.message.orEmpty().contains("403 Forbidden"))
  }

  @Test
  fun configCrypto_encryptsServerWithAesGcmAndDecryptsAsLockedWithoutLeakingSecrets() {
    val sshServer =
      com.example.vpn.model.VpnServer(
        id = "orig-1",
        name = "Dtac 🇹🇭",
        protocol = com.example.vpn.model.VpnProtocol.SSH,
        address = "157.85.103.29",
        port = 22,
        username = "Admin",
        password = "UltraSecretPassword#99",
        payload = "CONNECT [host_port] [protocol][crlf][crlf][split]PATCH / HTTP/1.1[crlf]Host: bug.dtac.th[crlf][crlf]",
        sshProxyHost = "104.18.57.37",
        sshProxyPort = 80,
        isCustom = true,
        isLocked = false,
      )

    val encryptedLink = com.example.vpn.crypto.ConfigCrypto.encryptServerToLink(sshServer)
    assertTrue(encryptedLink.startsWith("paolock://"))
    // Must not expose any sensitive fields in plaintext inside the link
    assertTrue(!encryptedLink.contains("157.85.103.29"))
    assertTrue(!encryptedLink.contains("Admin"))
    assertTrue(!encryptedLink.contains("UltraSecretPassword"))
    assertTrue(!encryptedLink.contains("104.18.57.37"))
    assertTrue(!encryptedLink.contains("bug.dtac.th"))

    val decrypted = com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(encryptedLink, isCustom = true)!!
    assertTrue(decrypted.isLocked)
    assertTrue(decrypted.isCustom)
    assertEquals("Dtac 🇹🇭", decrypted.name)
    assertEquals("157.85.103.29", decrypted.address)
    assertEquals(22, decrypted.port)
    assertEquals("Admin", decrypted.username)
    assertEquals("UltraSecretPassword#99", decrypted.password)
    assertEquals("104.18.57.37", decrypted.sshProxyHost)
    assertEquals(80, decrypted.sshProxyPort)
    assertEquals(sshServer.payload, decrypted.payload)
    assertEquals("SSH • Protected Config", decrypted.homeDisplaySubtitle)
    assertEquals(encryptedLink, decrypted.rawUri)

    // Verify AES-GCM integrity check rejects tampered links (both mid-ciphertext and trailing)
    val midIdx = encryptedLink.length / 2
    val midChar = encryptedLink[midIdx]
    val tamperedMidChar = if (midChar == 'A') 'B' else 'A'
    val tamperedMidLink = encryptedLink.substring(0, midIdx) + tamperedMidChar + encryptedLink.substring(midIdx + 1)
    assertEquals(null, com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(tamperedMidLink))

    val lastChar = encryptedLink.last()
    val tamperedChar = if (lastChar == 'A') 'B' else 'A'
    val tamperedLink = encryptedLink.dropLast(1) + tamperedChar
    assertEquals(null, com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(tamperedLink))
  }

  @Test
  fun vpnServer_homeDisplaySubtitleHidesIpHostAndCredentials() {
    val vlessServer =
      com.example.vpn.model.VpnServer(
        id = "v1",
        name = "SG VLESS",
        protocol = com.example.vpn.model.VpnProtocol.VLESS,
        address = "45.32.100.10",
        port = 443,
        uuid = "11111111-2222-3333-4444-555555555555",
      )
    assertEquals("V2Ray • Protected", vlessServer.homeDisplaySubtitle)
  }

  @Test
  fun slowDns_commandBuilderAndAesLockPreserveAllFieldsAndMaskSubtitle() {
    val pubKey = "a".repeat(64)
    val slowDnsServer =
      com.example.vpn.model.VpnServer(
        id = "sd-1",
        name = "MM SlowDNS",
        protocol = com.example.vpn.model.VpnProtocol.SSH,
        address = "127.0.0.1",
        port = 22,
        username = "pao_dns_user",
        password = "dns_secret_pw",
        sshTunnelMode = com.example.vpn.model.SshTunnelMode.SLOW_DNS,
        slowDnsServerIp = "1.1.1.1",
        slowDnsNameserver = "://ns1.example.com",
        slowDnsPublicKey = pubKey,
        isCustom = true,
      )

    assertTrue(slowDnsServer.isSlowDns)
    assertEquals("SlowDNS • Protected Config", slowDnsServer.homeDisplaySubtitle)

    val cmd =
      com.example.vpn.ssh.SlowDnsManager.buildCommand(
        "/data/app/lib/arm64/libdnstt.so",
        slowDnsServer,
      )
    assertEquals(
      listOf(
        "/data/app/lib/arm64/libdnstt.so",
        "-udp",
        "1.1.1.1:53",
        "-pubkey",
        pubKey,
        "ns1.example.com",
        "127.0.0.1:7000",
      ),
      cmd,
    )

    val lockedLink = com.example.vpn.crypto.ConfigCrypto.encryptServerToLink(slowDnsServer)
    assertTrue(lockedLink.startsWith("paolock://"))
    assertTrue(!lockedLink.contains("1.1.1.1"))
    assertTrue(!lockedLink.contains("ns1.example.com"))
    assertTrue(!lockedLink.contains(pubKey))
    assertTrue(!lockedLink.contains("pao_dns_user"))

    val decrypted = com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(lockedLink)!!
    assertTrue(decrypted.isLocked)
    assertTrue(decrypted.isSlowDns)
    assertEquals(com.example.vpn.model.SshTunnelMode.SLOW_DNS, decrypted.sshTunnelMode)
    assertEquals("1.1.1.1", decrypted.slowDnsServerIp)
    assertEquals("://ns1.example.com", decrypted.slowDnsNameserver)
    assertEquals(pubKey, decrypted.slowDnsPublicKey)
    assertEquals("SlowDNS • Protected Config", decrypted.homeDisplaySubtitle)
  }

  @Test
  fun securityGuard_monitorsAllRequiredPacketSnifferPackages() {
    val monitored = com.example.vpn.security.SecurityGuard.SNIFFER_PACKAGES.keys
    assertTrue(monitored.contains("com.guoshi.httpcanary"))
    assertTrue(monitored.contains("com.emanuelef.remote_capture"))
    assertTrue(monitored.contains("app.greyshirts.sslcapture"))
    assertTrue(monitored.contains("com.minhui.networkcapture"))
  }

  @Test
  fun countryFlagHelper_resolvesIsoCodesNamesEmojisAndNullFallback() {
    assertEquals("🇹🇭", com.example.vpn.model.CountryFlagHelper.resolveFlagEmoji("TH", "Server 1"))
    assertEquals("🇸🇬", com.example.vpn.model.CountryFlagHelper.resolveFlagEmoji("SG", "Node"))
    assertEquals("🇺🇸", com.example.vpn.model.CountryFlagHelper.resolveFlagEmoji("US", "Node"))
    assertEquals("🇹🇭", com.example.vpn.model.CountryFlagHelper.resolveFlagEmoji("Thailand 🇹🇭", "Thailand"))
    assertEquals("🇯🇵", com.example.vpn.model.CountryFlagHelper.resolveFlagEmoji("", "Japan Fast 01"))
    assertEquals(null, com.example.vpn.model.CountryFlagHelper.resolveFlagEmoji("", "My Free Server"))
  }

  @Test
  fun serverRepository_convertsGitHubBlobUrlToRawUrl() {
    assertEquals(
      "https://raw.githubusercontent.com/PAOVPN/PAO-TM-VPN/main/pao_ads_v1.json",
      com.example.vpn.data.ServerRepository.toRawGitHubUrl(
        "https://github.com/PAOVPN/PAO-TM-VPN/blob/main/pao_ads_v1.json"
      ),
    )
    assertEquals(
      "https://raw.githubusercontent.com/PAOVPN/PAO-TM-VPN/main/pao_ads_v1.json",
      com.example.vpn.data.ServerRepository.REMOTE_SERVERS_URL,
    )
  }

  @Test
  fun vpnLinkParser_parsesPaolockUriAndLinePayload() {
    val node1 =
      com.example.vpn.model.VpnServer(
        id = "pao-node-1",
        name = "Thailand VIP",
        protocol = com.example.vpn.model.VpnProtocol.VLESS,
        address = "104.18.10.20",
        port = 443,
        uuid = "11111111-2222-3333-4444-555555555555",
        country = "TH",
      )
    val node2 =
      com.example.vpn.model.VpnServer(
        id = "pao-node-2",
        name = "Singapore SSH",
        protocol = com.example.vpn.model.VpnProtocol.SSH,
        address = "157.85.103.29",
        port = 22,
        username = "pao",
        password = "secret",
        country = "SG",
      )
    val locked1 = com.example.vpn.crypto.ConfigCrypto.encryptServerToLink(node1)
    val locked2 = com.example.vpn.crypto.ConfigCrypto.encryptServerToLink(node2)

    val singleParsed = com.example.vpn.parser.VpnLinkParser.parseUri(locked1, isCustom = false)!!
    assertEquals("Thailand VIP", singleParsed.name)
    assertEquals("🇹🇭", singleParsed.resolvedFlagEmoji)
    assertTrue(singleParsed.isLocked)

    val parsedList =
      com.example.vpn.parser.VpnLinkParser.parseServersPayload("$locked1\n$locked2")
    assertEquals(2, parsedList.size)
    assertEquals("Thailand VIP", parsedList[0].name)
    assertEquals("🇹🇭", parsedList[0].resolvedFlagEmoji)
    assertTrue(parsedList[0].isLocked)
    assertEquals("Singapore SSH", parsedList[1].name)
    assertEquals("🇸🇬", parsedList[1].resolvedFlagEmoji)
    assertTrue(parsedList[1].isLocked)
  }

  @Test
  fun deviceIdManager_formatsConsistentPaoIdNormalizesAndVerifiesAuthorization() {
    val id1 = com.example.vpn.security.DeviceIdManager.formatDeviceIdFromSeed("abc123device")
    val id2 = com.example.vpn.security.DeviceIdManager.formatDeviceIdFromSeed("abc123device")
    val otherId = com.example.vpn.security.DeviceIdManager.formatDeviceIdFromSeed("different999")

    assertEquals(id1, id2)
    assertTrue(id1.matches(Regex("^PAO-[0-9A-F]{4}-[0-9A-F]{4}$")))
    assertTrue(id1 != otherId)

    val rawCode = id1.removePrefix("PAO-").replace("-", "").lowercase()
    assertEquals(id1, com.example.vpn.security.DeviceIdManager.normalizeHardwareId("pao-$rawCode"))
    assertEquals(id1, com.example.vpn.security.DeviceIdManager.normalizeHardwareId(rawCode))
    assertEquals("", com.example.vpn.security.DeviceIdManager.normalizeHardwareId("   "))

    assertTrue(com.example.vpn.security.DeviceIdManager.isAuthorizedForDevice("", otherId))
    assertTrue(com.example.vpn.security.DeviceIdManager.isAuthorizedForDevice(" $id1 ", id1))
    assertFalse(com.example.vpn.security.DeviceIdManager.isAuthorizedForDevice(id1, otherId))
  }

  @Test
  fun configCrypto_encryptsAndDecryptsHardwareIdLockWithoutLeakingIt() {
    val buyerId = com.example.vpn.security.DeviceIdManager.formatDeviceIdFromSeed("buyer-phone-01")
    val otherBuyerId = com.example.vpn.security.DeviceIdManager.formatDeviceIdFromSeed("other-phone-02")

    val baseServer =
      com.example.vpn.model.VpnServer(
        id = "vip-1",
        name = "VIP SG Node",
        protocol = com.example.vpn.model.VpnProtocol.VLESS,
        address = "104.18.20.30",
        port = 443,
        uuid = "11111111-2222-3333-4444-555555555555",
      )

    val lockedLink =
      com.example.vpn.parser.VpnLinkParser.toShareUri(
        server = baseServer,
        locked = true,
        lockedDeviceId = buyerId.lowercase(),
      )
    assertTrue(lockedLink.startsWith("paolock://"))
    assertFalse(lockedLink.contains(buyerId))
    assertFalse(lockedLink.contains("104.18.20.30"))

    val decrypted = com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(lockedLink, isCustom = true)!!
    assertTrue(decrypted.isLocked)
    assertEquals(buyerId, decrypted.lockedDeviceId)
    assertTrue(com.example.vpn.security.DeviceIdManager.isAuthorizedForDevice(decrypted.lockedDeviceId, buyerId))
    assertFalse(com.example.vpn.security.DeviceIdManager.isAuthorizedForDevice(decrypted.lockedDeviceId, otherBuyerId))
  }

  @Test
  fun configCrypto_encryptsAndEnforcesExpirationDateWithoutLeakingIt() {
    val expiryEpochMs = 1_800_000_000_000L
    val baseServer =
      com.example.vpn.model.VpnServer(
        id = "vip-exp-1",
        name = "VIP Expiring Node",
        protocol = com.example.vpn.model.VpnProtocol.VLESS,
        address = "104.18.20.30",
        port = 443,
        uuid = "11111111-2222-3333-4444-555555555555",
      )

    val lockedLink =
      com.example.vpn.parser.VpnLinkParser.toShareUri(
        server = baseServer,
        locked = true,
        expiresAtEpochMs = expiryEpochMs,
      )
    assertTrue(lockedLink.startsWith("paolock://"))
    assertFalse(lockedLink.contains(expiryEpochMs.toString()))

    val decrypted = com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(lockedLink, isCustom = true)!!
    assertEquals(expiryEpochMs, decrypted.expiresAtEpochMs)
    assertFalse(com.example.vpn.crypto.ConfigCrypto.isConfigExpired(decrypted, nowMs = expiryEpochMs - 1000L))
    assertFalse(com.example.vpn.crypto.ConfigCrypto.isConfigExpired(decrypted, nowMs = expiryEpochMs))
    assertTrue(com.example.vpn.crypto.ConfigCrypto.isConfigExpired(decrypted, nowMs = expiryEpochMs + 1L))

    val noExpiryServer = baseServer.copy(expiresAtEpochMs = 0L)
    assertFalse(com.example.vpn.crypto.ConfigCrypto.isConfigExpired(noExpiryServer, nowMs = Long.MAX_VALUE))
  }

  @Test
  fun adminModeManager_enforcesExactCaseSensitivePasswordAndFiveQuickTaps() {
    assertTrue(com.example.vpn.security.AdminModeManager.verifyPassword("HiInternetPAO28"))
    assertFalse(com.example.vpn.security.AdminModeManager.verifyPassword("hiinternetpao28"))
    assertFalse(com.example.vpn.security.AdminModeManager.verifyPassword("HIINTERNETPAO28"))
    assertFalse(com.example.vpn.security.AdminModeManager.verifyPassword("HiInternetPAO28 "))
    assertFalse(com.example.vpn.security.AdminModeManager.verifyPassword(""))

    val tracker = com.example.vpn.security.SecretTapTracker(requiredTaps = 5, windowMs = 2_500L)
    assertFalse(tracker.registerTap(1000L))
    assertFalse(tracker.registerTap(1200L))
    assertFalse(tracker.registerTap(1400L))
    assertFalse(tracker.registerTap(1600L))
    // 5th tap inside window triggers and resets
    assertTrue(tracker.registerTap(1800L))
    // Next tap starts fresh
    assertFalse(tracker.registerTap(2000L))
    // Gap > windowMs resets back to 1
    assertFalse(tracker.registerTap(5000L))
    assertFalse(tracker.registerTap(5200L))
    assertFalse(tracker.registerTap(5400L))
    assertFalse(tracker.registerTap(5600L))
    assertTrue(tracker.registerTap(5800L))
  }

  @Test
  fun configUriReader_readsBoundedBytesStripsBomAndRejectsOversizedFiles() {
    val bomPayload = "\uFEFF  paolock://abc123  \n"
    val sanitized = com.example.vpn.parser.ConfigUriReader.sanitizeConfigText(bomPayload)
    assertEquals("paolock://abc123", sanitized)

    val smallStream = ByteArrayInputStream("paolock://xyz".toByteArray(StandardCharsets.UTF_8))
    val readBytes =
      com.example.vpn.parser.ConfigUriReader.readBoundedBytes(smallStream, maxBytes = 1024)
    assertEquals("paolock://xyz", String(readBytes, StandardCharsets.UTF_8))

    val oversizedStream = ByteArrayInputStream(ByteArray(2048) { 0x41 })
    assertThrows(IllegalArgumentException::class.java) {
      com.example.vpn.parser.ConfigUriReader.readBoundedBytes(oversizedStream, maxBytes = 1024)
    }
  }

  @Test
  fun configCrypto_formatsVipRemainingAndFlagsUnder24Hours() {
    assertEquals(null, com.example.vpn.crypto.ConfigCrypto.formatVipRemaining(0L, 1_000_000L))

    val nowMs = 1_700_000_000_000L
    val duration29d14h30m = ((29L * 24L + 14L) * 60L + 30L) * 60_000L
    val normalStatus =
      com.example.vpn.crypto.ConfigCrypto.formatVipRemaining(nowMs + duration29d14h30m, nowMs)!!
    assertEquals("VIP Expires in: 29d 14h 30m", normalStatus.text)
    assertFalse(normalStatus.isExpiringSoon)
    assertFalse(normalStatus.isExpired)

    val duration12h15m = (12L * 60L + 15L) * 60_000L
    val warningStatus =
      com.example.vpn.crypto.ConfigCrypto.formatVipRemaining(nowMs + duration12h15m, nowMs)!!
    assertEquals("VIP Expires in: 12h 15m • Renew soon", warningStatus.text)
    assertTrue(warningStatus.isExpiringSoon)
    assertFalse(warningStatus.isExpired)

    val expiredStatus = com.example.vpn.crypto.ConfigCrypto.formatVipRemaining(nowMs - 5_000L, nowMs)!!
    assertTrue(expiredStatus.isExpiringSoon)
    assertTrue(expiredStatus.isExpired)
  }

  @Test
  fun customPorts_acceptAllValidPortsAcrossVlessSshAndWebsocketPayloads() {
    val portsToTest = listOf(1, 22, 80, 443, 2052, 2086, 8080, 8880, 12345, 65535)
    for (port in portsToTest) {
      // VLESS WebSocket link (including trailing slash before query, common in X-UI/3X-UI exports)
      val vlessUri =
        "vless://11111111-2222-3333-4444-555555555555@104.18.10.20:$port/?encryption=none&security=none&type=ws&host=cdn.example.com&path=%2Fws#Node-$port"
      val parsedVless = com.example.vpn.parser.VpnLinkParser.parseUri(vlessUri, isCustom = true)
      assertEquals(port, parsedVless?.port)
      assertEquals("ws", parsedVless?.network)

      // SSH direct / WebSocket link + Payload [host_port] expansion
      val sshUri = "ssh://user1:pass1@157.85.103.29:$port#SSH-$port"
      val parsedSsh = com.example.vpn.parser.VpnLinkParser.parseUri(sshUri, isCustom = true)
      assertEquals(port, parsedSsh?.port)

      val payload = SshPayloadHelper.formatPayload("CONNECT [host_port] [protocol][crlf][crlf]", "157.85.103.29", port)
      assertEquals("CONNECT 157.85.103.29:$port HTTP/1.1\r\n\r\n", payload)

      val proxyParsed = com.example.vpn.parser.VpnLinkParser.parseProxyString("104.16.0.1:$port")
      assertEquals("104.16.0.1" to port, proxyParsed)
    }

    // Out-of-range ports must still be rejected cleanly
    assertEquals(null, com.example.vpn.parser.VpnLinkParser.parseUri("vless://11111111-2222-3333-4444-555555555555@104.18.10.20:0?type=ws"))
    assertEquals(null, com.example.vpn.parser.VpnLinkParser.parseUri("vless://11111111-2222-3333-4444-555555555555@104.18.10.20:65536?type=ws"))
    assertEquals(null, com.example.vpn.parser.VpnLinkParser.parseProxyString("104.16.0.1:65536"))
  }

  @Test
  fun slowDnsManager_supportsPrivateIpsCustomPortsDohUrlsAndMalformedSchemes() {
    val pubKey = "a".repeat(64)
    val baseServer =
      com.example.vpn.model.VpnServer(
        id = "sd-custom-dns",
        name = "Custom SlowDNS",
        protocol = com.example.vpn.model.VpnProtocol.SSH,
        address = "127.0.0.1",
        port = 22,
        username = "user",
        password = "pw",
        sshTunnelMode = com.example.vpn.model.SshTunnelMode.SLOW_DNS,
        slowDnsNameserver = "ns.example.com",
        slowDnsPublicKey = pubKey,
      )

    // Private / local SIM & router IPs get :53 for UDP
    val localCmd =
      com.example.vpn.ssh.SlowDnsManager.buildCommand(
        "/lib/libdnstt.so",
        baseServer.copy(slowDnsServerIp = "192.168.110.1"),
      )
    assertEquals("-udp", localCmd[1])
    assertEquals("192.168.110.1:53", localCmd[2])

    assertEquals("10.0.0.1:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("10.0.0.1"))
    assertEquals("172.16.5.20:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("172.16.5.20"))
    assertEquals("dns.google:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("udp///dns.google/dns-query"))
    assertEquals("dns.google:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("udp://dns.google/dns-query"))
    assertEquals("8.8.8.8:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("8.8.8.8"))
    assertEquals("1.1.1.1:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("1.1.1.1:53"))
    assertEquals("8.8.8.8:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("   "))
    assertEquals("[2001:4860:4860::8888]:53", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("2001:4860:4860::8888"))
    assertEquals("[2001:4860:4860::8888]:5353", com.example.vpn.ssh.SlowDnsManager.formatUdpEndpoint("[2001:4860:4860::8888]:5353"))

    // Custom IP:Port preserves exact custom port
    val customPortCmd =
      com.example.vpn.ssh.SlowDnsManager.buildCommand(
        "/lib/libdnstt.so",
        baseServer.copy(slowDnsServerIp = "208.67.222.222:443"),
      )
    assertEquals("-udp", customPortCmd[1])
    assertEquals("208.67.222.222:443", customPortCmd[2])

    val localCustomPortCmd =
      com.example.vpn.ssh.SlowDnsManager.buildCommand(
        "/lib/libdnstt.so",
        baseServer.copy(slowDnsServerIp = "192.168.110.1:5353"),
      )
    assertEquals("-udp", localCustomPortCmd[1])
    assertEquals("192.168.110.1:5353", localCustomPortCmd[2])

    // DoH URL uses -doh without appending :53
    val dohCmd =
      com.example.vpn.ssh.SlowDnsManager.buildCommand(
        "/lib/libdnstt.so",
        baseServer.copy(slowDnsServerIp = "https://dns.google/dns-query"),
      )
    assertEquals("-doh", dohCmd[1])
    assertEquals("https://dns.google/dns-query", dohCmd[2])
  }

  @Test
  fun systemDnsDetector_prefersIpv4IncludingPrivateLocalIps() {
    val ipv6Dns = java.net.InetAddress.getByName("2001:4860:4860::8888")
    val localIpv4Dns = java.net.InetAddress.getByName("192.168.110.1")
    val carrierIpv4Dns = java.net.InetAddress.getByName("10.12.34.56")

    assertEquals(
      "192.168.110.1",
      com.example.vpn.ssh.SystemDnsDetector.selectPreferredDnsIp(listOf(ipv6Dns, localIpv4Dns)),
    )
    assertEquals(
      "10.12.34.56",
      com.example.vpn.ssh.SystemDnsDetector.selectPreferredDnsIp(listOf(carrierIpv4Dns)),
    )
    assertEquals(
      "2001:4860:4860:0:0:0:0:8888",
      com.example.vpn.ssh.SystemDnsDetector.selectPreferredDnsIp(listOf(ipv6Dns)),
    )
    assertEquals(null, com.example.vpn.ssh.SystemDnsDetector.selectPreferredDnsIp(emptyList()))
  }

  @Test
  fun vpnDebugLogStore_recordsAndClearsSessionLogs() {
    com.example.vpn.service.VpnDebugLogStore.clear()
    assertTrue(com.example.vpn.service.VpnDebugLogStore.logs.value.isEmpty())

    com.example.vpn.service.VpnDebugLogStore.append("SlowDNS", "Starting DNSTT resolver")
    com.example.vpn.service.VpnDebugLogStore.append("ERROR", "Connection reset")
    val entries = com.example.vpn.service.VpnDebugLogStore.logs.value
    assertEquals(2, entries.size)
    assertTrue(entries[0].contains("[SlowDNS] Starting DNSTT resolver"))
    assertTrue(entries[1].contains("[ERROR] Connection reset"))

    com.example.vpn.service.VpnDebugLogStore.clear()
    assertTrue(com.example.vpn.service.VpnDebugLogStore.logs.value.isEmpty())
  }

  @Test
  fun zivpnManager_buildsValidHysteriaUdpJsonAndCommand() {
    val defaultServer =
      com.example.vpn.parser.VpnLinkParser.createZivpnServer(
        name = "ZIVPN Official Match",
        host = "vps.hiinternetvps.xyz",
        password = "HiInternet28",
        isCustom = true,
      )

    assertEquals(com.example.vpn.model.VpnProtocol.ZIVPN, defaultServer.protocol)
    assertEquals(6000, defaultServer.port)
    assertEquals("6000-19999", defaultServer.effectiveZivpnPortRange)
    assertEquals("vps.hiinternetvps.xyz:6000-19999", defaultServer.effectiveZivpnServerSpec)
    assertEquals("hu``hqbs", defaultServer.effectiveZivpnObfs)
    assertEquals(2, defaultServer.effectiveZivpnRecvWindow)
    assertEquals("ZIVPN UDP • Protected Config", defaultServer.homeDisplaySubtitle)

    val defaultJson = com.example.vpn.zivpn.ZivpnManager.buildConfigJson(defaultServer, 10808)
    assertTrue(defaultJson.contains("\"server\": \"vps.hiinternetvps.xyz:6000-19999\""))
    assertTrue(defaultJson.contains("\"protocol\": \"udp\""))
    assertTrue(defaultJson.contains("\"obfs\": \"hu``hqbs\""))
    assertTrue(defaultJson.contains("\"auth_str\": \"HiInternet28\""))
    assertTrue(defaultJson.contains("\"up_mbps\": 100"))
    assertTrue(defaultJson.contains("\"down_mbps\": 100"))
    assertTrue(defaultJson.contains("\"recv_window_conn\": 2097152"))
    assertTrue(defaultJson.contains("\"recv_window\": 8388608"))
    assertTrue(defaultJson.contains("\"insecure\": true"))
    assertTrue(defaultJson.contains("\"listen\": \"127.0.0.1:10808\""))

    val customWinServer =
      defaultServer.copy(
        password = "zivpn_\"secret\"_pass",
        zivpnObfs = "",
        zivpnRecvWindow = 4,
      )
    val customJson = com.example.vpn.zivpn.ZivpnManager.buildConfigJson(customWinServer, 10808)
    assertTrue(customJson.contains("\"obfs\": \"hu``hqbs\""))
    assertTrue(customJson.contains("\"auth_str\": \"zivpn_\\\"secret\\\"_pass\""))
    assertTrue(customJson.contains("\"recv_window_conn\": 4194304"))
    assertTrue(customJson.contains("\"recv_window\": 16777216"))

    assertEquals(
      listOf("/data/app/lib/arm64/libhysteria.so", "client", "-c", "/cache/zivpn_config.json"),
      com.example.vpn.zivpn.ZivpnManager.buildCommand("/data/app/lib/arm64/libhysteria.so", "/cache/zivpn_config.json"),
    )
  }

  @Test
  fun zivpn_parsesPortRangesShareUriAndEncryptsVipLockWithDeviceAndExpiry() {
    assertEquals(6000 to "6000-19999", com.example.vpn.parser.VpnLinkParser.parseZivpnPortSpec("6000-19999"))
    assertEquals(5667 to "5667", com.example.vpn.parser.VpnLinkParser.parseZivpnPortSpec("5667"))
    assertEquals(443 to "443,6000-19999", com.example.vpn.parser.VpnLinkParser.parseZivpnPortSpec("443, 6000-19999"))
    assertEquals(null, com.example.vpn.parser.VpnLinkParser.parseZivpnPortSpec("19999-6000"))
    assertEquals(null, com.example.vpn.parser.VpnLinkParser.parseZivpnPortSpec("70000"))

    val zivpnServer =
      com.example.vpn.parser.VpnLinkParser.createZivpnServer(
        name = "MM ZIVPN VIP",
        host = "103.21.10.5",
        portRange = "6000-19999",
        password = "pao_udp_pass",
        obfs = "hu``hqbs",
        upMbps = 120,
        downMbps = 250,
        recvWindow = 4,
        isCustom = true,
      )

    val shareUri = com.example.vpn.parser.VpnLinkParser.toShareUri(zivpnServer, locked = false)
    assertTrue(shareUri.startsWith("zivpn://"))
    val parsedRoundTrip = com.example.vpn.parser.VpnLinkParser.parseUri(shareUri, isCustom = true)!!
    assertEquals(com.example.vpn.model.VpnProtocol.ZIVPN, parsedRoundTrip.protocol)
    assertEquals("103.21.10.5", parsedRoundTrip.address)
    assertEquals("6000-19999", parsedRoundTrip.zivpnPortRange)
    assertEquals("pao_udp_pass", parsedRoundTrip.password)
    assertEquals("hu``hqbs", parsedRoundTrip.zivpnObfs)
    assertEquals(120, parsedRoundTrip.zivpnUpMbps)
    assertEquals(250, parsedRoundTrip.zivpnDownMbps)
    assertEquals(4, parsedRoundTrip.zivpnRecvWindow)

    val buyerId = com.example.vpn.security.DeviceIdManager.formatDeviceIdFromSeed("zivpn-buyer-01")
    val expiryEpochMs = 1_850_000_000_000L
    val lockedLink =
      com.example.vpn.parser.VpnLinkParser.toShareUri(
        server = zivpnServer,
        locked = true,
        lockedDeviceId = buyerId,
        expiresAtEpochMs = expiryEpochMs,
      )
    assertTrue(lockedLink.startsWith("paolock://"))
    assertFalse(lockedLink.contains("103.21.10.5"))
    assertFalse(lockedLink.contains("pao_udp_pass"))
    assertFalse(lockedLink.contains("hu``hqbs"))

    val decrypted = com.example.vpn.crypto.ConfigCrypto.decryptLinkToServer(lockedLink, isCustom = true)!!
    assertTrue(decrypted.isLocked)
    assertEquals(com.example.vpn.model.VpnProtocol.ZIVPN, decrypted.protocol)
    assertEquals("103.21.10.5", decrypted.address)
    assertEquals("6000-19999", decrypted.zivpnPortRange)
    assertEquals("pao_udp_pass", decrypted.password)
    assertEquals("hu``hqbs", decrypted.zivpnObfs)
    assertEquals(120, decrypted.zivpnUpMbps)
    assertEquals(250, decrypted.zivpnDownMbps)
    assertEquals(4, decrypted.zivpnRecvWindow)
    assertEquals(buyerId, decrypted.lockedDeviceId)
    assertEquals(expiryEpochMs, decrypted.expiresAtEpochMs)
  }

  @Test
  fun sshKeepAliveAndAutoReconnectPolicy_configuredFor30sAndSafeBackoff() {
    assertEquals(30_000L, com.example.vpn.ssh.SshTunnelManager.KEEP_ALIVE_INTERVAL_MS)
    assertEquals(3, com.example.vpn.ssh.SshTunnelManager.KEEP_ALIVE_MAX_MISSED)

    assertEquals(5, com.example.vpn.service.XrayVpnService.MAX_RECONNECT_ATTEMPTS)
    assertEquals(2_000L, com.example.vpn.service.XrayVpnService.reconnectDelayMs(1))
    assertEquals(4_000L, com.example.vpn.service.XrayVpnService.reconnectDelayMs(2))
    assertEquals(8_000L, com.example.vpn.service.XrayVpnService.reconnectDelayMs(3))
    assertEquals(12_000L, com.example.vpn.service.XrayVpnService.reconnectDelayMs(4))
    assertEquals(15_000L, com.example.vpn.service.XrayVpnService.reconnectDelayMs(5))

    assertTrue(
      com.example.vpn.service.XrayVpnService.isFatalNonRetryableError(
        com.example.vpn.crypto.ConfigCrypto.CONFIG_EXPIRED_ERROR
      )
    )
    assertTrue(
      com.example.vpn.service.XrayVpnService.isFatalNonRetryableError(
        com.example.vpn.security.DeviceIdManager.DEVICE_MISMATCH_ERROR
      )
    )
    assertFalse(
      com.example.vpn.service.XrayVpnService.isFatalNonRetryableError(
        "SSH tunnel connection dropped"
      )
    )

    com.example.vpn.service.VpnStateHolder.setConnecting(
      serverId = "s1",
      serverName = "SG SSH",
      statusNote = "Reconnecting (1/5)…",
    )
    assertEquals("Reconnecting (1/5)…", com.example.vpn.service.VpnStateHolder.state.value.statusNote)
    com.example.vpn.service.VpnStateHolder.setConnected("s1", "SG SSH", 1234L)
    assertEquals(null, com.example.vpn.service.VpnStateHolder.state.value.statusNote)
    com.example.vpn.service.VpnStateHolder.setDisconnected()
  }
}
