package com.example.vpn.security

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * Generates and normalizes a consistent, human-readable Hardware / Device ID (`PAO-XXXX-XXXX`)
 * derived from app-scoped [Settings.Secure.ANDROID_ID] using SHA-256.
 */
object DeviceIdManager {

  const val DEVICE_MISMATCH_ERROR =
    "This VIP config is locked to another device. Please contact the seller with your Device ID."

  private const val SALT_PREFIX = "PAO-HWID-V1|"
  private const val KNOWN_EMULATOR_ANDROID_ID = "9774d56d682e549c"

  @Volatile private var cachedDeviceId: String? = null

  @SuppressLint("HardwareIds")
  fun getDeviceId(context: Context): String {
    cachedDeviceId?.let { return it }

    val androidId =
      runCatching {
          Settings.Secure.getString(
            context.applicationContext.contentResolver,
            Settings.Secure.ANDROID_ID,
          )
        }
        .getOrNull()
        ?.trim()
        .orEmpty()

    val seed =
      if (androidId.isNotEmpty() && !androidId.equals(KNOWN_EMULATOR_ANDROID_ID, ignoreCase = true)) {
        androidId.lowercase(Locale.US)
      } else {
        buildFallbackHardwareSeed()
      }

    return formatDeviceIdFromSeed(seed).also { cachedDeviceId = it }
  }

  private fun buildFallbackHardwareSeed(): String {
    val parts =
      listOf(
        Build.BOARD,
        Build.BRAND,
        Build.DEVICE,
        Build.HARDWARE,
        Build.MANUFACTURER,
        Build.MODEL,
        Build.PRODUCT,
        Build.FINGERPRINT,
      )
    return parts.joinToString("|").ifBlank { "PAO-FALLBACK-DEVICE" }
  }

  fun formatDeviceIdFromSeed(seed: String): String {
    val digest =
      MessageDigest.getInstance("SHA-256")
        .digest("$SALT_PREFIX$seed".toByteArray(StandardCharsets.UTF_8))
    val hex = digest.take(4).joinToString("") { "%02X".format(Locale.US, it) }
    return "PAO-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
  }

  fun normalizeHardwareId(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""

    val compact =
      trimmed
        .uppercase(Locale.US)
        .replace(Regex("[^A-Z0-9]"), "")
    if (compact.isEmpty()) return ""

    if (compact.startsWith("PAO") && compact.length == 11) {
      val code = compact.substring(3)
      return "PAO-${code.substring(0, 4)}-${code.substring(4, 8)}"
    }
    if (compact.length == 8 && compact.all { it in '0'..'9' || it in 'A'..'F' }) {
      return "PAO-${compact.substring(0, 4)}-${compact.substring(4, 8)}"
    }
    return trimmed.uppercase(Locale.US)
  }

  fun isAuthorizedForDevice(lockedDeviceId: String, currentDeviceId: String): Boolean {
    val expected = normalizeHardwareId(lockedDeviceId)
    if (expected.isEmpty()) return true
    val actual = normalizeHardwareId(currentDeviceId)
    return actual.isNotEmpty() && expected == actual
  }
}
