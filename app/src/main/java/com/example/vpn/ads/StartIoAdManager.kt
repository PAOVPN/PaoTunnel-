package com.example.vpn.ads

import android.app.Activity
import android.content.Context
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import java.util.concurrent.atomic.AtomicBoolean

object StartIoAdManager {

  const val START_IO_APP_ID = "210522772"
  const val AD_UNAVAILABLE_MESSAGE = "ကြော်ငြာ မရရှိသေးပါ၊ ခဏနေမှ ထပ်မံကြိုးစားပါ"

  private val initialized = AtomicBoolean(false)

  fun initialize(context: Context) {
    if (!initialized.compareAndSet(false, true)) return
    val appContext = context.applicationContext
    runCatching {
      StartAppSDK.init(appContext, START_IO_APP_ID, false)
      StartAppSDK.enableReturnAds(false)
      StartAppSDK.setTestAdsEnabled(false)
      StartAppSDK.setUserConsent(appContext, "pas", System.currentTimeMillis(), false)
      // Invoke StartAppAd.enableConsent(context, false) via reflection if present on SDK variant
      runCatching {
        StartAppAd::class.java
          .getMethod("enableConsent", Context::class.java, Boolean::class.javaPrimitiveType)
          .invoke(null, appContext, false)
      }
    }
  }

  fun showRewardedVideo(
    activity: Activity,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onError: (String) -> Unit,
  ) {
    if (activity.isFinishing || activity.isDestroyed) return
    initialize(activity)
    activity.runOnUiThread { onLoadingChanged(true) }

    val rewardedAd = StartAppAd(activity)
    val rewardGranted = AtomicBoolean(false)
    val fallbackStarted = AtomicBoolean(false)

    fun grantRewardOnce() {
      if (rewardGranted.compareAndSet(false, true)) {
        activity.runOnUiThread {
          onLoadingChanged(false)
          onRewardEarned()
        }
      }
    }

    fun triggerInterstitialFallback() {
      if (!fallbackStarted.compareAndSet(false, true)) return
      if (activity.isFinishing || activity.isDestroyed) {
        activity.runOnUiThread { onLoadingChanged(false) }
        return
      }
      showInterstitialFallback(
        activity = activity,
        onLoadingChanged = onLoadingChanged,
        onRewardEarned = { grantRewardOnce() },
        onError = onError,
      )
    }

    rewardedAd.setVideoListener { grantRewardOnce() }

    rewardedAd.loadAd(
      StartAppAd.AdMode.REWARDED_VIDEO,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) {
          if (activity.isFinishing || activity.isDestroyed) {
            activity.runOnUiThread { onLoadingChanged(false) }
            return
          }
          activity.runOnUiThread { onLoadingChanged(false) }
          rewardedAd.showAd(
            object : AdDisplayListener {
              override fun adHidden(ad: Ad) {
                activity.runOnUiThread { onLoadingChanged(false) }
              }

              override fun adDisplayed(ad: Ad) = Unit

              override fun adClicked(ad: Ad) = Unit

              override fun adNotDisplayed(ad: Ad) {
                if (!rewardGranted.get()) {
                  activity.runOnUiThread { onLoadingChanged(true) }
                  triggerInterstitialFallback()
                } else {
                  activity.runOnUiThread { onLoadingChanged(false) }
                }
              }
            }
          )
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          triggerInterstitialFallback()
        }
      },
    )
  }

  private fun showInterstitialFallback(
    activity: Activity,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onError: (String) -> Unit,
  ) {
    val interstitialAd = StartAppAd(activity)
    val terminalHandled = AtomicBoolean(false)

    fun finishWithError() {
      if (terminalHandled.compareAndSet(false, true)) {
        activity.runOnUiThread {
          onLoadingChanged(false)
          onError(AD_UNAVAILABLE_MESSAGE)
        }
      }
    }

    interstitialAd.loadAd(
      StartAppAd.AdMode.AUTOMATIC,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) {
          if (activity.isFinishing || activity.isDestroyed) {
            activity.runOnUiThread { onLoadingChanged(false) }
            return
          }
          activity.runOnUiThread { onLoadingChanged(false) }
          interstitialAd.showAd(
            object : AdDisplayListener {
              override fun adHidden(ad: Ad) {
                if (terminalHandled.compareAndSet(false, true)) {
                  activity.runOnUiThread {
                    onLoadingChanged(false)
                    onRewardEarned()
                  }
                }
              }

              override fun adDisplayed(ad: Ad) = Unit

              override fun adClicked(ad: Ad) = Unit

              override fun adNotDisplayed(ad: Ad) {
                finishWithError()
              }
            }
          )
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          finishWithError()
        }
      },
    )
  }
}
