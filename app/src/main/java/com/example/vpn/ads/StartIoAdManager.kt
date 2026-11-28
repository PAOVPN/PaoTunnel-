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
    initialize(activity)
    onLoadingChanged(true)

    val rewardedAd = StartAppAd(activity)
    val rewardGranted = AtomicBoolean(false)

    rewardedAd.setVideoListener {
      if (rewardGranted.compareAndSet(false, true)) {
        activity.runOnUiThread { onRewardEarned() }
      }
    }

    rewardedAd.loadAd(
      StartAppAd.AdMode.REWARDED_VIDEO,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) {
          onLoadingChanged(false)
          rewardedAd.showAd(
            object : AdDisplayListener {
              override fun adHidden(ad: Ad) {
                onLoadingChanged(false)
              }

              override fun adDisplayed(ad: Ad) = Unit

              override fun adClicked(ad: Ad) = Unit

              override fun adNotDisplayed(ad: Ad) {
                onLoadingChanged(false)
                onError(ad.errorMessage ?: "Rewarded video ad could not be displayed.")
              }
            }
          )
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          onLoadingChanged(false)
          onError(ad?.errorMessage ?: "Rewarded video ad failed to load. Please try again.")
        }
      },
    )
  }
}
