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
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

object UnityAdsManager {

  const val UNITY_GAME_ID = "800460281"
  const val REWARDED_PLACEMENT_ID = "Rewarded_Android"
  const val TEST_MODE = false
  private const val FAILED_RELOAD_DELAY_MS = 5000L
  private const val USER_LOAD_TIMEOUT_MS = 15000L

  private data class PendingShowRequest(
    val activityRef: WeakReference<Activity>,
    val onLoadingChanged: (Boolean) -> Unit,
    val onRewardEarned: () -> Unit,
    val onErrorToast: (String) -> Unit,
    val isCancelled: () -> Boolean,
  )

  private val isInitializing = AtomicBoolean(false)
  private val isLoadingAd = AtomicBoolean(false)
  private val isAdReady = AtomicBoolean(false)
  private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
  private var pendingReloadRunnable: Runnable? = null
  private var pendingTimeoutRunnable: Runnable? = null
  private var pendingShowRequest: PendingShowRequest? = null

  @Volatile var lastErrorMessage: String? = null
    private set

  internal fun formatUnityError(stage: String, errorCode: String?, message: String?): String {
    val cleanCode = errorCode?.takeIf { it.isNotBlank() } ?: "UNKNOWN"
    val cleanMessage = message?.takeIf { it.isNotBlank() } ?: "No details provided"
    return "Unity $stage Error [$cleanCode]: $cleanMessage"
  }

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
              lastErrorMessage = null
              mainHandler.post { preloadRewardedAd(forceNow = pendingShowRequest != null) }
            }

            override fun onInitializationFailed(
              error: UnityAds.UnityAdsInitializationError?,
              message: String?,
            ) {
              isInitializing.set(false)
              isAdReady.set(false)
              val errorMsg = formatUnityError("Init", error?.name, message)
              lastErrorMessage = errorMsg
              mainHandler.post { notifyPendingFailure(errorMsg) }
            }
          },
        )
      }
      .onFailure { throwable ->
        isInitializing.set(false)
        isAdReady.set(false)
        val errorMsg = formatUnityError("Init", throwable.javaClass.simpleName, throwable.message)
        lastErrorMessage = errorMsg
        mainHandler.post { notifyPendingFailure(errorMsg) }
      }
  }

  fun preloadRewardedAd(forceNow: Boolean = false) {
    if (!UnityAds.isInitialized) return
    if (isAdReady.get()) return

    if (forceNow) {
      pendingReloadRunnable?.let { mainHandler.removeCallbacks(it) }
      pendingReloadRunnable = null
    }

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
              lastErrorMessage = null
              mainHandler.post { fulfillPendingShowIfReady() }
            }

            override fun onUnityAdsFailedToLoad(
              placementId: String?,
              error: UnityAds.UnityAdsLoadError?,
              message: String?,
            ) {
              isLoadingAd.set(false)
              isAdReady.set(false)
              val errorMsg = formatUnityError("Load", error?.name, message)
              lastErrorMessage = errorMsg
              scheduleAutoReload()
              mainHandler.post { notifyPendingFailure(errorMsg) }
            }
          },
        )
      }
      .onFailure { throwable ->
        isLoadingAd.set(false)
        isAdReady.set(false)
        val errorMsg = formatUnityError("Load", throwable.javaClass.simpleName, throwable.message)
        lastErrorMessage = errorMsg
        scheduleAutoReload()
        mainHandler.post { notifyPendingFailure(errorMsg) }
      }
  }

  private fun scheduleAutoReload() {
    pendingReloadRunnable?.let { mainHandler.removeCallbacks(it) }
    val retryRunnable = Runnable { preloadRewardedAd() }
    pendingReloadRunnable = retryRunnable
    mainHandler.postDelayed(retryRunnable, FAILED_RELOAD_DELAY_MS)
  }

  fun showOrLoadRewardedAd(
    activity: Activity,
    onLoadingChanged: (Boolean) -> Unit,
    onRewardEarned: () -> Unit,
    onErrorToast: (String) -> Unit,
    isCancelled: () -> Boolean = { false },
  ) {
    if (activity.isFinishing || activity.isDestroyed) return

    if (UnityAds.isInitialized && isAdReady.compareAndSet(true, false)) {
      cancelPendingShow()
      onLoadingChanged(false)
      showLoadedAd(activity, onRewardEarned, onErrorToast)
      return
    }

    pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    pendingShowRequest =
      PendingShowRequest(
        activityRef = WeakReference(activity),
        onLoadingChanged = onLoadingChanged,
        onRewardEarned = onRewardEarned,
        onErrorToast = onErrorToast,
        isCancelled = isCancelled,
      )
    onLoadingChanged(true)

    val timeoutRunnable = Runnable {
      val req = pendingShowRequest ?: return@Runnable
      pendingShowRequest = null
      pendingTimeoutRunnable = null
      req.onLoadingChanged(false)
      if (!req.isCancelled()) {
        val timeoutMsg =
          lastErrorMessage
            ?: formatUnityError(
              stage = "Load",
              errorCode = "TIMEOUT",
              message = "Timed out loading $REWARDED_PLACEMENT_ID",
            )
        req.onErrorToast(timeoutMsg)
      }
    }
    pendingTimeoutRunnable = timeoutRunnable
    mainHandler.postDelayed(timeoutRunnable, USER_LOAD_TIMEOUT_MS)

    if (!UnityAds.isInitialized) {
      initializeAndPreload(activity)
    } else {
      preloadRewardedAd(forceNow = true)
    }
  }

  fun cancelPendingShow() {
    pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    pendingTimeoutRunnable = null
    pendingShowRequest = null
  }

  private fun fulfillPendingShowIfReady() {
    val req = pendingShowRequest ?: return
    pendingShowRequest = null
    pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    pendingTimeoutRunnable = null

    req.onLoadingChanged(false)
    if (req.isCancelled()) return

    val activity = req.activityRef.get()
    if (activity == null || activity.isFinishing || activity.isDestroyed) return

    if (isAdReady.compareAndSet(true, false)) {
      showLoadedAd(activity, req.onRewardEarned, req.onErrorToast)
    } else {
      preloadRewardedAd(forceNow = true)
      val errorMsg =
        lastErrorMessage
          ?: formatUnityError("Show", "NOT_READY", "Rewarded ad is not ready to show")
      req.onErrorToast(errorMsg)
    }
  }

  private fun notifyPendingFailure(errorMsg: String) {
    val req = pendingShowRequest ?: return
    pendingShowRequest = null
    pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    pendingTimeoutRunnable = null

    req.onLoadingChanged(false)
    if (!req.isCancelled()) {
      req.onErrorToast(errorMsg)
    }
  }

  private fun showLoadedAd(
    activity: Activity,
    onRewardEarned: () -> Unit,
    onErrorToast: (String) -> Unit,
  ) {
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
              val errorMsg = formatUnityError("Show", error?.name, message)
              lastErrorMessage = errorMsg
              mainHandler.post {
                preloadRewardedAd()
                onErrorToast(errorMsg)
              }
            }

            override fun onUnityAdsShowStart(placementId: String?) = Unit

            override fun onUnityAdsShowClick(placementId: String?) = Unit

            override fun onUnityAdsShowComplete(
              placementId: String?,
              state: UnityAds.UnityAdsShowCompletionState?,
            ) {
              isAdReady.set(false)
              mainHandler.post {
                preloadRewardedAd()
                if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                  onRewardEarned()
                }
              }
            }
          },
        )
      }
      .onFailure { throwable ->
        isAdReady.set(false)
        val errorMsg = formatUnityError("Show", throwable.javaClass.simpleName, throwable.message)
        lastErrorMessage = errorMsg
        mainHandler.post {
          preloadRewardedAd()
          onErrorToast(errorMsg)
        }
      }
  }
}
