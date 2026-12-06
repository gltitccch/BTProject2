package com.example.btproject2.utils

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.ImageViewCompat
import com.example.btproject2.R
import java.lang.ref.WeakReference

/**
 * Single source of truth for KinTrace in-app Heritage Floating Toasters.
 * Renders warm elevated cards directly inside the Activity decor view with semantic
 * vector medallions, inline action pills (e.g., Undo / Open), and an auto-dismiss hairline.
 */
object KinTraceAlert {

    const val LENGTH_SHORT = 2600L
    const val LENGTH_LONG = 4200L

    enum class AlertArchetype {
        TELEMETRY,
        SYNC,
        RESTORE,
        CONFLICT,
        SEVER,
        WARNING,
        CANVAS,
        KEY,
        LOCK,
        GENERIC_SUCCESS,
        GENERIC_INFO
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentAlertView: WeakReference<View>? = null
    private var dismissRunnable: Runnable? = null

    /**
     * Universal 1:1 drop-in replacement for Toast.makeText(...).show()
     */
    @JvmStatic
    fun show(
        context: Context?,
        message: CharSequence?,
        durationMs: Long = LENGTH_SHORT,
        anchorWindow: android.view.Window? = null
    ) {
        if (context == null || message.isNullOrBlank()) return

        val cleanedMsg = stripLeadingDecorEmojis(message.toString())
        val archetype = inferArchetype(cleanedMsg)

        val title = when (archetype) {
            AlertArchetype.TELEMETRY -> "System Notice"
            AlertArchetype.SYNC -> "Live Auto-Sync"
            AlertArchetype.RESTORE -> "Restored Safely"
            AlertArchetype.CONFLICT -> "Conflict Resolution"
            AlertArchetype.SEVER -> "Record Removed"
            AlertArchetype.WARNING -> "Needs Attention"
            AlertArchetype.CANVAS -> "Tree View"
            AlertArchetype.KEY -> "Share Code Ready"
            AlertArchetype.LOCK -> "Privacy Protected"
            AlertArchetype.GENERIC_SUCCESS -> "Completed"
            AlertArchetype.GENERIC_INFO -> "KinTrace"
        }

        showAlert(
            context = context,
            title = title,
            message = cleanedMsg,
            archetype = archetype,
            badgeText = getBadgeForArchetype(archetype, cleanedMsg),
            actionText = null,
            onAction = null,
            durationMs = durationMs,
            anchorWindow = anchorWindow
        )
    }

    @JvmStatic
    fun telemetry(context: Context?, title: String, message: String, badge: String? = "LIVE") {
        showAlert(context, title, message, AlertArchetype.TELEMETRY, badgeText = badge)
    }

    @JvmStatic
    fun sync(context: Context?, title: String, message: String, badge: String? = null) {
        showAlert(context, title, message, AlertArchetype.SYNC, badgeText = badge)
    }

    @JvmStatic
    fun guard(
        context: Context?,
        title: String,
        message: String,
        actionText: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        showAlert(
            context = context,
            title = title,
            message = message,
            archetype = AlertArchetype.WARNING,
            badgeText = null,
            actionText = actionText,
            onAction = onAction,
            durationMs = LENGTH_LONG
        )
    }

    @JvmStatic
    fun restore(context: Context?, title: String, message: String, badge: String? = "RESTORED") {
        showAlert(context, title, message, AlertArchetype.RESTORE, badgeText = badge)
    }

    @JvmStatic
    fun conflict(context: Context?, title: String, message: String, badge: String? = "CANONICAL") {
        showAlert(context, title, message, AlertArchetype.CONFLICT, badgeText = badge)
    }

    @JvmStatic
    fun undoable(context: Context?, title: String, message: String, actionText: String = "Undo", onUndo: () -> Unit) {
        showAlert(
            context = context,
            title = title,
            message = message,
            archetype = AlertArchetype.SEVER,
            badgeText = null,
            actionText = actionText,
            onAction = onUndo,
            durationMs = LENGTH_LONG
        )
    }

