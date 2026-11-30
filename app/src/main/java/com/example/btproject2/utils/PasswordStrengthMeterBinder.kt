package com.example.btproject2.utils

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R

/**
 * Reusable dynamic UI binder for the Password Strength Meter & Criteria Indicators.
 * Automatically adapts cleanly across Light Parchment and Dark Forest on Register, Home,
 * Clan Profile, and Admin Change Password screens.
 */
class PasswordStrengthMeterBinder(
    private val container: View,
    private val etPassword: EditText,
    private val etConfirmPassword: EditText? = null,
    private val tvMatchPill: TextView? = null,
    private val onStateChanged: ((evaluation: PasswordEvaluation, isMatching: Boolean) -> Unit)? = null
) {
    private val tvScoreLabel: TextView? = container.findViewById(R.id.tvStrengthScoreLabel)
    private val seg1: View? = container.findViewById(R.id.viewMeterSeg1)
    private val seg2: View? = container.findViewById(R.id.viewMeterSeg2)
    private val seg3: View? = container.findViewById(R.id.viewMeterSeg3)
    private val seg4: View? = container.findViewById(R.id.viewMeterSeg4)

    private val badgeLen: View? = container.findViewById(R.id.layoutCriterionLength)
    private val iconLen: TextView? = container.findViewById(R.id.tvCritIconLength)
    private val textLen: TextView? = container.findViewById(R.id.tvCritTextLength)

    private val badgeUpper: View? = container.findViewById(R.id.layoutCriterionUpper)
    private val iconUpper: TextView? = container.findViewById(R.id.tvCritIconUpper)
    private val textUpper: TextView? = container.findViewById(R.id.tvCritTextUpper)

    private val badgeNum: View? = container.findViewById(R.id.layoutCriterionNumber)
    private val iconNum: TextView? = container.findViewById(R.id.tvCritIconNumber)
    private val textNum: TextView? = container.findViewById(R.id.tvCritTextNumber)

    private val badgeSym: View? = container.findViewById(R.id.layoutCriterionSymbol)
    private val iconSym: TextView? = container.findViewById(R.id.tvCritIconSymbol)
    private val textSym: TextView? = container.findViewById(R.id.tvCritTextSymbol)

    init {
        etPassword.doOnTextChanged { _, _, _, _ ->
            updateUi()
        }
        etConfirmPassword?.doOnTextChanged { _, _, _, _ ->
            updateUi()
        }
        updateUi()
    }

    fun updateUi() {
        val ctx = container.context
        val passText = etPassword.text?.toString().orEmpty()
        val confirmText = etConfirmPassword?.text?.toString().orEmpty()

        val evaluation = PasswordSecurityPolicy.evaluate(passText)
        val (displayLabel, activeColor) = when (evaluation.strengthLevel) {
            PasswordEvaluation.StrengthLevel.EMPTY ->
                "Not set" to ContextCompat.getColor(ctx, R.color.pillar_ink_3)
            PasswordEvaluation.StrengthLevel.VERY_WEAK,
            PasswordEvaluation.StrengthLevel.WEAK ->
                "Weak" to ContextCompat.getColor(ctx, R.color.folio_danger)
            PasswordEvaluation.StrengthLevel.FAIR ->
                "Fair" to ContextCompat.getColor(ctx, R.color.warning)
            PasswordEvaluation.StrengthLevel.STRONG ->
                "Good" to ContextCompat.getColor(ctx, R.color.pillar_accent)
            PasswordEvaluation.StrengthLevel.IMPENETRABLE ->
                "Strong" to ContextCompat.getColor(ctx, R.color.pillar_sage)
        }
        val inactiveColor = ContextCompat.getColor(ctx, R.color.pillar_border)

        // 1. Update Strength Label
        tvScoreLabel?.text = displayLabel
        tvScoreLabel?.setTextColor(activeColor)

        // 2. Update 4-Segment Progress Bar
        val segments = listOf(seg1, seg2, seg3, seg4)
        for (i in segments.indices) {
            val seg = segments[i] ?: continue
            val isActive = (i < evaluation.score)
            val colorToApply = if (isActive) activeColor else inactiveColor
            (seg.background?.mutate() as? GradientDrawable)?.setColor(colorToApply)
                ?: seg.setBackgroundColor(colorToApply)
        }

        // 3. Update Criteria Indicators
        updateBadge(badgeLen, iconLen, textLen, evaluation.hasMinLength)
        updateBadge(badgeUpper, iconUpper, textUpper, evaluation.hasUppercase)
        updateBadge(badgeNum, iconNum, textNum, evaluation.hasDigit)
        updateBadge(badgeSym, iconSym, textSym, evaluation.hasSpecialChar)

        // 4. Update Confirm Password Match Indicator
        val isMatching = if (confirmText.isNotEmpty()) {
            val matches = (passText == confirmText)
            tvMatchPill?.visibility = View.VISIBLE
            if (matches) {
                tvMatchPill?.setBackgroundResource(R.drawable.bg_pill_password_match)
                tvMatchPill?.text = "✓ Passwords match"
                tvMatchPill?.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_sage))
            } else {
                tvMatchPill?.setBackgroundResource(R.drawable.bg_pill_password_mismatch)
                tvMatchPill?.text = "✕ Passwords do not match yet"
                tvMatchPill?.setTextColor(ContextCompat.getColor(ctx, R.color.folio_danger))
            }
            matches
        } else {
            tvMatchPill?.visibility = View.GONE
            false
        }

        onStateChanged?.invoke(evaluation, isMatching)
    }

    private fun updateBadge(badge: View?, icon: TextView?, text: TextView?, isMet: Boolean) {
        if (badge == null || icon == null || text == null) return
        val ctx = badge.context
        if (isMet) {
            badge.setBackgroundResource(R.drawable.bg_criterion_badge_met)
            icon.setBackgroundResource(R.drawable.bg_criterion_icon_met)
            icon.text = "✓"
            icon.setTextColor(Color.WHITE)
            text.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_sage))
            text.setTypeface(null, Typeface.BOLD)
        } else {
            badge.setBackgroundResource(R.drawable.bg_criterion_badge_default)
            icon.setBackgroundResource(R.drawable.bg_criterion_icon_default)
            icon.text = ""
            icon.setTextColor(Color.TRANSPARENT)
            text.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink_3))
            text.setTypeface(null, Typeface.NORMAL)
        }
    }
}
