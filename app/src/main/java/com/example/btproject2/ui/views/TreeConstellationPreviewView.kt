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
 * Living 3-generation constellation preview canvas (`constellationTreeSvg` in Style C prototype).
 * Renders warm radial aura, top couple marriage bridge + heart dot, flowing orthogonal lines,
 * generation 2 focal nodes, generation 3 leaf nodes, and floating motes using real family initials.
 */
class TreeConstellationPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val LOGICAL_W = 320f
        private const val LOGICAL_H = 148f
    }

    private var rootA = "JB"
    private var rootB = "RR"
    private var midLeft = "AB"
    private var midCenter = "RB"
    private var midRight = "CB"

    private var accent = 0
    private var accentSoft = 0
    private var sage = 0
    private var slate = 0
    private var rose = 0
    private var surface = 0
    private var moteColor = 0

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marriagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.8f
        pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
    }
    private val flowBranchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f
    }
    private val childBranchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.5f
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val branchPath = Path().apply {
        moveTo(160f, 32f)
        lineTo(160f, 66f)
        lineTo(82f, 66f)
        lineTo(82f, 86f)
        moveTo(160f, 66f)
        lineTo(160f, 86f)
        moveTo(160f, 66f)
        lineTo(238f, 66f)
        lineTo(238f, 86f)
    }
    private val lowerBranchPath = Path().apply {
        moveTo(160f, 106f)
        lineTo(160f, 124f)
        moveTo(160f, 116f)
        lineTo(124f, 116f)
        lineTo(124f, 128f)
        moveTo(160f, 116f)
        lineTo(196f, 116f)
        lineTo(196f, 128f)
    }

    private val dashEffects: Array<DashPathEffect> = run {
        val intervals = floatArrayOf(5f, 5f)
        Array(20) { i -> DashPathEffect(intervals, i * 0.5f) }
    }

    private var phase = 0f
    private var animator: ValueAnimator? = null

    init {
        refreshThemeColors()
    }

    fun setPreviewInitials(initials: List<String>) {
        rootA = initials.getOrNull(0)?.ifBlank { "A" } ?: "JB"
        rootB = initials.getOrNull(1)?.ifBlank { "B" } ?: "RR"
        midLeft = initials.getOrNull(2)?.ifBlank { rootA } ?: "AB"
        midCenter = initials.getOrNull(3)?.ifBlank { rootB } ?: "RB"
        midRight = initials.getOrNull(4)?.ifBlank { midLeft } ?: "CB"
        invalidate()
    }

    fun refreshThemeColors() {
        accent = ContextCompat.getColor(context, R.color.pillar_accent)
        accentSoft = ContextCompat.getColor(context, R.color.pillar_accent_soft)
        sage = ContextCompat.getColor(context, R.color.pillar_sage)
        slate = ContextCompat.getColor(context, R.color.pillar_slate)
        rose = ContextCompat.getColor(context, R.color.pillar_rose)
        surface = ContextCompat.getColor(context, R.color.pillar_surface)
        moteColor = ContextCompat.getColor(context, R.color.pillar_mote)
        glowPaint.shader = RadialGradient(
            160f, 66f, 120f,
            intArrayOf(
                Color.argb(42, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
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
                animator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 3200L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        phase = it.animatedValue as Float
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

        // Subtle warm center halo
        canvas.drawRect(0f, 0f, LOGICAL_W, LOGICAL_H, glowPaint)

        // Marriage bridge + downward lines
        marriagePaint.color = accent
        canvas.drawLine(126f, 32f, 194f, 32f, marriagePaint)

        val raw = (((1f - phase) * 30f) % 10f + 10f) % 10f
        val idx = ((raw / 10f) * dashEffects.size).toInt().coerceIn(0, dashEffects.lastIndex)
        flowBranchPaint.color = accent
        flowBranchPaint.pathEffect = dashEffects[idx]
        canvas.drawPath(branchPath, flowBranchPaint)

        childBranchPaint.color = sage
        childBranchPaint.alpha = 190
        canvas.drawPath(lowerBranchPath, childBranchPaint)

        // Top couple (Roots)
        drawNode(canvas, 126f, 32f, 15f, surface, slate, 2f, rootA, 10f, slate)
        drawNode(canvas, 194f, 32f, 15f, surface, rose, 2f, rootB, 10f, rose)
        fillPaint.color = accent
        canvas.drawCircle(160f, 32f, 6f, fillPaint)

        // Middle generation
        drawNode(canvas, 82f, 92f, 13f, surface, slate, 1.8f, midLeft, 9f, slate)
        drawNode(canvas, 160f, 92f, 15f, accentSoft, accent, 2.2f, midCenter, 9.5f, accent)
        drawNode(canvas, 238f, 92f, 13f, surface, rose, 1.8f, midRight, 9f, rose)

        // Lowest leaf nodes
        drawNode(canvas, 124f, 132f, 9f, surface, sage, 1.5f, "", 7f, sage)
        drawNode(canvas, 196f, 132f, 9f, surface, sage, 1.5f, "", 7f, sage)

        // Floating motes
        val a1 = ((sin((phase * 2f * PI).toDouble()).toFloat() * 0.5f + 0.5f) * 200f).toInt().coerceIn(30, 210)
        motePaint.color = moteColor
        motePaint.alpha = a1
        canvas.drawCircle(52f - phase * 8f, 40f - phase * 7f, 2f, motePaint)

        val p2 = (phase + 0.5f) % 1f
        val a2 = ((sin((p2 * 2f * PI).toDouble()).toFloat() * 0.5f + 0.5f) * 200f).toInt().coerceIn(30, 210)
        motePaint.alpha = a2
        canvas.drawCircle(272f - p2 * 8f, 54f - p2 * 7f, 2.2f, motePaint)

        canvas.restore()
    }

    private fun drawNode(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        fill: Int,
        stroke: Int,
        strokeWidth: Float,
        label: String,
        labelSize: Float,
        labelColor: Int
    ) {
        fillPaint.color = surface
        canvas.drawCircle(cx, cy, radius, fillPaint)
        fillPaint.color = fill
        strokePaint.color = stroke
        strokePaint.strokeWidth = strokeWidth
        canvas.drawCircle(cx, cy, radius, fillPaint)
        canvas.drawCircle(cx, cy, radius, strokePaint)

        if (label.isNotEmpty()) {
            textPaint.color = labelColor
            textPaint.textSize = labelSize
            val y = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f
            canvas.drawText(label, cx, y, textPaint)
        }
    }
}