    @JvmStatic
    fun warning(
        context: Context?,
        title: String,
        message: String,
        badge: String? = "RULE BLOCKED",
        anchorWindow: android.view.Window? = null
    ) {
        showAlert(context, title, message, AlertArchetype.WARNING, badgeText = badge, anchorWindow = anchorWindow)
    }

    @JvmStatic
    fun canvas(context: Context?, title: String, message: String, badge: String? = "CANVAS") {
        showAlert(context, title, message, AlertArchetype.CANVAS, badgeText = badge)
    }

    @JvmStatic
    fun clipboard(context: Context?, title: String, message: String, badge: String? = null) {
        showAlert(context, title, message, AlertArchetype.KEY, badgeText = badge)
    }

    @JvmStatic
    fun security(
        context: Context?,
        title: String,
        message: String,
        badge: String? = "SECURED",
        anchorWindow: android.view.Window? = null
    ) {
        showAlert(context, title, message, AlertArchetype.LOCK, badgeText = badge, anchorWindow = anchorWindow)
    }

    @JvmStatic
    fun mergeUpdate(
        context: Context?,
        title: String,
        message: String,
        isDanger: Boolean = false,
        actionText: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        showAlert(
            context = context,
            title = title,
            message = message,
            archetype = if (isDanger) AlertArchetype.WARNING else AlertArchetype.GENERIC_SUCCESS,
            badgeText = null,
            actionText = actionText,
            onAction = onAction,
            durationMs = 5500L
        )
    }

