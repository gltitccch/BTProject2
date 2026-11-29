package com.example.btproject2.ui.views

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom Canvas view faithfully reproducing the KinTrace Heritage Folio ring choreography:
 * 1. Empty-state dual interlocking rings with staggered left/right stroke draw (140ms offset),
 *    elastic center-lock dot pop, and continuous calm breathing motion.
 * 2. Heirloom union burst with elastic ring embrace and 12 radial warm sparkles.
 */
class ClanUnionCelebrationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private enum class Mode { EMPTY_EMBRACE, UNITE_BURST }

    private var mode: Mode = Mode.EMPTY_EMBRACE
    private var leftDrawProgress: Float = 1f
    private var rightDrawProgress: Float = 1f
    private var centerPopScale: Float = 1f
    private var centerDotAlpha: Float = 0.9f
    private var breathOffsetDp: Float = 0f

    private var uniteProgress: Float = 1f
    private var burstProgress: Float = 0f
    private var leftLabel: String = "Clan"
    private var rightLabel: String = "United"

    private val runningAnimators = mutableListOf<Animator>()
    private val density = resources.displayMetrics.density

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11.5f * resources.displayMetrics.scaledDensity
        isFakeBoldText = true
    }

    private val arcRect = RectF()
    private val easeOutCubic = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val springOvershoot = PathInterpolator(0.34f, 1.56f, 0.64f, 1f)
    private val sparkOut = PathInterpolator(0.16f, 1f, 0.3f, 1f)

    private fun accentColor(): Int = ContextCompat.getColor(context, R.color.folio_accent)
    private fun softFillColor(): Int = ContextCompat.getColor(context, R.color.folio_accent_soft)

    fun playEmptyEmbrace() {
        mode = Mode.EMPTY_EMBRACE
        cancelAllAnimators()

        if (!animatorsEnabled()) {
            leftDrawProgress = 1f
            rightDrawProgress = 1f
            centerPopScale = 1f
            centerDotAlpha = 0.9f
            breathOffsetDp = 0f
            invalidate()
            return
        }

        leftDrawProgress = 0f
        rightDrawProgress = 0f
        centerPopScale = 0f
        centerDotAlpha = 0f
        breathOffsetDp = 0f
        invalidate()

        val leftAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 850L
            interpolator = easeOutCubic
            addUpdateListener { anim ->
                leftDrawProgress = anim.animatedValue as Float
                invalidate()
            }
        }

        val rightAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 140L
            duration = 850L
            interpolator = easeOutCubic
            addUpdateListener { anim ->
                rightDrawProgress = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (isAttachedToWindow && mode == Mode.EMPTY_EMBRACE) {
                        startGentleBreath()
                    }
                }
            })
        }

        val dotPop = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 540L
            duration = 620L
            interpolator = springOvershoot
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                centerPopScale = v.coerceAtLeast(0f)
                centerDotAlpha = (v * 0.9f).coerceIn(0f, 0.92f)
                invalidate()
            }
        }

        runningAnimators.addAll(listOf(leftAnim, rightAnim, dotPop))
        leftAnim.start()
        rightAnim.start()
        dotPop.start()
    }

    private fun startGentleBreath() {
        if (!animatorsEnabled() || !isAttachedToWindow) return
        val breathAnim = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 4000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val phase = anim.animatedValue as Float
                // Smooth 0 -> +2.2dp -> 0 breathing pull inward matching prototype breathL/breathR
                breathOffsetDp = ((1f - cos(phase)) * 0.5f) * 2.2f
                invalidate()
            }
        }
        runningAnimators.add(breathAnim)
        breathAnim.start()
    }

    fun playUniteBurst(left: String, right: String) {
        mode = Mode.UNITE_BURST
        leftLabel = left.trim().take(10).ifEmpty { "Clan" }
        rightLabel = right.trim().take(10).ifEmpty { "United" }
        cancelAllAnimators()

        if (!animatorsEnabled()) {
            uniteProgress = 1f
            burstProgress = 1f
            invalidate()
            return
        }

        uniteProgress = 0f
        burstProgress = 0f
        invalidate()

        val ringAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650L
            interpolator = springOvershoot
            addUpdateListener { anim ->
                uniteProgress = anim.animatedValue as Float
                invalidate()
            }
        }
        val sparkAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 340L
            duration = 800L
            interpolator = sparkOut
            addUpdateListener { anim ->
                burstProgress = anim.animatedValue as Float
                invalidate()
            }
        }
        runningAnimators.addAll(listOf(ringAnim, sparkAnim))
        ringAnim.start()
        sparkAnim.start()
    }

    private fun cancelAllAnimators() {
        runningAnimators.forEach { it.cancel() }
        runningAnimators.clear()
    }

    private fun animatorsEnabled(): Boolean {
        return try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAllAnimators()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val accent = accentColor()
        val soft = softFillColor()

        if (mode == Mode.EMPTY_EMBRACE) {
            // Exact prototype SVG ratio: r=28 on 140x84 viewBox, centers at 54 & 86 (offset = 16dp)
            val r = minOf(h * 0.34f, 28f * density)
            val baseOffset = r * 0.571f
            val breathPx = breathOffsetDp * density
            val leftCx = cx - baseOffset + breathPx
            val rightCx = cx + baseOffset - breathPx

            // Soft fill fades in smoothly only as each ring nears completion (prevents awkward frame-0 blob)
            val leftFillFactor = ((leftDrawProgress - 0.25f) / 0.75f).coerceIn(0f, 1f)
            val rightFillFactor = ((rightDrawProgress - 0.25f) / 0.75f).coerceIn(0f, 1f)

            if (leftFillFactor > 0f) {
                fillPaint.color = soft
                fillPaint.alpha = (140 * leftFillFactor * leftFillFactor).toInt()
                canvas.drawCircle(leftCx, cy, r, fillPaint)
            }
            if (rightFillFactor > 0f) {
                fillPaint.color = soft
                fillPaint.alpha = (115 * rightFillFactor * rightFillFactor).toInt()
                canvas.drawCircle(rightCx, cy, r, fillPaint)
            }

            // Left Ring stroke draw
            strokePaint.color = accent
            strokePaint.alpha = 255
            strokePaint.strokeWidth = 3f * density
            val sweepL = 360f * leftDrawProgress.coerceIn(0f, 1f)
            if (sweepL > 0.5f) {
                arcRect.set(leftCx - r, cy - r, leftCx + r, cy + r)
                canvas.drawArc(arcRect, -90f, sweepL, false, strokePaint)
            }

            // Right Ring staggered stroke draw
            val sweepR = 360f * rightDrawProgress.coerceIn(0f, 1f)
            if (sweepR > 0.5f) {
                arcRect.set(rightCx - r, cy - r, rightCx + r, cy + r)
                canvas.drawArc(arcRect, -90f, sweepR, false, strokePaint)
            }

            // Center glowing lock dot with elastic spring pop
            if (centerDotAlpha > 0.01f && centerPopScale > 0.01f) {
                sparkPaint.color = accent
                sparkPaint.alpha = (centerDotAlpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawCircle(cx, cy, 4.5f * density * centerPopScale, sparkPaint)
            }
            return
        }

        // UNITE_BURST celebration matching prototype (.cel-ring + 12 .cel-petal)
        val r = minOf(h * 0.32f, 36f * density)
        val startOffset = 76f * density
        val endOffset = 18f * density
        val curOffset = startOffset + (endOffset - startOffset) * uniteProgress
        val ringScale = 0.70f + 0.30f * uniteProgress.coerceIn(0f, 1.12f)
        val curR = r * ringScale

        if (burstProgress in 0.01f..0.99f) {
            sparkPaint.color = accent
            sparkPaint.alpha = ((1f - burstProgress) * 240f).toInt().coerceIn(0, 240)
            val sparkCount = 12
            for (i in 0 until sparkCount) {
                val angle = (i.toDouble() / sparkCount) * 2.0 * PI
                val maxDist = (56f + (i % 2) * 18f) * density
                val d = maxDist * burstProgress
                val px = (cx + cos(angle) * d).toFloat()
                val py = (cy + sin(angle) * d).toFloat()
                val dotR = (3.4f - 2.4f * burstProgress).coerceAtLeast(0.8f) * density
                canvas.drawCircle(px, py, dotR, sparkPaint)
            }
        }

        val clampedAlpha = uniteProgress.coerceIn(0f, 1f)
        val ringAlpha = (clampedAlpha * 255).toInt()
        fillPaint.color = soft
        fillPaint.alpha = (185 * clampedAlpha).toInt()
        strokePaint.color = accent
        strokePaint.strokeWidth = 3.5f * density
        strokePaint.alpha = ringAlpha

        canvas.drawCircle(cx - curOffset, cy, curR, fillPaint)
        canvas.drawCircle(cx - curOffset, cy, curR, strokePaint)

        canvas.drawCircle(cx + curOffset, cy, curR, fillPaint)
        canvas.drawCircle(cx + curOffset, cy, curR, strokePaint)

        textPaint.color = accent
        textPaint.alpha = ringAlpha
        val baselineShift = -(textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(leftLabel, cx - curOffset, cy + baselineShift, textPaint)
        canvas.drawText(rightLabel, cx + curOffset, cy + baselineShift, textPaint)
    }
}
