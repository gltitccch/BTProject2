package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.min

/**
 * Custom Canvas view implementing Animation 4 ("Archival Verification Seal Stamp") 1-to-1
 * with the approved KinTrace PSA prototype:
 * - Outer dashed heritage ring orbiting calmly (18s linear cycle)
 * - Self-drawing sage progress circle (650ms cubic decelerate)
 * - Self-drawing checkmark stroke (420ms starting at 480ms)
 */
class PsaVerificationSealView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        color = ContextCompat.getColor(context, R.color.forest_card_border)
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 5f * density), 0f)
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.psa_sage)
    }

    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ContextCompat.getColor(context, R.color.psa_sage)
    }

    private val arcRect = RectF()
    private val fullCheckPath = Path()
    private val partialCheckPath = Path()
    private val checkMeasure = PathMeasure()

    private var orbitDegrees = 0f
    private var ringProgress = 1f
    private var checkProgress = 1f

    private var orbitAnimator: ValueAnimator? = null
    private var ringAnimator: ValueAnimator? = null
    private var checkAnimator: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startOrbitLoop()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAnimators()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildCheckPath(w, h)
    }

    fun playSealAnimation() {
        ringAnimator?.cancel()
        checkAnimator?.cancel()
        ringProgress = 0f
        checkProgress = 0f
        invalidate()

        ringAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 80L
            duration = 650L
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener {
                ringProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        checkAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 480L
            duration = 420L
            interpolator = DecelerateInterpolator(2.0f)
            addUpdateListener {
                checkProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        startOrbitLoop()
    }

    fun showSealedImmediately() {
        ringAnimator?.cancel()
        checkAnimator?.cancel()
        ringProgress = 1f
        checkProgress = 1f
        invalidate()
        startOrbitLoop()
    }

    private fun startOrbitLoop() {
        if (orbitAnimator?.isRunning == true) return
        orbitAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 18_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                orbitDegrees = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun cancelAnimators() {
        orbitAnimator?.cancel()
        ringAnimator?.cancel()
        checkAnimator?.cancel()
    }

    private fun rebuildCheckPath(w: Int, h: Int) {
        val size = min(w, h).toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val scale = size / 80f
        fullCheckPath.reset()
        fullCheckPath.moveTo(cx + (27f - 40f) * scale, cy + (41f - 40f) * scale)
        fullCheckPath.lineTo(cx + (36f - 40f) * scale, cy + (50f - 40f) * scale)
        fullCheckPath.lineTo(cx + (54f - 40f) * scale, cy + (31f - 40f) * scale)
        checkMeasure.setPath(fullCheckPath, false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val scale = size / 80f

        // 1. Slow-orbiting outer dashed heritage ring
        canvas.save()
        canvas.rotate(orbitDegrees, cx, cy)
        canvas.drawCircle(cx, cy, 36f * scale, outerPaint)
        canvas.restore()

        // 2. Self-drawing inner sage verification ring
        val innerR = 30f * scale
        arcRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
        if (ringProgress > 0f) {
            canvas.drawArc(arcRect, -90f, 360f * ringProgress, false, ringPaint)
        }

        // 3. Self-drawing checkmark
        if (checkProgress > 0f) {
            partialCheckPath.reset()
            checkMeasure.getSegment(0f, checkMeasure.length * checkProgress, partialCheckPath, true)
            canvas.drawPath(partialCheckPath, checkPaint)
        }
    }
}
