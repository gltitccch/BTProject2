package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R

/**
 * Animated Manage Vault family crest (`vaultLaurelSvg` in Style C prototype).
 * Sweeps a copper archive-completeness ring around a soft heirloom medallion and serif initial.
 */
class VaultCrestRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var initialLetter = "K"
    private var targetProgress = 0.84f
    private var animatedProgress = 0f

    private var accent = 0
    private var accentSoft = 0
    private var border = 0

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val innerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val monogramPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

    private val arcRect = RectF()
    private var sweepAnimator: ValueAnimator? = null

    init {
        refreshThemeColors()
    }

    fun setCrest(initial: String, completenessPercent: Int) {
        val clean = initial.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
        val ratio = (completenessPercent.coerceIn(0, 100) / 100f)
        val changed = (initialLetter != clean || targetProgress != ratio)
        initialLetter = clean
        targetProgress = ratio
        if (changed && isAttachedToWindow) {
            animateSweep()
        } else {
            invalidate()
        }
    }

    fun refreshThemeColors() {
        accent = ContextCompat.getColor(context, R.color.pillar_accent)
        accentSoft = ContextCompat.getColor(context, R.color.pillar_accent_soft)
        border = ContextCompat.getColor(context, R.color.pillar_border)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animateSweep()
    }

    override fun onDetachedFromWindow() {
        sweepAnimator?.cancel()
        sweepAnimator = null
        super.onDetachedFromWindow()
    }

    private fun animateSweep() {
        sweepAnimator?.cancel()
        sweepAnimator = ValueAnimator.ofFloat(0f, targetProgress).apply {
            duration = 950L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                animatedProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val scale = minOf(w, h) / 64f
        val cx = w * 0.5f
        val cy = h * 0.5f

        val outerR = 28f * scale
        val innerR = 21f * scale

        trackPaint.color = border
        trackPaint.strokeWidth = 2.5f * scale
        canvas.drawCircle(cx, cy, outerR, trackPaint)

        sweepPaint.color = accent
        sweepPaint.strokeWidth = 2.8f * scale
        arcRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        canvas.drawArc(arcRect, -90f, 360f * animatedProgress.coerceIn(0f, 1f), false, sweepPaint)

        innerFillPaint.color = accentSoft
        innerStrokePaint.color = Color.argb(115, Color.red(accent), Color.green(accent), Color.blue(accent))
        innerStrokePaint.strokeWidth = 1.2f * scale
        canvas.drawCircle(cx, cy, innerR, innerFillPaint)
        canvas.drawCircle(cx, cy, innerR, innerStrokePaint)

        monogramPaint.color = accent
        monogramPaint.textSize = 21f * scale
        val textY = cy - (monogramPaint.descent() + monogramPaint.ascent()) * 0.5f
        canvas.drawText(initialLetter, cx, textY, monogramPaint)
    }
}
