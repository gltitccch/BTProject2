package com.example.btproject2.ui.views

import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.sin

/**
 * Animated Style C botanical sprout emblem for the Welcome Hub and 850ms Planting Bloom overlay:
 * - Breathing double halo rings (solid inner + dashed outer)
 * - Rising soft heritage pollen motes
 * - Growing center stem + soil mound
 * - Spring-unfurling twin heritage leaves
 */
class WelcomeSproutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var accentColor = 0
    private var surfaceSoftColor = 0
    private var borderStrongColor = 0
    private var moteColor = 0

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dashedHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val medallionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val medallionStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val leafFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val leafStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val stemPath = Path()
    private val stemMeasure = PathMeasure()
    private val partialStemPath = Path()
    private val leftLeafPath = Path()
    private val rightLeafPath = Path()
    private val soilPath = Path()

    private var stemProgress = 1f
    private var leftLeafScale = 1f
    private var rightLeafScale = 1f
    private var breathPhase = 0f

    private var entranceSet: AnimatorSet? = null
    private var loopAnimator: ValueAnimator? = null
    private var hasPlayedEntrance = false

    init {
        refreshThemeColors()
    }

    fun refreshThemeColors() {
        accentColor = ContextCompat.getColor(context, R.color.pillar_accent)
        surfaceSoftColor = ContextCompat.getColor(context, R.color.pillar_surface_2)
        borderStrongColor = ContextCompat.getColor(context, R.color.pillar_border)
        moteColor = ContextCompat.getColor(context, R.color.pillar_mote)

        medallionFillPaint.color = surfaceSoftColor
        medallionStrokePaint.color = accentColor
        stemPaint.color = accentColor
        leafStrokePaint.color = accentColor
        motePaint.color = accentColor
        invalidate()
    }

    fun replayEntrance() {
        entranceSet?.cancel()
        stemProgress = 0f
        leftLeafScale = 0.01f
        rightLeafScale = 0.01f
        hasPlayedEntrance = true

        val stemAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                stemProgress = it.animatedValue as Float
                invalidate()
            }
        }
        val leftAnim = ValueAnimator.ofFloat(0.01f, 1f).apply {
            duration = 520L
            startDelay = 250L
            interpolator = OvershootInterpolator(1.9f)
            addUpdateListener {
                leftLeafScale = (it.animatedValue as Float).coerceAtLeast(0.01f)
                invalidate()
            }
        }
        val rightAnim = ValueAnimator.ofFloat(0.01f, 1f).apply {
            duration = 520L
            startDelay = 370L
            interpolator = OvershootInterpolator(1.9f)
            addUpdateListener {
                rightLeafScale = (it.animatedValue as Float).coerceAtLeast(0.01f)
                invalidate()
            }
        }

        entranceSet = AnimatorSet().apply {
            playTogether(stemAnim, leftAnim, rightAnim)
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshThemeColors()
        updateLoopPlayback()
        if (!hasPlayedEntrance) {
            replayEntrance()
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateLoopPlayback()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateLoopPlayback()
    }

    private fun updateLoopPlayback() {
        if (isAttachedToWindow && windowVisibility == VISIBLE && isShown) {
            if (loopAnimator == null) {
                loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 3400L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        breathPhase = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            loopAnimator?.cancel()
            loopAnimator = null
        }
    }

    private fun stopAnimations() {
        entranceSet?.cancel()
        entranceSet = null
        loopAnimator?.cancel()
        loopAnimator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val cx = w * 0.5f
        val cy = h * 0.5f
        val minDim = minOf(w, h)
        val medRadius = minDim * 0.36f

        val breathWave = 0.5f - 0.5f * kotlin.math.cos(breathPhase * 2.0 * Math.PI).toFloat()

        // Outer dashed halo ring
        val outerR = medRadius + (6f + breathWave * 5f) * density
        dashedHaloPaint.color = accentColor
        dashedHaloPaint.alpha = (85 - breathWave * 45).toInt().coerceIn(20, 120)
        dashedHaloPaint.strokeWidth = 1.2f * density
        dashedHaloPaint.pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), breathPhase * 16f * density)
        canvas.drawCircle(cx, cy, outerR, dashedHaloPaint)

        // Inner breathing halo ring
        val innerR = medRadius + (2.5f + breathWave * 4f) * density
        haloPaint.color = accentColor
        haloPaint.alpha = (120 - breathWave * 65).toInt().coerceIn(25, 140)
        haloPaint.strokeWidth = 1.4f * density
        canvas.drawCircle(cx, cy, innerR, haloPaint)

        // Medallion surface & border
        medallionFillPaint.color = surfaceSoftColor
        canvas.drawCircle(cx, cy, medRadius, medallionFillPaint)
        medallionStrokePaint.color = accentColor
        medallionStrokePaint.alpha = 115
        medallionStrokePaint.strokeWidth = 1.5f * density
        canvas.drawCircle(cx, cy, medRadius, medallionStrokePaint)

        // Soil arc + growing stem + spring leaves mapped inside medallion
        val unit = medRadius / 22f
        val ox = cx
        val oy = cy

        stemPaint.strokeWidth = 2.4f * density
        leafStrokePaint.strokeWidth = 2.0f * density

        soilPath.reset()
        soilPath.moveTo(ox - 9f * unit, oy + 11.5f * unit)
        soilPath.quadTo(ox, oy + 7.8f * unit, ox + 9f * unit, oy + 11.5f * unit)
        stemPaint.alpha = (stemProgress.coerceIn(0f, 1f) * 255f).toInt().coerceIn(40, 255)
        canvas.drawPath(soilPath, stemPaint)
        stemPaint.alpha = 255

        stemPath.reset()
        stemPath.moveTo(ox, oy + 9.8f * unit)
        stemPath.lineTo(ox, oy - 7.5f * unit)
        stemMeasure.setPath(stemPath, false)
        partialStemPath.reset()
        stemMeasure.getSegment(0f, stemMeasure.length * stemProgress.coerceIn(0f, 1f), partialStemPath, true)
        canvas.drawPath(partialStemPath, stemPaint)

        // Left leaf anchored at (ox, oy + 1.5 * unit)
        leftLeafPath.reset()
        leftLeafPath.moveTo(ox, oy + 1.5f * unit)
        leftLeafPath.cubicTo(
            ox - 7f * unit, oy + 1.5f * unit,
            ox - 11.5f * unit, oy - 3.2f * unit,
            ox - 11.5f * unit, oy - 9f * unit
        )
        leftLeafPath.cubicTo(
            ox - 5.2f * unit, oy - 9f * unit,
            ox, oy - 4.2f * unit,
            ox, oy + 1.5f * unit
        )
        leftLeafPath.close()

        canvas.save()
        canvas.scale(leftLeafScale, leftLeafScale, ox, oy + 1.5f * unit)
        leafFillPaint.color = accentColor
        leafFillPaint.alpha = 58
        canvas.drawPath(leftLeafPath, leafFillPaint)
        canvas.drawPath(leftLeafPath, leafStrokePaint)
        canvas.restore()

        // Right leaf anchored at (ox, oy - 2.4 * unit)
        rightLeafPath.reset()
        rightLeafPath.moveTo(ox, oy - 2.4f * unit)
        rightLeafPath.cubicTo(
            ox, oy - 9f * unit,
            ox + 5.2f * unit, oy - 13f * unit,
            ox + 11.8f * unit, oy - 13f * unit
        )
        rightLeafPath.cubicTo(
            ox + 11.8f * unit, oy - 6.8f * unit,
            ox + 6.8f * unit, oy - 2.4f * unit,
            ox, oy - 2.4f * unit
        )
        rightLeafPath.close()

        canvas.save()
        canvas.scale(rightLeafScale, rightLeafScale, ox, oy - 2.4f * unit)
        leafFillPaint.color = accentColor
        leafFillPaint.alpha = 88
        canvas.drawPath(rightLeafPath, leafFillPaint)
        canvas.drawPath(rightLeafPath, leafStrokePaint)
        canvas.restore()

        // 3 subtly drifting golden/copper pollen motes
        drawMote(canvas, cx - medRadius * 0.88f, cy + medRadius * 0.15f, (breathPhase + 0.08f) % 1f, 2.4f * density)
        drawMote(canvas, cx + medRadius * 0.90f, cy - medRadius * 0.05f, (breathPhase + 0.42f) % 1f, 2.0f * density)
        drawMote(canvas, cx + medRadius * 0.25f, cy + medRadius * 0.72f, (breathPhase + 0.72f) % 1f, 1.8f * density)
    }

    private fun drawMote(canvas: Canvas, baseX: Float, baseY: Float, phase: Float, r: Float) {
        val alpha = (sin(phase * Math.PI).toFloat().coerceIn(0f, 1f) * 200f).toInt()
        val dy = -phase * (18f * resources.displayMetrics.density)
        motePaint.color = accentColor
        motePaint.alpha = alpha
        canvas.drawCircle(baseX, baseY + dy, r, motePaint)
    }
}
