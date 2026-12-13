package com.example.btproject2.ui.views

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator.FieldValidationIssue
import com.example.btproject2.utils.LiveGuardMotionHelper

/**
 * Direction 01 + Motion 01 ("Botanical Branch Recoil & Bloom") inline field guard card.
 *
 * Lives directly beneath a form field or link row, stays completely invisible when untouched or clean,
 * reveals smoothly on the 1st mistake, updates in place with a double-nudge on a 2nd mistake, and
 * blooms to warm gold before rolling away once the input becomes feasible.
 */
class LiveFieldGuardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private enum class GuardState {
        IDLE,
        ERROR,
        VERIFIED
    }

    private val cardRoot: View
    private val viewStem: View
    private val tvOrb: TextView
    private val tvTitle: TextView
    private val tvBadge: TextView
    private val tvMessage: TextView
    private val tvCutoffHint: TextView
    private val btnFix: TextView

    private var state: GuardState = GuardState.IDLE
    private var lastSignature: String = ""
    private var attemptCount: Int = 0
    private var lastTargetView: View? = null
    private var collapseRunnable: Runnable? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.view_live_field_guard, this, true)
        cardRoot = findViewById(R.id.cardLiveGuardRoot)
        viewStem = findViewById(R.id.viewGuardStem)
        tvOrb = findViewById(R.id.tvGuardOrb)
        tvTitle = findViewById(R.id.tvGuardTitle)
        tvBadge = findViewById(R.id.tvGuardBadge)
        tvMessage = findViewById(R.id.tvGuardMessage)
        tvCutoffHint = findViewById(R.id.tvGuardCutoffHint)
        btnFix = findViewById(R.id.btnGuardFix)
        visibility = View.GONE
    }

    fun showIssue(
        issue: FieldValidationIssue,
        targetFieldView: View? = null,
        forcePulse: Boolean = false,
        onFixClick: (() -> Unit)? = null
    ) {
        cancelPendingCollapse()

        val isSoftHint = issue.severity == com.example.btproject2.engine.MemberFormLiveValidator.GuardSeverity.SOFT_HINT

        if (lastTargetView != null && lastTargetView !== targetFieldView) {
            LiveGuardMotionHelper.restoreFieldBackground(lastTargetView)
        }
        lastTargetView = targetFieldView
        if (isSoftHint) {
            LiveGuardMotionHelper.restoreFieldBackground(targetFieldView)
        } else {
            LiveGuardMotionHelper.applyFieldHalo(targetFieldView, R.drawable.bg_input_error_halo)
        }

        val signature = "${issue.fieldKey}|${issue.title}|${issue.message}|${issue.cutoffHint.orEmpty()}"
        val wasError = state == GuardState.ERROR

        val isCrimsonNotice = !isSoftHint ||
            issue.title.contains("Legally Unacceptable", ignoreCase = true) ||
            issue.badge.contains("Pedigree Collapse", ignoreCase = true) ||
            issue.badge.contains("Legally Unacceptable", ignoreCase = true)

        cardRoot.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        if (!isCrimsonNotice) {
            val amberColor = ContextCompat.getColor(context, R.color.pillar_accent)
            viewStem.setBackgroundColor(amberColor)
            tvOrb.setBackgroundResource(R.drawable.bg_live_guard_orb_ok)
            tvOrb.text = "i"
            tvOrb.setTextColor(ContextCompat.getColor(context, R.color.btn_gold_text))
            tvTitle.setTextColor(amberColor)
            tvBadge.background = null
            tvBadge.setPadding(0, 0, 0, 0)
            tvBadge.setTextColor(amberColor)
        } else {
            val crimsonColor = ContextCompat.getColor(context, R.color.audit_critical_text)
            viewStem.setBackgroundColor(ContextCompat.getColor(context, R.color.danger))
            tvOrb.setBackgroundResource(R.drawable.bg_live_guard_orb_error)
            tvOrb.text = "!"
            tvOrb.setTextColor(ContextCompat.getColor(context, R.color.white))
            tvTitle.setTextColor(crimsonColor)
            if (isSoftHint) {
                val dp = context.resources.displayMetrics.density
                tvBadge.setBackgroundResource(R.drawable.bg_live_guard_badge_error)
                tvBadge.setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (3 * dp).toInt())
                tvBadge.setTextColor(crimsonColor)
            } else {
                tvBadge.background = null
                tvBadge.setPadding(0, 0, 0, 0)
                tvBadge.setTextColor(ContextCompat.getColor(context, R.color.danger))
            }
        }

        tvTitle.text = issue.title
        tvMessage.text = issue.message
        if (!issue.cutoffHint.isNullOrBlank()) {
            tvCutoffHint.visibility = View.VISIBLE
            tvCutoffHint.text = issue.cutoffHint
        } else {
            tvCutoffHint.visibility = View.GONE
            tvCutoffHint.text = ""
        }

        if (!issue.fixLabel.isNullOrBlank() && onFixClick != null) {
            btnFix.visibility = View.VISIBLE
            btnFix.text = issue.fixLabel
            btnFix.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (!isCrimsonNotice) R.color.pillar_accent else R.color.audit_critical_text
                )
            )
            btnFix.setOnClickListener { onFixClick.invoke() }
        } else {
            btnFix.visibility = View.GONE
            btnFix.setOnClickListener(null)
        }

        if (!wasError) {
            attemptCount = 1
            lastSignature = signature
            state = GuardState.ERROR
            tvBadge.text = issue.badge

            visibility = View.VISIBLE
            alpha = 0f
            translationY = -6f * resources.displayMetrics.density
            animate().cancel()
            animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()

            viewStem.pivotY = 0f
            viewStem.scaleY = 0f
            viewStem.animate().cancel()
            viewStem.animate()
                .scaleY(1f)
                .setDuration(280L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()

            if (!isSoftHint) {
                LiveGuardMotionHelper.playRecoil(targetFieldView)
            }
        } else if (lastSignature != signature || forcePulse) {
            if (lastSignature != signature) {
                attemptCount++
                lastSignature = signature
            }
            tvBadge.text = if (attemptCount > 1 && issue.badge == "Blocked") {
                "Try #$attemptCount Blocked"
            } else {
                issue.badge
            }
            visibility = View.VISIBLE
            alpha = 1f
            translationY = 0f
            if (!isSoftHint) {
                LiveGuardMotionHelper.playDoubleNudge(targetFieldView)
                LiveGuardMotionHelper.playDoubleNudge(cardRoot)
            }
        }
    }

    /**
     * Blooms from crimson to warm gold and rolls cleanly away when an invalid field becomes feasible.
     * If the field was never in an error state, stays quietly hidden with zero distraction.
     */
    fun showVerifiedAndCollapse(
        title: String = "Verified",
        message: String = "",
        targetFieldView: View? = null
    ) {
        if (state != GuardState.ERROR) {
            clearQuietly(targetFieldView)
            return
        }

        cancelPendingCollapse()
        state = GuardState.VERIFIED
        lastSignature = ""
        attemptCount = 0

        val effectiveTarget = targetFieldView ?: lastTargetView
        lastTargetView = effectiveTarget
        LiveGuardMotionHelper.applyFieldHalo(effectiveTarget, R.drawable.bg_input_ok_halo)

        cardRoot.setBackgroundResource(R.drawable.bg_live_guard_card_ok)
        viewStem.setBackgroundColor(ContextCompat.getColor(context, R.color.gold_accent))
        tvOrb.setBackgroundResource(R.drawable.bg_live_guard_orb_ok)
        tvOrb.text = "\u2713"
        tvOrb.setTextColor(ContextCompat.getColor(context, R.color.btn_gold_text))
        tvTitle.setTextColor(ContextCompat.getColor(context, R.color.beacon_chip_text))
        tvBadge.setBackgroundResource(R.drawable.bg_live_guard_badge_ok)
        tvBadge.setTextColor(ContextCompat.getColor(context, R.color.beacon_chip_text))

        tvTitle.text = title
        tvBadge.text = "Clear"
        tvMessage.text = message.ifBlank { "Checked live — ready to proceed." }
        tvCutoffHint.visibility = View.GONE
        tvCutoffHint.text = ""
        btnFix.visibility = View.GONE
        btnFix.setOnClickListener(null)

        val sx = ObjectAnimator.ofFloat(tvOrb, View.SCALE_X, 0.55f, 1.2f, 1f)
        val sy = ObjectAnimator.ofFloat(tvOrb, View.SCALE_Y, 0.55f, 1.2f, 1f)
        AnimatorSet().apply {
            playTogether(sx, sy)
            duration = 320L
            interpolator = OvershootInterpolator(1.6f)
            start()
        }

        val runnable = Runnable {
            if (state != GuardState.VERIFIED) return@Runnable
            LiveGuardMotionHelper.restoreFieldBackground(effectiveTarget)
            animate().cancel()
            animate()
                .alpha(0f)
                .translationY(-4f * resources.displayMetrics.density)
                .setDuration(220L)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (state == GuardState.VERIFIED) {
                            visibility = View.GONE
                            alpha = 1f
                            translationY = 0f
                            state = GuardState.IDLE
                            animate().setListener(null)
                        }
                    }
                })
                .start()
        }
        collapseRunnable = runnable
        postDelayed(runnable, 850L)
    }

    fun clearQuietly(targetFieldView: View? = null) {
        cancelPendingCollapse()
        LiveGuardMotionHelper.restoreFieldBackground(targetFieldView ?: lastTargetView)
        if (targetFieldView !== lastTargetView && targetFieldView != null) {
            LiveGuardMotionHelper.restoreFieldBackground(targetFieldView)
        }
        lastTargetView = null
        state = GuardState.IDLE
        lastSignature = ""
        attemptCount = 0
        animate().cancel()
        alpha = 1f
        translationY = 0f
        visibility = View.GONE
    }

    private fun cancelPendingCollapse() {
        collapseRunnable?.let { removeCallbacks(it) }
        collapseRunnable = null
    }

    override fun onDetachedFromWindow() {
        cancelPendingCollapse()
        animate().cancel()
        super.onDetachedFromWindow()
    }
}
