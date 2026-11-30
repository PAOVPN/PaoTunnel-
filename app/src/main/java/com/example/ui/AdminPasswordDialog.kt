package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmberConnecting
import com.example.ui.theme.CoralDisconnect
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.ElevatedSlateCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AdminPasswordDialog(
  errorMessage: String?,
  onSubmit: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var password by remember { mutableStateOf("") }
  var passwordVisible by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = ElevatedSlateCard,
    titleContentColor = TextPrimary,
    textContentColor = TextSecondary,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.AdminPanelSettings,
          contentDescription = "Admin Mode",
          tint = AmberConnecting,
          modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = "Admin Access",
          style = MaterialTheme.typography.titleLarge,
          color = TextPrimary,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Enter the Admin Password to unlock Export VIP Config tools.",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
        )
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text("Admin Password") },
          placeholder = {
            Text(
              text = "Enter password",
              style = MaterialTheme.typography.bodySmall,
              color = TextMuted,
            )
          },
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = null,
              tint = AmberConnecting,
            )
          },
          trailingIcon = {
            IconButton(
              onClick = { passwordVisible = !passwordVisible },
              modifier = Modifier.testTag("admin_password_visibility_toggle"),
            ) {
              Icon(
                imageVector =
                  if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                tint = TextSecondary,
              )
            }
          },
          visualTransformation =
            if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
          isError = !errorMessage.isNullOrBlank(),
          supportingText = {
            if (!errorMessage.isNullOrBlank()) {
              Text(
                text = errorMessage,
                style = MaterialTheme.typography.labelSmall,
                color = CoralDisconnect,
                modifier = Modifier.testTag("admin_password_error"),
              )
            }
          },
          singleLine = true,
          keyboardOptions =
            KeyboardOptions(
              keyboardType = KeyboardType.Password,
              imeAction = ImeAction.Done,
            ),
          keyboardActions = KeyboardActions(onDone = { onSubmit(password) }),
          textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = AmberConnecting,
              unfocusedBorderColor = SlateOutline,
              errorBorderColor = CoralDisconnect,
              focusedTextColor = TextPrimary,
              unfocusedTextColor = TextPrimary,
              focusedLabelColor = AmberConnecting,
              unfocusedLabelColor = TextSecondary,
              cursorColor = CyanPulse,
            ),
          modifier = Modifier.fillMaxWidth().testTag("admin_password_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(password) },
        enabled = password.isNotEmpty(),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = AmberConnecting,
            contentColor = ObsidianBg,
          ),
        modifier = Modifier.testTag("admin_password_submit_button"),
      ) {
        Text("Unlock", style = MaterialTheme.typography.labelLarge)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel", color = TextSecondary)
      }
    },
  )
}
