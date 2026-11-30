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

    val fallbackStarted = AtomicBoolean(false)
    fun triggerInterstitialFallback(rewardedError: String?) {
      if (!fallbackStarted.compareAndSet(false, true)) return
      if (isCancelled() || activity.isFinishing || activity.isDestroyed) {
        activity.runOnUiThread { onLoadingChanged(false) }
        return
      }
      activity.runOnUiThread { onLoadingChanged(true) }
      showInterstitialFallback(
        activity = activity,
        rewardedError = rewardedError,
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
      val displayEventSeen = AtomicBoolean(false)
      val shown =
        adToShow.showAd(
          object : AdDisplayListener {
            override fun adHidden(ad: Ad) {
              displayEventSeen.set(true)
              activity.runOnUiThread { onLoadingChanged(false) }
              preloadNext()
            }

            override fun adDisplayed(ad: Ad) {
              displayEventSeen.set(true)
            }

            override fun adClicked(ad: Ad) = Unit

            override fun adNotDisplayed(ad: Ad) {
              displayEventSeen.set(true)
              if (!rewardGranted.get()) {
                triggerInterstitialFallback(ad.errorMessage)
              } else {
                activity.runOnUiThread { onLoadingChanged(false) }
                preloadNext()
              }
            }
          }
        )
      if (!shown && !displayEventSeen.get() && !rewardGranted.get()) {
        triggerInterstitialFallback("Rewarded ad not ready to display")
      }
    }

    val preloadedReady = preloadedAd?.takeIf { it.isReady }
    if (preloadedReady != null) {
      preloadedReady.setVideoListener { grantRewardOnce() }
      showLoadedRewarded(preloadedReady)
      return
    }

    val currentAd = StartAppAd(activity).also(onAdInstanceUpdated)
    currentAd.setVideoListener { grantRewardOnce() }

    activity.runOnUiThread { onLoadingChanged(true) }
    currentAd.loadAd(
      StartAppAd.AdMode.REWARDED_VIDEO,
      object : AdEventListener {
        override fun onReceiveAd(ad: Ad) {
          showLoadedRewarded(currentAd)
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          triggerInterstitialFallback(ad?.errorMessage)
        }
      },
    )
  }

  private fun showInterstitialFallback(
    activity: Activity,
    rewardedError: String?,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onAdFailedToast: (String) -> Unit,
    onFinished: () -> Unit,
    isCancelled: () -> Boolean,
  ) {
    val interstitialAd = StartAppAd(activity)
    val terminalHandled = AtomicBoolean(false)

    fun finishWithError(fallbackError: String?) {
      if (terminalHandled.compareAndSet(false, true)) {
        val reason =
          listOfNotNull(
              fallbackError?.takeIf { it.isNotBlank() },
              rewardedError?.takeIf { it.isNotBlank() },
            )
            .firstOrNull()
        val message = if (reason != null) "Ad Error: $reason" else AD_UNAVAILABLE_MESSAGE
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
          val displayEventSeen = AtomicBoolean(false)
          val shown =
            interstitialAd.showAd(
              object : AdDisplayListener {
                override fun adHidden(ad: Ad) {
                  displayEventSeen.set(true)
                  if (terminalHandled.compareAndSet(false, true)) {
                    activity.runOnUiThread {
                      onLoadingChanged(false)
                      onRewardEarned()
                    }
                    onFinished()
                  }
                }

                override fun adDisplayed(ad: Ad) {
                  displayEventSeen.set(true)
                }

                override fun adClicked(ad: Ad) = Unit

                override fun adNotDisplayed(ad: Ad) {
                  displayEventSeen.set(true)
                  finishWithError(ad.errorMessage)
                }
              }
            )
          if (!shown && !displayEventSeen.get()) {
            finishWithError("Interstitial ad could not be displayed")
          }
        }

        override fun onFailedToReceiveAd(ad: Ad?) {
          finishWithError(ad?.errorMessage)
        }
      },
    )
  }
}
