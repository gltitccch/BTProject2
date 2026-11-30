package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * Vertical Style C Flowing Lineage Spine running alongside Home's stream cards.
 * Station-to-station dwell animation:
 * - Glides smoothly along the vertical lineage thread from milestone dot to dot,
 * - Stops dead-center on each circular milestone dot while softly lighting/rippling that ring,
 * - Pauses calmly, then continues to the next milestone dot.
 */
class FlowingLineageSpineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var accent = 0
    private var sage = 0
    private var slate = 0
    private var border = 0
    private var surface = 0
    private var accentGlow = 0

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dropGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rippleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private var cycleProgress = 0f
    private var cachedH = -1
    private var nodeFractions = floatArrayOf(0.06f, 0.37f, 0.56f, 0.78f)
    private var stationAnimator: ValueAnimator? = null

    init {
        refreshThemeColors()
    }

    fun refreshThemeColors() {
        accent = ContextCompat.getColor(context, R.color.pillar_accent)
        sage = ContextCompat.getColor(context, R.color.pillar_sage)
        slate = ContextCompat.getColor(context, R.color.pillar_slate)
        border = ContextCompat.getColor(context, R.color.pillar_border)
        surface = ContextCompat.getColor(context, R.color.pillar_surface)
        accentGlow = ContextCompat.getColor(context, R.color.pillar_accent_glow)
        cachedH = -1
        invalidate()
    }

    /**
     * Dynamically aligns the circular spine nodes to the vertical offsets of the visible stream cards (4 or 5).
     */
    fun setNodePositionsFraction(fractions: FloatArray) {
        if (fractions.isNotEmpty()) {
            val changed = fractions.size != nodeFractions.size
            nodeFractions = fractions
            if (changed) {
                stopAnimator()
                updateAnimationPlayback()
            } else {
                invalidate()
            }
        }
    }

    private fun colorForNodeIndex(index: Int, totalNodes: Int): Int {
        return when {
            totalNodes >= 6 -> when (index) {
                0, 1 -> accent
                2 -> accent
                3 -> slate
                4 -> sage
                else -> accent
            }
            totalNodes == 5 -> when (index) {
                0, 1 -> accent
                2 -> slate
                3 -> sage
                else -> accent
            }
            else -> when (index) {
                0 -> accent
                1 -> slate
                2 -> sage
                else -> accent
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimationPlayback()
    }

    override fun onDetachedFromWindow() {
        stopAnimator()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateAnimationPlayback()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateAnimationPlayback()
    }

    private fun updateAnimationPlayback() {
        if (isAttachedToWindow && windowVisibility == VISIBLE && isShown) {
            if (stationAnimator == null) {
                val count = nodeFractions.size.coerceAtLeast(1)
                stationAnimator = ValueAnimator.ofFloat(0f, count.toFloat()).apply {
                    duration = (count * 1450L).coerceAtLeast(3600L)
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        cycleProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            stopAnimator()
        }
    }

    private fun stopAnimator() {
        stationAnimator?.cancel()
        stationAnimator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0 || nodeFractions.isEmpty()) return

        val density = resources.displayMetrics.density
        val cx = w * 0.5f
        val radius = 4.9f * density
        val firstFrac = nodeFractions.first()
        val topY = (h * firstFrac).coerceIn(14f * density, (h * 0.45f).coerceAtLeast(14f * density))
        val bottomY = (h - 14f * density).coerceAtLeast(topY + 24f)

        val nodeYs = FloatArray(nodeFractions.size) { i ->
            (h * nodeFractions[i]).coerceIn(topY + radius, bottomY - radius)
        }

        if (cachedH != h) {
            cachedH = h
            linePaint.shader = LinearGradient(
                cx, topY, cx, bottomY,
                intArrayOf(accent, sage, border),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        // Vertical lineage thread
        linePaint.strokeWidth = 2f * density
        canvas.drawLine(cx, topY, cx, bottomY, linePaint)

        // Compute station-to-station stop-on-dot motion
        val total = nodeYs.size
        val wrapped = cycleProgress.coerceIn(0f, total.toFloat() - 0.0001f)
        val stationIndex = wrapped.toInt().coerceIn(0, total - 1)
        val localFrac = wrapped - stationIndex

        // First 36% of each station: travel from previous dot to current dot; Remaining 64%: STOP on current dot!
        val travelRatio = 0.36f
        val isPausedOnDot = localFrac >= travelRatio || stationIndex == 0
        val dropY: Float
        val dwellT: Float
        val beadAlpha: Float

        if (stationIndex == 0) {
            dropY = nodeYs[0]
            if (localFrac < 0.16f) {
                beadAlpha = (localFrac / 0.16f).coerceIn(0f, 1f)
                dwellT = 0f
            } else {
                beadAlpha = 1f
                dwellT = ((localFrac - 0.16f) / 0.84f).coerceIn(0f, 1f)
            }
        } else if (localFrac < travelRatio) {
            val rawT = (localFrac / travelRatio).coerceIn(0f, 1f)
            val eased = (0.5f - 0.5f * kotlin.math.cos(rawT * PI)).toFloat()
            val prevY = nodeYs[stationIndex - 1]
            val targetY = nodeYs[stationIndex]
            dropY = prevY + (targetY - prevY) * eased
            dwellT = 0f
            beadAlpha = 1f
        } else {
            dropY = nodeYs[stationIndex]
            dwellT = ((localFrac - travelRatio) / (1f - travelRatio)).coerceIn(0f, 1f)
            beadAlpha = if (stationIndex == total - 1 && dwellT > 0.78f) {
                ((1f - dwellT) / 0.22f).coerceIn(0f, 1f)
            } else {
                1f
            }
        }

        // Draw circular milestone rings first, lighting up whichever dot the bead is stopped on
        dotStrokePaint.strokeWidth = 2.2f * density
        for (i in nodeYs.indices) {
            val y = nodeYs[i]
            val nodeColor = colorForNodeIndex(i, total)
            val isActiveStation = isPausedOnDot && i == stationIndex && dwellT > 0f
            val bell = if (isActiveStation) sin(dwellT * PI).toFloat().coerceIn(0f, 1f) else 0f

            if (isActiveStation && dwellT > 0.04f) {
                // Calm expanding ring ripple while stopped on this dot
                val rippleR = radius + (7.5f * density) * dwellT
                rippleStrokePaint.color = nodeColor
                rippleStrokePaint.strokeWidth = 1.6f * density
                rippleStrokePaint.alpha = ((1f - dwellT) * 165f * beadAlpha).toInt().coerceIn(0, 255)
                canvas.drawCircle(cx, y, rippleR, rippleStrokePaint)
            }

            val ringRadius = radius + (1.1f * density) * bell
            dotFillPaint.color = surface
            dotFillPaint.alpha = 255
            canvas.drawCircle(cx, y, ringRadius, dotFillPaint)

            dotStrokePaint.color = nodeColor
            canvas.drawCircle(cx, y, ringRadius, dotStrokePaint)
        }

        // Draw glowing bead traveling along thread / resting dead-center inside the lit dot
        val activeColor = if (isPausedOnDot) colorForNodeIndex(stationIndex, total) else accent
        val bellGlow = if (isPausedOnDot) sin(dwellT * PI).toFloat().coerceIn(0f, 1f) else 0f

        dropGlowPaint.color = activeColor
        dropGlowPaint.alpha = (beadAlpha * (70f + 55f * bellGlow)).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, dropY, (7.0f + 2.4f * bellGlow) * density, dropGlowPaint)

        dotFillPaint.color = activeColor
        dotFillPaint.alpha = (beadAlpha * 255f).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, dropY, (3.4f + 0.9f * bellGlow) * density, dotFillPaint)
        dotFillPaint.alpha = 255
    }
}
