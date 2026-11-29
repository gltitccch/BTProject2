package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R

/**
 * Header 01 interactive 3-node botanical branch stepper ("Identity", "Family Links", "Timeline & Save").
 * Grows smoothly between step nodes, allows tapping any step directly, and pulses a calm
 * crimson radar ring on any step that currently holds a live blocking validation conflict.
 * Uses semantic Light Linen (zero green) / Dark Heritage color tokens.
 */
class GrowingBranchStepperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onStepSelected: ((Int) -> Unit)? = null

    private var currentStep: Int = 0
    private var animatedProgress: Float = 0f // 0f, 0.5f, 1.0f
    private var startProgress: Float = 0f
    private var targetProgress: Float = 0f
    private var activeNodeScale: Float = 1f
    private var errorSteps: Set<Int> = emptySet()
    private var radarProgress: Float = 0f
    private var animator: ValueAnimator? = null
    private var radarAnimator: ValueAnimator? = null

    private val labels = listOf("Identity", "Family Links", "Timeline & Save")
    private val density = resources.displayMetrics.density

    private val dashedTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
    }
    private val solidStemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val nodeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nodeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val radarRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setStep(stepIndex: Int, animate: Boolean = true) {
        val clamped = stepIndex.coerceIn(0, 2)
        currentStep = clamped
        val nextTarget = clamped * 0.5f

        animator?.cancel()
        if (!animate) {
            animatedProgress = nextTarget
            startProgress = nextTarget
            targetProgress = nextTarget
            activeNodeScale = 1f
            invalidate()
            return
        }

        startProgress = animatedProgress
        targetProgress = nextTarget
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { va ->
                val f = va.animatedFraction
                animatedProgress = startProgress + (targetProgress - startProgress) * f
                activeNodeScale = 1f + 0.22f * kotlin.math.sin(f * Math.PI).toFloat()
                invalidate()
            }
            start()
        }
    }

    /**
     * Highlights steps containing live blocking validation conflicts with a crimson node and radar pulse.
     */
    fun setErrorSteps(steps: Set<Int>) {
        if (steps == errorSteps) return
        errorSteps = steps
        if (steps.isEmpty()) {
            radarAnimator?.cancel()
            radarAnimator = null
            radarProgress = 0f
            invalidate()
        } else {
            ensureRadarRunning()
            invalidate()
        }
    }

    private fun ensureRadarRunning() {
        if (radarAnimator?.isRunning == true || errorSteps.isEmpty()) return
        radarAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator(1.3f)
            addUpdateListener { va ->
                radarProgress = va.animatedFraction
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (errorSteps.isNotEmpty()) ensureRadarRunning()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = (44f * density).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        if (w <= 0f) return

        val accent = ContextCompat.getColor(context, R.color.gold_accent)
        val danger = ContextCompat.getColor(context, R.color.danger)
        val dangerBg = ContextCompat.getColor(context, R.color.audit_critical_bg)
        val haloColor = ContextCompat.getColor(context, R.color.beacon_chip_bg)
        val trackIdle = ContextCompat.getColor(context, R.color.forest_card_border)
        val surfaceFill = ContextCompat.getColor(context, R.color.forest_card)
        val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.text_secondary)

        val padX = 18f * density
        val x0 = padX
        val x1 = w / 2f
        val x2 = w - padX
        val xs = floatArrayOf(x0, x1, x2)
        val trackY = 13f * density

        dashedTrackPaint.color = trackIdle
        dashedTrackPaint.strokeWidth = 2f * density
        canvas.drawLine(x0, trackY, x2, trackY, dashedTrackPaint)

        val filledEndX = x0 + (x2 - x0) * animatedProgress.coerceIn(0f, 1f)
        if (filledEndX > x0) {
            solidStemPaint.color = if (currentStep in errorSteps) danger else accent
            solidStemPaint.strokeWidth = 2.4f * density
            canvas.drawLine(x0, trackY, filledEndX, trackY, solidStemPaint)
        }

        val labelY = 36f * density
        labelPaint.textSize = 11f * resources.displayMetrics.scaledDensity

        for (i in 0..2) {
            val cx = xs[i]
            val hasError = i in errorSteps
            val isCompleted = i < currentStep
            val isActive = i == currentStep

            if (hasError) {
                val ringAlpha = ((1f - radarProgress) * 185f).toInt().coerceIn(0, 255)
                radarRingPaint.color = Color.argb(
                    ringAlpha,
                    Color.red(danger),
                    Color.green(danger),
                    Color.blue(danger)
                )
                val radarRadius = (6.5f + 8.5f * radarProgress) * density
                canvas.drawCircle(cx, trackY, radarRadius, radarRingPaint)
            } else if (isActive) {
                haloPaint.color = haloColor
                canvas.drawCircle(cx, trackY, 10.5f * density * activeNodeScale, haloPaint)
            }

            val baseRadius = if (isActive) 6.5f * density * activeNodeScale else 4.8f * density
            when {
                hasError && (isActive || isCompleted) -> {
                    nodeFillPaint.color = danger
                    canvas.drawCircle(cx, trackY, baseRadius, nodeFillPaint)
                }
                hasError -> {
                    nodeFillPaint.color = dangerBg
                    canvas.drawCircle(cx, trackY, baseRadius, nodeFillPaint)
                    nodeStrokePaint.color = danger
                    nodeStrokePaint.strokeWidth = 2f * density
                    canvas.drawCircle(cx, trackY, baseRadius, nodeStrokePaint)
                }
                isCompleted || isActive -> {
                    nodeFillPaint.color = accent
                    canvas.drawCircle(cx, trackY, baseRadius, nodeFillPaint)
                }
                else -> {
                    nodeFillPaint.color = surfaceFill
                    canvas.drawCircle(cx, trackY, baseRadius, nodeFillPaint)
                    nodeStrokePaint.color = trackIdle
                    nodeStrokePaint.strokeWidth = 1.8f * density
                    canvas.drawCircle(cx, trackY, baseRadius, nodeStrokePaint)
                }
            }

            labelPaint.isFakeBoldText = isActive || hasError
            labelPaint.color = when {
                hasError -> danger
                isActive -> accent
                isCompleted -> textPrimary
                else -> textSecondary
            }
            labelPaint.textAlign = when (i) {
                0 -> Paint.Align.LEFT
                1 -> Paint.Align.CENTER
                else -> Paint.Align.RIGHT
            }
            val textX = when (i) {
                0 -> 4f * density
                1 -> x1
                else -> w - 4f * density
            }
            canvas.drawText(labels[i], textX, labelY, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val clicked = when {
                event.x < width * 0.34f -> 0
                event.x < width * 0.67f -> 1
                else -> 2
            }
            onStepSelected?.invoke(clicked)
            performClick()
            return true
        }
        return event.action == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        animator?.cancel()
        radarAnimator?.cancel()
        radarAnimator = null
        super.onDetachedFromWindow()
    }
}