    private fun showAlert(
        context: Context?,
        title: String,
        message: String,
        archetype: AlertArchetype,
        badgeText: String? = null,
        actionText: String? = null,
        onAction: (() -> Unit)? = null,
        durationMs: Long = LENGTH_SHORT,
        anchorWindow: android.view.Window? = null
    ) {
        val activity = findActivity(context)
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            mainHandler.post {
                try {
                    Toast.makeText(context ?: return@post, "$title: $message", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            }
            return
        }

        mainHandler.post {
            try {
                val decorView = (anchorWindow?.decorView as? ViewGroup)
                    ?: activity.findViewById<ViewGroup>(android.R.id.content)
                    ?: return@post
                dismissCurrentAlert(immediate = true)

                val inflater = LayoutInflater.from(activity)
                val alertView = inflater.inflate(R.layout.view_kintrace_alert, decorView, false)
                alertView.clipToOutline = true

                val iconContainer = alertView.findViewById<View>(R.id.flAlertIconContainer)
                val ivIcon = alertView.findViewById<ImageView>(R.id.ivAlertIcon)
                val tvTitle = alertView.findViewById<TextView>(R.id.tvAlertTitle)
                val tvMsg = alertView.findViewById<TextView>(R.id.tvAlertMessage)
                val btnAction = alertView.findViewById<TextView>(R.id.btnAlertAction)
                val tvBadge = alertView.findViewById<TextView>(R.id.tvAlertBadge)
                val progressBar = alertView.findViewById<View?>(R.id.viewAlertProgressBar)

                tvTitle.text = stripLeadingDecorEmojis(title)
                tvMsg.text = stripLeadingDecorEmojis(message)

                val isDangerTone = archetype == AlertArchetype.SEVER || archetype == AlertArchetype.WARNING
                val iconTintColor = ContextCompat.getColor(
                    activity,
                    if (isDangerTone) R.color.alert_danger_tint else R.color.alert_icon_tint
                )
                val medallionTint = ContextCompat.getColor(
                    activity,
                    if (isDangerTone) R.color.alert_danger_bg else R.color.alert_icon_circle_bg
                )

                if (archetype == AlertArchetype.GENERIC_INFO) {
                    val crestSize = (32 * activity.resources.displayMetrics.density).toInt()
                    ivIcon.layoutParams = (ivIcon.layoutParams as FrameLayout.LayoutParams).apply {
                        width = crestSize
                        height = crestSize
                    }
                    ivIcon.setImageResource(R.drawable.ic_kintrace_brand_crest)
                    ImageViewCompat.setImageTintList(ivIcon, null)
                    iconContainer.backgroundTintList = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
                } else {
                    val iconRes = when (archetype) {
                        AlertArchetype.TELEMETRY -> R.drawable.ic_clan_sync
                        AlertArchetype.SYNC -> R.drawable.ic_clan_sync
                        AlertArchetype.RESTORE -> R.drawable.ic_clan_sync
                        AlertArchetype.CONFLICT -> R.drawable.ic_clan_shield
                        AlertArchetype.SEVER -> R.drawable.ic_clan_trash
                        AlertArchetype.WARNING -> R.drawable.ic_clan_shield
                        AlertArchetype.CANVAS -> R.drawable.ic_clan_tree
                        AlertArchetype.KEY -> R.drawable.ic_clan_key
                        AlertArchetype.LOCK -> R.drawable.ic_clan_shield
                        AlertArchetype.GENERIC_SUCCESS -> R.drawable.ic_clan_check
                        AlertArchetype.GENERIC_INFO -> R.drawable.ic_kintrace_brand_crest
                    }
                    ivIcon.setImageResource(iconRes)
                    ImageViewCompat.setImageTintList(ivIcon, ColorStateList.valueOf(iconTintColor))
                    iconContainer.backgroundTintList = ColorStateList.valueOf(medallionTint)
                }
                progressBar?.setBackgroundColor(iconTintColor)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    alertView.outlineSpotShadowColor = ContextCompat.getColor(activity, R.color.folio_shadow_spot)
                    alertView.outlineAmbientShadowColor = ContextCompat.getColor(activity, R.color.folio_shadow_ambient)
                }

                if (!badgeText.isNullOrBlank()) {
                    tvBadge.text = badgeText
                    tvBadge.visibility = View.VISIBLE
                } else {
                    tvBadge.visibility = View.GONE
                }

                if (!actionText.isNullOrBlank() && onAction != null) {
                    btnAction.text = actionText
                    btnAction.visibility = View.VISIBLE
                    if (isDangerTone) {
                        btnAction.backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(activity, R.color.alert_danger_tint)
                        )
                        btnAction.setTextColor(ContextCompat.getColor(activity, R.color.folio_accent_ink))
                    } else {
                        btnAction.backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(activity, R.color.alert_action_bg)
                        )
                        btnAction.setTextColor(ContextCompat.getColor(activity, R.color.alert_action_text))
                    }
                    btnAction.setOnClickListener {
                        dismissCurrentAlert(immediate = false)
                        onAction.invoke()
                    }
                } else {
                    btnAction.visibility = View.GONE
                }

                alertView.setOnClickListener {
                    dismissCurrentAlert(immediate = false)
                }

                val density = activity.resources.displayMetrics.density
                val navBottom = ViewCompat.getRootWindowInsets(decorView)
                    ?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
                val lp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    val marginH = (14 * density).toInt()
                    val marginB = navBottom + (24 * density).toInt()
                    setMargins(marginH, 0, marginH, marginB)
                }
                alertView.layoutParams = lp

                val animatorsAllowed = try {
                    ValueAnimator.areAnimatorsEnabled()
                } catch (_: Throwable) {
                    true
                }

                decorView.addView(alertView)
                currentAlertView = WeakReference(alertView)

                if (animatorsAllowed) {
                    alertView.translationY = 22f * density
                    alertView.alpha = 0f
                    alertView.scaleX = 0.96f
                    alertView.scaleY = 0.96f
                    alertView.animate()
                        .translationY(0f)
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(300)
                        .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                        .start()

                    progressBar?.let { bar ->
                        bar.pivotX = 0f
                        bar.scaleX = 1f
                        bar.animate()
                            .scaleX(0f)
                            .setDuration(durationMs)
                            .setInterpolator(LinearInterpolator())
                            .start()
                    }
                }

