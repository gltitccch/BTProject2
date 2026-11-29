package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Heirloom double-ring brass Vault Emblem matching Style C's delicate line-art weight
 * (Direction 1). Rotates smoothly 90° clockwise per digit entered, recoils on weak/wrong PINs,
 * and blooms into an emerald sealed shackle lock with rising gold motes on completion.
 */
class VaultLockDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var colorBg = 0
    private var colorSurface = 0
    private var colorBorder = 0
    private var colorAccent = 0
    private var colorSage = 0
    private var colorDanger = 0

    private var filledCount = 0
    private var isError = false
    private var isSealed = false

    private var rotorAngleDeg = 0f
    private var rippleProgress = 0f
    private var sealArcProgress = 0f
    private var shackleLiftFraction = 1f // 1f = lifted open, 0f = clicked shut
    private var recoilOffsetX = 0f
    private var sealMotePhase = 0f

    private var rotorAnimator: ValueAnimator? = null
    private var rippleAnimator: ValueAnimator? = null
    private var sealAnimator: ValueAnimator? = null
    private var recoilAnimator: ValueAnimator? = null

    private val dashedOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rotorRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tumblerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tumblerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val centerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lockStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sealArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val arcRect = RectF()
    private val lockBodyRect = RectF()
    private val shacklePath = Path()
    private val checkPath = Path()

    init {
        refreshThemeColors()
    }

    fun refreshThemeColors() {
        colorBg = ContextCompat.getColor(context, R.color.pillar_bg)
        colorSurface = ContextCompat.getColor(context, R.color.pillar_surface)
        colorBorder = ContextCompat.getColor(context, R.color.pillar_border)
        colorAccent = ContextCompat.getColor(context, R.color.pillar_accent)
        colorSage = ContextCompat.getColor(context, R.color.pillar_sage)
        colorDanger = ContextCompat.getColor(context, R.color.folio_danger)
        invalidate()
    }

    /**
     * Updates the 4 perimeter lock tumblers and rotates the inner dial 90° per step.
     */
    fun setFilledCount(count: Int, animateTurn: Boolean = true) {
        val clamped = count.coerceIn(0, 4)
        val delta = clamped - filledCount
        filledCount = clamped
        isError = false
        if (clamped < 4 && isSealed) {
            isSealed = false
            sealArcProgress = 0f
            shackleLiftFraction = 1f
        }

        val targetAngle = rotorAngleDeg + (delta * 90f)
        rotorAnimator?.cancel()
        if (animateTurn && delta != 0) {
            rotorAnimator = ValueAnimator.ofFloat(rotorAngleDeg, targetAngle).apply {
                duration = 380L
                interpolator = OvershootInterpolator(1.25f)
                addUpdateListener {
                    rotorAngleDeg = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
            triggerRipple()
        } else {
            rotorAngleDeg = targetAngle
            invalidate()
        }
    }

    /**
     * Plays a brief crimson mechanical recoil when a weak or incorrect PIN is entered.
     */
    fun playJamRecoil() {
        isError = true
        isSealed = false
        val d = resources.displayMetrics.density
        recoilAnimator?.cancel()
        recoilAnimator = ValueAnimator.ofFloat(0f, -8f * d, 8f * d, -5f * d, 4f * d, 0f).apply {
            duration = 380L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                recoilOffsetX = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        val kickFrom = rotorAngleDeg
        rotorAnimator?.cancel()
        rotorAnimator = ValueAnimator.ofFloat(kickFrom, kickFrom - 26f, kickFrom).apply {
            duration = 360L
            addUpdateListener {
                rotorAngleDeg = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        triggerRipple()
    }

    /**
     * Drops the shackle shut, sweeps a full sage protection ring, draws the check mark,
     * and rises subtle heritage motes.
     */
    fun playSealBloom() {
        isError = false
        isSealed = true
        filledCount = 4
        sealAnimator?.cancel()
        sealAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 760L
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener {
                val p = it.animatedValue as Float
                sealArcProgress = p
                shackleLiftFraction = (1f - (p * 1.6f)).coerceIn(0f, 1f)
                sealMotePhase = p
                invalidate()
            }
            start()
        }
        triggerRipple()
    }

    fun resetToIdle() {
        filledCount = 0
        isError = false
        isSealed = false
        sealArcProgress = 0f
        shackleLiftFraction = 1f
        recoilOffsetX = 0f
        invalidate()
    }

    private fun triggerRipple() {
        rippleAnimator?.cancel()
        rippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 460L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                rippleProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val cx = width * 0.5f + recoilOffsetX
        val cy = height * 0.5f
        val maxR = (min(width, height) * 0.5f) - (6f * d)
        if (maxR <= 0f) return

        val activeColor = when {
            isError -> colorDanger
            isSealed -> colorSage
            else -> colorAccent
        }

        // Subtle expanding ripple on digit tap or seal
        if (rippleProgress in 0.01f..0.99f) {
            val rR = maxR * (0.72f + (0.34f * rippleProgress))
            ripplePaint.color = activeColor
            ripplePaint.alpha = ((1f - rippleProgress) * 140).toInt().coerceIn(0, 255)
            ripplePaint.strokeWidth = 1.6f * d
            canvas.drawCircle(cx, cy, rR, ripplePaint)
        }

        // 1. Delicate outer dashed heirloom ring
        dashedOuterPaint.color = colorBorder
        dashedOuterPaint.strokeWidth = 1.2f * d
        dashedOuterPaint.pathEffect = DashPathEffect(floatArrayOf(3f * d, 4f * d), 0f)
        canvas.drawCircle(cx, cy, maxR, dashedOuterPaint)

        // 2. Rotating rotor circle + 4 perimeter lock tumblers
        val rotorR = maxR * 0.86f
        rotorRingPaint.color = activeColor
        rotorRingPaint.alpha = 84
        rotorRingPaint.strokeWidth = 1.3f * d
        canvas.drawCircle(cx, cy, rotorR, rotorRingPaint)

        for (i in 0 until 4) {
            val angleRad = Math.toRadians((rotorAngleDeg - 90f + i * 90f).toDouble())
            val tx = cx + (rotorR * cos(angleRad)).toFloat()
            val ty = cy + (rotorR * sin(angleRad)).toFloat()
            val lit = isSealed || i < filledCount
            val dotR = if (lit) 3.4f * d else 2.2f * d
            tumblerFillPaint.color = if (lit) activeColor else colorBg
            tumblerStrokePaint.color = activeColor
            tumblerStrokePaint.strokeWidth = 1.4f * d
            canvas.drawCircle(tx, ty, dotR, tumblerFillPaint)
            canvas.drawCircle(tx, ty, dotR, tumblerStrokePaint)
        }

        // 3. Sweeping 360° sage arc on vault seal
        if (isSealed && sealArcProgress > 0f) {
            arcRect.set(cx - rotorR, cy - rotorR, cx + rotorR, cy + rotorR)
            sealArcPaint.color = colorSage
            sealArcPaint.strokeWidth = 2.4f * d
            canvas.drawArc(arcRect, -90f, 360f * sealArcProgress, false, sealArcPaint)
        }

        // 4. Center cream medallion disc
        val innerR = maxR * 0.61f
        centerFillPaint.color = colorSurface
        centerBorderPaint.color = if (isSealed || isError) activeColor else colorBorder
        centerBorderPaint.strokeWidth = 1.1f * d
        canvas.drawCircle(cx, cy, innerR, centerFillPaint)
        canvas.drawCircle(cx, cy, innerR, centerBorderPaint)

        // 5. Crisp stroke padlock inside medallion
        val liftY = shackleLiftFraction * 2.6f * d
        val shackleW = 6.2f * d
        val shackleTop = cy - 9.5f * d - liftY
        val bodyTop = cy - 2.2f * d
        val bodyW = 9.5f * d
        val bodyH = 12.2f * d

        lockStrokePaint.color = activeColor
        lockStrokePaint.strokeWidth = 1.8f * d

        shacklePath.reset()
        shacklePath.moveTo(cx - shackleW, bodyTop)
        shacklePath.lineTo(cx - shackleW, shackleTop + shackleW)
        shacklePath.arcTo(
            cx - shackleW,
            shackleTop,
            cx + shackleW,
            shackleTop + shackleW * 2f,
            180f,
            180f,
            false
        )
        shacklePath.lineTo(cx + shackleW, bodyTop)
        canvas.drawPath(shacklePath, lockStrokePaint)

        lockBodyRect.set(cx - bodyW, bodyTop, cx + bodyW, bodyTop + bodyH)
        canvas.drawRoundRect(lockBodyRect, 3.2f * d, 3.2f * d, lockStrokePaint)

        if (isSealed && sealArcProgress > 0.35f) {
            checkPath.reset()
            checkPath.moveTo(cx - 3.6f * d, bodyTop + bodyH * 0.54f)
            checkPath.lineTo(cx - 0.8f * d, bodyTop + bodyH * 0.76f)
            checkPath.lineTo(cx + 4.0f * d, bodyTop + bodyH * 0.32f)
            canvas.drawPath(checkPath, lockStrokePaint)
        } else {
            tumblerFillPaint.color = activeColor
            canvas.drawCircle(cx, bodyTop + bodyH * 0.50f, 1.5f * d, tumblerFillPaint)
        }

        // 6. Subtle rising motes on seal
        if (isSealed && sealMotePhase in 0.05f..0.98f) {
            val moteAlpha = ((1f - sealMotePhase) * 210).toInt().coerceIn(0, 255)
            motePaint.alpha = moteAlpha
            motePaint.color = colorAccent
            canvas.drawCircle(cx - maxR * 0.65f, cy - (sealMotePhase * 22f * d), 2.3f * d, motePaint)
            motePaint.color = colorSage
            canvas.drawCircle(cx + maxR * 0.68f, cy - 6f * d - (sealMotePhase * 24f * d), 2.1f * d, motePaint)
        }
    }

    override fun onDetachedFromWindow() {
        rotorAnimator?.cancel()
        rippleAnimator?.cancel()
        sealAnimator?.cancel()
        recoilAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
