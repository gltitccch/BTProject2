package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.example.btproject2.R
import kotlin.math.min

/**
 * Custom animated double-ring brass/copper & sage archival seal matching KinTrace's
 * heirloom craft language. Rotates smoothly while exporting, then locks and draws a crisp
 * spring-animated checkmark stroke when the archive file is sealed.
 */
class ArchiveSealProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class SealState { COMPILING, SEALED }

    private var state: SealState = SealState.COMPILING
    private var spinDeg: Float = 0f
    private var checkProgress: Float = 0f

    private var spinAnimator: ValueAnimator? = null
    private var checkAnimator: ValueAnimator? = null

    private val pOuterDash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
    }
    private val pSweepArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f
    }
    private val pDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pCenterFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pCenterBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val pCheck = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 6.5f
    }

    private val arcRect = RectF()
    private val fullCheckPath = Path()
    private val drawnCheckPath = Path()
    private val pathMeasure = PathMeasure()

    fun startCompiling() {
        state = SealState.COMPILING
        checkProgress = 0f
        checkAnimator?.cancel()
        spinAnimator?.cancel()
        if (!areAnimatorsEnabled()) {
            invalidate()
            return
        }
        spinAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                spinDeg = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    fun markSealed() {
        state = SealState.SEALED
        spinAnimator?.cancel()
        checkAnimator?.cancel()
        if (!areAnimatorsEnabled()) {
            checkProgress = 1f
            invalidate()
            return
        }
        checkAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                checkProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        spinAnimator?.cancel()
        checkAnimator?.cancel()
    }

    private fun areAnimatorsEnabled(): Boolean {
        return try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = min(width, height) * 0.44f
        if (radius <= 0f) return

        val accentColor = context.getColor(R.color.pillar_accent)
        val sageColor = context.getColor(R.color.pillar_sage)
        val borderColor = context.getColor(R.color.pillar_border)
        val surface2 = context.getColor(R.color.pillar_surface_2)

        val ringColor = if (state == SealState.SEALED) sageColor else accentColor
        val dp = resources.displayMetrics.density

        pOuterDash.color = borderColor
        pOuterDash.strokeWidth = 1.4f * dp
        pOuterDash.pathEffect = DashPathEffect(floatArrayOf(4f * dp, 4f * dp), 0f)

        pSweepArc.color = ringColor
        pSweepArc.strokeWidth = 2.2f * dp

        canvas.save()
        canvas.rotate(spinDeg, cx, cy)
        canvas.drawCircle(cx, cy, radius, pOuterDash)

        val innerArcR = radius * 0.80f
        arcRect.set(cx - innerArcR, cy - innerArcR, cx + innerArcR, cy + innerArcR)
        if (state == SealState.SEALED) {
            canvas.drawCircle(cx, cy, innerArcR, pSweepArc)
        } else {
            canvas.drawArc(arcRect, -90f, 225f, false, pSweepArc)
        }

        // Orbiting brass/sage jewels
        pDot.color = accentColor
        canvas.drawCircle(cx, cy - radius, 3.2f * dp, pDot)
        pDot.color = sageColor
        canvas.drawCircle(cx + radius, cy, 2.6f * dp, pDot)
        pDot.color = ringColor
        canvas.drawCircle(cx, cy + radius, 2.6f * dp, pDot)
        canvas.restore()

        // Inner wax medallion
        val coreR = radius * 0.46f
        pCenterFill.color = surface2
        pCenterBorder.color = if (state == SealState.SEALED) sageColor else borderColor
        pCenterBorder.strokeWidth = 1.4f * dp
        canvas.drawCircle(cx, cy, coreR, pCenterFill)
        canvas.drawCircle(cx, cy, coreR, pCenterBorder)

        if (state == SealState.SEALED && checkProgress > 0f) {
            fullCheckPath.reset()
            fullCheckPath.moveTo(cx - coreR * 0.40f, cy + coreR * 0.04f)
            fullCheckPath.lineTo(cx - coreR * 0.08f, cy + coreR * 0.36f)
            fullCheckPath.lineTo(cx + coreR * 0.46f, cy - coreR * 0.30f)

            drawnCheckPath.reset()
            pathMeasure.setPath(fullCheckPath, false)
            pathMeasure.getSegment(0f, pathMeasure.length * checkProgress, drawnCheckPath, true)

            pCheck.color = sageColor
            pCheck.strokeWidth = 2.8f * dp
            canvas.drawPath(drawnCheckPath, pCheck)
        } else {
            // Subtle serif monogram 'K' while compiling
            val pK = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                textSize = coreR * 0.92f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = pK.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText("K", cx, baseline, pK)
        }
    }
}