                val runnable = Runnable {
                    dismissCurrentAlert(immediate = false)
                }
                dismissRunnable = runnable
                mainHandler.postDelayed(runnable, durationMs)
            } catch (_: Exception) {
                // Safeguard against detached window states
            }
        }
    }

    private fun dismissCurrentAlert(immediate: Boolean) {
        val view = currentAlertView?.get() ?: return
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        currentAlertView = null

        val parent = view.parent as? ViewGroup ?: return
        val animatorsAllowed = try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }

        if (immediate || !animatorsAllowed) {
            parent.removeView(view)
        } else {
            view.animate()
                .translationY(110f)
                .alpha(0f)
                .setDuration(220)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    try {
                        parent.removeView(view)
                    } catch (_: Exception) {
                    }
                }
                .start()
        }
    }

    private fun findActivity(context: Context?): Activity? {
        var curr = context
        while (curr != null) {
            if (curr is Activity) return curr
            if (curr is ContextWrapper) {
                curr = curr.baseContext
            } else {
                break
            }
        }
        return null
    }

    private fun stripLeadingDecorEmojis(raw: String): String {
        return raw.trim()
            .replace(Regex("""^[\p{So}\p{Cn}\uFE0F\u200D\s]+"""), "")
            .ifBlank { raw.trim() }
    }

    private fun inferArchetype(msg: String): AlertArchetype {
        val lower = msg.lowercase()
        return when {
            lower.contains("auto-sync") || lower.contains("synced") ->
                AlertArchetype.SYNC
            lower.contains("deploy") || lower.contains("live across") || lower.contains("broadcast") ->
                AlertArchetype.TELEMETRY
            lower.contains("restor") || lower.contains("undone") ->
                AlertArchetype.RESTORE
            lower.contains("conflict") || lower.contains("escalat") || lower.contains("resolv") ->
                AlertArchetype.CONFLICT
            lower.contains("delet") || lower.contains("remov") || lower.contains("sever") ->
                AlertArchetype.SEVER
            lower.contains("block") || lower.contains("paradox") || lower.contains("prohibit") ||
                lower.contains("cannot") || lower.contains("fail") || lower.contains("error") ||
                lower.contains("invalid") || lower.contains("violat") || lower.contains("already combined") ->
                AlertArchetype.WARNING
            lower.contains("copi") || lower.contains("clip") || lower.contains("share code") || lower.contains("merge code") ->
                AlertArchetype.KEY
            lower.contains("priva") || lower.contains("protect") || lower.contains("restrict") || lower.contains("lock") ->
                AlertArchetype.LOCK
            lower.contains("focus") || lower.contains("founder") || lower.contains("root") ||
                lower.contains("pedigree") || lower.contains("tree") || lower.contains("canvas") ->
                AlertArchetype.CANVAS
            lower.contains("success") || lower.contains("saved") || lower.contains("exported") ||
                lower.contains("generated") || lower.contains("approved") || lower.contains("downloads") ||
                lower.contains("united") || lower.contains("connected") ->
                AlertArchetype.GENERIC_SUCCESS
            else ->
                AlertArchetype.GENERIC_INFO
        }
    }

    private fun getBadgeForArchetype(archetype: AlertArchetype, msg: String): String? {
        val lower = msg.lowercase()
        return when (archetype) {
            AlertArchetype.TELEMETRY -> if (lower.contains("live")) "LIVE" else "SYSTEM"
            AlertArchetype.SYNC -> null
            AlertArchetype.RESTORE -> "RESTORED"
            AlertArchetype.CONFLICT -> "RESOLVED"
            AlertArchetype.SEVER -> null
            AlertArchetype.WARNING -> if (lower.contains("paradox")) "PARADOX" else null
            AlertArchetype.CANVAS -> null
            AlertArchetype.KEY -> null
            AlertArchetype.LOCK -> "SECURED"
            AlertArchetype.GENERIC_SUCCESS -> null
            AlertArchetype.GENERIC_INFO -> null
        }
    }
}
