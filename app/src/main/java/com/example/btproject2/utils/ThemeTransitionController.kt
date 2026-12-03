package com.example.btproject2.utils

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import com.example.btproject2.ui.views.LeafGustTransitionOverlayView

/**
 * Global single source of truth for KinTrace's zero-flicker "Gust of Heritage Leaves" Light <-> Dark transition.
 *
 * Uses hardware-native [PixelCopy] on Android 8+ (API 26+) to capture an exact 1-frame GPU snapshot of the
 * outgoing screen (including MaterialCardView shadows, custom Canvas views, and hardware bitmaps), commits
 * the global AppCompat night-mode change cleanly without Android's default crossfade blink, and automatically
 * mounts [LeafGustTransitionOverlayView] onto Frame 0 of the recreated Activity.
 */
object ThemeTransitionController {

    private const val TAG = "LeafGustTransition"

    private data class PendingGust(
        val snapshot: Bitmap?,
        val toLight: Boolean,
        val activityClassName: String,
        val createdAtMs: Long
    )

    private const val SNAPSHOT_EXPIRY_MS = 8000L
    private const val TRANSITION_DEBOUNCE_MS = 650L
    private const val PIXEL_COPY_TIMEOUT_MS = 450L

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var pendingGust: PendingGust? = null

    @Volatile
    private var lastTriggerMs: Long = 0L

    @Volatile
    private var lifecycleRegistered: Boolean = false

    /**
     * Installs one app-wide ActivityLifecycleCallbacks listener so every screen that toggles Light <-> Dark
     * automatically receives the 60fps Leaf Gust transition on Frame 0 upon recreation.
     */
    fun registerGlobalLifecycleHook(application: Application) {
        if (lifecycleRegistered) return
        lifecycleRegistered = true
        Log.d(TAG, "Registered global ActivityLifecycleCallbacks hook")
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                val pending = pendingGust ?: return
                Log.d(TAG, "onActivityCreated(${activity::class.java.simpleName}) pending=${pending.activityClassName}")
                if (pending.activityClassName == activity::class.java.name) {
                    disableSystemWindowTransition(activity)
                }
            }

            override fun onActivityStarted(activity: Activity) {
                if (pendingGust != null) {
                    Log.d(TAG, "onActivityStarted(${activity::class.java.simpleName}) consuming gust")
                }
                consumePendingGustIfAny(activity)
            }

            override fun onActivityResumed(activity: Activity) {
                if (pendingGust != null) {
                    Log.d(TAG, "onActivityResumed(${activity::class.java.simpleName}) consuming gust")
                }
                consumePendingGustIfAny(activity)
            }

            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /**
     * Returns true if a Gust of Heritage Leaves snapshot is currently staged or active.
     */
    fun hasPendingGust(): Boolean = pendingGust != null

