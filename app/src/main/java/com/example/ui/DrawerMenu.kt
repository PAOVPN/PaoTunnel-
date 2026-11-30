package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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

const val TELEGRAM_CHANNEL_URL = "https://t.me/HiInternets"
const val FACEBOOK_PAGE_URL = "https://www.facebook.com/HiInternets"

@Composable
fun PaoNavigationDrawerSheet(
  deviceId: String,
  isAdminMode: Boolean,
  onLogoOrVersionTap: () -> Unit,
  onLockAdminMode: () -> Unit,
  onOpenDebugLogs: () -> Unit,
  onImportVipConfig: () -> Unit,
  onExportVipConfig: () -> Unit,
  onShowDeviceId: () -> Unit,
  onOpenSettings: () -> Unit,
  onCheckUpdates: () -> Unit,
  onOpenTelegram: () -> Unit,
  onOpenFacebook: () -> Unit,
) {
  ModalDrawerSheet(
    drawerContainerColor = DeepNavySurface,
    drawerContentColor = TextPrimary,
    modifier = Modifier.widthIn(min = 272.dp, max = 312.dp).fillMaxHeight().testTag("navigation_drawer_sheet"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState())
          .padding(bottom = 16.dp),
    ) {
      // Sleek Dark Drawer Header
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .background(
              Brush.linearGradient(
                colors = listOf(ElevatedSlateCard, ObsidianBg),
              )
            )
            .padding(horizontal = 20.dp, vertical = 22.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = ObsidianBg,
            border =
              BorderStroke(
                1.5.dp,
                if (isAdminMode) AmberConnecting.copy(alpha = 0.75f) else EmeraldShield.copy(alpha = 0.55f),
              ),
            modifier =
              Modifier.size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onLogoOrVersionTap)
                .testTag("drawer_app_logo"),
          ) {
            Image(
              painter = painterResource(id = R.drawable.ic_pao_tunnel_foreground_1795757685307),
              contentDescription = "PAO VPN Logo",
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(15.dp)),
            )
          }

          Column(modifier = Modifier.weight(1f)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "PAO VPN",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("drawer_header_title"),
              )
              if (isAdminMode) {
                Text(
                  text = "ADMIN",
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = AmberConnecting,
                  modifier =
                    Modifier.clip(RoundedCornerShape(6.dp))
                      .background(AmberConnecting.copy(alpha = 0.16f))
                      .border(1.dp, AmberConnecting.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                      .padding(horizontal = 6.dp, vertical = 2.dp)
                      .testTag("drawer_admin_badge"),
                )
              }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = "Virtual private network",
              style = MaterialTheme.typography.bodySmall,
              color = CyanPulse,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("drawer_header_subtitle"),
            )
          }
        }
      }

      HorizontalDivider(color = SlateOutline)
      Spacer(modifier = Modifier.height(10.dp))

      DrawerSectionLabel("VIP CONFIG & TOOLS")

      DrawerMenuItem(
        label = "Import VIP Config",
        icon = Icons.Rounded.FolderOpen,
        tint = CyanPulse,
        testTag = "drawer_import_vip_item",
        onClick = onImportVipConfig,
      )
      if (isAdminMode) {
        DrawerMenuItem(
          label = "Export VIP Config",
          icon = Icons.Rounded.IosShare,
          tint = AmberConnecting,
          testTag = "drawer_export_vip_item",
          onClick = onExportVipConfig,
        )
      }
      DrawerMenuItem(
        label = "My Device ID",
        icon = Icons.Rounded.Fingerprint,
        tint = EmeraldShield,
        badgeText = deviceId.takeIf { it.isNotBlank() },
        testTag = "drawer_device_id_item",
        onClick = onShowDeviceId,
      )
      if (isAdminMode) {
        DrawerMenuItem(
          label = "Developer Logs",
          icon = Icons.Rounded.BugReport,
          tint = AmberConnecting,
          testTag = "drawer_debug_logs_item",
          onClick = onOpenDebugLogs,
        )
        DrawerMenuItem(
          label = "Lock Admin Mode",
          icon = Icons.Rounded.Lock,
          tint = AmberConnecting,
          testTag = "drawer_lock_admin_item",
          onClick = onLockAdminMode,
        )
      }

      Spacer(modifier = Modifier.height(6.dp))
      HorizontalDivider(
        color = SlateOutline.copy(alpha = 0.7f),
        modifier = Modifier.padding(horizontal = 16.dp),
      )
      Spacer(modifier = Modifier.height(6.dp))

      DrawerSectionLabel("APP & UPDATES")

      DrawerMenuItem(
        label = "Settings",
        icon = Icons.Rounded.Settings,
        tint = TextSecondary,
        testTag = "drawer_settings_item",
        onClick = onOpenSettings,
      )
      DrawerMenuItem(
        label = "Check Updates",
        icon = Icons.Rounded.Sync,
        tint = CyanPulse,
        testTag = "drawer_check_updates_item",
        onClick = onCheckUpdates,
      )

      Spacer(modifier = Modifier.height(6.dp))
      HorizontalDivider(
        color = SlateOutline.copy(alpha = 0.7f),
        modifier = Modifier.padding(horizontal = 16.dp),
      )
      Spacer(modifier = Modifier.height(6.dp))

      DrawerSectionLabel("COMMUNITY & SUPPORT")

      DrawerMenuItem(
        label = "Telegram",
        icon = Icons.AutoMirrored.Rounded.Send,
        tint = CyanPulse,
        testTag = "drawer_telegram_item",
        onClick = onOpenTelegram,
      )
      DrawerMenuItem(
        label = "Facebook",
        icon = Icons.Rounded.Public,
        tint = EmeraldShield,
        testTag = "drawer_facebook_item",
        onClick = onOpenFacebook,
      )

      Spacer(modifier = Modifier.weight(1f, fill = true))
      Spacer(modifier = Modifier.height(12.dp))
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onLogoOrVersionTap)
            .padding(vertical = 12.dp)
            .testTag("drawer_version_text"),
        contentAlignment = Alignment.CenterStart,
      ) {
        Text(
          text = "Version 1.0",
          style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
          color = TextMuted,
        )
      }
    }
  }
}

