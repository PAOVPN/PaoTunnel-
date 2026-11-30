package com.example.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AmberConnecting
import com.example.ui.theme.CoralDisconnect
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.DeepNavySurface
import com.example.ui.theme.ElevatedSlateCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DebugLogsDialog(
  logs: List<String>,
  onCopyLogs: (String) -> Unit,
  onClearLogs: () -> Unit,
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
          imageVector = Icons.Rounded.BugReport,
          contentDescription = "Developer Logs",
          tint = AmberConnecting,
          modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = "Developer Logs",
          style = MaterialTheme.typography.titleLarge,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = DeepNavySurface,
          border = BorderStroke(1.dp, SlateOutline),
          modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 340.dp),
        ) {
          if (logs.isEmpty()) {
            Box(
              modifier = Modifier.fillMaxWidth().padding(20.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = "No connection logs recorded in this session yet.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
              )
            }
          } else {
            Column(
              modifier =
                Modifier.fillMaxWidth()
                  .verticalScroll(rememberScrollState())
                  .padding(12.dp)
                  .testTag("debug_logs_content"),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              logs.forEach { line ->
                Text(
                  text = line,
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 11.sp,
                  lineHeight = 15.sp,
                  color =
                    if (line.contains("[ERROR]", ignoreCase = true)) {
                      CoralDisconnect
                    } else {
                      TextSecondary
                    },
                )
              }
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = { onCopyLogs(logs.joinToString("\n")) },
            enabled = logs.isNotEmpty(),
            border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse),
            modifier = Modifier.weight(1f).testTag("copy_debug_logs_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.ContentCopy,
              contentDescription = "Copy Logs",
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Copy", style = MaterialTheme.typography.labelLarge)
          }

          OutlinedButton(
            onClick = onClearLogs,
            enabled = logs.isNotEmpty(),
            border = BorderStroke(1.dp, CoralDisconnect.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralDisconnect),
            modifier = Modifier.weight(1f).testTag("clear_debug_logs_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.DeleteOutline,
              contentDescription = "Clear Logs",
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Clear", style = MaterialTheme.typography.labelLarge)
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
