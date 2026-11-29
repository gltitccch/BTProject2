package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R

/**
 * Compact 60fps Mini Liquid-Flow Diagram matching `miniLiquidFlowSvg()` in the Style C prototype.
 * Renders YOU -> 50% -> 25% (and branch 12.5) -> 5 Ch badge with animated shimmering flow pipes.
 */
class MiniLiquidFlowPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val LOGICAL_W = 300f
        private const val LOGICAL_H = 52f
    }

    private var chapterBadgeText = "5 Ch"

    private var accent = 0
    private var accentSoft = 0
    private var sage = 0
    private var slate = 0
    private var border = 0
    private var surface = 0
    private var ink = 0

    private val basePipePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val copperFlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val sageFlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val circleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val circleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val mainPipePath = Path().apply {
        moveTo(36f, 26f)
        cubicTo(72f, 26f, 76f, 12f, 118f, 12f)
        cubicTo(154f, 12f, 164f, 26f, 198f, 26f)
        cubicTo(232f, 26f, 240f, 26f, 264f, 26f)
    }
    private val branchPipePath = Path().apply {
        moveTo(118f, 12f)
        cubicTo(152f, 12f, 160f, 40f, 198f, 40f)
    }

    private val dashEffects: Array<DashPathEffect> = run {
        val intervals = floatArrayOf(5f, 5f)
        Array(20) { i -> DashPathEffect(intervals, i * 0.5f) }
    }

    private var dashPhase = 0f
    private var animator: ValueAnimator? = null

    init {
        refreshThemeColors()
    }

    fun setChapterCount(count: Int) {
        chapterBadgeText = "${count.coerceAtLeast(1)} Ch"
        invalidate()
    }

    fun refreshThemeColors() {
        accent = ContextCompat.getColor(context, R.color.pillar_accent)
        accentSoft = ContextCompat.getColor(context, R.color.pillar_accent_soft)
        sage = ContextCompat.getColor(context, R.color.pillar_sage)
        slate = ContextCompat.getColor(context, R.color.pillar_slate)
        border = ContextCompat.getColor(context, R.color.pillar_border)
        surface = ContextCompat.getColor(context, R.color.pillar_surface)
        ink = ContextCompat.getColor(context, R.color.pillar_ink)
        invalidate()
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
            if (animator == null) {
                animator = ValueAnimator.ofFloat(32f, 0f).apply {
                    duration = 1700L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        dashPhase = it.animatedValue as Float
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
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val scale = minOf(w / LOGICAL_W, h / LOGICAL_H)
        val dx = (w - LOGICAL_W * scale) * 0.5f
        val dy = (h - LOGICAL_H * scale) * 0.5f

        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)

        // Base muted pipe
        basePipePaint.color = border
        basePipePaint.strokeWidth = 3.0f
        canvas.drawPath(mainPipePath, basePipePaint)

        // Shimmering animated copper & sage flow overlays (zero per-frame allocations)
        val modPhase = ((dashPhase % 10f) + 10f) % 10f
        val idx = ((modPhase / 10f) * dashEffects.size).toInt().coerceIn(0, dashEffects.lastIndex)
        val effect = dashEffects[idx]
        copperFlowPaint.color = accent
        copperFlowPaint.strokeWidth = 2.2f
        copperFlowPaint.pathEffect = effect
        canvas.drawPath(mainPipePath, copperFlowPaint)

        sageFlowPaint.color = sage
        sageFlowPaint.alpha = 195
        sageFlowPaint.strokeWidth = 1.7f
        sageFlowPaint.pathEffect = effect
        canvas.drawPath(branchPipePath, sageFlowPaint)

        // Medallions matching SVG coordinates
        drawMedallion(canvas, 36f, 26f, 13f, surface, accent, 2.0f, "YOU", accent, 8.8f)
        drawMedallion(canvas, 118f, 12f, 10f, surface, accent, 1.8f, "50%", ink, 7.8f)
        drawMedallion(canvas, 198f, 26f, 10f, surface, sage, 1.8f, "25%", sage, 7.8f)
        drawMedallion(canvas, 198f, 40f, 8.2f, surface, slate, 1.5f, "12.5", slate, 6.7f)
        drawMedallion(canvas, 264f, 26f, 11.2f, accentSoft, accent, 1.6f, chapterBadgeText, accent, 7.3f)

        canvas.restore()
    }

    private fun drawMedallion(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        fillColor: Int,
        strokeColor: Int,
        strokeWidth: Float,
        text: String,
        textColor: Int,
        textSizeLogical: Float
    ) {
        circleFillPaint.color = surface
        canvas.drawCircle(cx, cy, radius, circleFillPaint)
        circleFillPaint.color = fillColor
        circleStrokePaint.color = strokeColor
        circleStrokePaint.strokeWidth = strokeWidth
        canvas.drawCircle(cx, cy, radius, circleFillPaint)
        canvas.drawCircle(cx, cy, radius, circleStrokePaint)

        labelPaint.color = textColor
        labelPaint.textSize = textSizeLogical
        val textY = cy - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
        canvas.drawText(text, cx, textY, labelPaint)
    }
}