@Composable
private fun DrawerSectionLabel(title: String) {
  Text(
    text = title,
    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
    color = TextMuted,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
  )
}

@Composable
private fun DrawerMenuItem(
  label: String,
  icon: ImageVector,
  tint: Color,
  testTag: String,
  badgeText: String? = null,
  onClick: () -> Unit,
) {
  NavigationDrawerItem(
    label = {
      Text(
        text = label,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
        color = TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    },
    icon = {
      Box(
        modifier =
          Modifier.size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = label,
          tint = tint,
          modifier = Modifier.size(18.dp),
        )
      }
    },
    badge = {
      if (!badgeText.isNullOrBlank()) {
        Text(
          text = badgeText,
          fontFamily = JetBrainsMonoFamily,
          fontSize = 10.sp,
          color = EmeraldShield,
          modifier =
            Modifier.clip(RoundedCornerShape(6.dp))
              .background(EmeraldShield.copy(alpha = 0.14f))
              .padding(horizontal = 6.dp, vertical = 2.dp),
        )
      }
    },
    selected = false,
    onClick = onClick,
    colors =
      NavigationDrawerItemDefaults.colors(
        unselectedContainerColor = Color.Transparent,
        unselectedTextColor = TextPrimary,
        unselectedIconColor = tint,
      ),
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp).testTag(testTag),
  )
}

fun openExternalUrl(context: Context, url: String, onError: (String) -> Unit) {
  val trimmed = url.trim()
  val normalized =
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
      trimmed
    } else {
      "https://$trimmed"
    }
  val intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  runCatching { context.startActivity(intent) }
    .onFailure { onError("No app or browser found to open $normalized") }
}
