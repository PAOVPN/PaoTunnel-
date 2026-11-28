package com.example.vpn.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Manages remaining VPN usage time in seconds with persistent DataStore backing.
 * Grants an initial 30-minute (1800s) free gift on first launch and supports stacking
 * +2 hours (7200s) per completed Start.io rewarded video ad.
 */
object VpnTimeManager {

  const val INITIAL_FREE_SECONDS = 1800L // 30 minutes
  const val REWARD_AD_SECONDS = 7200L // 2 hours
  const val OUT_OF_TIME_MESSAGE = "အချိန်ကုန်နေပါပြီ၊ ကြော်ငြာကြည့်ပြီး အချိန်တိုးပါ"

  private val KEY_REMAINING_VPN_SECONDS = longPreferencesKey("remaining_vpn_seconds")
  private val KEY_INITIAL_GIFT_GRANTED = booleanPreferencesKey("initial_gift_granted")

  private val mutex = Mutex()
  private var initialized = false

  private val _remainingSeconds = MutableStateFlow(INITIAL_FREE_SECONDS)
  val remainingSeconds: StateFlow<Long> = _remainingSeconds.asStateFlow()

  suspend fun ensureInitialized(context: Context): Long =
    mutex.withLock {
      val appCtx = context.applicationContext
      if (initialized) {
        return@withLock _remainingSeconds.value
      }
      val prefs = appCtx.vpnDataStore.data.first()
      val giftGranted = prefs[KEY_INITIAL_GIFT_GRANTED] == true
      val value =
        if (!giftGranted) {
          appCtx.vpnDataStore.edit { mutablePrefs ->
            mutablePrefs[KEY_INITIAL_GIFT_GRANTED] = true
            mutablePrefs[KEY_REMAINING_VPN_SECONDS] = INITIAL_FREE_SECONDS
          }
          INITIAL_FREE_SECONDS
        } else {
          (prefs[KEY_REMAINING_VPN_SECONDS] ?: 0L).coerceAtLeast(0L)
        }
      _remainingSeconds.value = value
      initialized = true
      value
    }

  suspend fun addRewardSeconds(context: Context, seconds: Long = REWARD_AD_SECONDS): Long {
    val appCtx = context.applicationContext
    ensureInitialized(appCtx)
    return mutex.withLock {
      val updated = (_remainingSeconds.value + seconds).coerceAtLeast(0L)
      _remainingSeconds.value = updated
      appCtx.vpnDataStore.edit { prefs ->
        prefs[KEY_INITIAL_GIFT_GRANTED] = true
        prefs[KEY_REMAINING_VPN_SECONDS] = updated
      }
      updated
    }
  }

  suspend fun decrementOneSecond(context: Context): Long {
    val appCtx = context.applicationContext
    ensureInitialized(appCtx)
    return mutex.withLock {
      val updated = (_remainingSeconds.value - 1L).coerceAtLeast(0L)
      _remainingSeconds.value = updated
      appCtx.vpnDataStore.edit { prefs ->
        prefs[KEY_INITIAL_GIFT_GRANTED] = true
        prefs[KEY_REMAINING_VPN_SECONDS] = updated
      }
      updated
    }
  }

  fun formatHms(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val seconds = safe % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
  }

  @VisibleForTesting
  internal fun resetForTesting(initialSeconds: Long = INITIAL_FREE_SECONDS) {
    initialized = false
    _remainingSeconds.value = initialSeconds
  }
}
