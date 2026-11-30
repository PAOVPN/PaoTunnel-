package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.example.vpn.model.VpnDnsPreset

@Composable
fun SettingsDialog(
  autoSyncOnLaunch: Boolean,
  dnsPreset: VpnDnsPreset,
  coreAvailable: Boolean,
  deviceId: String,
  isAdminMode: Boolean,
  onToggleAutoSync: (Boolean) -> Unit,
  onSelectDnsPreset: (VpnDnsPreset) -> Unit,
  onVersionTap: () -> Unit,
  onLockAdminMode: () -> Unit,
  onOpenDebugLogs: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ElevatedSlateCard,
    titleContentColor = TextPrimary,
    textContentColor = TextSecondary,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.Settings,
          contentDescription = "Settings",
          tint = CyanPulse,
          modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = "Settings",
          style = MaterialTheme.typography.titleLarge,
        )
      }
    },
    text = {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Auto-sync toggle card
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = DeepNavySurface,
          border = BorderStroke(1.dp, SlateOutline),
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .clickable { onToggleAutoSync(!autoSyncOnLaunch) }
              .testTag("settings_auto_sync_row"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = null,
                tint = CyanPulse,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "Auto-Sync Servers",
                  style = MaterialTheme.typography.titleSmall,
                  color = TextPrimary,
                )
                Text(
                  text = "Fetch latest server updates automatically on launch",
                  style = MaterialTheme.typography.labelSmall,
                  color = TextMuted,
                )
              }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
              checked = autoSyncOnLaunch,
              onCheckedChange = onToggleAutoSync,
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = ObsidianBg,
                  checkedTrackColor = EmeraldShield,
                  uncheckedThumbColor = TextSecondary,
                  uncheckedTrackColor = ElevatedSlateCard,
                ),
              modifier = Modifier.testTag("settings_auto_sync_switch"),
            )
          }
        }

        // VPN DNS Selector Card
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = DeepNavySurface,
          border = BorderStroke(1.dp, SlateOutline),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Rounded.Dns,
                contentDescription = null,
                tint = EmeraldShield,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "VPN DNS Resolver",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
              )
            }
            Spacer(modifier = Modifier.height(6.dp))
            VpnDnsPreset.entries.forEach { preset ->
              val isSelected = preset == dnsPreset
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectDnsPreset(preset) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                RadioButton(
                  selected = isSelected,
                  onClick = { onSelectDnsPreset(preset) },
                  colors =
                    RadioButtonDefaults.colors(
                      selectedColor = EmeraldShield,
                      unselectedColor = TextSecondary,
                    ),
                )
                Column {
                  Text(
                    text = preset.label,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (isSelected) EmeraldShield else TextPrimary,
                  )
                  Text(
                    text = "${preset.primaryDns} • ${preset.secondaryDns}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = TextMuted,
                  )
                }
              }
            }
          }
        }

        // Engine, Version & Device Status Info (tap version 5 times for Admin Mode)
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = DeepNavySurface,
          border =
            BorderStroke(
              1.dp,
              if (isAdminMode) AmberConnecting.copy(alpha = 0.55f) else SlateOutline,
            ),
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .clickable(onClick = onVersionTap)
              .testTag("settings_version_text"),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "PAO VPN • v1.0",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
              )
              if (isAdminMode) {
                TextButton(
                  onClick = onLockAdminMode,
                  modifier = Modifier.testTag("settings_lock_admin_button"),
                ) {
                  Text("Lock Admin", color = AmberConnecting)
                }
              }
            }
            Text(
              text = if (coreAvailable) "Engine: Xray Core + SSH + SlowDNS Ready" else "Engine: SSH + SlowDNS Ready",
              style = MaterialTheme.typography.labelSmall,
              color = if (coreAvailable) EmeraldShield else TextMuted,
            )
            if (isAdminMode) {
              Text(
                text = "Admin Mode: Unlocked (VIP Export Enabled)",
                style = MaterialTheme.typography.labelSmall,
                color = AmberConnecting,
              )
              TextButton(
                onClick = onOpenDebugLogs,
                modifier = Modifier.testTag("settings_debug_logs_button"),
              ) {
                Text("View Developer Logs", color = CyanPulse)
              }
            }
            if (deviceId.isNotBlank()) {
              Text(
                text = "Device ID: $deviceId",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = CyanPulse,
              )
            }
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Close", color = TextSecondary)
      }
    },
  )
}
