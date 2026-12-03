package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.example.btproject2.R
import com.example.btproject2.engine.FanChartLayoutEngine.FanColorLens
import com.example.btproject2.engine.FanChartLayoutEngine.FanMode
import com.example.btproject2.engine.FanChartLayoutEngine.FanShape
import com.example.btproject2.utils.HeirloomPdfBookGenerator.PdfChartMode
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Tactile miniature document/chart specimen drawn natively on Canvas inside [ExportTreeActivity]'s
 * Live Archival Specimen Stage. Smoothly morphs with a spring-lift transition whenever the user
 * switches export formats, Light Parchment vs Dark Forest paper, Wheel Angle, Lens, or Privacy.
 */
class ExportSpecimenPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class FormatType { PDF, PNG, FAN, GEDCOM, CSV }

    data class SpecimenState(
        val format: FormatType = FormatType.PDF,
        val treeName: String = "Family Tree",
        val memberCount: Int = 0,
        val livingCount: Int = 0,
        val generationCount: Int = 1,
        val marriageCount: Int = 0,
        val isDarkPaper: Boolean = false,
        val protectLiving: Boolean = true,
        val pdfChartMode: PdfChartMode = PdfChartMode.AUTO,
        val pngLegend: Boolean = true,
        val pngScopeLabel: String = "Full Clan",
        val fanShape: FanShape = FanShape.FULL_WHEEL_360,
        val fanMode: FanMode = FanMode.ALL_CLAN,
        val fanLens: FanColorLens = FanColorLens.GENERATION
    )

    private var spec: SpecimenState = SpecimenState()
    private var transitionFraction: Float = 1f
    private var morphAnimator: ValueAnimator? = null

    private val pShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmpRect = RectF()
    private val clipPath = Path()

    fun updateSpec(newSpec: SpecimenState, animate: Boolean = true) {
        val changed = spec != newSpec
        spec = newSpec
        if (!changed && transitionFraction >= 1f) return

        morphAnimator?.cancel()
        val animEnabled = try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }
        if (!animate || !animEnabled) {
            transitionFraction = 1f
            invalidate()
            return
        }
        morphAnimator = ValueAnimator.ofFloat(0.25f, 1f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                transitionFraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        morphAnimator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val dp = resources.displayMetrics.density
        val dark = spec.isDarkPaper
        val paperBg = if (dark) Color.parseColor("#11100E") else Color.parseColor("#FAF6EE")
        val paperTint = if (dark) Color.parseColor("#1A1816") else Color.parseColor("#EFE6D5")
        val paperInk = if (dark) Color.parseColor("#F2EDE6") else Color.parseColor("#221B15")
        val paperMuted = if (dark) Color.parseColor("#A89F94") else Color.parseColor("#75685B")
        val paperRule = if (dark) Color.parseColor("#D98A4E") else Color.parseColor("#A94D0B")
        val paperLine = if (dark) Color.parseColor("#2E2A25") else Color.parseColor("#DFD4C1")
        val sage = if (dark) Color.parseColor("#5FA882") else Color.parseColor("#35664D")

        val scale = 0.95f + 0.05f * transitionFraction
        val liftY = (1f - transitionFraction) * 8f * dp
        canvas.save()
        canvas.translate(w * 0.5f, h * 0.5f + liftY)
        canvas.scale(scale, scale)
        canvas.translate(-w * 0.5f, -h * 0.5f)
        canvas.saveLayerAlpha(0f, 0f, w, h, (transitionFraction * 255).toInt().coerceIn(70, 255))

        when (spec.format) {
            FormatType.PDF -> drawPdfSpecimen(canvas, w, h, dp, paperBg, paperTint, paperInk, paperMuted, paperRule, paperLine, sage)
            FormatType.PNG -> drawPngSpecimen(canvas, w, h, dp, paperBg, paperInk, paperMuted, paperRule, paperLine, dark)
            FormatType.FAN -> drawFanSpecimen(canvas, w, h, dp, paperBg, paperInk, paperMuted, paperRule, paperLine, dark)
            FormatType.GEDCOM -> drawGedcomSpecimen(canvas, w, h, dp)
            FormatType.CSV -> drawCsvSpecimen(canvas, w, h, dp, paperBg, paperInk, paperMuted, paperRule, paperLine, sage)
        }

        canvas.restore()
        canvas.restore()
    }

    private fun drawCardWithShadow(canvas: Canvas, rect: RectF, radius: Float, dp: Float, fill: Int, stroke: Int) {
        pShadow.color = Color.argb(26, 20, 14, 8)
        tmpRect.set(rect.left, rect.top + 3f * dp, rect.right, rect.bottom + 4f * dp)
        canvas.drawRoundRect(tmpRect, radius, radius, pShadow)

        pFill.color = fill
        canvas.drawRoundRect(rect, radius, radius, pFill)
        pStroke.color = stroke
        pStroke.strokeWidth = 1f * dp
        canvas.drawRoundRect(rect, radius, radius, pStroke)
    }

    private fun drawPdfSpecimen(
        canvas: Canvas, w: Float, h: Float, dp: Float,
        paperBg: Int, paperTint: Int, paperInk: Int, paperMuted: Int, paperRule: Int, paperLine: Int, sage: Int
    ) {
        val gap = 10f * dp
        val bookW = min(w * 0.38f, 122f * dp)
        val bookH = min(h - 14f * dp, 142f * dp)
        val plateW = min(w * 0.42f, 134f * dp)
        val plateH = min(bookH * 0.68f, 94f * dp)
        val startX = (w - (bookW + gap + plateW)) * 0.5f
        val bookTop = (h - bookH) * 0.5f

        // Left: Cover folio
        val bookRect = RectF(startX, bookTop, startX + bookW, bookTop + bookH)
        drawCardWithShadow(canvas, bookRect, 6f * dp, dp, paperBg, paperLine)

        // Left spine accent bar
        pFill.color = paperRule
        canvas.drawRect(bookRect.left, bookRect.top + 1f, bookRect.left + 4f * dp, bookRect.bottom - 1f, pFill)

        pText.apply { color = paperRule; textSize = 6.5f * dp; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.LEFT }
        canvas.drawText("HEIRLOOM VOLUME", bookRect.left + 10f * dp, bookRect.top + 14f * dp, pText)

        pText.apply { color = paperInk; textSize = 10.5f * dp; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        val titleFit = TextUtils.ellipsize(spec.treeName, TextPaint(pText), bookW - 18f * dp, TextUtils.TruncateAt.END).toString()
        canvas.drawText(titleFit, bookRect.left + 10f * dp, bookRect.top + 28f * dp, pText)

        pText.apply { color = paperMuted; textSize = 6.8f * dp; typeface = Typeface.DEFAULT }
        canvas.drawText("${spec.memberCount} Members · ${spec.generationCount} Gen", bookRect.left + 10f * dp, bookRect.top + 38f * dp, pText)

        pStroke.color = paperLine; pStroke.strokeWidth = 0.8f * dp
        canvas.drawLine(bookRect.left + 10f * dp, bookRect.top + 44f * dp, bookRect.right - 8f * dp, bookRect.top + 44f * dp, pStroke)

        // 2 Mini Stat Boxes
        val miniW = (bookW - 24f * dp) * 0.5f
        val box1 = RectF(bookRect.left + 10f * dp, bookRect.top + 50f * dp, bookRect.left + 10f * dp + miniW, bookRect.top + 74f * dp)
        val box2 = RectF(box1.right + 4f * dp, box1.top, box1.right + 4f * dp + miniW, box1.bottom)
        pFill.color = paperTint
        canvas.drawRoundRect(box1, 3f * dp, 3f * dp, pFill)
        canvas.drawRoundRect(box2, 3f * dp, 3f * dp, pFill)
        pText.apply { color = paperMuted; textSize = 5.2f * dp; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText("LIVING", box1.left + 4f * dp, box1.top + 8f * dp, pText)
        canvas.drawText("UNIONS", box2.left + 4f * dp, box2.top + 8f * dp, pText)
        pText.apply { color = paperRule; textSize = 9f * dp }
        canvas.drawText("${spec.livingCount}", box1.left + 4f * dp, box1.top + 19f * dp, pText)
        canvas.drawText("${spec.marriageCount}", box2.left + 4f * dp, box2.top + 19f * dp, pText)

        // Mini Gen depth bars
        pFill.color = paperRule
        canvas.drawRoundRect(RectF(bookRect.left + 10f * dp, bookRect.top + 82f * dp, bookRect.left + bookW * 0.72f, bookRect.top + 85f * dp), 2f, 2f, pFill)
        pFill.color = paperLine
        canvas.drawRoundRect(RectF(bookRect.left + 10f * dp, bookRect.top + 89f * dp, bookRect.left + bookW * 0.56f, bookRect.top + 92f * dp), 2f, 2f, pFill)
        canvas.drawRoundRect(RectF(bookRect.left + 10f * dp, bookRect.top + 96f * dp, bookRect.left + bookW * 0.80f, bookRect.top + 99f * dp), 2f, 2f, pFill)

        if (spec.protectLiving) {
            pText.apply { color = sage; textSize = 5.6f * dp; typeface = Typeface.DEFAULT_BOLD }
            canvas.drawText("RA 10173 PROTECTED", bookRect.left + 10f * dp, bookRect.bottom - 9f * dp, pText)
        }

        // Right: Landscape Page 2 Chart Plate
        val plateTop = (h - plateH) * 0.5f
        val plateRect = RectF(bookRect.right + gap, plateTop, bookRect.right + gap + plateW, plateTop + plateH)
        drawCardWithShadow(canvas, plateRect, 5f * dp, dp, paperBg, paperLine)

        val usesFan = spec.pdfChartMode == PdfChartMode.FAN_360 ||
            (spec.pdfChartMode == PdfChartMode.AUTO && spec.memberCount >= 25)
        val plateLbl = when {
            usesFan -> "P.2 · VECTOR FAN"
            spec.pdfChartMode == PdfChartMode.TILED_WALL -> "P.2 · TILED WALL"
            else -> "P.2 · VECTOR TREE"
        }
        pText.apply { color = paperRule; textSize = 6f * dp; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText(plateLbl, plateRect.left + 8f * dp, plateRect.top + 12f * dp, pText)
        pText.apply { color = paperMuted; textSize = 5.6f * dp; typeface = Typeface.DEFAULT; textAlign = Paint.Align.RIGHT }
        canvas.drawText("A4 LANDSCAPE", plateRect.right - 8f * dp, plateRect.top + 12f * dp, pText)
        pText.textAlign = Paint.Align.LEFT

        val chartArea = RectF(plateRect.left + 8f * dp, plateRect.top + 16f * dp, plateRect.right - 8f * dp, plateRect.bottom - 14f * dp)
        if (usesFan) {
            drawMiniFanWheel(canvas, chartArea.centerX(), chartArea.centerY(), min(chartArea.width(), chartArea.height()) * 0.44f, dp, 360f, FanColorLens.GENERATION, paperRule, paperBg, spec.isDarkPaper)
        } else {
            drawMiniTreeDiagram(canvas, chartArea, dp, spec.pdfChartMode == PdfChartMode.TILED_WALL, paperRule, paperLine, spec.isDarkPaper)
        }
        pText.apply { color = paperMuted; textSize = 5.5f * dp; textAlign = Paint.Align.CENTER }
        canvas.drawText("Infinitely sharp vector paths", plateRect.centerX(), plateRect.bottom - 5f * dp, pText)
        pText.textAlign = Paint.Align.LEFT
    }

    private fun drawPngSpecimen(
        canvas: Canvas, w: Float, h: Float, dp: Float,
        paperBg: Int, paperInk: Int, paperMuted: Int, paperRule: Int, paperLine: Int, dark: Boolean
    ) {
        val cardW = min(w * 0.72f, 224f * dp)
        val cardH = min(h - 12f * dp, 140f * dp)
        val rect = RectF((w - cardW) * 0.5f, (h - cardH) * 0.5f, (w + cardW) * 0.5f, (h + cardH) * 0.5f)
        drawCardWithShadow(canvas, rect, 10f * dp, dp, paperBg, paperLine)

        pText.apply { color = paperInk; textSize = 9.5f * dp; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        val titleFit = TextUtils.ellipsize(spec.treeName, TextPaint(pText), cardW - 60f * dp, TextUtils.TruncateAt.END).toString()
        canvas.drawText(titleFit, rect.left + 12f * dp, rect.top + 16f * dp, pText)

        pText.apply { color = paperMuted; textSize = 6.5f * dp; typeface = Typeface.DEFAULT }
        val themeStr = if (dark) "Warm Obsidian" else "Light Parchment"
        canvas.drawText("${spec.pngScopeLabel} · $themeStr", rect.left + 12f * dp, rect.top + 26f * dp, pText)

        pText.apply { color = paperRule; textSize = 6.5f * dp; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }
        canvas.drawText("300 DPI", rect.right - 12f * dp, rect.top + 16f * dp, pText)
        pText.textAlign = Paint.Align.LEFT

        pStroke.color = paperLine; pStroke.strokeWidth = 0.8f * dp
        canvas.drawLine(rect.left + 10f * dp, rect.top + 31f * dp, rect.right - 10f * dp, rect.top + 31f * dp, pStroke)

        val legReserve = if (spec.pngLegend) 18f * dp else 6f * dp
        val treeRect = RectF(rect.left + 12f * dp, rect.top + 35f * dp, rect.right - 12f * dp, rect.bottom - legReserve)
        drawMiniTreeDiagram(canvas, treeRect, dp, false, paperRule, paperLine, dark)

        if (spec.pngLegend) {
            canvas.drawLine(rect.left + 10f * dp, rect.bottom - 16f * dp, rect.right - 10f * dp, rect.bottom - 16f * dp, pStroke)
            pText.apply { color = paperMuted; textSize = 6.2f * dp; textAlign = Paint.Align.CENTER }
            canvas.drawText("— Bio    -- Adoptive    = Marriage    † Memorial", rect.centerX(), rect.bottom - 5.5f * dp, pText)
            pText.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawFanSpecimen(
        canvas: Canvas, w: Float, h: Float, dp: Float,
        paperBg: Int, paperInk: Int, paperMuted: Int, paperRule: Int, paperLine: Int, dark: Boolean
    ) {
        val cardW = min(w * 0.64f, 194f * dp)
        val cardH = min(h - 10f * dp, 146f * dp)
        val rect = RectF((w - cardW) * 0.5f, (h - cardH) * 0.5f, (w + cardW) * 0.5f, (h + cardH) * 0.5f)
        drawCardWithShadow(canvas, rect, 10f * dp, dp, paperBg, paperLine)

        pText.apply { color = paperInk; textSize = 9f * dp; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        val degTxt = "${spec.fanShape.degrees.toInt()}°"
        val titleFit = TextUtils.ellipsize("${spec.treeName} · $degTxt", TextPaint(pText), cardW - 18f * dp, TextUtils.TruncateAt.END).toString()
        canvas.drawText(titleFit, rect.centerX(), rect.top + 15f * dp, pText)

        val sweep = spec.fanShape.degrees
        val centerOffsetY = if (sweep <= 185f) 16f * dp else if (sweep <= 260f) 6f * dp else 0f
        val rMax = min(cardW - 36f * dp, cardH - 46f * dp) * 0.48f
        drawMiniFanWheel(canvas, rect.centerX(), rect.centerY() + centerOffsetY, rMax, dp, sweep, spec.fanLens, paperRule, paperBg, dark)

        val focusTxt = if (spec.fanMode == FanMode.ANCESTOR_WHEEL) "Ancestor Wheel" else "Whole Clan"
        pText.apply { color = paperMuted; textSize = 6.3f * dp; typeface = Typeface.DEFAULT; textAlign = Paint.Align.CENTER }
        canvas.drawText("$focusTxt · Lens: ${spec.fanLens.label}", rect.centerX(), rect.bottom - 7f * dp, pText)
        pText.textAlign = Paint.Align.LEFT
    }

    private fun drawGedcomSpecimen(canvas: Canvas, w: Float, h: Float, dp: Float) {
        val cardW = min(w * 0.78f, 240f * dp)
        val cardH = min(h - 12f * dp, 140f * dp)
        val rect = RectF((w - cardW) * 0.5f, (h - cardH) * 0.5f, (w + cardW) * 0.5f, (h + cardH) * 0.5f)
        drawCardWithShadow(canvas, rect, 10f * dp, dp, Color.parseColor("#1A1816"), Color.parseColor("#2E2A25"))

        val gold = Color.parseColor("#D98A4E")
        val mint = Color.parseColor("#5FA882")
        val blue = Color.parseColor("#7AB8F5")
        val ink = Color.parseColor("#F2EDE6")
        val mono = Typeface.MONOSPACE

        val x = rect.left + 12f * dp
        var y = rect.top + 18f * dp
        val lh = 15.5f * dp

        pText.apply { typeface = Typeface.create(mono, Typeface.BOLD); textSize = 8.2f * dp; color = gold }
        canvas.drawText("0 HEAD · GEDCOM 5.5.1 Strict", x, y, pText); y += lh

        pText.apply { typeface = mono; color = mint }
        canvas.drawText("1 SUBM @SUBM1@ · CHAR UTF-8", x, y, pText); y += lh

        pText.color = blue
        canvas.drawText("0 @I1@ INDI  (MAIDEN + _MARNM)", x, y, pText); y += lh

        pText.color = ink
        canvas.drawText("2 DATE 18 MAR 1890", x, y, pText); y += lh

        pText.color = gold
        canvas.drawText("1 FAMC @F1@ · 2 PEDI adopted", x, y, pText); y += lh

        pText.color = mint
        canvas.drawText(if (spec.protectLiving) "1 RESN privacy  (Living masked)" else "1 NOTE Biography · CONT/CONC", x, y, pText)
    }

    private fun drawCsvSpecimen(
        canvas: Canvas, w: Float, h: Float, dp: Float,
        paperBg: Int, paperInk: Int, paperMuted: Int, paperRule: Int, paperLine: Int, sage: Int
    ) {
        val cardW = min(w * 0.78f, 240f * dp)
        val cardH = min(h - 12f * dp, 138f * dp)
        val rect = RectF((w - cardW) * 0.5f, (h - cardH) * 0.5f, (w + cardW) * 0.5f, (h + cardH) * 0.5f)
        drawCardWithShadow(canvas, rect, 10f * dp, dp, paperBg, paperLine)

        val x = rect.left + 12f * dp
        val right = rect.right - 12f * dp
        pText.apply { color = paperRule; textSize = 7f * dp; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText("UTF-8 EXCEL-SAFE · 39 COLUMNS", x, rect.top + 16f * dp, pText)

        var y = rect.top + 32f * dp
        pText.apply { color = paperInk; textSize = 7.2f * dp; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText("Gen", x, y, pText)
        canvas.drawText("Full Name", x + 32f * dp, y, pText)
        canvas.drawText("Status", x + 124f * dp, y, pText)
        canvas.drawText("Notes", right - 34f * dp, y, pText)
        y += 5f * dp
        pStroke.color = paperRule; pStroke.strokeWidth = 1f * dp
        canvas.drawLine(x, y, right, y, pStroke)

        val rows = listOf(
            arrayOf("G1", "Alejandro Bugarin Sr.", "1890–1974", "Yes"),
            arrayOf("G2", "Jose A. Bugarin Sr.", "Remarried", "Yes"),
            arrayOf("G4", if (spec.protectLiving) "Living Kin" else "Antonio R. Bugarin", if (spec.protectLiving) "Protected" else "Living", "RA10173")
        )
        pStroke.color = paperLine; pStroke.strokeWidth = 0.7f * dp
        rows.forEachIndexed { i, r ->
            y += 20f * dp
            pText.apply { color = paperMuted; textSize = 7.2f * dp; typeface = Typeface.DEFAULT }
            canvas.drawText(r[0], x, y, pText)
            pText.apply { color = paperInk; typeface = Typeface.DEFAULT_BOLD }
            canvas.drawText(TextUtils.ellipsize(r[1], TextPaint(pText), 86f * dp, TextUtils.TruncateAt.END).toString(), x + 32f * dp, y, pText)
            pText.apply { color = if (i == 2) sage else paperMuted; typeface = Typeface.DEFAULT }
            canvas.drawText(r[2], x + 124f * dp, y, pText)
            canvas.drawText(r[3], right - 34f * dp, y, pText)
            if (i < rows.lastIndex) canvas.drawLine(x, y + 6f * dp, right, y + 6f * dp, pStroke)
        }
    }

    private fun drawMiniFanWheel(
        canvas: Canvas, cx: Float, cy: Float, radius: Float, dp: Float,
        sweepDeg: Float, lens: FanColorLens, accent: Int, bgGap: Int, dark: Boolean
    ) {
        val ringColors = when (lens) {
            FanColorLens.VITAL_STATUS -> if (dark) intArrayOf(Color.parseColor("#3B3025"), Color.parseColor("#262B31"), Color.parseColor("#3B3025")) else intArrayOf(Color.parseColor("#F2E0BF"), Color.parseColor("#DFDAD0"), Color.parseColor("#F2E0BF"))
            FanColorLens.BLOODLINE -> if (dark) intArrayOf(Color.parseColor("#273444"), Color.parseColor("#4A3422"), Color.parseColor("#273444")) else intArrayOf(Color.parseColor("#F0DCBA"), Color.parseColor("#ECCFC2"), Color.parseColor("#F0DCBA"))
            else -> if (dark) intArrayOf(Color.parseColor("#3B3025"), Color.parseColor("#273444"), Color.parseColor("#3F2A32")) else intArrayOf(Color.parseColor("#F2E0BF"), Color.parseColor("#EDD6C0"), Color.parseColor("#E3D5E8"))
        }

        val startDeg = -90f - sweepDeg * 0.5f
        val radii = floatArrayOf(radius, radius * 0.72f, radius * 0.45f)
        for (i in radii.indices) {
            val r = radii[i]
            tmpRect.set(cx - r, cy - r, cx + r, cy + r)
            pFill.color = ringColors[i % ringColors.size]
            if (sweepDeg >= 355f) {
                canvas.drawCircle(cx, cy, r, pFill)
            } else {
                canvas.drawArc(tmpRect, startDeg, sweepDeg, true, pFill)
            }
            pStroke.color = bgGap; pStroke.strokeWidth = 1.2f * dp
            if (sweepDeg >= 355f) {
                canvas.drawCircle(cx, cy, r, pStroke)
            } else {
                canvas.drawArc(tmpRect, startDeg, sweepDeg, true, pStroke)
            }
        }

        // Spokes
        val spokeCount = if (sweepDeg >= 355f) 12 else 7
        val rInner = radius * 0.24f
        pStroke.color = bgGap; pStroke.strokeWidth = 0.9f * dp
        for (s in 0..spokeCount) {
            val aDeg = startDeg + (sweepDeg * s / spokeCount.toFloat())
            val rad = Math.toRadians(aDeg.toDouble())
            canvas.drawLine(
                cx + (rInner * cos(rad)).toFloat(),
                cy + (rInner * sin(rad)).toFloat(),
                cx + (radius * cos(rad)).toFloat(),
                cy + (radius * sin(rad)).toFloat(),
                pStroke
            )
        }

        // Center medallion
        pFill.color = bgGap
        canvas.drawCircle(cx, cy, rInner, pFill)
        pStroke.color = accent; pStroke.strokeWidth = 1.6f * dp
        canvas.drawCircle(cx, cy, rInner, pStroke)
        pFill.color = accent
        canvas.drawCircle(cx, cy, 2.5f * dp, pFill)
    }

    private fun drawMiniTreeDiagram(
        canvas: Canvas, area: RectF, dp: Float, tiled: Boolean,
        accent: Int, border: Int, dark: Boolean
    ) {
        val nodeFill = if (dark) Color.parseColor("#1A1816") else Color.parseColor("#FFFDF8")
        val adoptCol = if (dark) Color.parseColor("#6BB0F8") else Color.parseColor("#2B5B84")

        if (tiled) {
            val pGrid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = adoptCol; strokeWidth = 0.9f * dp
                pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
            }
            canvas.drawLine(area.centerX(), area.top, area.centerX(), area.bottom, pGrid)
            canvas.drawLine(area.left, area.centerY(), area.right, area.centerY(), pGrid)
        }

        val cx = area.centerX()
        val y1 = area.top + area.height() * 0.16f
        val y2 = area.top + area.height() * 0.52f
        val y3 = area.top + area.height() * 0.85f
        val span = area.width() * 0.34f

        pStroke.color = accent; pStroke.strokeWidth = 1.2f * dp; pStroke.pathEffect = null
        canvas.drawLine(cx - span * 0.36f, y1, cx + span * 0.36f, y1, pStroke)
        val stemMid = (y1 + y2) * 0.5f
        canvas.drawLine(cx, y1, cx, stemMid, pStroke)
        canvas.drawLine(cx - span, stemMid, cx, stemMid, pStroke)
        canvas.drawLine(cx - span, stemMid, cx - span, y2, pStroke)
        canvas.drawLine(cx, stemMid, cx, y2, pStroke)

        val pAdopt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = adoptCol; style = Paint.Style.STROKE; strokeWidth = 1.1f * dp
            pathEffect = DashPathEffect(floatArrayOf(3f * dp, 2f * dp), 0f)
        }
        canvas.drawLine(cx, stemMid, cx + span, stemMid, pAdopt)
        canvas.drawLine(cx + span, stemMid, cx + span, y2, pAdopt)

        val gMid = (y2 + y3) * 0.5f
        canvas.drawLine(cx - span, y2, cx - span, gMid, pStroke)
        canvas.drawLine(cx - span * 1.28f, gMid, cx - span * 0.72f, gMid, pStroke)
        canvas.drawLine(cx - span * 1.28f, gMid, cx - span * 1.28f, y3, pStroke)
        canvas.drawLine(cx - span * 0.72f, gMid, cx - span * 0.72f, y3, pStroke)

        canvas.drawLine(cx, y2, cx, gMid, pStroke)
        canvas.drawLine(cx - span * 0.28f, gMid, cx + span * 0.28f, gMid, pStroke)
        canvas.drawLine(cx - span * 0.28f, gMid, cx - span * 0.28f, y3, pStroke)
        canvas.drawLine(cx + span * 0.28f, gMid, cx + span * 0.28f, y3, pStroke)

        val nw = (area.width() * 0.16f).coerceIn(16f * dp, 34f * dp)
        val nh = (area.height() * 0.17f).coerceIn(8f * dp, 15f * dp)

        fun drawBox(bx: Float, by: Float, strokeCol: Int) {
            tmpRect.set(bx - nw * 0.5f, by - nh * 0.5f, bx + nw * 0.5f, by + nh * 0.5f)
            pFill.color = nodeFill
            canvas.drawRoundRect(tmpRect, 3f * dp, 3f * dp, pFill)
            pStroke.color = strokeCol; pStroke.strokeWidth = 1.1f * dp; pStroke.pathEffect = null
            canvas.drawRoundRect(tmpRect, 3f * dp, 3f * dp, pStroke)
        }

        drawBox(cx - span * 0.42f, y1, accent)
        drawBox(cx + span * 0.42f, y1, accent)
        drawBox(cx - span, y2, border)
        drawBox(cx, y2, border)
        drawBox(cx + span, y2, adoptCol)
        drawBox(cx - span * 1.28f, y3, border)
        drawBox(cx - span * 0.72f, y3, border)
        drawBox(cx - span * 0.28f, y3, border)
        drawBox(cx + span * 0.28f, y3, border)
    }
}
