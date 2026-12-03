package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Suggestion A — "Growing Branch Wax Seal" Native 60fps Save Celebration Overlay.
 *
 * Renders an heirloom Family Record Card rising in the center while a botanical branch
 * traces smoothly across its top-right corner, 5 leaves unfurl in sequence, a golden wax seal
 * stamps into place with an expanding ripple, and the overlay auto-closes after ~1.6s.
 *
 * Theme-safe:
 * - Dark Heritage: Deep forest card (#0F2419) with Emerald leaves (#4ECCA3) & Gold seal (#D4AF37).
 * - Light Linen (Zero-Green): Warm archival ivory card (#FFFDF9) with Amber-Bronze leaves & seal (#D97706 / #B45309).
 */
class BranchWaxSealOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var fullName: String = ""
    private var metaLine: String = ""
    private var lineageNote: String = ""
    private var sealLabel: String = "SAVED"
    private var animProgress: Float = 0f // 0..1 across ~1600ms

    private var animator: ValueAnimator? = null
    private var onFinishedCallback: (() -> Unit)? = null
    private val finishedInvoked = AtomicBoolean(false)

    // Pre-allocated drawing objects (zero allocations during onDraw!)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lineageBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lineageBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lineageTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val monogramBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val monogramBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val monogramTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

    private val branchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val leafFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val leafVeinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val sealRipplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sealOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sealInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sealCheckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sealCaptionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val cardRect = RectF()
    private val lineageRect = RectF()
    private val clipCardPath = Path()
    private val fullBranchPath = Path()
    private val partialBranchPath = Path()
    private val branchMeasure = PathMeasure()
    private val leafPath = Path()
    private val checkPath = Path()

    private val overshoot = OvershootInterpolator(2.1f)
    private val decelerate = DecelerateInterpolator()

    private data class LeafAnchor(
        val frac: Float,
        val angleDeg: Float,
        val sizeScale: Float,
        val startT: Float
    )

    private val leafAnchors = listOf(
        LeafAnchor(0.24f, -128f, 0.85f, 0.24f),
        LeafAnchor(0.42f, -42f, 0.95f, 0.32f),
        LeafAnchor(0.60f, -135f, 1.05f, 0.40f),
        LeafAnchor(0.77f, -48f, 0.95f, 0.48f),
        LeafAnchor(0.95f, -92f, 1.12f, 0.56f)
    )

    init {
        isClickable = true
        isFocusable = true
        visibility = GONE
    }

    fun playCelebration(
        fullName: String,
        metaLine: String,
        lineageNote: String,
        isUpdate: Boolean = false,
        onFinished: () -> Unit
    ) {
        animator?.cancel()
        this.fullName = fullName.ifBlank { "Family Member" }
        this.metaLine = metaLine.ifBlank { "KinTrace Record" }
        this.lineageNote = lineageNote.ifBlank { if (isUpdate) "Record synced to family tree" else "Added to family tree" }
        this.sealLabel = if (isUpdate) "UPDATED" else "SAVED"
        this.onFinishedCallback = onFinished
        this.finishedInvoked.set(false)
        this.animProgress = 0f

        visibility = VISIBLE
        bringToFront()
        requestFocus()

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600L
            addUpdateListener { va ->
                animProgress = va.animatedValue as Float
                invalidate()
                if (animProgress >= 0.999f) {
                    notifyFinishedOnce()
                }
            }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event?.action == MotionEvent.ACTION_UP && animProgress >= 0.45f) {
            animator?.cancel()
            notifyFinishedOnce()
            return true
        }
        return true
    }

    private fun notifyFinishedOnce() {
        if (finishedInvoked.compareAndSet(false, true)) {
            visibility = GONE
            onFinishedCallback?.invoke()
            onFinishedCallback = null
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        onFinishedCallback = null
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP,
        v,
        resources.displayMetrics
    )

    private fun isNightMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val dark = isNightMode()

        // Palette (Strict Zero-Green Light Mode)
        val scrimBase = if (dark) Color.rgb(11, 10, 9) else Color.rgb(28, 25, 23)
        val cardFill = if (dark) Color.parseColor("#1A1816") else Color.parseColor("#FFFDF9")
        val cardBorder = if (dark) Color.parseColor("#D98A4E") else Color.parseColor("#D97706")
        val branchColor = if (dark) Color.parseColor("#5FA882") else Color.parseColor("#B45309")
        val leafColorA = if (dark) Color.parseColor("#5FA882") else Color.parseColor("#D97706")
        val leafColorB = if (dark) Color.parseColor("#D98A4E") else Color.parseColor("#F59E0B")
        val veinColor = if (dark) Color.parseColor("#E9AE7D") else Color.parseColor("#FEF3C7")
        val sealFill = if (dark) Color.parseColor("#D98A4E") else Color.parseColor("#B45309")
        val sealInner = if (dark) Color.parseColor("#FFF4E0") else Color.parseColor("#FDE68A")
        val sealInk = if (dark) Color.parseColor("#14100C") else Color.parseColor("#FFFFFF")
        val textInk = if (dark) Color.parseColor("#F2EDE6") else Color.parseColor("#0F172A")
        val subInk = if (dark) Color.parseColor("#A89F94") else Color.parseColor("#475569")
        val eyebrowInk = if (dark) Color.parseColor("#E9AE7D") else Color.parseColor("#B45309")
        val pillBg = if (dark) Color.parseColor("#23201D") else Color.parseColor("#FEF3C7")
        val pillBorder = if (dark) Color.parseColor("#403932") else Color.parseColor("#D97706")
        val pillInk = if (dark) Color.parseColor("#5FA882") else Color.parseColor("#92400E")

        // Envelope opacity (fade in 0..0.14, fade out 0.84..1.0)
        val fadeInT = min(1f, animProgress / 0.14f)
        val fadeOutT = if (animProgress >= 0.84f) max(0f, 1f - (animProgress - 0.84f) / 0.16f) else 1f
        val masterAlpha = decelerate.getInterpolation(fadeInT) * fadeOutT

        scrimPaint.color = scrimBase
        scrimPaint.alpha = (masterAlpha * 210).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, w, h, scrimPaint)

        // Card geometry & slide-up rise (0.04..0.28)
        val cardEnterT = decelerate.getInterpolation(((animProgress - 0.04f) / 0.24f).coerceIn(0f, 1f))
        val riseOffset = (1f - cardEnterT) * dp(28f)
        val cardScale = 0.92f + 0.08f * cardEnterT

        val cardW = min(w - dp(40f), dp(340f))
        val cardH = dp(202f)
        val cx = w / 2f
        val cy = h / 2f + riseOffset

        canvas.save()
        canvas.scale(cardScale, cardScale, cx, cy)
        cardRect.set(cx - cardW / 2f, cy - cardH / 2f, cx + cardW / 2f, cy + cardH / 2f)

        // Shadow & Card Surface
        cardShadowPaint.color = Color.argb((masterAlpha * 75).toInt(), 0, 0, 0)
        canvas.drawRoundRect(
            cardRect.left, cardRect.top + dp(6f),
            cardRect.right, cardRect.bottom + dp(10f),
            dp(22f), dp(22f),
            cardShadowPaint
        )

        cardBgPaint.color = cardFill
        cardBgPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(cardRect, dp(20f), dp(20f), cardBgPaint)

        cardBorderPaint.color = cardBorder
        cardBorderPaint.strokeWidth = dp(1.8f)
        cardBorderPaint.alpha = (masterAlpha * 225).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(cardRect, dp(20f), dp(20f), cardBorderPaint)

        // Diagonal golden sheen sweep inside card (0.48..0.82)
        if (animProgress in 0.48f..0.84f) {
            val sweepT = (animProgress - 0.48f) / 0.34f
            val sx = cardRect.left - cardW * 0.35f + (cardW * 1.7f) * sweepT
            clipCardPath.reset()
            clipCardPath.addRoundRect(cardRect, dp(20f), dp(20f), Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipCardPath)
            sheenPaint.shader = LinearGradient(
                sx - dp(50f), cardRect.top,
                sx + dp(50f), cardRect.bottom,
                intArrayOf(Color.TRANSPARENT, Color.argb(45, Color.red(cardBorder), Color.green(cardBorder), Color.blue(cardBorder)), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, sheenPaint)
            canvas.restore()
            sheenPaint.shader = null
        }

        // Initials Medallion on Top Left of Card
        val badgeRadius = dp(24f)
        val badgeCx = cardRect.left + dp(20f) + badgeRadius
        val badgeCy = cardRect.top + dp(22f) + badgeRadius
        monogramBgPaint.color = pillBg
        monogramBgPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(badgeCx, badgeCy, badgeRadius, monogramBgPaint)
        monogramBorderPaint.color = cardBorder
        monogramBorderPaint.strokeWidth = dp(1.5f)
        monogramBorderPaint.alpha = (masterAlpha * 220).toInt().coerceIn(0, 255)
        canvas.drawCircle(badgeCx, badgeCy, badgeRadius, monogramBorderPaint)

        val initials = fullName.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifBlank { "KT" }
        monogramTextPaint.color = eyebrowInk
        monogramTextPaint.textSize = sp(17f)
        monogramTextPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
        canvas.drawText(initials, badgeCx, badgeCy + dp(6f), monogramTextPaint)

        // Card Text Hierarchy
        val textLeft = badgeCx + badgeRadius + dp(14f)
        eyebrowPaint.color = eyebrowInk
        eyebrowPaint.textSize = sp(10.5f)
        eyebrowPaint.letterSpacing = 0.08f
        eyebrowPaint.alpha = (masterAlpha * 235).toInt().coerceIn(0, 255)
        canvas.drawText("HERITAGE PASSPORT", textLeft, badgeCy - dp(6f), eyebrowPaint)

        namePaint.color = textInk
        namePaint.textSize = sp(18.5f)
        namePaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
        val clippedName = ellipsizeToWidth(fullName, namePaint, cardRect.right - textLeft - dp(58f))
        canvas.drawText(clippedName, textLeft, badgeCy + dp(16f), namePaint)

        metaPaint.color = subInk
        metaPaint.textSize = sp(12.5f)
        metaPaint.alpha = (masterAlpha * 235).toInt().coerceIn(0, 255)
        val clippedMeta = ellipsizeToWidth(metaLine, metaPaint, cardW - dp(44f))
        canvas.drawText(clippedMeta, cardRect.left + dp(20f), badgeCy + badgeRadius + dp(26f), metaPaint)

        // Lineage Pill
        val pillTop = cardRect.bottom - dp(54f)
        lineageRect.set(cardRect.left + dp(20f), pillTop, cardRect.right - dp(20f), pillTop + dp(34f))
        lineageBgPaint.color = pillBg
        lineageBgPaint.alpha = (masterAlpha * 240).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(lineageRect, dp(10f), dp(10f), lineageBgPaint)

        lineageBorderPaint.color = pillBorder
        lineageBorderPaint.strokeWidth = dp(1f)
        lineageBorderPaint.alpha = (masterAlpha * 165).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(lineageRect, dp(10f), dp(10f), lineageBorderPaint)

        lineageTextPaint.color = pillInk
        lineageTextPaint.textSize = sp(11.5f)
        lineageTextPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
        val clippedLineage = ellipsizeToWidth(lineageNote, lineageTextPaint, lineageRect.width() - dp(24f))
        canvas.drawText(clippedLineage, lineageRect.left + dp(12f), lineageRect.centerY() + dp(4f), lineageTextPaint)

        // Growing Botanical Branch across Top-Right Corner (0.14..0.48)
        val bStartX = cardRect.right - dp(122f)
        val bStartY = cardRect.top + dp(14f)
        val bCtrlX = cardRect.right - dp(58f)
        val bCtrlY = cardRect.top - dp(14f)
        val bEndX = cardRect.right - dp(12f)
        val bEndY = cardRect.top + dp(22f)

        fullBranchPath.reset()
        fullBranchPath.moveTo(bStartX, bStartY)
        fullBranchPath.quadTo(bCtrlX, bCtrlY, bEndX, bEndY)
        branchMeasure.setPath(fullBranchPath, false)
        val branchLen = branchMeasure.length

        val branchT = decelerate.getInterpolation(((animProgress - 0.14f) / 0.34f).coerceIn(0f, 1f))
        if (branchT > 0f && branchLen > 0f) {
            partialBranchPath.reset()
            branchMeasure.getSegment(0f, branchLen * branchT, partialBranchPath, true)
            branchPaint.color = branchColor
            branchPaint.strokeWidth = dp(2.8f)
            branchPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawPath(partialBranchPath, branchPaint)

            // 5 Unfurling Leaves along the branch
            val pos = FloatArray(2)
            for (idx in leafAnchors.indices) {
                val anchor = leafAnchors[idx]
                if (animProgress < anchor.startT) continue
                val leafGrowT = ((animProgress - anchor.startT) / 0.18f).coerceIn(0f, 1f)
                val springScale = overshoot.getInterpolation(leafGrowT) * anchor.sizeScale
                branchMeasure.getPosTan(branchLen * anchor.frac, pos, null)
                drawBotanicalLeaf(
                    canvas = canvas,
                    x = pos[0],
                    y = pos[1],
                    angleDeg = anchor.angleDeg,
                    scale = springScale,
                    fillColor = if (idx % 2 == 0) leafColorA else leafColorB,
                    veinColor = veinColor,
                    alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
                )
            }
        }

        // Embossed Wax Seal Stamp on Top-Right Corner (0.42..0.75)
        if (animProgress >= 0.42f) {
            val sealT = ((animProgress - 0.42f) / 0.24f).coerceIn(0f, 1f)
            val stampScale = overshoot.getInterpolation(sealT)
            val sealCx = cardRect.right - dp(24f)
            val sealCy = cardRect.top + dp(26f)
            val baseR = dp(21f)

            // Ripple Wave (0.48..0.82)
            if (animProgress >= 0.48f) {
                val rippleT = ((animProgress - 0.48f) / 0.34f).coerceIn(0f, 1f)
                sealRipplePaint.color = sealFill
                sealRipplePaint.strokeWidth = dp(2f) * (1f - rippleT)
                sealRipplePaint.alpha = (masterAlpha * (1f - rippleT) * 190).toInt().coerceIn(0, 255)
                canvas.drawCircle(sealCx, sealCy, baseR + dp(24f) * rippleT, sealRipplePaint)
            }

            canvas.save()
            canvas.scale(stampScale, stampScale, sealCx, sealCy)

            sealOuterPaint.color = sealFill
            sealOuterPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(sealCx, sealCy, baseR, sealOuterPaint)

            sealInnerPaint.color = sealInner
            sealInnerPaint.strokeWidth = dp(1.4f)
            sealInnerPaint.pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(2f)), 0f)
            sealInnerPaint.alpha = (masterAlpha * 235).toInt().coerceIn(0, 255)
            canvas.drawCircle(sealCx, sealCy, baseR - dp(3.5f), sealInnerPaint)
            sealInnerPaint.pathEffect = null

            // Checkmark + Tiny Seal Caption
            checkPath.reset()
            checkPath.moveTo(sealCx - dp(6.5f), sealCy - dp(1f))
            checkPath.lineTo(sealCx - dp(1.5f), sealCy + dp(4f))
            checkPath.lineTo(sealCx + dp(7.5f), sealCy - dp(6f))
            sealCheckPaint.color = sealInk
            sealCheckPaint.strokeWidth = dp(2.4f)
            sealCheckPaint.alpha = (masterAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawPath(checkPath, sealCheckPaint)

            sealCaptionPaint.color = sealInk
            sealCaptionPaint.textSize = sp(6.2f)
            sealCaptionPaint.letterSpacing = 0.08f
            sealCaptionPaint.alpha = (masterAlpha * 235).toInt().coerceIn(0, 255)
            canvas.drawText(sealLabel, sealCx, sealCy + dp(12.5f), sealCaptionPaint)

            canvas.restore()
        }

        canvas.restore()
    }

    private fun drawBotanicalLeaf(
        canvas: Canvas,
        x: Float,
        y: Float,
        angleDeg: Float,
        scale: Float,
        fillColor: Int,
        veinColor: Int,
        alpha: Int
    ) {
        if (scale <= 0.02f) return
        val len = dp(14f) * scale
        val halfW = dp(5.5f) * scale

        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleDeg)

        leafPath.reset()
        leafPath.moveTo(0f, 0f)
        leafPath.quadTo(len * 0.45f, -halfW, len, 0f)
        leafPath.quadTo(len * 0.45f, halfW, 0f, 0f)
        leafPath.close()

        leafFillPaint.color = fillColor
        leafFillPaint.alpha = alpha
        canvas.drawPath(leafPath, leafFillPaint)

        leafVeinPaint.color = veinColor
        leafVeinPaint.strokeWidth = dp(1f) * scale.coerceAtLeast(0.7f)
        leafVeinPaint.alpha = (alpha * 0.85f).toInt().coerceIn(0, 255)
        canvas.drawLine(dp(1.5f), 0f, len * 0.8f, 0f, leafVeinPaint)

        canvas.restore()
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
