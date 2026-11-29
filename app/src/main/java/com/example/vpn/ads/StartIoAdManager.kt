package com.example.vpn.ads

import android.app.Activity
import android.content.Context
import android.widget.Toast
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
      StartAppSDK.initParams(appContext, START_IO_APP_ID)
        .setReturnAdsEnabled(false)
        .init()
      StartAppSDK.setTestAdsEnabled(true)
    }
  }

  fun createAndPreloadRewardedVideo(
    activity: Activity,
    onRewardEarned: () -> Unit,
  ): StartAppAd {
    initialize(activity)
    val ad = StartAppAd(activity)
    val rewardGranted = AtomicBoolean(false)
    ad.setVideoListener {
      if (rewardGranted.compareAndSet(false, true)) {
        activity.runOnUiThread { onRewardEarned() }
      }
    }
    ad.loadAd(
      StartAppAd.AdMode.REWARDED_VIDEO,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) = Unit

        override fun onFailedToReceiveAd(ad: Ad?) = Unit
      },
    )
    return ad
  }

  fun showOrLoadRewardedVideo(
    activity: Activity,
    preloadedAd: StartAppAd?,
    onAdInstanceUpdated: (StartAppAd) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onAdFailedToast: (String) -> Unit,
    isCancelled: () -> Boolean,
  ) {
    if (activity.isFinishing || activity.isDestroyed) return
    initialize(activity)

    val rewardGranted = AtomicBoolean(false)
    fun grantRewardOnce() {
      if (rewardGranted.compareAndSet(false, true)) {
        activity.runOnUiThread {
          onLoadingChanged(false)
          onRewardEarned()
        }
      }
    }

    fun preloadNext() {
      if (!activity.isFinishing && !activity.isDestroyed) {
        val next = createAndPreloadRewardedVideo(activity, onRewardEarned)
        onAdInstanceUpdated(next)
      }
    }

    val currentAd = preloadedAd ?: StartAppAd(activity).also(onAdInstanceUpdated)
    currentAd.setVideoListener { grantRewardOnce() }

    val fallbackStarted = AtomicBoolean(false)
    fun triggerInterstitialFallback() {
      if (!fallbackStarted.compareAndSet(false, true)) return
      if (isCancelled() || activity.isFinishing || activity.isDestroyed) {
        activity.runOnUiThread { onLoadingChanged(false) }
        return
      }
      showInterstitialFallback(
        activity = activity,
        onLoadingChanged = onLoadingChanged,
        onRewardEarned = { grantRewardOnce() },
        onAdFailedToast = onAdFailedToast,
        onFinished = { preloadNext() },
        isCancelled = isCancelled,
      )
    }

    fun showLoadedRewarded(adToShow: StartAppAd) {
      if (isCancelled() || activity.isFinishing || activity.isDestroyed) {
        activity.runOnUiThread { onLoadingChanged(false) }
        return
      }
      activity.runOnUiThread { onLoadingChanged(false) }
      adToShow.showAd(
        object : AdDisplayListener {
          override fun adHidden(ad: Ad) {
            activity.runOnUiThread { onLoadingChanged(false) }
            preloadNext()
          }

          override fun adDisplayed(ad: Ad) = Unit

          override fun adClicked(ad: Ad) = Unit

          override fun adNotDisplayed(ad: Ad) {
            activity.runOnUiThread {
              Toast.makeText(activity, "Ad Error: ${ad.errorMessage}", Toast.LENGTH_LONG).show()
              onLoadingChanged(true)
            }
            if (!rewardGranted.get()) {
              triggerInterstitialFallback()
            } else {
              activity.runOnUiThread { onLoadingChanged(false) }
              preloadNext()
            }
          }
        }
      )
    }

    if (currentAd.isReady) {
      showLoadedRewarded(currentAd)
      return
    }

    activity.runOnUiThread { onLoadingChanged(true) }
    currentAd.loadAd(
      StartAppAd.AdMode.REWARDED_VIDEO,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) {
          showLoadedRewarded(currentAd)
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          val errorText = "Ad Error: ${ad?.errorMessage}"
          activity.runOnUiThread {
            Toast.makeText(activity, errorText, Toast.LENGTH_LONG).show()
          }
          onAdFailedToast(errorText)
          triggerInterstitialFallback()
        }
      },
    )
  }

  private fun showInterstitialFallback(
    activity: Activity,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onAdFailedToast: (String) -> Unit,
    onFinished: () -> Unit,
    isCancelled: () -> Boolean,
  ) {
    val interstitialAd = StartAppAd(activity)
    val terminalHandled = AtomicBoolean(false)

    fun finishWithError(rawError: String?) {
      if (terminalHandled.compareAndSet(false, true)) {
        val message = "Ad Error: $rawError"
        activity.runOnUiThread {
          onLoadingChanged(false)
          Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
          onAdFailedToast(message)
        }
        onFinished()
      }
    }

    interstitialAd.loadAd(
      StartAppAd.AdMode.AUTOMATIC,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) {
          if (isCancelled() || activity.isFinishing || activity.isDestroyed) {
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
                  onFinished()
                }
              }

              override fun adDisplayed(ad: Ad) = Unit

              override fun adClicked(ad: Ad) = Unit

              override fun adNotDisplayed(ad: Ad) {
                finishWithError(ad.errorMessage)
              }
            }
          )
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          finishWithError(ad?.errorMessage)
        }
      },
    )
  }
}
