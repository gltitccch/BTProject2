package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.max
import kotlin.math.min

/**
 * Miniature animated botanical branch preview for the Living Branch Ledger child picker.
 * Renders a parent monogram root on the left, a smooth Bezier stem that grows with each
 * linked child, blooming circular child monogram badges (solid = Biological, dashed = Adoptive),
 * and a right-aligned linked count. Zero green in Light Linen Mode.
 */
class LivingBranchMiniHeaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var parentInitials: String = "?"
    private var linkedItems: List<Pair<String, Boolean>> = emptyList() // Pair(initials, isAdoptive)

    private var animatedStemFraction: Float = 0.14f
    private var stemStartFraction: Float = 0.14f
    private var stemTargetFraction: Float = 0.14f
    private var animInterpolated: Float = 1f
    private var stemAnimator: ValueAnimator? = null

    private val fullPath = Path()
    private val activePath = Path()
    private val pathMeasure = PathMeasure()

    private val density = resources.displayMetrics.density

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val parentBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val parentTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val guideTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(5f * density, 5f * density), 0f)
    }
    private val activeStemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val leafBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val leafBioStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val leafAdoptStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(3.5f * density, 3f * density), 0f)
    }
    private val leafTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    fun updateBranch(parentMonogram: String, linkedChildren: List<Pair<String, Boolean>>, animate: Boolean = true) {
        parentInitials = parentMonogram.ifBlank { "?" }.take(2).uppercase()
        linkedItems = linkedChildren

        val count = linkedItems.size.coerceAtMost(4)
        val nextTarget = if (count == 0) 0.14f else min(1f, 0.24f + count * 0.19f)

        stemAnimator?.cancel()
        if (!animate) {
            stemStartFraction = nextTarget
            stemTargetFraction = nextTarget
            animatedStemFraction = nextTarget
            animInterpolated = 1f
            invalidate()
            return
        }

        stemStartFraction = animatedStemFraction
        stemTargetFraction = nextTarget
        animInterpolated = 0f
        stemAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { va ->
                val f = va.animatedFraction
                animInterpolated = f
                animatedStemFraction = stemStartFraction + (stemTargetFraction - stemStartFraction) * f
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = (48f * density).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val accent = ContextCompat.getColor(context, R.color.gold_accent)
        val onAccent = ContextCompat.getColor(context, R.color.btn_gold_text)
        val softHalo = ContextCompat.getColor(context, R.color.beacon_chip_bg)
        val guideColor = ContextCompat.getColor(context, R.color.forest_card_border)
        val leafFill = ContextCompat.getColor(context, R.color.forest_card)
        val inkPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val inkSecondary = ContextCompat.getColor(context, R.color.text_secondary)

        val cy = h / 2f
        val parentRadius = 15.5f * density
        val parentCx = paddingLeft + parentRadius + 4f * density

        // Soft halo + solid parent monogram circle
        haloPaint.color = softHalo
        canvas.drawCircle(parentCx, cy, parentRadius + 3.5f * density, haloPaint)

        parentBgPaint.color = accent
        canvas.drawCircle(parentCx, cy, parentRadius, parentBgPaint)

        parentTextPaint.color = onAccent
        parentTextPaint.textSize = 11f * resources.displayMetrics.scaledDensity
        val pTextY = cy - (parentTextPaint.descent() + parentTextPaint.ascent()) / 2f
        canvas.drawText(parentInitials, parentCx, pTextY, parentTextPaint)

        // Right-hand count label
        val countLabel = if (linkedItems.isEmpty()) "0 linked" else "${linkedItems.size} linked"
        countPaint.color = accent
        countPaint.textSize = 11.5f * resources.displayMetrics.scaledDensity
        val countWidth = max(56f * density, countPaint.measureText(countLabel) + 6f * density)
        val cTextX = w - paddingRight - 4f * density
        val cTextY = cy - (countPaint.descent() + countPaint.ascent()) / 2f
        canvas.drawText(countLabel, cTextX, cTextY, countPaint)

        // Bezier stem between parent circle and count label
        val stemStartX = parentCx + parentRadius + 8f * density
        val stemEndX = w - paddingRight - countWidth - 10f * density
        if (stemEndX <= stemStartX + 24f * density) return

        fullPath.reset()
        fullPath.moveTo(stemStartX, cy)
        val c1x = stemStartX + (stemEndX - stemStartX) * 0.34f
        val c2x = stemStartX + (stemEndX - stemStartX) * 0.68f
        fullPath.cubicTo(c1x, cy - 3.5f * density, c2x, cy + 3.5f * density, stemEndX, cy)

        guideTrackPaint.color = guideColor
        guideTrackPaint.strokeWidth = 1.6f * density
        canvas.drawPath(fullPath, guideTrackPaint)

        pathMeasure.setPath(fullPath, false)
        val totalLen = pathMeasure.length
        activePath.reset()
        pathMeasure.getSegment(0f, totalLen * animatedStemFraction.coerceIn(0f, 1f), activePath, true)

        activeStemPaint.color = accent
        activeStemPaint.strokeWidth = 2.1f * density
        canvas.drawPath(activePath, activeStemPaint)

        // Up to 4 blooming circular child monogram leaves along the stem
        val shown = linkedItems.take(4)
        if (shown.isEmpty()) return

        val slotSpan = (stemEndX - stemStartX) * 0.88f
        val slotStart = stemStartX + 18f * density
        val stepX = slotSpan / 4f
        val leafRadius = 12.5f * density

        leafBgPaint.color = leafFill
        leafBioStrokePaint.color = accent
        leafBioStrokePaint.strokeWidth = 1.7f * density
        leafAdoptStrokePaint.color = inkSecondary
        leafAdoptStrokePaint.strokeWidth = 1.6f * density
        leafTextPaint.color = inkPrimary
        leafTextPaint.textSize = 9.5f * resources.displayMetrics.scaledDensity

        val scalePop = (0.72f + 0.28f * animInterpolated).coerceIn(0.7f, 1.05f)
        for (i in shown.indices) {
            val (mono, isAdoptive) = shown[i]
            val leafCx = slotStart + i * stepX
            val r = leafRadius * (if (i == shown.lastIndex) scalePop else 1f)
            canvas.drawCircle(leafCx, cy, r, leafBgPaint)
            canvas.drawCircle(
                leafCx,
                cy,
                r,
                if (isAdoptive) leafAdoptStrokePaint else leafBioStrokePaint
            )
            val lTextY = cy - (leafTextPaint.descent() + leafTextPaint.ascent()) / 2f
            canvas.drawText(mono.ifBlank { "?" }.take(2).uppercase(), leafCx, lTextY, leafTextPaint)
        }
    }

    override fun onDetachedFromWindow() {
        stemAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
