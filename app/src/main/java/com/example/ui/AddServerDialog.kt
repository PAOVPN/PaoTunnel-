package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AmberConnecting
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.DeepNavySurface
import com.example.ui.theme.ElevatedSlateCard
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletUdp
import com.example.vpn.model.SshTunnelMode
import com.example.vpn.model.VpnProtocol
import com.example.vpn.model.VpnServer
import com.example.vpn.parser.VpnLinkParser
import com.example.vpn.ssh.SystemDnsDetector
import java.nio.charset.StandardCharsets

private enum class AddServerTab {
  V2RAY_LINK,
  SSH_FORM,
  ZIVPN_UDP,
}

@Composable
fun AddServerDialog(
  editingServer: VpnServer? = null,
  onDismiss: () -> Unit,
  onImportLink: (String) -> Unit,
  onAddSshServer: (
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
  ) -> Unit,
  onAddZivpnServer: (
    name: String,
    host: String,
    portRange: String,
    password: String,
    obfs: String,
    upMbps: Int,
    downMbps: Int,
    recvWindow: Int,
    editingServerId: String?,
  ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  isAdminMode: Boolean = false,
  onExportServer: (VpnServer) -> Unit = {},
) {
  val context = LocalContext.current
  val safeEditingServer = editingServer?.takeUnless { it.isLocked }
  val isEditingSsh = safeEditingServer?.protocol == VpnProtocol.SSH
  val isEditingZivpn = safeEditingServer?.protocol == VpnProtocol.ZIVPN
  var activeTab by
    remember(safeEditingServer?.id) {
      mutableStateOf(
        when {
          isEditingZivpn -> AddServerTab.ZIVPN_UDP
          isEditingSsh -> AddServerTab.SSH_FORM
          else -> AddServerTab.V2RAY_LINK
        }
      )
    }
  var linkInput by remember { mutableStateOf("") }

  val openFileLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
      if (uri != null) {
        val text =
          runCatching {
              context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(StandardCharsets.UTF_8)
              }
            }
            .getOrNull()
        if (!text.isNullOrBlank()) {
          onImportLink(text)
        }
      }
    }

  var sshTunnelMode by
    remember(safeEditingServer?.id) {
      mutableStateOf(safeEditingServer?.sshTunnelMode ?: SshTunnelMode.DIRECT_PAYLOAD)
    }
  var sshName by remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.name.orEmpty() else "") }
  var sshHost by remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.address.orEmpty() else "") }
  var sshPortText by
    remember(safeEditingServer?.id) {
      mutableStateOf(
        if (isEditingSsh && safeEditingServer != null && safeEditingServer.port > 0) safeEditingServer.port.toString() else "22"
      )
    }
  var sshUsername by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.username.orEmpty() else "") }
  var sshPassword by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.password.orEmpty() else "") }
  var passwordVisible by remember { mutableStateOf(false) }
  var sshHttpProxy by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.sshProxyDisplay.orEmpty() else "") }
  var sshPayload by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.payload.orEmpty() else "") }
  var slowDnsServerIp by
    remember(safeEditingServer?.id) {
      mutableStateOf(if (isEditingSsh) safeEditingServer?.slowDnsServerIp?.ifBlank { "8.8.8.8" } ?: "8.8.8.8" else "8.8.8.8")
    }
  var slowDnsNameserver by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.slowDnsNameserver.orEmpty() else "") }
  var slowDnsPublicKey by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingSsh) safeEditingServer?.slowDnsPublicKey.orEmpty() else "") }
  var autoDnsFeedback by remember(safeEditingServer?.id) { mutableStateOf<String?>(null) }
  var autoDnsError by remember(safeEditingServer?.id) { mutableStateOf(false) }

  var zivpnName by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingZivpn) safeEditingServer?.name.orEmpty() else "") }
  var zivpnHost by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingZivpn) safeEditingServer?.address.orEmpty() else "") }
  var zivpnPassword by
    remember(safeEditingServer?.id) { mutableStateOf(if (isEditingZivpn) safeEditingServer?.password.orEmpty() else "") }
  var zivpnPasswordVisible by remember { mutableStateOf(false) }
  var zivpnRecvWindow by
    remember(safeEditingServer?.id) {
      mutableStateOf(
        if (isEditingZivpn && safeEditingServer != null) {
          safeEditingServer.effectiveZivpnRecvWindow
        } else {
          com.example.vpn.zivpn.ZivpnManager.DEFAULT_RECV_WINDOW
        }
      )
    }
  var showZivpnAdvanced by remember(safeEditingServer?.id) { mutableStateOf(false) }
  var zivpnPortRange by
    remember(safeEditingServer?.id) {
      mutableStateOf(
        if (isEditingZivpn && safeEditingServer != null) {
          safeEditingServer.effectiveZivpnPortRange
        } else {
          com.example.vpn.zivpn.ZivpnManager.DEFAULT_PORT_RANGE
        }
      )
    }
  var zivpnObfs by
    remember(safeEditingServer?.id) {
      mutableStateOf(
        if (isEditingZivpn && safeEditingServer != null) {
          safeEditingServer.effectiveZivpnObfs
        } else {
          com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS
        }
      )
    }
  var zivpnUpMbpsText by
    remember(safeEditingServer?.id) {
      mutableStateOf(if (isEditingZivpn && safeEditingServer != null) safeEditingServer.zivpnUpMbps.toString() else "100")
    }
  var zivpnDownMbpsText by
    remember(safeEditingServer?.id) {
      mutableStateOf(if (isEditingZivpn && safeEditingServer != null) safeEditingServer.zivpnDownMbps.toString() else "100")
    }

  val isSlowDns = sshTunnelMode == SshTunnelMode.SLOW_DNS
  val parsedSshPort = sshPortText.trim().toIntOrNull()
  val cleanPubkey = slowDnsPublicKey.trim()
  val isPubkeyValid =
    cleanPubkey.length == 64 && cleanPubkey.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
  val isSshValid =
    if (isSlowDns) {
      parsedSshPort != null &&
        parsedSshPort in 1..65535 &&
        sshUsername.isNotBlank() &&
        slowDnsServerIp.isNotBlank() &&
        VpnLinkParser.sanitizeSlowDnsNameserver(slowDnsNameserver).isNotBlank() &&
        isPubkeyValid
    } else {
      sshHost.isNotBlank() &&
        parsedSshPort != null &&
        parsedSshPort in 1..65535 &&
        sshUsername.isNotBlank()
    }

  val effectiveZivpnPortInput =
    zivpnPortRange.trim().ifBlank { com.example.vpn.zivpn.ZivpnManager.DEFAULT_PORT_RANGE }
  val parsedZivpnPorts = VpnLinkParser.parseZivpnPortSpec(effectiveZivpnPortInput)
  val parsedZivpnUp = zivpnUpMbpsText.trim().toIntOrNull()
  val parsedZivpnDown = zivpnDownMbpsText.trim().toIntOrNull()
  val isZivpnValid =
    zivpnHost.isNotBlank() &&
      parsedZivpnPorts != null &&
      zivpnPassword.isNotBlank() &&
      zivpnRecvWindow in 1..64 &&
      parsedZivpnUp != null &&
      parsedZivpnUp in 1..10_000 &&
      parsedZivpnDown != null &&
      parsedZivpnDown in 1..10_000

  val fieldColors =
    OutlinedTextFieldDefaults.colors(
      focusedBorderColor = CyanPulse,
      unfocusedBorderColor = SlateOutline,
      focusedTextColor = TextPrimary,
      unfocusedTextColor = TextPrimary,
      focusedLabelColor = CyanPulse,
      unfocusedLabelColor = TextSecondary,
      cursorColor = CyanPulse,
    )

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ElevatedSlateCard,
    titleContentColor = TextPrimary,
    textContentColor = TextSecondary,
    title = {
      Text(
        text =
          when {
            isEditingZivpn -> "ZIVPN UDP Config"
            isEditingSsh -> "SSH Server Config"
            else -> stringResource(R.string.import_link)
          },
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth()) {
        // Protocol switcher
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .background(DeepNavySurface)
              .border(1.dp, SlateOutline, RoundedCornerShape(14.dp))
              .padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          ProtocolTabButton(
            label = "Link / File",
            selected = activeTab == AddServerTab.V2RAY_LINK,
            accentColor = CyanPulse,
            onClick = { activeTab = AddServerTab.V2RAY_LINK },
            modifier = Modifier.weight(1f).testTag("protocol_tab_v2ray"),
          )
          ProtocolTabButton(
            label = "SSH Tunnel",
            selected = activeTab == AddServerTab.SSH_FORM,
            accentColor = AmberConnecting,
            onClick = { activeTab = AddServerTab.SSH_FORM },
            modifier = Modifier.weight(1f).testTag("protocol_tab_ssh"),
          )
          ProtocolTabButton(
            label = "ZIVPN UDP",
            selected = activeTab == AddServerTab.ZIVPN_UDP,
            accentColor = VioletUdp,
            onClick = { activeTab = AddServerTab.ZIVPN_UDP },
            modifier = Modifier.weight(1f).testTag("protocol_tab_zivpn"),
          )
        }

        Spacer(modifier = Modifier.height(14.dp))

        when (activeTab) {
          AddServerTab.V2RAY_LINK -> {
            Text(
              text = "Paste a vless://, vmess://, ssh://, zivpn://, or locked paolock:// link, or import a .pao / .vip config file.",
              style = MaterialTheme.typography.bodyMedium,
              color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
              value = linkInput,
              onValueChange = { linkInput = it },
              placeholder = {
                Text(
                  text = "vless://, vmess://, ssh://, or paolock://...",
                  style = MaterialTheme.typography.bodyMedium,
                  color = TextMuted,
                )
              },
              minLines = 3,
              maxLines = 5,
              colors = fieldColors,
              modifier = Modifier.fillMaxWidth().testTag("import_link_input"),
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
              onClick = { openFileLauncher.launch(arrayOf("*/*")) },
              border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f)),
              colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse),
              modifier = Modifier.fillMaxWidth().testTag("import_config_file_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = "Import Config File",
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text("Import Config File (.pao / .vip / .txt)", style = MaterialTheme.typography.labelLarge)
            }
          }

          AddServerTab.SSH_FORM -> {
            Column(
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(max = 420.dp)
                  .verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = "Connection Mode",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DeepNavySurface)
                    .border(1.dp, SlateOutline, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                ProtocolTabButton(
                  label = "Direct / Payload",
                  selected = sshTunnelMode == SshTunnelMode.DIRECT_PAYLOAD,
                  accentColor = AmberConnecting,
                  onClick = { sshTunnelMode = SshTunnelMode.DIRECT_PAYLOAD },
                  modifier = Modifier.weight(1f).testTag("ssh_mode_direct"),
                )
                ProtocolTabButton(
                  label = "SlowDNS (DNSTT)",
                  selected = sshTunnelMode == SshTunnelMode.SLOW_DNS,
                  accentColor = EmeraldShield,
                  onClick = { sshTunnelMode = SshTunnelMode.SLOW_DNS },
                  modifier = Modifier.weight(1f).testTag("ssh_mode_slowdns"),
                )
              }

              OutlinedTextField(
                value = sshName,
                onValueChange = { sshName = it },
                label = { Text("Server Name (Optional)") },
                placeholder = {
                  Text(if (isSlowDns) "SlowDNS Node" else "SG SSH Node", color = TextMuted)
                },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("ssh_name_input"),
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedTextField(
                  value = sshHost,
                  onValueChange = { sshHost = it },
                  label = { Text(if (isSlowDns) "SSH Host (Optional)" else "Host / IP") },
                  placeholder = {
                    Text(if (isSlowDns) "127.0.0.1" else "157.85.103.29", color = TextMuted)
                  },
                  singleLine = true,
                  colors = fieldColors,
                  modifier = Modifier.weight(0.65f).testTag("ssh_host_input"),
                )
                val isPortInvalid =
                  sshPortText.isNotEmpty() && (parsedSshPort == null || parsedSshPort !in 1..65535)
                OutlinedTextField(
                  value = sshPortText,
                  onValueChange = { input ->
                    sshPortText = input.filter { it.isDigit() }.take(5)
                  },
                  label = { Text("Port (1-65535)") },
                  placeholder = { Text("22", color = TextMuted) },
                  isError = isPortInvalid,
                  singleLine = true,
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  colors = fieldColors,
                  modifier = Modifier.weight(0.38f).testTag("ssh_port_input"),
                )
              }

              // Quick port chips (scrollable row supporting all common SSH / WS / CDN ports)
              Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text = "Quick Port (any 1–65535 supported):",
                  style = MaterialTheme.typography.labelSmall,
                  color = TextMuted,
                )
                Row(
                  modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  listOf("22", "80", "443", "2052", "2086", "8080", "8880").forEach { preset ->
                    val selected = sshPortText.trim() == preset
                    MiniChip(
                      text = preset,
                      highlighted = selected,
                      onClick = { sshPortText = preset },
                      modifier = Modifier.testTag("quick_port_chip_$preset"),
                    )
                  }
                }
              }

              OutlinedTextField(
                value = sshUsername,
                onValueChange = { sshUsername = it },
                label = { Text("Username") },
                placeholder = { Text("root", color = TextMuted) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("ssh_username_input"),
              )

              OutlinedTextField(
                value = sshPassword,
                onValueChange = { sshPassword = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation =
                  if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                  IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                      imageVector =
                        if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                      contentDescription = if (passwordVisible) "Hide password" else "Show password",
                      tint = TextSecondary,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                },
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("ssh_password_input"),
              )

              if (isSlowDns) {
                OutlinedTextField(
                  value = slowDnsServerIp,
                  onValueChange = {
                    slowDnsServerIp = it
                    autoDnsFeedback = null
                    autoDnsError = false
                  },
                  label = { Text("DNS Server IP / DoH") },
                  placeholder = { Text("8.8.8.8, 192.168.110.1:53, or https://...", color = TextMuted) },
                  supportingText = {
                    Text(
                      text =
                        autoDnsFeedback
                          ?: "Supports local/SIM IP, IP:Port, or DoH (https://...)",
                      color =
                        when {
                          autoDnsError -> AmberConnecting
                          autoDnsFeedback != null -> EmeraldShield
                          else -> TextMuted
                        },
                      style = MaterialTheme.typography.labelSmall,
                    )
                  },
                  singleLine = true,
                  colors = fieldColors,
                  modifier = Modifier.fillMaxWidth().testTag("slowdns_ip_input"),
                )

                Column(
                  modifier = Modifier.fillMaxWidth(),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text(
                    text = "Quick DNS:",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    MiniChip(
                      text = "System / Auto DNS",
                      highlighted = autoDnsFeedback != null && !autoDnsError,
                      accentColor = CyanPulse,
                      onClick = {
                        val detected = SystemDnsDetector.detectSystemDns(context)
                        if (!detected.dnsIp.isNullOrBlank()) {
                          slowDnsServerIp = detected.dnsIp
                          autoDnsError = false
                          autoDnsFeedback =
                            if (detected.transportLabel.isNotBlank()) {
                              "Detected ${detected.transportLabel} DNS: ${detected.dnsIp}"
                            } else {
                              "Detected System DNS: ${detected.dnsIp}"
                            }
                        } else {
                          autoDnsError = true
                          autoDnsFeedback = "No active SIM or Wi-Fi DNS detected."
                        }
                      },
                      modifier = Modifier.testTag("quick_dns_auto_button"),
                    )
                    listOf("8.8.8.8", "1.1.1.1", "9.9.9.9").forEach { preset ->
                      MiniChip(
                        text = preset,
                        highlighted = slowDnsServerIp.trim() == preset,
                        onClick = {
                          slowDnsServerIp = preset
                          autoDnsFeedback = null
                          autoDnsError = false
                        },
                        modifier = Modifier.testTag("quick_dns_chip_$preset"),
                      )
                    }
                  }
                }

                OutlinedTextField(
                  value = slowDnsNameserver,
                  onValueChange = { slowDnsNameserver = it },
                  label = { Text("Nameserver (NS Domain)") },
                  placeholder = { Text("ns.example.com", color = TextMuted) },
                  singleLine = true,
                  colors = fieldColors,
                  modifier = Modifier.fillMaxWidth().testTag("slowdns_ns_input"),
                )

                OutlinedTextField(
                  value = slowDnsPublicKey,
                  onValueChange = { input ->
                    slowDnsPublicKey = input.filter { !it.isWhitespace() }.take(64)
                  },
                  label = { Text("Public Key (64-char hex)") },
                  placeholder = {
                    Text(
                      text = "0123456789abcdef...",
                      style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp),
                      color = TextMuted,
                    )
                  },
                  supportingText = {
                    Text(
                      text = "${cleanPubkey.length}/64 hex characters",
                      color = if (isPubkeyValid) EmeraldShield else TextMuted,
                      style = MaterialTheme.typography.labelSmall,
                    )
                  },
                  textStyle =
                    MaterialTheme.typography.bodyMedium.copy(
                      fontFamily = JetBrainsMonoFamily,
                      fontSize = 12.sp,
                    ),
                  minLines = 2,
                  maxLines = 3,
                  colors = fieldColors,
                  modifier = Modifier.fillMaxWidth().testTag("slowdns_pubkey_input"),
                )
              } else {
                OutlinedTextField(
                  value = sshHttpProxy,
                  onValueChange = { sshHttpProxy = it },
                  label = { Text("HTTP Proxy (Optional · IP:Port)") },
                  placeholder = { Text("104.16.0.1:80", color = TextMuted) },
                  singleLine = true,
                  colors = fieldColors,
                  modifier = Modifier.fillMaxWidth().testTag("ssh_proxy_input"),
                )

                OutlinedTextField(
                  value = sshPayload,
                  onValueChange = { sshPayload = it },
                  label = { Text("Payload (Custom HTTP Header)") },
                  placeholder = {
                    Text(
                      text = "GET / HTTP/1.1[crlf]Host: bug.example.com[crlf]Upgrade: websocket[crlf][crlf]",
                      style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp),
                      color = TextMuted,
                    )
                  },
                  textStyle =
                    MaterialTheme.typography.bodyMedium.copy(
                      fontFamily = JetBrainsMonoFamily,
                      fontSize = 12.sp,
                    ),
                  minLines = 3,
                  maxLines = 5,
                  colors = fieldColors,
                  modifier = Modifier.fillMaxWidth().testTag("ssh_payload_input"),
                )

                Row(
                  modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  MiniChip(
                    text = "[host_port]",
                    highlighted = false,
                    onClick = { sshPayload += "[host_port]" },
                  )
                  MiniChip(
                    text = "[crlf]",
                    highlighted = false,
                    onClick = { sshPayload += "[crlf]" },
                  )
                  MiniChip(
                    text = "[split]",
                    highlighted = false,
                    onClick = { sshPayload += "[split]" },
                  )
                  MiniChip(
                    text = "WS Sample",
                    highlighted = false,
                    onClick = {
                      val hostToken = sshHost.trim().ifBlank { "[host]" }
                      sshPayload =
                        "GET / HTTP/1.1[crlf]Host: $hostToken[crlf]Upgrade: websocket[crlf]Connection: Upgrade[crlf][crlf]"
                    },
                  )
                }
              }

              if (isSshValid && isAdminMode) {
                val parsedProxy =
                  if (isSlowDns) null else VpnLinkParser.parseProxyString(sshHttpProxy)
                OutlinedButton(
                  onClick = {
                    val previewServer =
                      VpnLinkParser.createSshServer(
                        name = sshName,
                        host = sshHost,
                        port = parsedSshPort ?: 22,
                        username = sshUsername,
                        password = sshPassword,
                        payload = sshPayload,
                        sshProxyHost = parsedProxy?.first.orEmpty(),
                        sshProxyPort = parsedProxy?.second ?: 0,
                        sshTunnelMode = sshTunnelMode,
                        slowDnsServerIp = slowDnsServerIp,
                        slowDnsNameserver = slowDnsNameserver,
                        slowDnsPublicKey = slowDnsPublicKey,
                        isCustom = true,
                      )
                    onExportServer(previewServer)
                  },
                  border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f)),
                  colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse),
                  modifier = Modifier.fillMaxWidth().testTag("ssh_dialog_export_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share or export config",
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.size(6.dp))
                  Text("Share / Export Config", style = MaterialTheme.typography.labelLarge)
                }
              }
            }
          }

          AddServerTab.ZIVPN_UDP -> {
            Column(
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(max = 420.dp)
                  .verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedTextField(
                value = zivpnName,
                onValueChange = { zivpnName = it },
                label = { Text("Server Name (Optional)") },
                placeholder = { Text("ZIVPN UDP Node", color = TextMuted) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("zivpn_name_input"),
              )

              OutlinedTextField(
                value = zivpnHost,
                onValueChange = { zivpnHost = it },
                label = { Text("UDP Server (Host / IP)") },
                placeholder = { Text("vps.hiinternetvps.xyz", color = TextMuted) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("zivpn_host_input"),
              )

              OutlinedTextField(
                value = zivpnPassword,
                onValueChange = { zivpnPassword = it },
                label = { Text("UDP Password") },
                placeholder = { Text("Enter ZIVPN password", color = TextMuted) },
                singleLine = true,
                visualTransformation =
                  if (zivpnPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                  IconButton(onClick = { zivpnPasswordVisible = !zivpnPasswordVisible }) {
                    Icon(
                      imageVector =
                        if (zivpnPasswordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                      contentDescription = if (zivpnPasswordVisible) "Hide password" else "Show password",
                      tint = TextSecondary,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                },
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("zivpn_password_input"),
              )

              // Receive Window Stepper (Default: 2)
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = DeepNavySurface,
                border = BorderStroke(1.dp, SlateOutline),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Receive Window",
                      style = MaterialTheme.typography.labelLarge,
                      color = TextPrimary,
                    )
                    Text(
                      text = "${zivpnRecvWindow}M conn · ${zivpnRecvWindow * 4}M stream (Default 2)",
                      style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                      color = TextMuted,
                    )
                  }
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Surface(
                      shape = RoundedCornerShape(10.dp),
                      color = ElevatedSlateCard,
                      border = BorderStroke(1.dp, SlateOutline),
                      modifier =
                        Modifier.size(48.dp)
                          .clip(RoundedCornerShape(10.dp))
                          .clickable(enabled = zivpnRecvWindow > 1) {
                            if (zivpnRecvWindow > 1) zivpnRecvWindow--
                          }
                          .testTag("zivpn_recv_window_dec"),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Icon(
                          imageVector = Icons.Rounded.Remove,
                          contentDescription = "Decrease Receive Window",
                          tint = if (zivpnRecvWindow > 1) TextPrimary else TextMuted,
                          modifier = Modifier.size(18.dp),
                        )
                      }
                    }

                    Text(
                      text = zivpnRecvWindow.toString(),
                      style =
                        MaterialTheme.typography.titleMedium.copy(
                          fontFamily = JetBrainsMonoFamily,
                          fontWeight = FontWeight.Bold,
                        ),
                      color = VioletUdp,
                      modifier = Modifier.padding(horizontal = 6.dp).testTag("zivpn_recv_window_value"),
                    )

                    Surface(
                      shape = RoundedCornerShape(10.dp),
                      color = ElevatedSlateCard,
                      border = BorderStroke(1.dp, SlateOutline),
                      modifier =
                        Modifier.size(48.dp)
                          .clip(RoundedCornerShape(10.dp))
                          .clickable(enabled = zivpnRecvWindow < 32) {
                            if (zivpnRecvWindow < 32) zivpnRecvWindow++
                          }
                          .testTag("zivpn_recv_window_inc"),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Icon(
                          imageVector = Icons.Rounded.Add,
                          contentDescription = "Increase Receive Window",
                          tint = if (zivpnRecvWindow < 32) TextPrimary else TextMuted,
                          modifier = Modifier.size(18.dp),
                        )
                      }
                    }
                  }
                }
              }

              // Collapsible Advanced Settings (Port Range hidden by default)
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = DeepNavySurface.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, SlateOutline.copy(alpha = 0.65f)),
                modifier =
                  Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showZivpnAdvanced = !showZivpnAdvanced }
                    .testTag("zivpn_advanced_toggle"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "Advanced (Port Range: $effectiveZivpnPortInput)",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                  )
                  Icon(
                    imageVector =
                      if (showZivpnAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showZivpnAdvanced) "Hide advanced" else "Show advanced",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }

              AnimatedVisibility(visible = showZivpnAdvanced) {
                Column(
                  modifier = Modifier.fillMaxWidth(),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  val isPortRangeInvalid = zivpnPortRange.isNotEmpty() && parsedZivpnPorts == null
                  OutlinedTextField(
                    value = zivpnPortRange,
                    onValueChange = { zivpnPortRange = it },
                    label = { Text("Port Range (Default 6000-19999)") },
                    placeholder = { Text("6000-19999", color = TextMuted) },
                    isError = isPortRangeInvalid,
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("zivpn_port_input"),
                  )

                  Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    listOf("6000-19999", "5667", "443", "36712").forEach { preset ->
                      MiniChip(
                        text = preset,
                        highlighted = zivpnPortRange.trim() == preset,
                        accentColor = VioletUdp,
                        onClick = { zivpnPortRange = preset },
                        modifier = Modifier.testTag("zivpn_port_chip_$preset"),
                      )
                    }
                  }

                  OutlinedTextField(
                    value = zivpnObfs,
                    onValueChange = { zivpnObfs = it },
                    label = { Text("Obfs Key (Default ZIVPN)") },
                    placeholder = { Text(com.example.vpn.zivpn.ZivpnManager.DEFAULT_OBFS, color = TextMuted) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("zivpn_obfs_input"),
                  )

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    val upInvalid =
                      zivpnUpMbpsText.isNotEmpty() && (parsedZivpnUp == null || parsedZivpnUp !in 1..10_000)
                    OutlinedTextField(
                      value = zivpnUpMbpsText,
                      onValueChange = { input -> zivpnUpMbpsText = input.filter { it.isDigit() }.take(5) },
                      label = { Text("Up Mbps") },
                      placeholder = { Text("100", color = TextMuted) },
                      isError = upInvalid,
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                      colors = fieldColors,
                      modifier = Modifier.weight(1f).testTag("zivpn_up_mbps_input"),
                    )
                    val downInvalid =
                      zivpnDownMbpsText.isNotEmpty() &&
                        (parsedZivpnDown == null || parsedZivpnDown !in 1..10_000)
                    OutlinedTextField(
                      value = zivpnDownMbpsText,
                      onValueChange = { input -> zivpnDownMbpsText = input.filter { it.isDigit() }.take(5) },
                      label = { Text("Down Mbps") },
                      placeholder = { Text("100", color = TextMuted) },
                      isError = downInvalid,
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                      colors = fieldColors,
                      modifier = Modifier.weight(1f).testTag("zivpn_down_mbps_input"),
                    )
                  }
                }
              }

              if (isZivpnValid && isAdminMode) {
                OutlinedButton(
                  onClick = {
                    val previewServer =
                      VpnLinkParser.createZivpnServer(
                        name = zivpnName,
                        host = zivpnHost,
                        portRange = parsedZivpnPorts?.second ?: effectiveZivpnPortInput,
                        password = zivpnPassword,
                        obfs = zivpnObfs,
                        upMbps = parsedZivpnUp ?: 100,
                        downMbps = parsedZivpnDown ?: 100,
                        recvWindow = zivpnRecvWindow,
                        isCustom = true,
                      )
                    onExportServer(previewServer)
                  },
                  border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f)),
                  colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse),
                  modifier = Modifier.fillMaxWidth().testTag("zivpn_dialog_export_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share or export config",
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.size(6.dp))
                  Text("Share / Export Config", style = MaterialTheme.typography.labelLarge)
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      when (activeTab) {
        AddServerTab.V2RAY_LINK -> {
          Button(
            onClick = { onImportLink(linkInput) },
            enabled = linkInput.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldShield, contentColor = ObsidianBg),
            modifier = Modifier.testTag("import_link_confirm_button"),
          ) {
            Text("Import", style = MaterialTheme.typography.labelLarge)
          }
        }
        AddServerTab.SSH_FORM -> {
          Button(
            onClick = {
              onAddSshServer(
                sshName,
                sshHost,
                parsedSshPort ?: 22,
                sshUsername,
                sshPassword,
                sshPayload,
                sshHttpProxy,
                sshTunnelMode,
                slowDnsServerIp,
                slowDnsNameserver,
                slowDnsPublicKey,
                safeEditingServer?.id,
              )
            },
            enabled = isSshValid,
            colors = ButtonDefaults.buttonColors(containerColor = AmberConnecting, contentColor = ObsidianBg),
            modifier = Modifier.testTag("ssh_save_button"),
          ) {
            Text(if (isEditingSsh) "Update SSH" else "Save SSH", style = MaterialTheme.typography.labelLarge)
          }
        }
        AddServerTab.ZIVPN_UDP -> {
          Button(
            onClick = {
              onAddZivpnServer(
                zivpnName,
                zivpnHost,
                parsedZivpnPorts?.second ?: effectiveZivpnPortInput,
                zivpnPassword,
                zivpnObfs,
                parsedZivpnUp ?: 100,
                parsedZivpnDown ?: 100,
                zivpnRecvWindow,
                safeEditingServer?.id,
              )
            },
            enabled = isZivpnValid,
            colors = ButtonDefaults.buttonColors(containerColor = VioletUdp, contentColor = ObsidianBg),
            modifier = Modifier.testTag("zivpn_save_button"),
          ) {
            Text(if (isEditingZivpn) "Update ZIVPN" else "Save ZIVPN", style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel", color = TextSecondary)
      }
    },
  )
}

@Composable
private fun ProtocolTabButton(
  label: String,
  selected: Boolean,
  accentColor: androidx.compose.ui.graphics.Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .heightIn(min = 42.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(if (selected) accentColor.copy(alpha = 0.18f) else DeepNavySurface)
        .border(
          width = if (selected) 1.dp else 0.dp,
          color = if (selected) accentColor.copy(alpha = 0.5f) else DeepNavySurface,
          shape = RoundedCornerShape(10.dp),
        )
        .clickable(onClick = onClick)
        .padding(horizontal = 6.dp, vertical = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      style =
        MaterialTheme.typography.labelLarge.copy(
          fontSize = 12.sp,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        ),
      color = if (selected) accentColor else TextSecondary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun MiniChip(
  text: String,
  highlighted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  accentColor: androidx.compose.ui.graphics.Color = AmberConnecting,
) {
  Surface(
    shape = RoundedCornerShape(8.dp),
    color = if (highlighted) accentColor.copy(alpha = 0.18f) else DeepNavySurface,
    border =
      BorderStroke(
        1.dp,
        if (highlighted) accentColor.copy(alpha = 0.6f) else SlateOutline,
      ),
    modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
      color = if (highlighted) accentColor else TextSecondary,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
    )
  }
}
