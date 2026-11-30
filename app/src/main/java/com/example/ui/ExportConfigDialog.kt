package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.vpn.model.VpnServer
import com.example.vpn.parser.VpnLinkParser
import com.example.vpn.security.DeviceIdManager
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportConfigDialog(
  server: VpnServer,
  onDismiss: () -> Unit,
  onCopyUri: (String, Boolean) -> Unit,
  onShareUri: (String, String) -> Unit,
  onShowMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  var lockConfig by remember(server.id) { mutableStateOf(false) }
  var hardwareIdInput by remember(server.id) { mutableStateOf("") }
  var expiresAtEpochMs by remember(server.id) { mutableLongStateOf(0L) }
  var showDatePicker by remember { mutableStateOf(false) }

  val normalizedHardwareId = remember(hardwareIdInput) {
    DeviceIdManager.normalizeHardwareId(hardwareIdInput)
  }
  val hasHardwareIdLock = normalizedHardwareId.isNotEmpty()
  val hasExpiration = expiresAtEpochMs > 0L
  val effectiveLock = lockConfig || hasHardwareIdLock || hasExpiration

  val formattedExpiry = remember(expiresAtEpochMs) {
    if (expiresAtEpochMs > 0L) {
      SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(expiresAtEpochMs))
    } else {
      "No expiration"
    }
  }

  val buildShareContent: () -> String = {
    VpnLinkParser.toShareUri(
      server = server,
      locked = effectiveLock,
      lockedDeviceId = normalizedHardwareId,
      expiresAtEpochMs = expiresAtEpochMs,
    )
  }

  val saveFileLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
      if (uri != null) {
        val content = buildShareContent()
        val saved = writeTextToUri(context, uri, content)
        if (saved) {
          val mode =
            when {
              hasHardwareIdLock && hasExpiration -> "VIP ($normalizedHardwareId, exp $formattedExpiry)"
              hasHardwareIdLock -> "VIP Hardware-Locked ($normalizedHardwareId)"
              hasExpiration -> "Time-Locked (exp $formattedExpiry)"
              effectiveLock -> "AES-Encrypted"
              else -> "Standard"
            }
          onShowMessage("Exported $mode config file for ${server.name}")
          onDismiss()
        } else {
          onShowMessage("Failed to write config file.")
        }
      }
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ElevatedSlateCard,
    titleContentColor = TextPrimary,
    textContentColor = TextSecondary,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = if (effectiveLock) Icons.Rounded.Lock else Icons.Rounded.Share,
          contentDescription = null,
          tint = if (effectiveLock) AmberConnecting else CyanPulse,
          modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = "Export VIP Config",
          style = MaterialTheme.typography.titleLarge,
        )
      }
    },
    text = {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = 480.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Server summary header (never leaks host/IP/credentials)
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = DeepNavySurface,
          border = BorderStroke(1.dp, SlateOutline),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
              text = server.name,
              style = MaterialTheme.typography.titleMedium,
              color = TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            val modeLabel = if (server.isSlowDns) "SlowDNS" else server.protocol.displayName
            val statusParts = buildList {
              if (hasHardwareIdLock) add("HWID: $normalizedHardwareId")
              if (hasExpiration) add("Exp: $formattedExpiry")
              if (isEmpty()) add(if (effectiveLock) "AES-256 Protected" else "Standard Config")
            }
            Text(
              text = "$modeLabel • ${statusParts.joinToString(" • ")}",
              style = MaterialTheme.typography.labelSmall,
              color = if (effectiveLock) AmberConnecting else TextSecondary,
            )
          }
        }

        // Lock Config Checkbox Card
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = if (effectiveLock) AmberConnecting.copy(alpha = 0.12f) else DeepNavySurface,
          border =
            BorderStroke(
              1.dp,
              if (effectiveLock) AmberConnecting.copy(alpha = 0.55f) else SlateOutline,
            ),
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .clickable {
                if (!hasHardwareIdLock && !hasExpiration) {
                  lockConfig = !lockConfig
                }
              }
              .testTag("lock_config_row"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(
              checked = effectiveLock,
              enabled = !hasHardwareIdLock && !hasExpiration,
              onCheckedChange = { checked ->
                if (!hasHardwareIdLock && !hasExpiration) {
                  lockConfig = checked
                }
              },
              colors =
                CheckboxDefaults.colors(
                  checkedColor = AmberConnecting,
                  disabledCheckedColor = AmberConnecting,
                  uncheckedColor = TextSecondary,
                  checkmarkColor = ObsidianBg,
                ),
              modifier = Modifier.testTag("lock_config_checkbox"),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                  imageVector = if (effectiveLock) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                  contentDescription = null,
                  tint = if (effectiveLock) AmberConnecting else TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = "Lock Config (ဖိုင်လော့ခ်ချမည်)",
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  color = if (effectiveLock) AmberConnecting else TextPrimary,
                )
              }
              Spacer(modifier = Modifier.height(3.dp))
              Text(
                text =
                  if (effectiveLock) {
                    "Encrypts all server details with AES-256 and disables Edit, Copy & Share after import."
                  } else {
                    "Exports an unlocked share link or file that can be viewed and edited."
                  },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
            }
          }
        }

        // Expiration Date Selector Card
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = DeepNavySurface,
          border =
            BorderStroke(
              1.dp,
              if (hasExpiration) EmeraldShield.copy(alpha = 0.5f) else SlateOutline,
            ),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                  imageVector = Icons.Rounded.CalendarMonth,
                  contentDescription = null,
                  tint = if (hasExpiration) EmeraldShield else TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = "Expiration Date",
                  style = MaterialTheme.typography.labelLarge,
                  color = TextPrimary,
                )
              }
              Text(
                text = formattedExpiry,
                style = MaterialTheme.typography.labelSmall,
                color = if (hasExpiration) EmeraldShield else TextMuted,
                modifier = Modifier.testTag("export_expiry_summary"),
              )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              ExpiryPresetChip(
                label = "Never",
                selected = !hasExpiration,
                onClick = { expiresAtEpochMs = 0L },
              )
              ExpiryPresetChip(
                label = "7 Days",
                selected = false,
                onClick = {
                  expiresAtEpochMs = endOfDayDaysFromNow(7)
                  lockConfig = true
                },
              )
              ExpiryPresetChip(
                label = "15 Days",
                selected = false,
                onClick = {
                  expiresAtEpochMs = endOfDayDaysFromNow(15)
                  lockConfig = true
                },
              )
              ExpiryPresetChip(
                label = "30 Days",
                selected = false,
                onClick = {
                  expiresAtEpochMs = endOfDayDaysFromNow(30)
                  lockConfig = true
                },
              )
              ExpiryPresetChip(
                label = "Pick Date",
                selected = hasExpiration,
                onClick = { showDatePicker = true },
              )
            }
          }
        }

        // Optional Hardware ID Lock Field (For Admin / Seller)
        OutlinedTextField(
          value = hardwareIdInput,
          onValueChange = { next ->
            hardwareIdInput = next
            if (next.isNotBlank()) {
              lockConfig = true
            }
          },
          label = { Text("Lock to Hardware ID (Optional)") },
          placeholder = {
            Text(
              text = "PAO-XXXX-XXXX (blank = any device)",
              style = MaterialTheme.typography.bodySmall,
              color = TextMuted,
            )
          },
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Fingerprint,
              contentDescription = null,
              tint = if (hasHardwareIdLock) CyanPulse else TextSecondary,
            )
          },
          trailingIcon = {
            if (hardwareIdInput.isNotEmpty()) {
              IconButton(
                onClick = { hardwareIdInput = "" },
                modifier = Modifier.testTag("clear_hardware_id_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Clear Hardware ID",
                  tint = TextSecondary,
                )
              }
            }
          },
          supportingText = {
            Text(
              text =
                if (hasHardwareIdLock) {
                  "Locked to $normalizedHardwareId — only that phone can import or connect."
                } else {
                  "Leave blank to allow any phone to import and connect."
                },
              style = MaterialTheme.typography.labelSmall,
              color = if (hasHardwareIdLock) CyanPulse else TextMuted,
            )
          },
          singleLine = true,
          textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = CyanPulse,
              unfocusedBorderColor = if (hasHardwareIdLock) CyanPulse.copy(alpha = 0.6f) else SlateOutline,
              focusedTextColor = TextPrimary,
              unfocusedTextColor = TextPrimary,
              focusedLabelColor = CyanPulse,
              unfocusedLabelColor = TextSecondary,
              cursorColor = CyanPulse,
            ),
          modifier = Modifier.fillMaxWidth().testTag("export_hardware_id_input"),
        )

        // Export / Share Action Buttons
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              val uri = buildShareContent()
              onCopyUri(uri, effectiveLock)
              onDismiss()
            },
            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse),
            modifier = Modifier.weight(1f).testTag("export_copy_link_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.ContentCopy,
              contentDescription = "Copy Link",
              modifier = Modifier.size(17.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Copy", style = MaterialTheme.typography.labelLarge)
          }

          Button(
            onClick = {
              val uri = buildShareContent()
              onShareUri(uri, server.name)
              onDismiss()
            },
            colors =
              ButtonDefaults.buttonColors(
                containerColor = if (effectiveLock) AmberConnecting else EmeraldShield,
                contentColor = ObsidianBg,
              ),
            modifier = Modifier.weight(1f).testTag("export_share_link_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Share,
              contentDescription = "Share Link",
              modifier = Modifier.size(17.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Share", style = MaterialTheme.typography.labelLarge)
          }
        }

        OutlinedButton(
          onClick = {
            val safeName =
              server.name
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('_')
                .ifBlank { "pao_tunnel_config" }
            val ext = if (hasHardwareIdLock || hasExpiration) "vip" else "pao"
            saveFileLauncher.launch("$safeName.$ext")
          },
          border = BorderStroke(1.dp, SlateOutline),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
          modifier = Modifier.fillMaxWidth().testTag("export_save_file_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.FileDownload,
            contentDescription = "Save Config File",
            tint = if (effectiveLock) AmberConnecting else CyanPulse,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text =
              when {
                hasHardwareIdLock || hasExpiration -> "Export VIP File (.vip)"
                effectiveLock -> "Export Locked File (.pao)"
                else -> "Export File (.pao)"
              },
            style = MaterialTheme.typography.labelLarge,
          )
        }

        if (effectiveLock) {
          Text(
            text = "Only PAO VPN can decrypt and connect using paolock:// files & links.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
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

  if (showDatePicker) {
    val todayUtcStart = remember {
      val localCal = Calendar.getInstance()
      Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(localCal.get(Calendar.YEAR), localCal.get(Calendar.MONTH), localCal.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
      }.timeInMillis
    }
    val pickerState =
      rememberDatePickerState(
        initialSelectedDateMillis = if (hasExpiration) expiresAtEpochMs else endOfDayDaysFromNow(30),
        selectableDates =
          object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtcStart
          },
      )
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      colors = DatePickerDefaults.colors(containerColor = ElevatedSlateCard),
      confirmButton = {
        Button(
          onClick = {
            val selectedUtc = pickerState.selectedDateMillis
            if (selectedUtc != null) {
              expiresAtEpochMs = utcDayToLocalEndOfDay(selectedUtc)
              lockConfig = true
            }
            showDatePicker = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = EmeraldShield, contentColor = ObsidianBg),
        ) {
          Text("Set Date")
        }
      },
      dismissButton = {
        TextButton(onClick = { showDatePicker = false }) {
          Text("Cancel", color = TextSecondary)
        }
      },
    ) {
      DatePicker(
        state = pickerState,
        colors =
          DatePickerDefaults.colors(
            containerColor = ElevatedSlateCard,
            titleContentColor = TextPrimary,
            headlineContentColor = CyanPulse,
            weekdayContentColor = TextSecondary,
            dayContentColor = TextPrimary,
            selectedDayContainerColor = EmeraldShield,
            selectedDayContentColor = ObsidianBg,
            todayContentColor = CyanPulse,
            todayDateBorderColor = CyanPulse,
          ),
      )
    }
  }
}

@Composable
private fun ExpiryPresetChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    label = {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
      )
    },
    colors =
      FilterChipDefaults.filterChipColors(
        containerColor = ElevatedSlateCard,
        labelColor = TextSecondary,
        selectedContainerColor = EmeraldShield.copy(alpha = 0.2f),
        selectedLabelColor = EmeraldShield,
      ),
    border =
      FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = SlateOutline,
        selectedBorderColor = EmeraldShield.copy(alpha = 0.6f),
      ),
  )
}

private fun endOfDayDaysFromNow(days: Int): Long {
  val cal = Calendar.getInstance()
  cal.add(Calendar.DAY_OF_YEAR, days)
  cal.set(Calendar.HOUR_OF_DAY, 23)
  cal.set(Calendar.MINUTE, 59)
  cal.set(Calendar.SECOND, 59)
  cal.set(Calendar.MILLISECOND, 999)
  return cal.timeInMillis
}

private fun utcDayToLocalEndOfDay(utcMillis: Long): Long {
  val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
  val localCal = Calendar.getInstance()
  localCal.set(
    utcCal.get(Calendar.YEAR),
    utcCal.get(Calendar.MONTH),
    utcCal.get(Calendar.DAY_OF_MONTH),
    23,
    59,
    59,
  )
  localCal.set(Calendar.MILLISECOND, 999)
  return localCal.timeInMillis
}

private fun writeTextToUri(context: Context, uri: Uri, content: String): Boolean {
  return runCatching {
      context.contentResolver.openOutputStream(uri)?.use { out ->
        out.write(content.toByteArray(StandardCharsets.UTF_8))
        out.flush()
      } ?: return false
      true
    }
    .getOrDefault(false)
}
