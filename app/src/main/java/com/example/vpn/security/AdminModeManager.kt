package com.example.vpn.security

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object AdminModeManager {

  private val EXPECTED_PASSWORD_BYTES = "HiInternetPAO28".toByteArray(StandardCharsets.UTF_8)

  fun verifyPassword(input: String): Boolean {
    if (input.isEmpty()) return false
    val candidate = input.toByteArray(StandardCharsets.UTF_8)
    return MessageDigest.isEqual(candidate, EXPECTED_PASSWORD_BYTES)
  }
}

class SecretTapTracker(
  private val requiredTaps: Int = 5,
  private val windowMs: Long = 2_500L,
) {
  private var tapCount = 0
  private var lastTapMs = 0L

  fun registerTap(nowMs: Long = System.currentTimeMillis()): Boolean {
    tapCount =
      if (tapCount == 0 || (nowMs - lastTapMs) > windowMs || nowMs < lastTapMs) {
        1
      } else {
        tapCount + 1
      }
    lastTapMs = nowMs

    if (tapCount >= requiredTaps) {
      tapCount = 0
      lastTapMs = 0L
      return true
    }
    return false
  }

  fun reset() {
    tapCount = 0
    lastTapMs = 0L
  }
}
