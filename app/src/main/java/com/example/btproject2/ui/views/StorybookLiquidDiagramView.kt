package com.example.btproject2.ui.views

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.StorybookChapterKind
import com.example.btproject2.engine.StorybookDiagramSpec
import com.example.btproject2.models.Person
import com.example.btproject2.utils.ThemePreferences
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Handcrafted 60fps Living Liquid-Flow Diagram Canvas for the Bloodline Storybook.
 *
 * Matches the 340x224 logical viewport of the approved editorial prototype 1-to-1:
 * - GEN horizontal alternating bands & hairlines
 * - Smooth rounded pipes with translucent water aura, solid liquid core & continuous forward shimmer
 * - Glowing traveling droplet orb + expanding concentric arrival ripples
 * - Visual liquid stream-width halving across the 4th-degree boundary
 * - Breathing pink marriage heart & marching dash bridge
 * - Medallion tap hit-testing -> inspects the tapped relative
 */
class StorybookLiquidDiagramView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val LOGICAL_W = 340f
        private const val LOGICAL_H = 224f
    }

    var onNodeTapped: ((personId: String) -> Unit)? = null

    private data class MedNode(
        val id: String,
        val cx: Float,
        val cy: Float,
        val r: Float,
        val initials: String,
        val isFemale: Boolean,
        val isNeutralGender: Boolean,
        val name: String,
        val role: String,
        val highlight: Boolean = false,
        val dim: Boolean = false,
        val photoBase64: String = "",
        val isLiving: Boolean = true
    )

    private data class PipeLeg(
        val path: Path,
        val measure: PathMeasure,
        val length: Float,
        val wCore: Float,
        val wAura: Float,
        val isMarriage: Boolean,
        val targetId: String?,
        var rippled: Boolean = false
    )

    private data class BandGuide(
        val top: Float,
        val bottom: Float,
        val shaded: Boolean,
        val topDivider: Boolean,
        val label: String?,
        val labelY: Float
    )

    private data class RippleAnim(
        val cx: Float,
        val cy: Float,
        val startMs: Long,
        val isMarriage: Boolean
    )

    private var spec: StorybookDiagramSpec? = null
    private val nodes = ArrayList<MedNode>(10)
    private val legs = ArrayList<PipeLeg>(6)
    private val bands = ArrayList<BandGuide>(4)
    private val coupleBars = ArrayList<FloatArray>(2) // [x1, y1, x2, y2, heartX, heartY, heartR, filledRoseHeart(0/1)]
    private val ripples = ArrayList<RippleAnim>(6)
    private val scratchPath = Path()
    private val heartPath = Path()
    private val dropletPos = FloatArray(2)
    private val dropletTan = FloatArray(2)

    private var showCoverConcentric = false
    private var isExtendedCascade = false
    private var isMarriageDiagram = false
    private var badgeTopLeftText: String? = null
    private var marriageClanNoteText: String? = null

    private var animStartWallMs: Long = 0L
    private var legDurationMs: Float = 520f
    private var totalAnimMs: Float = 520f
    private var hasMarriageHeartAtCenter = false
    private var marriageHeartX = 170f
    private var marriageHeartY = 94f

    // Logical-to-View transform cache
    private var vpScale = 1f
    private var vpOffsetX = 0f
    private var vpOffsetY = 0f

    // Exact Theme Tokens matching prototype Light Linen & Dark Forest
    private var isDark = false
    private var cCanvasBg = Color.parseColor("#EFECE4")
    private var cBandAlt = Color.argb(14, 164, 128, 86)
    private var cBorderHair = Color.parseColor("#EAE4D9")
    private var cSurface = Color.parseColor("#FFFFFF")
    private var cSurfaceSoft = Color.parseColor("#F8F6F1")
    private var cInk = Color.parseColor("#1F1D1A")
    private var cInk3 = Color.parseColor("#837C73")
    private var cAccent = Color.parseColor("#A94D0B")
    private var cAccentDeep = Color.parseColor("#7B3606")
    private var cPipeIdle = Color.parseColor("#D6CFC1")
    private var cWaterCore = Color.parseColor("#B45309")
    private var cWaterCrest = Color.parseColor("#FBBF24")
    private var cWaterAura = Color.argb(51, 180, 83, 9)
    private var cWaterDrop = Color.parseColor("#FEF3C7")
    private var cMaleRing = Color.parseColor("#2B5B84")
    private var cMaleFill = Color.parseColor("#EFF6FC")
    private var cMaleInk = Color.parseColor("#1D4363")
    private var cFemaleRing = Color.parseColor("#B84A70")
    private var cFemaleFill = Color.parseColor("#FDF1F5")
    private var cFemaleInk = Color.parseColor("#8C2B4E")
    private var cMarriageAura = Color.argb(56, 184, 74, 112)
    private var cDimRing = Color.parseColor("#CFC8BA")
    private var cDimInk = Color.parseColor("#928B81")
    private var cSeparatorRim = Color.WHITE

    // Zero-alloc pre-built Paints
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pBmpNormal = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pBmpDim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 150 }
    private val pBmpDeceased = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    private val pBmpDeceasedDim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 140
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    private val tempPhotoRect = RectF()
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pPipe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val pLeftText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
    }
    private val pillRect = RectF()
    private val dashedConcentric = DashPathEffect(floatArrayOf(4f, 4f), 0f)
    private val dashedShort = DashPathEffect(floatArrayOf(3f, 3f), 0f)
    private val dashedMarriageIdle = DashPathEffect(floatArrayOf(5f, 5f), 0f)
    private val shimmerEffects = Array(16) { idx ->
        DashPathEffect(floatArrayOf(11f, 21f), -idx * 2f)
    }
    private val marchEffects = Array(11) { idx ->
        DashPathEffect(floatArrayOf(6f, 5f), -idx * 1f)
    }

    private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (vpScale <= 0f) return false
            val lx = (e.x - vpOffsetX) / vpScale
            val ly = (e.y - vpOffsetY) / vpScale
            var bestNode: MedNode? = null
            var bestDist = Float.MAX_VALUE
            for (n in nodes) {
                if (n.id.isBlank()) continue
                val d = hypot((lx - n.cx).toDouble(), (ly - n.cy).toDouble()).toFloat()
                if (d <= n.r + 12f && d < bestDist) {
                    bestDist = d
                    bestNode = n
                }
            }
            if (bestNode != null) {
                pulseNode(bestNode.id)
                onNodeTapped?.invoke(bestNode.id)
                return true
            }
            return false
        }
    })

    init {
        updateThemeColors()
    }

    fun updateThemeColors() {
        isDark = ThemePreferences.isDarkTheme(context)
        if (isDark) {
            cCanvasBg = Color.parseColor("#0D0C0B")
            cBandAlt = Color.argb(12, 217, 138, 78)
            cBorderHair = Color.parseColor("#24211D")
            cSurface = Color.parseColor("#1A1816")
            cSurfaceSoft = Color.parseColor("#141210")
            cInk = Color.parseColor("#F2EDE6")
            cInk3 = Color.parseColor("#746B62")
            cAccent = Color.parseColor("#D98A4E")
            cAccentDeep = Color.parseColor("#E9AE7D")
            cPipeIdle = Color.parseColor("#2E2A25")
            cWaterCore = Color.parseColor("#D98A4E")
            cWaterCrest = Color.parseColor("#F0C18C")
            cWaterAura = Color.argb(66, 217, 138, 78)
            cWaterDrop = Color.parseColor("#FFF4E6")
            val mSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = true)
            val fSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Female", isLiving = true, isDark = true)
            cMaleRing = mSpec.ring
            cMaleFill = mSpec.fill
            cMaleInk = mSpec.ink
            cFemaleRing = fSpec.ring
            cFemaleFill = fSpec.fill
            cFemaleInk = fSpec.ink
            cSeparatorRim = mSpec.separatorRim
            cMarriageAura = Color.argb(60, 201, 120, 147)
            cDimRing = Color.parseColor("#342F2A")
            cDimInk = Color.parseColor("#746B62")
        } else {
            cCanvasBg = Color.parseColor("#EFECE4")
            cBandAlt = Color.argb(14, 164, 128, 86)
            cBorderHair = Color.parseColor("#EAE4D9")
            cSurface = Color.parseColor("#FFFFFF")
            cSurfaceSoft = Color.parseColor("#F8F6F1")
            cInk = Color.parseColor("#1F1D1A")
            cInk3 = Color.parseColor("#837C73")
            cAccent = Color.parseColor("#A94D0B")
            cAccentDeep = Color.parseColor("#7B3606")
            cPipeIdle = Color.parseColor("#D6CFC1")
            cWaterCore = Color.parseColor("#B45309")
            cWaterCrest = Color.parseColor("#FBBF24")
            cWaterAura = Color.argb(51, 180, 83, 9)
            cWaterDrop = Color.parseColor("#FEF3C7")
            val mSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = false)
            val fSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Female", isLiving = true, isDark = false)
            cMaleRing = mSpec.ring
            cMaleFill = mSpec.fill
            cMaleInk = mSpec.ink
            cFemaleRing = fSpec.ring
            cFemaleFill = fSpec.fill
            cFemaleInk = fSpec.ink
            cSeparatorRim = mSpec.separatorRim
            cMarriageAura = Color.argb(56, 184, 74, 112)
            cDimRing = Color.parseColor("#CFC8BA")
            cDimInk = Color.parseColor("#928B81")
        }
        invalidate()
    }

    fun setDiagram(newSpec: StorybookDiagramSpec) {
        this.spec = newSpec
        rebuildScene(newSpec)
        replayAnimation()
    }

    fun replayAnimation() {
        ripples.clear()
        for (leg in legs) leg.rippled = false
        animStartWallMs = System.currentTimeMillis()
        legDurationMs = if (legs.size > 3) 420f else 540f
        totalAnimMs = (legs.size.coerceAtLeast(1)) * legDurationMs
        postInvalidateOnAnimation()
    }

    fun pulseNode(personId: String) {
        val node = nodes.firstOrNull { it.id == personId } ?: return
        ripples.add(
            RippleAnim(
                cx = node.cx,
                cy = node.cy,
                startMs = System.currentTimeMillis(),
                isMarriage = isMarriageDiagram || node.dim
            )
        )
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return tapDetector.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        ripples.clear()
    }

    private fun personInitials(p: Person?): String {
        if (p == null) return "?"
        return listOfNotNull(
            p.firstName.trim().firstOrNull()?.uppercaseChar(),
            p.lastName.trim().firstOrNull()?.uppercaseChar()
        ).joinToString("").ifEmpty { "?" }
    }

    private fun shortName(p: Person?): String {
        if (p == null) return ""
        return p.firstName.trim().ifBlank { p.lastName.trim() }.take(11)
    }

    private fun isFemale(p: Person?): Boolean = p?.gender.equals("Female", ignoreCase = true)
    private fun isNeutralGender(p: Person?): Boolean =
        !isFemale(p) && !(p?.gender.equals("Male", ignoreCase = true))

    private fun addNode(
        id: String,
        cx: Float,
        cy: Float,
        r: Float,
        ini: String,
        isFem: Boolean,
        isNeut: Boolean,
        name: String,
        role: String,
        highlight: Boolean = false,
        dim: Boolean = false,
        photoBase64: String = "",
        isLiving: Boolean = true
    ) {
        nodes.add(MedNode(id, cx, cy, r, ini, isFem, isNeut, name, role, highlight, dim, photoBase64, isLiving))
    }

    private fun addPersonNode(
        p: Person,
        cx: Float,
        cy: Float,
        r: Float,
        role: String,
        highlight: Boolean = false,
        dim: Boolean = false,
        clickableId: String = p.id,
        nameOverride: String? = null
    ) {
        addNode(
            id = clickableId,
            cx = cx,
            cy = cy,
            r = r,
            ini = personInitials(p),
            isFem = isFemale(p),
            isNeut = isNeutralGender(p),
            name = nameOverride ?: shortName(p),
            role = role,
            highlight = highlight,
            dim = dim,
            photoBase64 = p.photoBase64,
            isLiving = p.isLiving
        )
    }

    private fun addLeg(
        path: Path,
        wCore: Float = 2.6f,
        wAura: Float = 7.6f,
        isMarriage: Boolean = false,
        targetId: String? = null
    ) {
        val pm = PathMeasure(path, false)
        legs.add(PipeLeg(path, pm, pm.length, wCore, wAura, isMarriage, targetId, false))
    }

    private fun rebuildScene(s: StorybookDiagramSpec) {
        nodes.clear()
        legs.clear()
        bands.clear()
        coupleBars.clear()
        ripples.clear()
        showCoverConcentric = false
        isExtendedCascade = false
        isMarriageDiagram = false
        hasMarriageHeartAtCenter = false
        badgeTopLeftText = null
        marriageClanNoteText = null

        when (s.kind) {
            StorybookChapterKind.OVERVIEW -> buildOverview(s)
            StorybookChapterKind.DIRECT_50 -> buildDirect50(s)
            StorybookChapterKind.CLOSE_25_12 -> buildClose25_12(s)
            StorybookChapterKind.EXTENDED_5_PLUS -> buildExtended5Plus(s)
            StorybookChapterKind.MARRIAGE -> buildMarriage(s)
        }
    }

    private fun drawVectorHeart(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        val s = radius * 0.62f
        heartPath.reset()
        heartPath.moveTo(cx, cy + s * 0.92f)
        heartPath.cubicTo(cx - s * 1.45f, cy + s * 0.05f, cx - s * 1.05f, cy - s * 1.05f, cx, cy - s * 0.25f)
        heartPath.cubicTo(cx + s * 1.05f, cy - s * 1.05f, cx + s * 1.45f, cy + s * 0.05f, cx, cy + s * 0.92f)
        heartPath.close()
        pFill.color = color
        canvas.drawPath(heartPath, pFill)
    }

    private fun buildOverview(s: StorybookDiagramSpec) {
        showCoverConcentric = true
        badgeTopLeftText = s.headerBadgeText
        val cx = 170f
        val focal = s.focal
        val hasParents = s.father != null || s.mother != null
        val cy = if (!hasParents && s.children.isNotEmpty()) 92f else 98f

        if (!hasParents && s.children.isNotEmpty()) {
            // Married-in parent radiance map (Lorraine style: zero text overlap under Focus medallion!)
            val displayedKids = s.children.take(3)
            val xs = when (displayedKids.size) {
                1 -> listOf(170f)
                2 -> listOf(128f, 212f)
                else -> listOf(96f, 170f, 244f)
            }
            val ys = when (displayedKids.size) {
                1 -> listOf(166f)
                2 -> listOf(158f, 158f)
                else -> listOf(152f, 168f, 152f)
            }
            displayedKids.forEachIndexed { i, child ->
                val tx = xs[i]
                val ty = ys[i]
                val p = if (abs(tx - cx) < 1f) {
                    // Start cleanly below "Focus" caption (cy + 21 + 19.5 = cy + 40.5 -> cy + 43)
                    Path().apply { moveTo(cx, cy + 43f); lineTo(tx, ty - 15f) }
                } else {
                    val ctrlX = if (tx < cx) 128f else 212f
                    Path().apply { moveTo(cx, cy); quadTo(ctrlX, 96f, tx, ty) }
                }
                addLeg(p, 2.3f, 6.8f, false, child.id)
                addPersonNode(child, tx, ty, 15f, "50%")
            }
            s.spouse?.let { sp ->
                val p = Path().apply { moveTo(cx + 22f, cy); lineTo(266f, cy) }
                addLeg(p, 2.3f, 6.8f, true, sp.id)
                coupleBars.add(floatArrayOf(cx + 22f, cy, 266f, cy, 224f, cy, 7.5f, 1f))
                addPersonNode(sp, 268f, cy, 15f, "Spouse · 0%", dim = true)
            }
        } else {
            // Balanced multi-gen radiance map (clear margins above parents & below child)
            s.father?.let { dad ->
                val p = Path().apply { moveTo(cx, cy - 20f); quadTo(140f, 58f, 114f, 40f) }
                addLeg(p, 2.3f, 6.8f, false, dad.id)
                addPersonNode(dad, 114f, 40f, 15f, "Father · 50%")
            }
            s.mother?.let { mom ->
                val p = Path().apply { moveTo(cx, cy - 20f); quadTo(200f, 58f, 226f, 40f) }
                addLeg(p, 2.3f, 6.8f, false, mom.id)
                addPersonNode(mom, 226f, 40f, 15f, "Mother · 50%")
            }
            s.siblings.firstOrNull()?.let { sib ->
                val role = if (isFemale(sib)) "Sister · 50%" else "Brother · 50%"
                val p = Path().apply { moveTo(cx - 20f, cy); quadTo(112f, cy, 72f, cy) }
                addLeg(p, 2.3f, 6.8f, false, sib.id)
                addPersonNode(sib, 72f, cy, 15f, role)
            }
            s.children.firstOrNull()?.let { ch ->
                val role = if (isFemale(ch)) "Daughter · 50%" else "Son · 50%"
                // Start cleanly below "Focus" caption so water never slices through text
                val p = Path().apply { moveTo(cx, cy + 43f); lineTo(cx, 155f) }
                addLeg(p, 2.3f, 6.8f, false, ch.id)
                addPersonNode(ch, cx, 170f, 15f, role)
            } ?: run {
                s.overviewExtras.firstOrNull { ex ->
                    ex.person.id != s.father?.id &&
                        ex.person.id != s.mother?.id &&
                        ex.person.id != s.siblings.firstOrNull()?.id &&
                        ex.person.id != s.spouse?.id
                }?.let { ex ->
                    val p = Path().apply { moveTo(cx, cy + 43f); lineTo(cx, 155f) }
                    addLeg(p, 2.3f, 6.8f, false, ex.person.id)
                    addPersonNode(ex.person, cx, 170f, 15f, ex.bloodPercentText)
                }
            }
            s.spouse?.let { sp ->
                val p = Path().apply { moveTo(cx + 22f, cy); lineTo(268f, cy) }
                addLeg(p, 2.3f, 6.8f, true, sp.id)
                coupleBars.add(floatArrayOf(cx + 22f, cy, 268f, cy, 222f, cy, 7.5f, 1f))
                addPersonNode(sp, 268f, cy, 15f, "Spouse · 0%", dim = true)
            }
        }
        addPersonNode(focal, cx, cy, 21f, "Focus", highlight = true, clickableId = "")
    }

    private fun buildDirect50(s: StorybookDiagramSpec) {
        val focal = s.focal
        val hasParents = s.father != null || s.mother != null
        val fg = s.focusGenNumber

        if (!hasParents && s.children.isNotEmpty()) {
            // 2-tier fan down layout (top GEN label cleanly placed below Replay pill at y=42)
            bands.add(BandGuide(0f, 102f, false, false, "GEN $fg", 42f))
            bands.add(BandGuide(102f, 224f, true, true, "GEN ${fg + 1}", 117f))

            val focalX = if (s.spouse != null) 132f else 170f
            val actualOriginX = if (s.spouse != null) 176f else focalX

            if (s.spouse != null) {
                coupleBars.add(floatArrayOf(148f, 43f, 204f, 43f, 176f, 43f, 7.5f, 0f))
            }

            val shownKids = s.children.take(4)
            val xs = when (shownKids.size) {
                1 -> listOf(170f)
                2 -> listOf(122f, 218f)
                3 -> listOf(96f, 170f, 244f)
                else -> listOf(82f, 146f, 210f, 274f)
            }
            shownKids.forEachIndexed { idx, child ->
                val tx = xs[idx]
                val p = Path().apply {
                    moveTo(actualOriginX, 50f)
                    if (abs(tx - actualOriginX) < 4f) {
                        lineTo(tx, 126f)
                    } else {
                        val dir = if (tx < actualOriginX) -1f else 1f
                        lineTo(actualOriginX, 86f)
                        quadTo(actualOriginX, 94f, actualOriginX + dir * 8f, 94f)
                        lineTo(tx - dir * 8f, 94f)
                        quadTo(tx, 94f, tx, 102f)
                        lineTo(tx, 126f)
                    }
                }
                addLeg(p, 2.4f, 7.2f, false, child.id)
                val extra = s.children.size - 4
                val isLastOfMore = idx == 3 && extra > 0
                val nm = if (isLastOfMore) "${shortName(child)} +$extra" else shortName(child)
                val rl = if (isLastOfMore) "All 50%" else "50%"
                addPersonNode(child, tx, 144f, 15f, rl, nameOverride = nm)
            }

            addPersonNode(focal, focalX, 43f, 16f, "You", highlight = true, clickableId = "")
            s.spouse?.let { sp ->
                addPersonNode(sp, 220f, 43f, 15f, "Spouse", dim = true)
            }
            return
        }

        // 3-tier multi-generation direct circle (clean vertical gaps — pipes never touch "You"!)
        bands.add(BandGuide(0f, 74f, false, false, "GEN ${(fg - 1).coerceAtLeast(1)}", 42f))
        bands.add(BandGuide(74f, 151f, true, true, "GEN $fg", 90f))
        bands.add(BandGuide(151f, 224f, false, true, "GEN ${fg + 1}", 166f))

        val sib = s.siblings.firstOrNull()
        val hasSib = sib != null
        val focalX = if (hasSib) 144f else 176f
        val unionX = if (s.father != null && s.mother != null) 192f else 176f

        if (s.father != null && s.mother != null) {
            coupleBars.add(floatArrayOf(158f, 30f, 226f, 30f, 192f, 30f, 7.5f, 0f))
            addPersonNode(s.father, 144f, 30f, 14f, "Father · 50%")
            addPersonNode(s.mother, 240f, 30f, 14f, "Mother · 50%")
        } else {
            (s.father ?: s.mother)?.let { singleParent ->
                addPersonNode(singleParent, unionX, 30f, 14f, "Parent · 50%")
            }
        }

        if (hasParents) {
            val pFocus = Path().apply {
                moveTo(unionX, 38f)
                if (abs(focalX - unionX) < 3f) {
                    lineTo(focalX, 86f)
                } else {
                    lineTo(unionX, 66f)
                    quadTo(unionX, 74f, unionX - 8f, 74f)
                    lineTo(focalX + 8f, 74f)
                    quadTo(focalX, 74f, focalX, 82f)
                    lineTo(focalX, 86f)
                }
            }
            addLeg(pFocus, 2.6f, 7.6f, false, focal.id)
        }

        if (sib != null) {
            val pSib = Path().apply {
                moveTo(unionX, 38f)
                lineTo(unionX, 66f)
                quadTo(unionX, 74f, unionX + 8f, 74f)
                lineTo(236f, 74f)
                quadTo(244f, 74f, 244f, 82f)
                lineTo(244f, 86f)
            }
            addLeg(pSib, 2.6f, 7.6f, false, sib.id)
            val sibRole = if (isFemale(sib)) "Sister · 50%" else "Brother · 50%"
            addPersonNode(sib, 244f, 102f, 14f, sibRole)
        }

        s.children.firstOrNull()?.let { ch ->
            // Start cleanly BELOW "You" label (102 + 15 + 19.5 = 136.5 -> pipe 142..163)
            val pChild = Path().apply {
                moveTo(focalX, 142f)
                lineTo(focalX, 163f)
            }
            addLeg(pChild, 2.6f, 7.6f, false, ch.id)
            val childRole = if (isFemale(ch)) "Daughter · 50%" else "Son · 50%"
            addPersonNode(ch, focalX, 179f, 14f, childRole)
        }

        addPersonNode(focal, focalX, 102f, 15f, "You", highlight = true, clickableId = "")
    }

    private fun buildClose25_12(s: StorybookDiagramSpec) {
        val focal = s.focal
        val topGen = (s.focusGenNumber - 2).coerceAtLeast(1)
        bands.add(BandGuide(0f, 78f, false, false, "GEN $topGen", 42f))
        bands.add(BandGuide(78f, 152f, true, true, "GEN ${topGen + 1}", 92f))
        bands.add(BandGuide(152f, 224f, false, true, "GEN ${topGen + 2}", 167f))

        val gp1 = s.gpMale ?: s.gpFemale
        val gp2 = if (s.gpMale != null) s.gpFemale else null
        val parent = s.connectingParent ?: s.father ?: s.mother
        val aunt = s.auntOrUncle
        val cousin = s.firstCousin

        if (gp1 != null && (aunt != null || cousin != null)) {
            // Crisp vertical gaps: pipe 140..162 never touches "Dad · 50%" or "Uncle · 25%"; top bridge at y=69 clears Grandfather/mother (y=58)!
            val pUp1 = Path().apply { moveTo(116f, 162f); lineTo(116f, 140f) }
            addLeg(pUp1, 2.6f, 7.6f, false, parent?.id)

            val pUp2 = Path().apply {
                moveTo(116f, 88f)
                lineTo(116f, 76f)
                quadTo(116f, 69f, 124f, 69f)
                lineTo(172f, 69f)
                quadTo(180f, 69f, 180f, 61f)
                lineTo(180f, 35f)
            }
            addLeg(pUp2, 2.6f, 7.6f, false, gp1.id)

            val pDownAunt = Path().apply {
                moveTo(180f, 35f)
                lineTo(180f, 61f)
                quadTo(180f, 69f, 188f, 69f)
                lineTo(236f, 69f)
                quadTo(244f, 69f, 244f, 76f)
                lineTo(244f, 88f)
            }
            addLeg(pDownAunt, 2.6f, 7.6f, false, aunt?.id ?: cousin?.id)

            if (cousin != null) {
                val pDownCousin = Path().apply { moveTo(244f, 140f); lineTo(244f, 162f) }
                addLeg(pDownCousin, 2.0f, 6.2f, false, cousin.id)
                addPersonNode(cousin, 244f, 179f, 15f, "1st Csn · 12.5%")
            }

            if (gp2 != null) {
                coupleBars.add(floatArrayOf(148f, 27f, 212f, 27f, 180f, 27f, 7.0f, 0f))
                addPersonNode(gp1, 136f, 27f, 13.5f, if (isFemale(gp1)) "Grandmother" else "Grandfather", highlight = true)
                addPersonNode(gp2, 224f, 27f, 13.5f, if (isFemale(gp2)) "Grandmother" else "Grandfather", highlight = true)
            } else {
                addPersonNode(gp1, 180f, 27f, 13.5f, if (isFemale(gp1)) "Grandmother" else "Grandfather", highlight = true)
            }

            parent?.let { par ->
                val role = if (isFemale(par)) "Mom · 50%" else "Dad · 50%"
                addPersonNode(par, 116f, 104f, 14f, role)
            }
            aunt?.let { au ->
                val role = if (isFemale(au)) "Aunt · 25%" else "Uncle · 25%"
                addPersonNode(au, 244f, 104f, 14f, role)
            }
            addPersonNode(focal, 116f, 179f, 15f, "You", highlight = true, clickableId = "")
        } else {
            val sample = s.closeSampleItem
            val rel = sample?.person
            val goingDown = sample != null && sample.entry.stepsUp == 0
            if (rel != null && goingDown) {
                val mid = parent
                val p1 = Path().apply { moveTo(170f, 68f); lineTo(170f, 88f) }
                val p2 = Path().apply { moveTo(170f, 140f); lineTo(170f, 162f) }
                addLeg(p1, 2.6f, 7.6f, false, mid?.id)
                addLeg(p2, 2.1f, 6.2f, false, rel.id)
                addPersonNode(focal, 170f, 30f, 15f, "You", highlight = true, clickableId = "")
                if (mid != null) addPersonNode(mid, 170f, 104f, 14f, "Child · 50%")
                addPersonNode(rel, 170f, 179f, 15f, "${sample.bloodPercentText} · ${sample.entry.civilDegree}°")
            } else {
                val p1 = Path().apply { moveTo(170f, 162f); lineTo(170f, 140f) }
                val p2 = Path().apply { moveTo(170f, 88f); lineTo(170f, 66f) }
                addLeg(p1, 2.6f, 7.6f, false, parent?.id)
                addLeg(p2, 2.1f, 6.2f, false, (rel ?: gp1)?.id)
                (rel ?: gp1)?.let { topRel ->
                    addPersonNode(topRel, 170f, 30f, 15f, "${sample?.bloodPercentText ?: "25%"}", highlight = true)
                }
                parent?.let { par -> addPersonNode(par, 170f, 104f, 14f, "Parent · 50%") }
                addPersonNode(focal, 170f, 179f, 15f, "You", highlight = true, clickableId = "")
            }
        }
    }

    private fun buildExtended5Plus(s: StorybookDiagramSpec) {
        isExtendedCascade = true
        val ex1 = s.extendedExamples.firstOrNull()
        val ex2 = s.extendedExamples.getOrNull(1)

        val l1 = Path().apply { moveTo(64f, 102f); lineTo(112f, 102f) }
        val l2 = Path().apply { moveTo(112f, 102f); lineTo(166f, 102f) }
        val l3 = Path().apply { moveTo(166f, 102f); lineTo(236f, 102f) }
        addLeg(l1, 4.8f, 12.5f, false, null)
        addLeg(l2, 3.2f, 9.2f, false, null)
        addLeg(l3, 2.0f, 6.2f, false, ex1?.person?.id)
        if (ex2 != null) {
            val l4 = Path().apply { moveTo(236f, 102f); lineTo(294f, 102f) }
            addLeg(l4, 1.4f, 4.5f, false, ex2.person.id)
        }

        // Benchmark reference close-blood medallions (50% -> 25% -> 12.5%)
        addNode("", 54f, 102f, 17f, "50%", false, false, "Dad", "1st Deg", highlight = false, dim = true)
        addNode("", 112f, 102f, 16f, "25%", true, false, "Aunt", "3rd Deg", highlight = false, dim = true)
        addNode("", 166f, 102f, 15f, "12.5%", false, false, "1st Csn", "4th Deg", highlight = false, dim = true)

        ex1?.let { item ->
            val deg = item.entry.civilDegree.coerceAtLeast(5)
            addPersonNode(
                item.person,
                if (ex2 != null) 236f else 264f,
                102f,
                15f,
                "${item.bloodPercentText} · ${deg}°",
                highlight = true
            )
        }
        ex2?.let { item ->
            val deg = item.entry.civilDegree.coerceAtLeast(5)
            addPersonNode(item.person, 294f, 102f, 14f, "${item.bloodPercentText} · ${deg}°", highlight = true)
        }
    }

    private fun buildMarriage(s: StorybookDiagramSpec) {
        isMarriageDiagram = true
        val hasDirectSpouse = s.marriageSpouse != null
        hasMarriageHeartAtCenter = hasDirectSpouse
        marriageHeartX = 170f
        marriageHeartY = 94f

        val bandTitle = if (hasDirectSpouse) "IN-LAW CLAN · 0% BLOOD" else "EXTENDED FAMILY · 0% BLOOD"
        bands.add(BandGuide(148f, 224f, true, true, bandTitle, 164f))
        val sp = s.marriageSpouse ?: s.inLawRepresentative
        marriageClanNoteText = s.headerBadgeText

        val bridge = Path().apply { moveTo(106f, 94f); lineTo(234f, 94f) }
        addLeg(bridge, if (hasDirectSpouse) 2.4f else 1.8f, if (hasDirectSpouse) 8.5f else 6.0f, hasDirectSpouse, sp?.id)

        addPersonNode(s.focal, 104f, 94f, 20f, if (hasDirectSpouse) "You" else "Focus", highlight = true, clickableId = "")
        if (sp != null) {
            val spRole = if (hasDirectSpouse && s.focal.allSpouseIds().contains(sp.id)) {
                val word = if (isFemale(sp)) "Wife" else if (isFemale(s.focal)) "Husband" else "Spouse"
                "$word · 0%"
            } else if (!hasDirectSpouse && (s.focal.hasAdoptiveParent(sp.id) || sp.hasAdoptiveParent(s.focal.id))) {
                "Adoptive · 0%"
            } else {
                "Family Tie · 0%"
            }
            addPersonNode(sp, 236f, 94f, 20f, spRole, highlight = true)
        }

        val rep = s.inLawRepresentative
        if (rep != null && (hasDirectSpouse || rep.id != sp?.id)) {
            addPersonNode(rep, 236f, 180f, 13f, "", highlight = false, dim = true, nameOverride = s.headerBadgeText)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        pFill.color = cCanvasBg
        canvas.drawRect(0f, 0f, w, h, pFill)

        vpScale = min(w / LOGICAL_W, h / LOGICAL_H)
        vpOffsetX = (w - LOGICAL_W * vpScale) * 0.5f
        vpOffsetY = (h - LOGICAL_H * vpScale) * 0.5f

        val nowMs = System.currentTimeMillis()
        val elapsed = (nowMs - animStartWallMs).toFloat().coerceAtLeast(0f)
        val shimmerIdx = ((nowMs / 65L) % shimmerEffects.size).toInt()
        val marchIdx = ((nowMs / 75L) % marchEffects.size).toInt()

        canvas.save()
        canvas.translate(vpOffsetX, vpOffsetY)
        canvas.scale(vpScale, vpScale)

        // 1. Generation Bands & Horizontal Hairlines (fill full horizontal width inside scaled frame)
        val extraLeft = -vpOffsetX / vpScale
        val extraRight = (w - vpOffsetX) / vpScale
        for (b in bands) {
            if (b.shaded) {
                pFill.color = cBandAlt
                canvas.drawRect(extraLeft, b.top, extraRight, b.bottom, pFill)
            }
            if (b.topDivider) {
                pStroke.pathEffect = null
                pStroke.color = cBorderHair
                pStroke.strokeWidth = 1f
                canvas.drawLine(extraLeft, b.top, extraRight, b.top, pStroke)
            }
            if (!b.label.isNullOrBlank()) {
                pLeftText.color = cInk3
                pLeftText.textSize = 7.5f
                pLeftText.typeface = Typeface.DEFAULT_BOLD
                canvas.drawText(b.label, 12f, b.labelY, pLeftText)
            }
        }

        // 2. Special Diagram Chrome (Overview Concentric Circles / Chapter 4 4th-Degree Line / Marriage Labels)
        if (showCoverConcentric) {
            pFill.color = cBandAlt
            canvas.drawCircle(170f, 98f, 50f, pFill)
            pStroke.pathEffect = null
            pStroke.color = cBorderHair
            pStroke.strokeWidth = 1f
            canvas.drawCircle(170f, 98f, 50f, pStroke)
            pStroke.pathEffect = dashedConcentric
            canvas.drawCircle(170f, 98f, 84f, pStroke)
            pStroke.pathEffect = null
            badgeTopLeftText?.let { txt ->
                pLeftText.color = cInk3
                pLeftText.textSize = 7.5f
                pLeftText.typeface = Typeface.DEFAULT_BOLD
                canvas.drawText(txt, 12f, 212f, pLeftText)
            }
        }

        if (isExtendedCascade) {
            pFill.color = cBandAlt
            canvas.drawRect(extraLeft, 0f, 198f, LOGICAL_H, pFill)

            pStroke.color = cAccent
            pStroke.strokeWidth = 1.5f
            pStroke.pathEffect = dashedConcentric
            canvas.drawLine(198f, 36f, 198f, 196f, pStroke)
            pStroke.pathEffect = null

            pText.typeface = Typeface.DEFAULT_BOLD
            pText.textSize = 7.5f
            pText.color = cInk3
            canvas.drawText("CLOSE BLOOD (1°–4°)", 98f, 42f, pText)
            pText.color = cMaleInk
            canvas.drawText("EXTENDED (5°+)", 268f, 42f, pText)

            // Crisp pill label "4th-Degree Line"
            pillRect.set(150f, 186f, 246f, 203f)
            pFill.color = cSurface
            canvas.drawRoundRect(pillRect, 8.5f, 8.5f, pFill)
            pStroke.color = cAccent
            pStroke.strokeWidth = 1f
            canvas.drawRoundRect(pillRect, 8.5f, 8.5f, pStroke)
            pText.color = cAccentDeep
            pText.textSize = 7.5f
            canvas.drawText("4th-Degree Line", 198f, 197.5f, pText)
        }

        if (isMarriageDiagram) {
            pLeftText.color = cInk3
            pLeftText.textSize = 7.5f
            pLeftText.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText(if (hasMarriageHeartAtCenter) "MARRIAGE BRIDGE" else "FAMILY & LEGAL TIES", 14f, 42f, pLeftText)

            if (hasMarriageHeartAtCenter) {
                // Dotted tether to in-law clan node
                pStroke.color = cPipeIdle
                pStroke.strokeWidth = 1.4f
                pStroke.pathEffect = dashedShort
                canvas.drawLine(234f, 114f, 234f, 172f, pStroke)
                pStroke.pathEffect = null
            }

            pText.color = if (hasMarriageHeartAtCenter) cFemaleInk else cInk3
            pText.textSize = 8f
            pText.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("0% SHARED BLOOD", 170f, 68f, pText)
        }

        // 3. Static Horizontal Couple Bars (under pipes & medallions)
        for (cb in coupleBars) {
            pPipe.pathEffect = null
            pPipe.color = cPipeIdle
            pPipe.strokeWidth = 1.5f
            canvas.drawLine(cb[0], cb[1], cb[2], cb[3], pPipe)
        }

        // 4. Pipe Idle Tracks & Animated Liquid Streams + Shimmer + Traveling Droplet
        val clamped = min(totalAnimMs, elapsed)
        val activeIdx = if (legs.isEmpty()) 0 else min(legs.lastIndex, (clamped / legDurationMs).toInt())
        val rawFrac = if (clamped >= totalAnimMs) 1f else (clamped % legDurationMs) / legDurationMs
        val easeFrac = if (rawFrac < 0.5f) 2f * rawFrac * rawFrac else 1f - (-2f * rawFrac + 2f).pow(2) / 2f

        for (i in legs.indices) {
            val leg = legs[i]
            // Idle track
            pPipe.pathEffect = if (leg.isMarriage) dashedMarriageIdle else null
            pPipe.color = cPipeIdle
            pPipe.alpha = if (leg.isMarriage) 140 else 166
            pPipe.strokeWidth = if (leg.isMarriage) 1.8f else maxOf(1.5f, leg.wCore * 0.7f)
            canvas.drawPath(leg.path, pPipe)
            pPipe.alpha = 255
            pPipe.pathEffect = null

            val f = when {
                clamped >= totalAnimMs -> 1f
                i < activeIdx -> 1f
                i == activeIdx -> easeFrac
                else -> 0f
            }

            if (f > 0.005f) {
                scratchPath.reset()
                leg.measure.getSegment(0f, leg.length * f, scratchPath, true)

                if (leg.isMarriage) {
                    pPipe.color = cMarriageAura
                    pPipe.strokeWidth = leg.wAura
                    canvas.drawPath(scratchPath, pPipe)

                    pPipe.color = cFemaleRing
                    pPipe.strokeWidth = leg.wCore
                    pPipe.pathEffect = marchEffects[marchIdx]
                    canvas.drawPath(leg.path, pPipe)
                    pPipe.pathEffect = null
                } else {
                    pPipe.color = cWaterAura
                    pPipe.strokeWidth = leg.wAura
                    canvas.drawPath(scratchPath, pPipe)

                    pPipe.color = cWaterCore
                    pPipe.strokeWidth = leg.wCore
                    canvas.drawPath(scratchPath, pPipe)

                    if (f > 0.12f) {
                        pPipe.color = cWaterCrest
                        pPipe.alpha = 224
                        pPipe.strokeWidth = maxOf(1.1f, leg.wCore * 0.56f)
                        pPipe.pathEffect = shimmerEffects[shimmerIdx]
                        canvas.drawPath(scratchPath, pPipe)
                        pPipe.pathEffect = null
                        pPipe.alpha = 255
                    }
                }
            }

            if (f >= 0.96f && !leg.rippled && !leg.targetId.isNullOrBlank()) {
                leg.rippled = true
                val hitNode = nodes.firstOrNull { it.id == leg.targetId }
                if (hitNode != null) {
                    ripples.add(RippleAnim(hitNode.cx, hitNode.cy, nowMs, leg.isMarriage))
                }
            }
        }

        // 5. Expanding Concentric Arrival Ripples (Behind Medallions)
        val itRip = ripples.iterator()
        while (itRip.hasNext()) {
            val rp = itRip.next()
            val t = ((nowMs - rp.startMs) / 950f)
            if (t >= 1f) {
                itRip.remove()
                continue
            }
            val ease = 1f - (1f - t).pow(3)
            val radius = 17f + 17f * ease
            val alpha = ((1f - t) * 184f).toInt().coerceIn(0, 255)
            pStroke.pathEffect = null
            pStroke.color = if (rp.isMarriage) cFemaleRing else cWaterCrest
            pStroke.alpha = alpha
            pStroke.strokeWidth = 2.2f - 1.7f * ease
            canvas.drawCircle(rp.cx, rp.cy, radius, pStroke)
            pStroke.alpha = 255
        }

        // 6. Blue & Pink Gender Medallions + Names + Roles
        for (n in nodes) {
            canvas.save()
            val fillCol: Int
            val ringCol: Int
            val inkCol: Int
            when {
                n.dim -> {
                    fillCol = cSurfaceSoft
                    ringCol = cDimRing
                    inkCol = cInk3
                }
                n.isNeutralGender -> {
                    fillCol = cSurfaceSoft
                    ringCol = cAccent
                    inkCol = cAccentDeep
                }
                n.isFemale -> {
                    fillCol = cFemaleFill
                    ringCol = cFemaleRing
                    inkCol = cFemaleInk
                }
                else -> {
                    fillCol = cMaleFill
                    ringCol = cMaleRing
                    inkCol = cMaleInk
                }
            }

            if (n.highlight && !n.dim) {
                pStroke.pathEffect = null
                pStroke.color = cAccent
                pStroke.alpha = 166
                pStroke.strokeWidth = 1.35f
                canvas.drawCircle(n.cx, n.cy, n.r + 4f, pStroke)
                pStroke.alpha = 255
            }

            // Keep medallion fills 100% opaque so pipes behind nodes never bleed through portraits/text
            pFill.color = fillCol
            pFill.alpha = 255
            canvas.drawCircle(n.cx, n.cy, n.r, pFill)

            val photoBmp = n.photoBase64.takeIf { it.isNotBlank() }?.let {
                com.example.btproject2.utils.DocumentHelper.getCachedCircularAvatar(it, 112)
            }
            if (photoBmp != null && !photoBmp.isRecycled) {
                val bmpPaint = when {
                    !n.isLiving && n.dim -> pBmpDeceasedDim
                    !n.isLiving -> pBmpDeceased
                    n.dim -> pBmpDim
                    else -> pBmpNormal
                }
                val inset = 1.4f
                tempPhotoRect.set(n.cx - n.r + inset, n.cy - n.r + inset, n.cx + n.r - inset, n.cy + n.r - inset)
                canvas.drawBitmap(photoBmp, null, tempPhotoRect, bmpPaint)
                pStroke.pathEffect = null
                pStroke.color = cSeparatorRim
                pStroke.alpha = if (n.dim) 180 else 255
                pStroke.strokeWidth = 1.1f
                canvas.drawCircle(n.cx, n.cy, n.r - inset, pStroke)
            } else {
                val iniSize = when {
                    n.initials.length >= 4 -> 7.6f
                    n.r > 18f -> 10f
                    else -> 8.6f
                }
                pText.typeface = Typeface.DEFAULT_BOLD
                pText.textSize = iniSize
                pText.color = inkCol
                canvas.drawText(n.initials, n.cx, n.cy + iniSize * 0.36f, pText)
            }

            pStroke.pathEffect = null
            pStroke.color = ringCol
            pStroke.alpha = if (n.dim) 210 else 255
            pStroke.strokeWidth = if (n.dim) 1.4f else 2.1f
            canvas.drawCircle(n.cx, n.cy, n.r, pStroke)
            pStroke.alpha = 255

            if (n.name.isNotBlank()) {
                pText.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                pText.textSize = 8.6f
                pText.color = if (n.dim) cInk3 else cInk
                canvas.drawText(n.name, n.cx, n.cy + n.r + 10.5f, pText)
            }
            if (n.role.isNotBlank()) {
                pText.typeface = Typeface.DEFAULT
                pText.textSize = 7.2f
                pText.color = if (n.dim) cInk3 else inkCol
                canvas.drawText(n.role, n.cx, n.cy + n.r + 19.5f, pText)
            }
            canvas.restore()
        }

        // 7. Couple Hearts ON TOP of bars / bridges (Vector Hearts — Zero Android Emoji Font)
        for (cb in coupleBars) {
            val hx = cb[4]
            val hy = cb[5]
            val hr = cb[6]
            val isSolidRose = cb[7] > 0.5f
            pFill.color = if (isSolidRose) cFemaleRing else cSurface
            canvas.drawCircle(hx, hy, hr, pFill)
            pStroke.pathEffect = null
            pStroke.color = if (isSolidRose) cSurface else cAccent
            pStroke.strokeWidth = if (isSolidRose) 1.4f else 1.3f
            canvas.drawCircle(hx, hy, hr, pStroke)

            drawVectorHeart(canvas, hx, hy, hr * 0.86f, if (isSolidRose) Color.WHITE else cAccent)
        }

        if (hasMarriageHeartAtCenter) {
            val phase = sin((nowMs / 335.0)).toFloat() * 0.5f + 0.5f // smooth 2.1s breath
            val haloR = 14f * (1f + 0.25f * phase)
            pFill.color = cMarriageAura
            pFill.alpha = ((0.48f - 0.30f * phase) * 255f).toInt().coerceIn(20, 140)
            canvas.drawCircle(marriageHeartX, marriageHeartY, haloR, pFill)
            pFill.alpha = 255

            pFill.color = cFemaleRing
            canvas.drawCircle(marriageHeartX, marriageHeartY, 10.5f, pFill)
            pStroke.pathEffect = null
            pStroke.color = cSurface
            pStroke.strokeWidth = 1.8f
            canvas.drawCircle(marriageHeartX, marriageHeartY, 10.5f, pStroke)

            drawVectorHeart(canvas, marriageHeartX, marriageHeartY, 8.8f, Color.WHITE)
        }

        // 8. Glowing Traveling Droplet Orb (while active leg fills)
        if (legs.isNotEmpty() && clamped < totalAnimMs) {
            val activeLeg = legs[activeIdx]
            if (activeLeg.measure.getPosTan(activeLeg.length * easeFrac, dropletPos, dropletTan)) {
                pFill.color = if (activeLeg.isMarriage) cMarriageAura else cWaterAura
                canvas.drawCircle(dropletPos[0], dropletPos[1], 8.5f, pFill)

                pFill.color = if (activeLeg.isMarriage) cFemaleRing else cWaterCrest
                canvas.drawCircle(dropletPos[0], dropletPos[1], 4f, pFill)
                pStroke.pathEffect = null
                pStroke.color = cWaterDrop
                pStroke.strokeWidth = 1.3f
                canvas.drawCircle(dropletPos[0], dropletPos[1], 4f, pStroke)
            }
        }

        canvas.restore()

        // Keep 60fps alive for smooth water shimmer / breathing heart / droplet / ripples while attached
        if (isAttachedToWindow && visibility == VISIBLE) {
            postInvalidateOnAnimation()
        }
    }
}
