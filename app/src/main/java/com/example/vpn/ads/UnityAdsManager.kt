package com.example.vpn.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.unity3d.ads.IUnityAdsInitializationListener
import com.unity3d.ads.IUnityAdsLoadListener
import com.unity3d.ads.IUnityAdsShowListener
import com.unity3d.ads.UnityAds
import com.unity3d.ads.UnityAdsShowOptions
import java.util.concurrent.atomic.AtomicBoolean

object UnityAdsManager {

  const val UNITY_GAME_ID = "800460281"
  const val REWARDED_PLACEMENT_ID = "Rewarded_Android"
  const val TEST_MODE = false
  private const val FAILED_RELOAD_DELAY_MS = 5000L

  private val isInitializing = AtomicBoolean(false)
  private val isLoadingAd = AtomicBoolean(false)
  private val isAdReady = AtomicBoolean(false)
  private val mainHandler = Handler(Looper.getMainLooper())
  private var pendingReloadRunnable: Runnable? = null

  fun initializeAndPreload(context: Context) {
    val appContext = context.applicationContext
    if (UnityAds.isInitialized) {
      if (!isAdReady.get()) {
        preloadRewardedAd()
      }
      return
    }
    if (!isInitializing.compareAndSet(false, true)) return

    runCatching {
        UnityAds.initialize(
          appContext,
          UNITY_GAME_ID,
          TEST_MODE,
          object : IUnityAdsInitializationListener {
            override fun onInitializationComplete() {
              isInitializing.set(false)
              preloadRewardedAd()
            }

            override fun onInitializationFailed(
              error: UnityAds.UnityAdsInitializationError?,
              message: String?,
            ) {
              isInitializing.set(false)
              isAdReady.set(false)
            }
          },
        )
      }
      .onFailure {
        isInitializing.set(false)
        isAdReady.set(false)
      }
  }

  fun preloadRewardedAd() {
    if (!UnityAds.isInitialized) return
    if (isAdReady.get()) return
    if (!isLoadingAd.compareAndSet(false, true)) return

    pendingReloadRunnable?.let { mainHandler.removeCallbacks(it) }
    pendingReloadRunnable = null

    runCatching {
        UnityAds.load(
          REWARDED_PLACEMENT_ID,
          object : IUnityAdsLoadListener {
            override fun onUnityAdsAdLoaded(placementId: String?) {
              isLoadingAd.set(false)
              isAdReady.set(true)
            }

            override fun onUnityAdsFailedToLoad(
              placementId: String?,
              error: UnityAds.UnityAdsLoadError?,
              message: String?,
            ) {
              isLoadingAd.set(false)
              isAdReady.set(false)
              scheduleAutoReload()
            }
          },
        )
      }
      .onFailure {
        isLoadingAd.set(false)
        isAdReady.set(false)
        scheduleAutoReload()
      }
  }

  private fun scheduleAutoReload() {
    pendingReloadRunnable?.let { mainHandler.removeCallbacks(it) }
    val retryRunnable = Runnable { preloadRewardedAd() }
    pendingReloadRunnable = retryRunnable
    mainHandler.postDelayed(retryRunnable, FAILED_RELOAD_DELAY_MS)
  }

  fun showRewardedAdOrFallback(
    activity: Activity,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onFallbackToStartIo: () -> Unit,
  ) {
    if (activity.isFinishing || activity.isDestroyed) return

    if (!UnityAds.isInitialized || !isAdReady.compareAndSet(true, false)) {
      initializeAndPreload(activity)
      onFallbackToStartIo()
      return
    }

    onLoadingChanged(false)
    runCatching {
        UnityAds.show(
          activity,
          REWARDED_PLACEMENT_ID,
          UnityAdsShowOptions(),
          object : IUnityAdsShowListener {
            override fun onUnityAdsShowFailure(
              placementId: String?,
              error: UnityAds.UnityAdsShowError?,
              message: String?,
            ) {
              isAdReady.set(false)
              preloadRewardedAd()
              activity.runOnUiThread { onFallbackToStartIo() }
            }

            override fun onUnityAdsShowStart(placementId: String?) = Unit

            override fun onUnityAdsShowClick(placementId: String?) = Unit

            override fun onUnityAdsShowComplete(
              placementId: String?,
              state: UnityAds.UnityAdsShowCompletionState?,
            ) {
              isAdReady.set(false)
              preloadRewardedAd()
              if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                activity.runOnUiThread { onRewardEarned() }
              }
            }
          },
        )
      }
      .onFailure {
        isAdReady.set(false)
        preloadRewardedAd()
        activity.runOnUiThread { onFallbackToStartIo() }
      }
  }
}