    /**
     * Captures a 1-frame GPU screenshot of [activity], fires subtle tactile haptic feedback on [anchorView],
     * commits [targetMode] via [ThemePreferences], and prepares the 60fps Leaf Gust reveal.
     */
    fun switchThemeWithLeafGust(
        activity: Activity,
        anchorView: View?,
        targetMode: String,
        forceRecreateIfUnchanged: Boolean = false
    ) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTriggerMs < TRANSITION_DEBOUNCE_MS) return
        lastTriggerMs = now

        val currentlyDark = ThemePreferences.isDarkTheme(activity)
        val wantsLight = (targetMode == ThemePreferences.THEME_LIGHT)
        val wantsDark = (targetMode == ThemePreferences.THEME_DARK)
        val themeWillChange = (currentlyDark && wantsLight) || (!currentlyDark && wantsDark)

        // Subtle tactile haptic tap right when the user triggers the wind gust
        try {
            anchorView?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } catch (_: Throwable) {
        }

        // Discard any old unconsumed snapshot before staging a new one
        clearPendingSnapshot()

        if (!themeWillChange && !forceRecreateIfUnchanged) {
            ThemePreferences.setThemeMode(activity, targetMode)
            return
        }

        val commitSwitch: (Bitmap?) -> Unit = { capturedBitmap ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                pendingGust = PendingGust(
                    snapshot = capturedBitmap,
                    toLight = wantsLight,
                    activityClassName = activity::class.java.name,
                    createdAtMs = SystemClock.uptimeMillis()
                )
                Log.d(TAG, "Staged LeafGust (toLight=$wantsLight, hasSnapshot=${capturedBitmap != null})")
                ThemePreferences.setThemeMode(activity, targetMode)
                disableSystemWindowTransition(activity)
                if (!themeWillChange && forceRecreateIfUnchanged) {
                    activity.recreate()
                }
            } else {
                recycleQuietly(capturedBitmap)
            }
        }

        captureWindowSnapshotAsync(activity, commitSwitch)
    }

    /**
     * Consumes any staged snapshot matching [activity] and mounts the full-screen 60fps leaf gust overlay
     * onto the Activity's DecorView before its first visible frame draws.
     */
    fun consumePendingGustIfAny(activity: Activity) {
        val pending = pendingGust ?: return
        val ageMs = SystemClock.uptimeMillis() - pending.createdAtMs
        if (ageMs > SNAPSHOT_EXPIRY_MS) {
            clearPendingSnapshot()
            return
        }
        if (pending.activityClassName != activity::class.java.name) {
            return
        }
        // Ensure we mount on the Activity's root window container cleanly and bring above all cards/bottom nav
        val mountHost = (activity.window?.decorView as? ViewGroup) ?: return

        // Claim atomically so it runs exactly once
        pendingGust = null
        disableSystemWindowTransition(activity)

        // Remove any previous overlay if still attached
        for (i in mountHost.childCount - 1 downTo 0) {
            val child = mountHost.getChildAt(i)
            if (child is LeafGustTransitionOverlayView) {
                mountHost.removeViewAt(i)
            }
        }

        Log.d(TAG, "Mounting LeafGustTransitionOverlayView on ${activity::class.java.simpleName} (toLight=${pending.toLight}, hasSnapshot=${pending.snapshot != null})")

        var overlayRef: LeafGustTransitionOverlayView? = null
        val overlay = LeafGustTransitionOverlayView(
            context = activity,
            oldSnapshot = pending.snapshot,
            toLight = pending.toLight,
            onFinished = {
                Log.d(TAG, "LeafGust finished & removed on ${activity::class.java.simpleName}")
                overlayRef?.let { view ->
                    if (view.parent is ViewGroup) {
                        (view.parent as ViewGroup).removeView(view)
                    }
                }
            }
        )
        overlayRef = overlay

        mountHost.addView(
            overlay,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        overlay.bringToFront()
        overlay.startGust()
    }

    private fun disableSystemWindowTransition(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(0, 0)
        }
    }

    private fun captureWindowSnapshotAsync(activity: Activity, onReady: (Bitmap?) -> Unit) {
        val window = activity.window
        val decor = window?.decorView
        if (window == null || decor == null || decor.width <= 0 || decor.height <= 0) {
            onReady(null)
            return
        }

        // Cap width at 1080px so snapshot memory stays compact (< 4MB) and GPU copy takes < 12ms
        val rawW = decor.width
        val rawH = decor.height
        val scale = if (rawW > 1080) 1080f / rawW.toFloat() else 1f
        val targetW = (rawW * scale).toInt().coerceAtLeast(1)
        val targetH = (rawH * scale).toInt().coerceAtLeast(1)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val bitmap = try {
                Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) {
                onReady(null)
                return
            }

            var delivered = false
            val timeoutGuard = Runnable {
                if (!delivered) {
                    delivered = true
                    Log.w(TAG, "PixelCopy timed out; falling back to software draw")
                    recycleQuietly(bitmap)
                    onReady(captureSoftwareFallback(decor, targetW, targetH, scale))
                }
            }
            mainHandler.postDelayed(timeoutGuard, PIXEL_COPY_TIMEOUT_MS)

            try {
                PixelCopy.request(
                    window,
                    bitmap,
                    { copyResult ->
                        mainHandler.removeCallbacks(timeoutGuard)
                        if (!delivered) {
                            delivered = true
                            if (copyResult == PixelCopy.SUCCESS) {
                                onReady(bitmap)
                            } else {
                                Log.w(TAG, "PixelCopy returned status=$copyResult; falling back to software draw")
                                recycleQuietly(bitmap)
                                onReady(captureSoftwareFallback(decor, targetW, targetH, scale))
                            }
                        } else {
                            recycleQuietly(bitmap)
                        }
                    },
                    mainHandler
                )
            } catch (t: Throwable) {
                mainHandler.removeCallbacks(timeoutGuard)
                if (!delivered) {
                    delivered = true
                    recycleQuietly(bitmap)
                    Log.w(TAG, "PixelCopy request threw: ${t.message}")
                    onReady(captureSoftwareFallback(decor, targetW, targetH, scale))
                }
            }
        } else {
            onReady(captureSoftwareFallback(decor, targetW, targetH, scale))
        }
    }

    private fun captureSoftwareFallback(decor: View, targetW: Int, targetH: Int, scale: Float): Bitmap? {
        return try {
            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (scale != 1f) canvas.scale(scale, scale)
            decor.draw(canvas)
            bitmap
        } catch (_: Throwable) {
            null
        }
    }

    private fun clearPendingSnapshot() {
        val old = pendingGust
        pendingGust = null
        recycleQuietly(old?.snapshot)
    }

    private fun recycleQuietly(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            try {
                bitmap.recycle()
            } catch (_: Throwable) {
            }
        }
    }
}
