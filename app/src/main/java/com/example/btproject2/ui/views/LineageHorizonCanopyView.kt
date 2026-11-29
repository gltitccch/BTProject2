package com.example.btproject2.ui.views

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * Animated living horizon canopy for the Style C Home Hero card (`streamCanopy` in prototype).
 * Draws a gentle warm wash, draw-in copper lineage arc, continuously flowing dashed sage stream,
 * four ancestor constellation nodes, and drifting warm sunlit motes / fireflies.
 */
class LineageHorizonCanopyView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var surfaceTop = 0
    private var surfaceBottom = 0
    private var borderHair = 0
    private var accent = 0
    private var sage = 0
    private var slate = 0
    private var moteColor = 0

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawCurvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val flowCurvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val nodeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val primaryPath = Path()
    private val secondaryPath = Path()
    private val partialPath = Path()
    private val pathMeasure = PathMeasure()

    private var drawProgress = 0f
    private var hasCompletedDrawIn = false
    private var loopPhase = 0f
    private var cachedW = -1
    private var cachedH = -1
    private var primaryPathLength = 0f
    private var dashEffects: Array<DashPathEffect> = emptyArray()

    private var drawAnimator: ValueAnimator? = null
    private var loopAnimator: ValueAnimator? = null

    init {
        refreshThemeColors()
    }

    fun refreshThemeColors() {
        surfaceTop = ContextCompat.getColor(context, R.color.pillar_surface_2)
        surfaceBottom = ContextCompat.getColor(context, R.color.pillar_surface)
        borderHair = ContextCompat.getColor(context, R.color.pillar_border_hair)
        accent = ContextCompat.getColor(context, R.color.pillar_accent)
        sage = ContextCompat.getColor(context, R.color.pillar_sage)
        slate = ContextCompat.getColor(context, R.color.pillar_slate)
        moteColor = ContextCompat.getColor(context, R.color.pillar_mote)
        cachedW = -1
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimationPlayback()
    }

    override fun onDetachedFromWindow() {
        stopAnimators()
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
            startAnimators()
        } else {
            stopAnimators()
        }
    }

    private fun startAnimators() {
        if (hasCompletedDrawIn) {
            drawProgress = 1f
        } else if (drawAnimator == null) {
            drawAnimator = ValueAnimator.ofFloat(drawProgress, 1f).apply {
                duration = 1100L
                startDelay = 120L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    drawProgress = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        hasCompletedDrawIn = true
                        drawProgress = 1f
                    }
                })
                start()
            }
        }
        if (loopAnimator == null) {
            loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 6000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    loopPhase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    private fun stopAnimators() {
        drawAnimator?.cancel()
        loopAnimator?.cancel()
        drawAnimator = null
        loopAnimator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val density = resources.displayMetrics.density
        if (w != cachedW || h != cachedH) {
            cachedW = w
            cachedH = h
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                surfaceTop, surfaceBottom, Shader.TileMode.CLAMP
            )
            primaryPath.reset()
            primaryPath.moveTo(-w * 0.02f, h * 0.84f)
            primaryPath.quadTo(w * 0.20f, h * 0.28f, w * 0.45f, h * 0.58f)
            primaryPath.cubicTo(w * 0.70f, h * 0.88f, w * 0.84f, h * 0.42f, w * 1.02f, h * 0.34f)
            pathMeasure.setPath(primaryPath, false)
            primaryPathLength = pathMeasure.length

            secondaryPath.reset()
            secondaryPath.moveTo(-w * 0.02f, h * 0.94f)
            secondaryPath.quadTo(w * 0.29f, h * 0.50f, w * 0.57f, h * 0.76f)
            secondaryPath.cubicTo(w * 0.77f, h * 0.92f, w * 0.90f, h * 0.68f, w * 1.02f, h * 0.60f)

            val dashLen = 5f * density
            val dashGap = 5f * density
            val intervals = floatArrayOf(dashLen, dashGap)
            val cycle = dashLen + dashGap
            dashEffects = Array(20) { i ->
                DashPathEffect(intervals, -(i / 20f) * cycle)
            }
        }

        // Top sky gradient wash & bottom hairline
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        hairlinePaint.color = borderHair
        hairlinePaint.strokeWidth = 1f * density
        canvas.drawLine(0f, h - 0.5f * density, w.toFloat(), h - 0.5f * density, hairlinePaint)

        // Secondary flowing dashed sage stream (zero per-frame allocations)
        flowCurvePaint.color = sage
        flowCurvePaint.alpha = 82
        flowCurvePaint.strokeWidth = 1.6f * density
        if (dashEffects.isNotEmpty()) {
            val idx = (((loopPhase * 6f) % 1f) * dashEffects.size).toInt().coerceIn(0, dashEffects.lastIndex)
            flowCurvePaint.pathEffect = dashEffects[idx]
        }
        canvas.drawPath(secondaryPath, flowCurvePaint)

        // Primary copper draw-in curve
        drawCurvePaint.color = accent
        drawCurvePaint.alpha = 90
        drawCurvePaint.strokeWidth = 1.9f * density
        if (drawProgress >= 0.999f) {
            canvas.drawPath(primaryPath, drawCurvePaint)
        } else {
            pathMeasure.setPath(primaryPath, false)
            partialPath.reset()
            pathMeasure.getSegment(0f, primaryPathLength * drawProgress.coerceIn(0f, 1f), partialPath, true)
            canvas.drawPath(partialPath, drawCurvePaint)
        }

        // 4 ancestor constellation nodes kept cleanly to the right of the tree switcher pill
        val n1x = w * 0.46f
        val n1y = h * 0.58f
        val n2x = w * 0.62f
        val n2y = h * 0.50f
        val n3x = w * 0.76f
        val n3y = h * 0.68f
        val n4x = w * 0.90f
        val n4y = h * 0.39f

        drawNode(canvas, n1x, n1y, 4.2f * density, surfaceBottom, accent, 1.8f * density)
        drawNode(canvas, n2x, n2y, 5.5f * density, accent, surfaceBottom, 2.0f * density)
        drawNode(canvas, n3x, n3y, 4.2f * density, surfaceBottom, sage, 1.8f * density)
        drawNode(canvas, n4x, n4y, 3.6f * density, surfaceBottom, slate, 1.6f * density)

        // Gently drifting warm motes
        val p1 = loopPhase * 2f * PI.toFloat()
        val m1Alpha = ((sin(p1.toDouble()).toFloat() * 0.5f + 0.5f) * 210f).toInt().coerceIn(25, 220)
        motePaint.color = moteColor
        motePaint.alpha = m1Alpha
        val mx1 = w * 0.34f - loopPhase * 10f * density
        val my1 = h * 0.35f - loopPhase * 9f * density
        canvas.drawCircle(mx1, my1, 2.1f * density, motePaint)

        val p2 = ((loopPhase + 0.45f) % 1f)
        val m2Alpha = ((sin((p2 * 2f * PI).toDouble()).toFloat() * 0.5f + 0.5f) * 210f).toInt().coerceIn(25, 220)
        motePaint.alpha = m2Alpha
        val mx2 = w * 0.79f - p2 * 9f * density
        val my2 = h * 0.28f - p2 * 8f * density
        canvas.drawCircle(mx2, my2, 2.3f * density, motePaint)
    }

    private fun drawNode(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        fill: Int,
        stroke: Int,
        strokeWidth: Float
    ) {
        nodeFillPaint.color = fill
        nodeStrokePaint.color = stroke
        nodeStrokePaint.strokeWidth = strokeWidth
        canvas.drawCircle(cx, cy, radius, nodeFillPaint)
        canvas.drawCircle(cx, cy, radius, nodeStrokePaint)
    }
}
