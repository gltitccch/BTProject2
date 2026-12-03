package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.example.btproject2.engine.FanChartLayoutEngine
import com.example.btproject2.engine.FanChartLayoutEngine.FanColorLens
import com.example.btproject2.engine.FanChartLayoutEngine.FanLayoutResult
import com.example.btproject2.engine.FanChartLayoutEngine.FanMode
import com.example.btproject2.engine.FanChartLayoutEngine.FanShape
import com.example.btproject2.engine.FanChartLayoutEngine.FanSlice
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.Person
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hardware-accelerated native Canvas view for KinTrace's "Living Lineage Atlas" Fan Chart.
 *
 * Features:
 * - Proportional branch slicing, 6-generation Ancestor Wheel, and 180°/250°/360° shapes.
 * - 4 Heritage color lenses with theme-adaptive palettes (zero green in Light Linen Mode).
 * - Smooth pinch-to-zoom, 1-finger pan, double-tap zoom, and inverse polar hit-testing.
 * - 3 short, purposeful micro-animations (camera glide, spotlight fade, paper-fan unfold),
 *   all respecting Android's system animator scale and running with zero idle loop.
 * - Thread-safe [exportToBitmap] for crisp high-resolution PNG poster exports.
 */
class FanChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onPersonTapped: ((Person, FanSlice?) -> Unit)? = null
    var onEmptyTapped: (() -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null
    var onLayoutComputed: ((FanLayoutResult) -> Unit)? = null

    private var allPersons: List<Person> = emptyList()
    private var genMap: Map<String, Int> = emptyMap()
    private var currentMode: FanMode = FanMode.ALL_CLAN
    private var currentFocalPersonId: String? = null
    private var currentShape: FanShape = FanShape.HORSESHOE_250
    private var currentLens: FanColorLens = FanColorLens.GENERATION
    private var selectedPersonId: String? = null
    private var spotlightSet: Set<String> = emptySet()

    private var layoutResult: FanLayoutResult? = null
    private var isDarkMode: Boolean = detectDarkMode()
    var hideDeceasedStatus: Boolean = false
    var hideBirthDates: Boolean = false
    var isViewerPrivacyMode: Boolean = false

    // Camera state
    private var cameraScale: Float = 1f
    private var panX: Float = 0f
    private var panY: Float = 0f

    // Micro-animation state
    private var displayedSweepDeg: Float = currentShape.degrees
    private var spotlightProgress: Float = 0f
    private var cameraAnimator: ValueAnimator? = null
    private var shapeAnimator: ValueAnimator? = null
    private var spotlightAnimator: ValueAnimator? = null

    // Reusable drawing primitives
    private val wedgePath = Path()
    private val centerPath = Path()
    private val arcRectOuter = RectF()
    private val arcRectInner = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ghostStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 7f), 0f)
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val subLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private var isPanning = false
    private var isScaling = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private data class SliceColorSpec(
        val innerColor: Int,
        val outerColor: Int,
        val borderColor: Int,
        val textColor: Int
    )

    private data class FanPalette(
        val bgColor: Int,
        val crosshairColor: Int,
        val ghostStrokeColor: Int,
        val guideTextColor: Int,
        val goldAccentColor: Int,
        val center: SliceColorSpec,
        val genRings: List<SliceColorSpec>,
        val branches: List<SliceColorSpec>,
        val vitalLiving: SliceColorSpec,
        val vitalDeceased: SliceColorSpec,
        val bioEdge: SliceColorSpec,
        val adoptiveEdge: SliceColorSpec
    )

    private var activePalette: FanPalette = buildPalette(isDarkMode)

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                cancelCameraAnimator()
                isScaling = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val layout = layoutResult ?: return false
                val w = width.toFloat().coerceAtLeast(1f)
                val h = height.toFloat().coerceAtLeast(1f)
                val baseFit = baseFitScale(w, h, layout)
                val (baseCx, baseCy) = baseWorldCenter(w, h)
                val oldTotalScale = baseFit * cameraScale
                val oldCx = baseCx + panX
                val oldCy = baseCy + panY

                val focusX = detector.focusX
                val focusY = detector.focusY
                val worldX = (focusX - oldCx) / oldTotalScale
                val worldY = (focusY - oldCy) / oldTotalScale

                val nextScale = (cameraScale * detector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
                val newTotalScale = baseFit * nextScale

                cameraScale = nextScale
                panX = focusX - baseCx - worldX * newTotalScale
                panY = focusY - baseCy - worldY * newTotalScale
                clampPan(w, h, layout, newTotalScale)
                onZoomChanged?.invoke(cameraScale)
                invalidate()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                handleTap(e.x, e.y)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (cameraScale > 1.35f) {
                    resetCamera(animate = true)
                } else {
                    val target = if (layoutResult?.isGrownPlant == true) 2.5f else 1.85f
                    glideToScreenTap(e.x, e.y, target)
                }
                return true
            }
        }
    )

    private fun detectDarkMode(): Boolean {
        return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun updateThemeColors() {
        val nextDark = detectDarkMode()
        if (nextDark != isDarkMode) {
            isDarkMode = nextDark
        }
        activePalette = buildPalette(isDarkMode)
        invalidate()
    }

    fun setTreeData(
        persons: List<Person>,
        genMap: Map<String, Int> = GenerationHierarchyEngine.computeGenerations1Based(persons),
        preserveCamera: Boolean = true
    ) {
        allPersons = persons
        this.genMap = genMap
        val sel = selectedPersonId
        if (sel != null) {
            spotlightSet = if (persons.any { it.id == sel }) {
                FanChartLayoutEngine.computeBloodlineSpotlight(sel, persons)
            } else {
                selectedPersonId = null
                spotlightProgress = 0f
                emptySet()
            }
        }
        recomputeLayout()
        if (!preserveCamera) {
            resetCamera(animate = false)
        } else {
            invalidate()
        }
    }

    fun setFanMode(
        mode: FanMode,
        focalPersonId: String? = null,
        animateCameraReset: Boolean = true
    ) {
        currentMode = mode
        currentFocalPersonId = focalPersonId
        recomputeLayout()
        if (selectedPersonId != null) {
            spotlightSet = FanChartLayoutEngine.computeBloodlineSpotlight(selectedPersonId!!, allPersons)
        }
        resetCamera(animate = animateCameraReset)
    }

    fun setFanShape(shape: FanShape, animate: Boolean = true) {
        val prevSweep = displayedSweepDeg
        currentShape = shape
        recomputeLayout()

        shapeAnimator?.cancel()
        if (!animate || !areAnimationsActive() || abs(prevSweep - shape.degrees) < 0.5f) {
            displayedSweepDeg = shape.degrees
            resetCamera(animate = false)
            return
        }

        val startScale = cameraScale
        val startPanX = panX
        val startPanY = panY
        shapeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                displayedSweepDeg = prevSweep + (shape.degrees - prevSweep) * t
                cameraScale = startScale + (1f - startScale) * t
                panX = startPanX * (1f - t)
                panY = startPanY * (1f - t)
                onZoomChanged?.invoke(cameraScale)
                invalidate()
            }
            start()
        }
    }

    fun setColorLens(lens: FanColorLens) {
        if (currentLens == lens) return
        currentLens = lens
        invalidate()
    }

    fun setSelectedPerson(personId: String?, glideToSlice: Boolean = false) {
        val cleanId = personId?.takeIf { id -> allPersons.any { it.id == id } }
        selectedPersonId = cleanId
        spotlightSet = if (cleanId != null) {
            FanChartLayoutEngine.computeBloodlineSpotlight(cleanId, allPersons)
        } else {
            emptySet()
        }

        val targetSpotlight = if (cleanId != null) 1f else 0f
        animateSpotlightTo(targetSpotlight)

        if (cleanId != null && glideToSlice) {
            glideCameraToPerson(cleanId)
        }
    }

    fun stepZoom(factor: Float) {
        val nextScale = (cameraScale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        animateCameraTo(nextScale, panX * (nextScale / cameraScale), panY * (nextScale / cameraScale), 160L)
    }

    fun resetCamera(animate: Boolean = true) {
        if (animate && areAnimationsActive()) {
            animateCameraTo(1f, 0f, 0f, 240L)
        } else {
            cancelCameraAnimator()
            cameraScale = 1f
            panX = 0f
            panY = 0f
            onZoomChanged?.invoke(cameraScale)
            invalidate()
        }
    }

    fun getCurrentMode(): FanMode = currentMode
    fun getCurrentFocalPersonId(): String? = currentFocalPersonId
    fun getCurrentShape(): FanShape = currentShape
    fun getCurrentLens(): FanColorLens = currentLens
    fun getCurrentScale(): Float = cameraScale
    fun getCurrentLayout(): FanLayoutResult? = layoutResult

    fun getLegendEntries(): List<Pair<String, Int>> {
        val pal = activePalette
        val res = layoutResult
        return when (currentLens) {
            FanColorLens.FAMILY_BRANCH -> {
                val names = res?.branchNames.orEmpty().ifEmpty { listOf("Branch 1") }
                names.take(6).mapIndexed { i, name ->
                    name to pal.branches[i % pal.branches.size].outerColor
                }
            }
            FanColorLens.VITAL_STATUS -> listOf(
                "Living" to pal.vitalLiving.outerColor,
                "Memorial (†)" to pal.vitalDeceased.outerColor
            )
            FanColorLens.BLOODLINE -> listOf(
                "Biological" to pal.bioEdge.outerColor,
                "Adoptive" to pal.adoptiveEdge.outerColor
            )
            FanColorLens.GENERATION -> {
                val labels = res?.ringLabels.orEmpty()
                if (labels.isEmpty()) {
                    listOf("Center Root" to pal.center.outerColor)
                } else {
                    val entries = mutableListOf("Center" to pal.center.outerColor)
                    labels.take(5).forEachIndexed { idx, lbl ->
                        entries.add(lbl to pal.genRings[idx % pal.genRings.size].outerColor)
                    }
                    entries
                }
            }
        }
    }

    private fun recomputeLayout() {
        val computed = FanChartLayoutEngine.computeLayout(
            persons = allPersons,
            genMap = genMap.ifEmpty { GenerationHierarchyEngine.computeGenerations1Based(allPersons) },
            mode = currentMode,
            focalPersonId = currentFocalPersonId,
            sweepDegrees = currentShape.degrees,
            maxAncestorGenerations = 6
        )
        layoutResult = computed
        if (shapeAnimator?.isRunning != true) {
            displayedSweepDeg = computed.sweepDegrees
        }
        onLayoutComputed?.invoke(computed)
    }

    private fun areAnimationsActive(): Boolean {
        return try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }
    }

    private fun cancelCameraAnimator() {
        cameraAnimator?.cancel()
        cameraAnimator = null
    }

    private fun animateSpotlightTo(target: Float) {
        spotlightAnimator?.cancel()
        if (!areAnimationsActive()) {
            spotlightProgress = target
            invalidate()
            return
        }
        val start = spotlightProgress
        spotlightAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                spotlightProgress = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateCameraTo(targetScale: Float, targetPanX: Float, targetPanY: Float, durationMs: Long) {
        cancelCameraAnimator()
        val layout = layoutResult
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val clampedPair = if (layout != null) {
            val totalS = baseFitScale(w, h, layout) * targetScale
            clampPanPair(targetPanX, targetPanY, w, h, layout, totalS)
        } else {
            targetPanX to targetPanY
        }

        if (!areAnimationsActive() || durationMs <= 0L) {
            cameraScale = targetScale
            panX = clampedPair.first
            panY = clampedPair.second
            onZoomChanged?.invoke(cameraScale)
            invalidate()
            return
        }

        val startScale = cameraScale
        val startPanX = panX
        val startPanY = panY
        cameraAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                cameraScale = startScale + (targetScale - startScale) * t
                panX = startPanX + (clampedPair.first - startPanX) * t
                panY = startPanY + (clampedPair.second - startPanY) * t
                onZoomChanged?.invoke(cameraScale)
                invalidate()
            }
            start()
        }
    }

    private fun glideToScreenTap(tapX: Float, tapY: Float, targetScale: Float) {
        val layout = layoutResult ?: return
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val baseFit = baseFitScale(w, h, layout)
        val (baseCx, baseCy) = baseWorldCenter(w, h)
        val oldTotalScale = baseFit * cameraScale
        val worldX = (tapX - (baseCx + panX)) / oldTotalScale
        val worldY = (tapY - (baseCy + panY)) / oldTotalScale
        val nextTotalScale = baseFit * targetScale
        animateCameraTo(targetScale, -worldX * nextTotalScale, -worldY * nextTotalScale, 250L)
    }

    private fun glideCameraToPerson(personId: String) {
        val layout = layoutResult ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            post { glideCameraToPerson(personId) }
            return
        }
        val ratio = (displayedSweepDeg / layout.sweepDegrees.coerceAtLeast(1f)).coerceIn(0.1f, 2f)
        val slice = layout.slices.firstOrNull { !it.isGhost && it.person?.id == personId }
        val baseFit = baseFitScale(w, h, layout)
        if (slice == null) {
            // Center medallion member
            val targetScale = maxOf(cameraScale, 1.3f)
            animateCameraTo(targetScale, 0f, -h * 0.06f, 250L)
            return
        }
        val midR = (slice.innerRadius + slice.outerRadius) * 0.5f
        val a1 = mapSweepAngle(slice.startAngleDeg, ratio)
        val a2 = mapSweepAngle(slice.endAngleDeg, ratio)
        val midRad = Math.toRadians(((a1 + a2) * 0.5f).toDouble())
        val wx = (midR * cos(midRad)).toFloat()
        val wy = (midR * sin(midRad)).toFloat()
        val targetScale = maxOf(cameraScale, if (layout.isGrownPlant) 2.5f else 1.85f).coerceAtMost(MAX_SCALE)
        val nextTotalScale = baseFit * targetScale
        val targetPanX = -wx * nextTotalScale
        val targetPanY = -wy * nextTotalScale - h * 0.07f
        animateCameraTo(targetScale, targetPanX, targetPanY, 250L)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastTouchX = event.x
                lastTouchY = event.y
                isPanning = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isScaling && isPanning && event.pointerCount == 1) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (hypot(dx.toDouble(), dy.toDouble()) > 1.5) {
                        cancelCameraAnimator()
                        panX += dx
                        panY += dy
                        layoutResult?.let { layout ->
                            val w = width.toFloat().coerceAtLeast(1f)
                            val h = height.toFloat().coerceAtLeast(1f)
                            clampPan(w, h, layout, baseFitScale(w, h, layout) * cameraScale)
                        }
                        invalidate()
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val remainIdx = if (event.actionIndex == 0) 1 else 0
                if (remainIdx < event.pointerCount) {
                    lastTouchX = event.getX(remainIdx)
                    lastTouchY = event.getY(remainIdx)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPanning = false
            }
        }
        return true
    }

    private fun handleTap(screenX: Float, screenY: Float) {
        val layout = layoutResult ?: run {
            onEmptyTapped?.invoke()
            return
        }
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val baseFit = baseFitScale(w, h, layout)
        val totalScale = baseFit * cameraScale
        val (baseCx, baseCy) = baseWorldCenter(w, h)
        val cx = baseCx + panX
        val cy = baseCy + panY

        val wx = (screenX - cx) / totalScale
        val wy = (screenY - cy) / totalScale
        val r = hypot(wx.toDouble(), wy.toDouble()).toFloat()
        val tapDeg = Math.toDegrees(atan2(wy.toDouble(), wx.toDouble())).toFloat()
        val ratio = (displayedSweepDeg / layout.sweepDegrees.coerceAtLeast(1f)).coerceIn(0.1f, 2f)

        // Check center medallion
        if (r <= layout.center.radius) {
            val centerId = layout.center.centerMemberIds.firstOrNull() ?: layout.center.centerPersonId
            val centerPerson = centerId?.let { id -> allPersons.find { it.id == id } }
            if (centerPerson != null) {
                onPersonTapped?.invoke(centerPerson, null)
                return
            }
        }

        // Check wedges from outer to inner
        for (i in layout.slices.indices.reversed()) {
            val slice = layout.slices[i]
            if (slice.isGhost || slice.person == null) continue
            if (r < slice.innerRadius || r > slice.outerRadius) continue
            val a1 = mapSweepAngle(slice.startAngleDeg, ratio)
            val a2 = mapSweepAngle(slice.endAngleDeg, ratio)
            if (isAngleInRange(tapDeg, a1, a2)) {
                onPersonTapped?.invoke(slice.person, slice)
                return
            }
        }

        onEmptyTapped?.invoke()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pal = activePalette
        canvas.drawColor(pal.bgColor)

        val layout = layoutResult
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (layout == null || allPersons.isEmpty()) {
            labelPaint.color = pal.guideTextColor
            labelPaint.textSize = 15f * resources.displayMetrics.density
            labelPaint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("No family members to display", w * 0.5f, h * 0.5f, labelPaint)
            return
        }

        val baseFit = baseFitScale(w, h, layout)
        val totalScale = baseFit * cameraScale
        val (baseCx, baseCy) = baseWorldCenter(w, h)
        val cx = baseCx + panX
        val cy = baseCy + panY

        renderFanToCanvas(
            canvas = canvas,
            layout = layout,
            palette = pal,
            lens = currentLens,
            cx = cx,
            cy = cy,
            totalScale = totalScale,
            displayedSweepDeg = displayedSweepDeg,
            selectedPersonId = selectedPersonId,
            spotlightSet = spotlightSet,
            spotlightProgress = spotlightProgress,
            viewScale = cameraScale
        )
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cameraAnimator?.cancel()
        shapeAnimator?.cancel()
        spotlightAnimator?.cancel()
    }

    private fun baseFitScale(w: Float, h: Float, layout: FanLayoutResult): Float {
        return min(w, h) / (layout.worldSize * 0.96f)
    }

    private fun baseWorldCenter(w: Float, h: Float): Pair<Float, Float> {
        val blend = ((displayedSweepDeg - 180f) / 180f).coerceIn(0f, 1f)
        val cyFactor = 0.70f - 0.20f * blend
        return (w * 0.5f) to (h * cyFactor)
    }

    private fun clampPan(w: Float, h: Float, layout: FanLayoutResult, totalScale: Float) {
        val clamped = clampPanPair(panX, panY, w, h, layout, totalScale)
        panX = clamped.first
        panY = clamped.second
    }

    private fun clampPanPair(
        rawX: Float,
        rawY: Float,
        w: Float,
        h: Float,
        layout: FanLayoutResult,
        totalScale: Float
    ): Pair<Float, Float> {
        val halfSpan = (layout.worldSize * 0.55f) * totalScale + maxOf(w, h) * 0.28f
        return rawX.coerceIn(-halfSpan, halfSpan) to rawY.coerceIn(-halfSpan, halfSpan)
    }

    /**
     * Renders the Fan Chart directly onto any native Android [Canvas] (including [PdfDocument]
     * vector canvases) bounded inside [targetRect] without allocating an intermediate [Bitmap].
     */
    fun renderVectorFanOnCanvas(
        canvas: Canvas,
        targetRect: RectF,
        persons: List<Person>,
        mode: FanMode = FanMode.ALL_CLAN,
        focalPersonId: String? = null,
        shape: FanShape = if (persons.size >= 60) FanShape.FULL_WHEEL_360 else FanShape.HORSESHOE_250,
        lens: FanColorLens = FanColorLens.GENERATION,
        isDarkMode: Boolean = false,
        includeLegendStrip: Boolean = true
    ) {
        val pal = buildPalette(isDarkMode)
        val genMapLocal = GenerationHierarchyEngine.computeGenerations1Based(persons)
        val exportLayout = FanChartLayoutEngine.computeLayout(
            persons = persons,
            genMap = genMapLocal,
            mode = mode,
            focalPersonId = focalPersonId,
            sweepDegrees = shape.degrees,
            maxAncestorGenerations = 6
        )

        val legendReserve = if (includeLegendStrip) 34f else 0f
        val availW = targetRect.width().coerceAtLeast(100f)
        val availH = (targetRect.height() - legendReserve).coerceAtLeast(100f)
        val totalScale = min(availW, availH) / (exportLayout.worldSize * 0.94f)
        val cx = targetRect.centerX()
        val blend = ((shape.degrees - 180f) / 180f).coerceIn(0f, 1f)
        val cy = targetRect.top + availH * (0.68f - 0.18f * blend)

        canvas.save()
        canvas.clipRect(targetRect)
        renderFanToCanvas(
            canvas = canvas,
            layout = exportLayout,
            palette = pal,
            lens = lens,
            cx = cx,
            cy = cy,
            totalScale = totalScale,
            displayedSweepDeg = shape.degrees,
            selectedPersonId = null,
            spotlightSet = emptySet(),
            spotlightProgress = 0f,
            viewScale = 2.0f
        )
        canvas.restore()

        if (includeLegendStrip) {
            val legY = targetRect.bottom - 10f
            val legEntries = legendEntriesFor(lens, pal, exportLayout)
            val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.goldAccentColor
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            val legTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.center.textColor
                textSize = 8.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val totalW = legEntries.sumOf { (lbl, _) ->
                (14f + legTextPaint.measureText(lbl) + 18f).toDouble()
            }.toFloat().coerceAtLeast(60f)
            var lx = (targetRect.centerX() - totalW * 0.5f).coerceAtLeast(targetRect.left + 8f)
            legEntries.forEach { (lbl, col) ->
                if (lx + 14f + legTextPaint.measureText(lbl) > targetRect.right - 6f) return@forEach
                swatchPaint.color = col
                val sr = RectF(lx, legY - 8f, lx + 9f, legY + 1f)
                canvas.drawRoundRect(sr, 2f, 2f, swatchPaint)
                canvas.drawRoundRect(sr, 2f, 2f, strokeP)
                canvas.drawText(lbl, lx + 13f, legY, legTextPaint)
                lx += 14f + legTextPaint.measureText(lbl) + 18f
            }
        }
    }

    private fun legendEntriesFor(
        lens: FanColorLens,
        pal: FanPalette,
        exportLayout: FanLayoutResult
    ): List<Pair<String, Int>> {
        return when (lens) {
            FanColorLens.FAMILY_BRANCH -> exportLayout.branchNames.take(6).mapIndexed { i, n ->
                n to pal.branches[i % pal.branches.size].outerColor
            }
            FanColorLens.VITAL_STATUS -> listOf(
                "Living" to pal.vitalLiving.outerColor,
                "Memorial (†)" to pal.vitalDeceased.outerColor
            )
            FanColorLens.BLOODLINE -> listOf(
                "Biological" to pal.bioEdge.outerColor,
                "Adoptive" to pal.adoptiveEdge.outerColor
            )
            FanColorLens.GENERATION -> listOf("Center" to pal.center.outerColor) +
                exportLayout.ringLabels.take(5).mapIndexed { i, l -> l to pal.genRings[i % pal.genRings.size].outerColor }
        }
    }

    /**
     * Renders a crisp high-resolution archival Fan Chart PNG poster for [ExportTreeActivity].
     * Purely thread-safe on caller's background thread — never mutates live view state.
     */
    fun exportToBitmap(
        persons: List<Person>,
        treeName: String,
        mode: FanMode = FanMode.ALL_CLAN,
        focalPersonId: String? = null,
        shape: FanShape = if (persons.size >= 60) FanShape.FULL_WHEEL_360 else FanShape.HORSESHOE_250,
        lens: FanColorLens = FanColorLens.GENERATION,
        isDarkMode: Boolean = false,
        privacyNotice: String = ""
    ): Bitmap {
        val bmpW = 2200
        val bmpH = 2480
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pal = buildPalette(isDarkMode)
        canvas.drawColor(pal.bgColor)

        val genMapLocal = GenerationHierarchyEngine.computeGenerations1Based(persons)
        val exportLayout = FanChartLayoutEngine.computeLayout(
            persons = persons,
            genMap = genMapLocal,
            mode = mode,
            focalPersonId = focalPersonId,
            sweepDegrees = shape.degrees,
            maxAncestorGenerations = 6
        )

        // Header card
        val headerPad = 60f
        val headerH = 190f
        val headerRect = RectF(headerPad, 48f, bmpW - headerPad, 48f + headerH)
        val hFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMode) Color.parseColor("#1A1816") else Color.parseColor("#FFFDF9")
            style = Paint.Style.FILL
        }
        val hStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.goldAccentColor
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        canvas.drawRoundRect(headerRect, 28f, 28f, hFill)
        canvas.drawRoundRect(headerRect, 28f, 28f, hStroke)

        val hTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.center.textColor
            textSize = 48f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val hSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.goldAccentColor
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val hMeta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.guideTextColor
            textSize = 24f
        }
        val dateStr = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(Date())
        val safeTreeName = treeName.ifBlank { "Family Tree" }
        val livingCount = persons.count { it.isLiving }
        val deceasedCount = persons.size - livingCount
        val privSuffix = if (privacyNotice.isNotBlank()) "   |   $privacyNotice" else ""
        val maskVital = hideDeceasedStatus

        canvas.drawText("KinTrace  ·  $safeTreeName", headerPad + 36f, 114f, hTitle)
        canvas.drawText("ARCHIVAL FAN CHART POSTER  ·  ${shape.label.uppercase()}  ·  LENS: ${lens.label.uppercase()}", headerPad + 36f, 158f, hSub)
        val countSummary = if (maskVital) {
            "Total Kinfolk: ${persons.size}   |   Vital Status Protected   |   Exported: $dateStr$privSuffix"
        } else {
            "Total Kinfolk: ${persons.size}   |   Living: $livingCount   |   Memorial (†): $deceasedCount   |   Exported: $dateStr$privSuffix"
        }
        canvas.drawText(
            countSummary,
            headerPad + 36f,
            202f,
            hMeta
        )

        // Chart body centered nicely
        val bodyTop = 260f
        val bodyBottom = bmpH - 170f
        val bodyH = bodyBottom - bodyTop
        val bodyW = bmpW - 100f
        val totalScale = min(bodyW, bodyH) / (exportLayout.worldSize * 0.94f)
        val cx = bmpW * 0.5f
        val blend = ((shape.degrees - 180f) / 180f).coerceIn(0f, 1f)
        val cy = bodyTop + bodyH * (0.68f - 0.18f * blend)

        renderFanToCanvas(
            canvas = canvas,
            layout = exportLayout,
            palette = pal,
            lens = lens,
            cx = cx,
            cy = cy,
            totalScale = totalScale,
            displayedSweepDeg = shape.degrees,
            selectedPersonId = null,
            spotlightSet = emptySet(),
            spotlightProgress = 0f,
            viewScale = 2.0f
        )

        // Bottom legend strip
        val legY = bmpH - 98f
        val legEntries = when (lens) {
            FanColorLens.FAMILY_BRANCH -> exportLayout.branchNames.take(6).mapIndexed { i, n ->
                n to pal.branches[i % pal.branches.size].outerColor
            }
            FanColorLens.VITAL_STATUS -> listOf(
                "Living" to pal.vitalLiving.outerColor,
                "Memorial (†)" to pal.vitalDeceased.outerColor
            )
            FanColorLens.BLOODLINE -> listOf(
                "Biological" to pal.bioEdge.outerColor,
                "Adoptive" to pal.adoptiveEdge.outerColor
            )
            FanColorLens.GENERATION -> listOf("Center" to pal.center.outerColor) +
                exportLayout.ringLabels.take(5).mapIndexed { i, l -> l to pal.genRings[i % pal.genRings.size].outerColor }
        }
        val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val legTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.center.textColor
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val totalLegWidth = legEntries.sumOf { (lbl, _) ->
            (36f + legTextPaint.measureText(lbl) + 46f).toDouble()
        }.toFloat().coerceAtLeast(100f)
        var lx = (bmpW - totalLegWidth) * 0.5f
        legEntries.forEach { (lbl, col) ->
            swatchPaint.color = col
            canvas.drawRoundRect(RectF(lx, legY - 20f, lx + 24f, legY + 4f), 6f, 6f, swatchPaint)
            canvas.drawRoundRect(RectF(lx, legY - 20f, lx + 24f, legY + 4f), 6f, 6f, hStroke.apply { strokeWidth = 1.5f })
            canvas.drawText(lbl, lx + 34f, legY, legTextPaint)
            lx += 36f + legTextPaint.measureText(lbl) + 46f
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.guideTextColor
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Generated by KinTrace  ·  Family Records System", bmpW * 0.5f, bmpH - 36f, footerPaint)

        return bmp
    }

    private fun renderFanToCanvas(
        canvas: Canvas,
        layout: FanLayoutResult,
        palette: FanPalette,
        lens: FanColorLens,
        cx: Float,
        cy: Float,
        totalScale: Float,
        displayedSweepDeg: Float,
        selectedPersonId: String?,
        spotlightSet: Set<String>,
        spotlightProgress: Float,
        viewScale: Float
    ) {
        val ratio = (displayedSweepDeg / layout.sweepDegrees.coerceAtLeast(1f)).coerceIn(0.1f, 2f)
        val hasSpotlight = selectedPersonId != null && spotlightSet.isNotEmpty() && spotlightProgress > 0.01f

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(totalScale, totalScale)

        // 1. Subtle background quadrant crosshairs
        crosshairPaint.color = palette.crosshairColor
        crosshairPaint.strokeWidth = 1.4f / viewScale.coerceAtLeast(0.5f)
        val extent = layout.worldSize
        canvas.drawLine(-extent, 0f, extent, 0f, crosshairPaint)
        canvas.drawLine(0f, -extent, 0f, extent, crosshairPaint)

        // 2. Render every ring slice
        layout.slices.forEach { slice ->
            val a1 = mapSweepAngle(slice.startAngleDeg, ratio)
            val a2 = mapSweepAngle(slice.endAngleDeg, ratio)
            val sweep = (a2 - a1).coerceIn(0.05f, 359.6f)
            val r1 = slice.innerRadius
            val r2 = slice.outerRadius
            if (r2 <= r1) return@forEach

            arcRectOuter.set(-r2, -r2, r2, r2)
            arcRectInner.set(-r1, -r1, r1, r1)
            wedgePath.reset()
            wedgePath.arcTo(arcRectOuter, a1, sweep, true)
            wedgePath.arcTo(arcRectInner, a1 + sweep, -sweep, false)
            wedgePath.close()

            if (slice.isGhost || slice.person == null) {
                val ghostAlpha = ((1f - 0.55f * spotlightProgress) * 255).roundToInt().coerceIn(40, 255)
                ghostStrokePaint.color = palette.ghostStrokeColor
                ghostStrokePaint.alpha = ghostAlpha
                ghostStrokePaint.strokeWidth = 1.4f / sqrt(viewScale.coerceAtLeast(0.5f))
                canvas.drawPath(wedgePath, ghostStrokePaint)
                return@forEach
            }

            val p = slice.person
            val spec = resolveSliceColor(slice, palette, lens)
            val isSelected = selectedPersonId == p.id
            val inSpotlight = !hasSpotlight || spotlightSet.contains(p.id)
            val dimMult = if (inSpotlight) 1f else (1f - 0.74f * spotlightProgress)
            val alphaInt = (dimMult * 255f).roundToInt().coerceIn(45, 255)

            fillPaint.shader = RadialGradient(
                0f, 0f, r2,
                intArrayOf(spec.innerColor, spec.outerColor),
                floatArrayOf((r1 / r2).coerceIn(0f, 0.95f), 1f),
                Shader.TileMode.CLAMP
            )
            fillPaint.alpha = alphaInt
            canvas.drawPath(wedgePath, fillPaint)
            fillPaint.shader = null

            strokePaint.color = when {
                isSelected -> palette.goldAccentColor
                hasSpotlight && inSpotlight -> palette.goldAccentColor
                else -> spec.borderColor
            }
            strokePaint.alpha = if (inSpotlight) 255 else alphaInt
            strokePaint.strokeWidth = when {
                isSelected -> 4.2f / sqrt(viewScale.coerceAtLeast(0.5f))
                hasSpotlight && inSpotlight -> 2.4f / sqrt(viewScale.coerceAtLeast(0.5f))
                else -> maxOf(0.85f, 1.5f / sqrt(viewScale.coerceAtLeast(0.5f)))
            }
            canvas.drawPath(wedgePath, strokePaint)

            // Clip inside slice so text never spills past borders
            canvas.save()
            canvas.clipPath(wedgePath)

            val midR = (r1 + r2) * 0.5f
            val midDeg = a1 + sweep * 0.5f
            val midRad = Math.toRadians(midDeg.toDouble())
            val sweepRad = Math.toRadians(sweep.toDouble()).toFloat()
            val arcLen = midR * sweepRad
            val ringThick = r2 - r1
            val isTangential = arcLen > ringThick * 1.12f

            val firstName = p.firstName.trim()
            val lastName = p.lastName.trim()
            val fullName = listOf(firstName, lastName).filter { it.isNotEmpty() }.joinToString(" ")
            val memorialTag = if (!p.isLiving && !hideDeceasedStatus) " †" else ""
            val subLine = if (hideBirthDates || hideDeceasedStatus) "Gen ${slice.generationNumber}" else slice.yearsLabel.ifBlank { "Gen ${slice.generationNumber}" }

            canvas.translate((midR * cos(midRad)).toFloat(), (midR * sin(midRad)).toFloat())
            labelPaint.color = spec.textColor
            labelPaint.alpha = alphaInt
            subLabelPaint.color = spec.textColor
            subLabelPaint.alpha = (alphaInt * 0.85f).roundToInt()

            if (isTangential) {
                var rot = midDeg + 90f
                val norm = ((rot % 360f) + 360f) % 360f
                if (norm > 90f && norm < 270f) rot += 180f
                canvas.rotate(rot)

                val baseFont = if (layout.isGrownPlant) ringThick * 0.22f else when (slice.ringIndex) {
                    0 -> 14.5f
                    1 -> 12.5f
                    else -> 11f
                }
                val displayName = "$fullName$memorialTag"
                val maxByArc = (arcLen * 0.84f) / maxOf(6f, displayName.length * 0.55f)
                val fs = min(baseFont, maxByArc).coerceIn(5.5f, ringThick * 0.34f)

                labelPaint.textSize = fs
                labelPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val fitted = TextUtils.ellipsize(displayName, labelPaint, arcLen * 0.88f, TextUtils.TruncateAt.END).toString()
                canvas.drawText(fitted, 0f, -fs * 0.16f, labelPaint)

                subLabelPaint.textSize = fs * 0.82f
                subLabelPaint.typeface = Typeface.DEFAULT
                val fittedSub = TextUtils.ellipsize(subLine, subLabelPaint, arcLen * 0.86f, TextUtils.TruncateAt.END).toString()
                canvas.drawText(fittedSub, 0f, fs * 0.88f, subLabelPaint)
            } else {
                val normA = ((midDeg % 360f) + 360f) % 360f
                val isLeftSide = normA > 90f && normA < 270f
                canvas.rotate(if (isLeftSide) (midDeg + 180f) else midDeg)

                if (arcLen < ringThick * 0.42f) {
                    val shortLbl = (firstName + (if (lastName.isNotEmpty()) " ${lastName.first()}." else "") + memorialTag).trim()
                    val fs = min(arcLen * 0.52f, (ringThick * 0.84f) / maxOf(5f, shortLbl.length * 0.54f))
                        .coerceIn(4.2f, 13f)
                    labelPaint.textSize = fs
                    labelPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    val fitted = TextUtils.ellipsize(shortLbl, labelPaint, ringThick * 0.88f, TextUtils.TruncateAt.END).toString()
                    canvas.drawText(fitted, 0f, fs * 0.34f, labelPaint)
                } else if (layout.isGrownPlant || arcLen < ringThick * 0.72f) {
                    val displayName = "$fullName$memorialTag"
                    val fs = min(arcLen * 0.33f, (ringThick * 0.84f) / maxOf(6f, displayName.length * 0.54f))
                        .coerceIn(5.2f, 13.5f)
                    labelPaint.textSize = fs
                    labelPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    val fitted = TextUtils.ellipsize(displayName, labelPaint, ringThick * 0.88f, TextUtils.TruncateAt.END).toString()
                    canvas.drawText(fitted, 0f, -fs * 0.14f, labelPaint)

                    subLabelPaint.textSize = fs * 0.82f
                    subLabelPaint.typeface = Typeface.DEFAULT
                    val fittedSub = TextUtils.ellipsize(subLine, subLabelPaint, ringThick * 0.86f, TextUtils.TruncateAt.END).toString()
                    canvas.drawText(fittedSub, 0f, fs * 0.86f, subLabelPaint)
                } else {
                    val baseSize = if (layout.isGrownPlant) 11.5f else 12f
                    val longestWord = maxOf(firstName.length, lastName.length, 5)
                    val fs = min(baseSize, (arcLen * 0.82f) / (longestWord * 0.56f)).coerceIn(7f, 13.5f)
                    labelPaint.textSize = fs
                    labelPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    canvas.drawText(firstName, 0f, -fs * 0.72f, labelPaint)
                    canvas.drawText(lastName.uppercase(), 0f, fs * 0.32f, labelPaint)

                    subLabelPaint.textSize = fs * 0.82f
                    subLabelPaint.typeface = Typeface.DEFAULT
                    canvas.drawText(subLine, 0f, fs * 1.32f, subLabelPaint)
                }
            }

            canvas.restore()
        }

        // 3. Center Medallion
        val rC = layout.center.radius
        val cSpec = palette.center
        val centerStartDeg = -90f - displayedSweepDeg * 0.5f
        val isFullCircle = displayedSweepDeg >= 355f
        val isCenterSelected = selectedPersonId != null &&
            (layout.center.centerMemberIds.contains(selectedPersonId) || layout.center.centerPersonId == selectedPersonId)

        centerPath.reset()
        if (isFullCircle) {
            centerPath.addCircle(0f, 0f, rC, Path.Direction.CW)
        } else {
            arcRectOuter.set(-rC, -rC, rC, rC)
            centerPath.arcTo(arcRectOuter, centerStartDeg, displayedSweepDeg.coerceAtLeast(60f), true)
            centerPath.close()
        }

        fillPaint.shader = RadialGradient(
            0f, -10f, rC,
            intArrayOf(cSpec.innerColor, cSpec.outerColor),
            null,
            Shader.TileMode.CLAMP
        )
        fillPaint.alpha = 255
        canvas.drawPath(centerPath, fillPaint)
        fillPaint.shader = null

        strokePaint.color = if (isCenterSelected) palette.goldAccentColor else cSpec.borderColor
        strokePaint.alpha = 255
        strokePaint.strokeWidth = if (isCenterSelected) 4.2f else if (layout.isGrownPlant) 3.0f else 2.2f
        canvas.drawPath(centerPath, strokePaint)

        val cFont = if (layout.isGrownPlant) rC * 0.165f else 14.5f
        labelPaint.color = cSpec.textColor
        labelPaint.alpha = 255
        labelPaint.textSize = cFont
        labelPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val cTitle = TextUtils.ellipsize(layout.center.title, labelPaint, rC * 1.68f, TextUtils.TruncateAt.END).toString()
        val cyShift = if (isFullCircle) 0f else -rC * 0.10f
        canvas.drawText(cTitle, 0f, cyShift - cFont * 0.55f, labelPaint)

        labelPaint.textSize = cFont * 0.90f
        val cSub = TextUtils.ellipsize(layout.center.subtitle, labelPaint, rC * 1.65f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(cSub, 0f, cyShift + cFont * 0.55f, labelPaint)

        subLabelPaint.color = cSpec.textColor
        subLabelPaint.alpha = 215
        subLabelPaint.textSize = cFont * 0.72f
        val cMeta = TextUtils.ellipsize(layout.center.meta, subLabelPaint, rC * 1.65f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(cMeta, 0f, cyShift + cFont * 1.48f, subLabelPaint)

        // 4. Micro-guide text when open bottom (180° or 250°)
        if (displayedSweepDeg < 330f) {
            guidePaint.color = palette.guideTextColor
            guidePaint.alpha = (((330f - displayedSweepDeg) / 80f).coerceIn(0f, 1f) * 200).roundToInt()
            guidePaint.textSize = if (layout.isGrownPlant) 17.5f else 10.5f
            val msg = if (layout.mode == FanMode.ANCESTOR_WHEEL) {
                "Left: Paternal Line  ·  Right: Maternal Line"
            } else {
                "Children align directly outside their own parents"
            }
            val guideY = rC + (if (displayedSweepDeg <= 195f) 28f else 54f)
            canvas.drawText(msg, 0f, guideY, guidePaint)
        }

        canvas.restore()
    }

    private fun resolveSliceColor(slice: FanSlice, pal: FanPalette, lens: FanColorLens): SliceColorSpec {
        return when (lens) {
            FanColorLens.FAMILY_BRANCH -> pal.branches[slice.branchIndex % pal.branches.size]
            FanColorLens.VITAL_STATUS -> {
                if (hideDeceasedStatus) {
                    pal.genRings[slice.ringIndex % pal.genRings.size]
                } else if (slice.person?.isLiving != false) {
                    pal.vitalLiving
                } else {
                    pal.vitalDeceased
                }
            }
            FanColorLens.BLOODLINE -> if (slice.isAdoptiveEdge) pal.adoptiveEdge else pal.bioEdge
            FanColorLens.GENERATION -> pal.genRings[slice.ringIndex % pal.genRings.size]
        }
    }

    private fun mapSweepAngle(baseAngleDeg: Float, ratio: Float): Float {
        return -90f + (baseAngleDeg + 90f) * ratio
    }

    private fun isAngleInRange(tapDeg: Float, a1: Float, a2: Float): Boolean {
        val mid = (a1 + a2) * 0.5f
        val halfSpan = (a2 - a1) * 0.5f
        var diff = tapDeg - mid
        while (diff > 180f) diff -= 360f
        while (diff < -180f) diff += 360f
        return abs(diff) <= halfSpan
    }

    private fun buildPalette(dark: Boolean): FanPalette {
        if (dark) {
            return FanPalette(
                bgColor = Color.parseColor("#11100E"),
                crosshairColor = Color.argb(18, 242, 237, 230),
                ghostStrokeColor = Color.argb(46, 242, 237, 230),
                guideTextColor = Color.parseColor("#A89F94"),
                goldAccentColor = Color.parseColor("#D98A4E"),
                center = SliceColorSpec(
                    Color.parseColor("#2B2219"), Color.parseColor("#3D2F21"),
                    Color.parseColor("#D98A4E"), Color.parseColor("#F7F2EA")
                ),
                genRings = listOf(
                    SliceColorSpec(Color.parseColor("#2A221B"), Color.parseColor("#3B2F24"), Color.parseColor("#D98A4E"), Color.parseColor("#F5EFE6")),
                    SliceColorSpec(Color.parseColor("#29211F"), Color.parseColor("#3B2E2B"), Color.parseColor("#C98A72"), Color.parseColor("#F7EFEA")),
                    SliceColorSpec(Color.parseColor("#1C242E"), Color.parseColor("#273444"), Color.parseColor("#6C9AC4"), Color.parseColor("#EEF5FC")),
                    SliceColorSpec(Color.parseColor("#25202E"), Color.parseColor("#352E44"), Color.parseColor("#9C8BC2"), Color.parseColor("#F2EFFA")),
                    SliceColorSpec(Color.parseColor("#2C1E23"), Color.parseColor("#3F2A32"), Color.parseColor("#C97893"), Color.parseColor("#FBF0F4")),
                    SliceColorSpec(Color.parseColor("#1D2923"), Color.parseColor("#2A3C33"), Color.parseColor("#5FA882"), Color.parseColor("#EFF7F2"))
                ),
                branches = listOf(
                    SliceColorSpec(Color.parseColor("#2D231A"), Color.parseColor("#423325"), Color.parseColor("#D98A4E"), Color.parseColor("#FAF3EA")),
                    SliceColorSpec(Color.parseColor("#2C1F23"), Color.parseColor("#402C32"), Color.parseColor("#C97893"), Color.parseColor("#FBF0F4")),
                    SliceColorSpec(Color.parseColor("#1A242E"), Color.parseColor("#253444"), Color.parseColor("#6C9AC4"), Color.parseColor("#EEF5FC")),
                    SliceColorSpec(Color.parseColor("#262130"), Color.parseColor("#372F46"), Color.parseColor("#9E8EC4"), Color.parseColor("#F3F0FA")),
                    SliceColorSpec(Color.parseColor("#26231D"), Color.parseColor("#373228"), Color.parseColor("#B59E7A"), Color.parseColor("#F5F0E6")),
                    SliceColorSpec(Color.parseColor("#1C2823"), Color.parseColor("#293B33"), Color.parseColor("#5FA882"), Color.parseColor("#EFF7F2"))
                ),
                vitalLiving = SliceColorSpec(Color.parseColor("#29221B"), Color.parseColor("#3B3025"), Color.parseColor("#D98A4E"), Color.parseColor("#F5EFE6")),
                vitalDeceased = SliceColorSpec(Color.parseColor("#201F1E"), Color.parseColor("#2E2C2A"), Color.parseColor("#7D7872"), Color.parseColor("#E6E1DA")),
                bioEdge = SliceColorSpec(Color.parseColor("#28211B"), Color.parseColor("#3B3025"), Color.parseColor("#D98A4E"), Color.parseColor("#F5EFE6")),
                adoptiveEdge = SliceColorSpec(Color.parseColor("#2B1F1B"), Color.parseColor("#402D27"), Color.parseColor("#C87A5C"), Color.parseColor("#FAF0EA"))
            )
        }

        // Light Linen Mode: Strictly ZERO green! Warm parchment, champagne, sandstone, amber, plum, slate.
        return FanPalette(
            bgColor = Color.parseColor("#F6F1E7"),
            crosshairColor = Color.argb(24, 60, 44, 24),
            ghostStrokeColor = Color.argb(46, 84, 68, 52),
            guideTextColor = Color.parseColor("#746657"),
            goldAccentColor = Color.parseColor("#B45309"),
            center = SliceColorSpec(
                Color.parseColor("#FFFDF9"), Color.parseColor("#F3E3C3"),
                Color.parseColor("#B45309"), Color.parseColor("#241D15")
            ),
            genRings = listOf(
                SliceColorSpec(Color.parseColor("#FCF5E8"), Color.parseColor("#F2E0BF"), Color.parseColor("#C59A55"), Color.parseColor("#241D15")),
                SliceColorSpec(Color.parseColor("#FAF0E6"), Color.parseColor("#EDD6C0"), Color.parseColor("#C48A62"), Color.parseColor("#261C15")),
                SliceColorSpec(Color.parseColor("#F5EFF7"), Color.parseColor("#E3D5E8"), Color.parseColor("#A288B0"), Color.parseColor("#231A26")),
                SliceColorSpec(Color.parseColor("#EEF2F7"), Color.parseColor("#D6E0EC"), Color.parseColor("#7F96B0"), Color.parseColor("#1A212B")),
                SliceColorSpec(Color.parseColor("#F9EFEA"), Color.parseColor("#EBD5CB"), Color.parseColor("#BA7B66"), Color.parseColor("#281B17")),
                SliceColorSpec(Color.parseColor("#F7F0DE"), Color.parseColor("#E8D5B0"), Color.parseColor("#B08D4F"), Color.parseColor("#241D15"))
            ),
            branches = listOf(
                SliceColorSpec(Color.parseColor("#FCF4E4"), Color.parseColor("#F0DCBA"), Color.parseColor("#C49547"), Color.parseColor("#241D15")),
                SliceColorSpec(Color.parseColor("#FAF0EB"), Color.parseColor("#EED3C7"), Color.parseColor("#BE785D"), Color.parseColor("#261A15")),
                SliceColorSpec(Color.parseColor("#EEF3F8"), Color.parseColor("#D3E0EE"), Color.parseColor("#6F8FB0"), Color.parseColor("#18212B")),
                SliceColorSpec(Color.parseColor("#F5EFF8"), Color.parseColor("#E2D3EA"), Color.parseColor("#997AAD"), Color.parseColor("#221926")),
                SliceColorSpec(Color.parseColor("#F7F2E8"), Color.parseColor("#E5D9C3"), Color.parseColor("#9C8662"), Color.parseColor("#241E16")),
                SliceColorSpec(Color.parseColor("#FBF1E3"), Color.parseColor("#EED9BC"), Color.parseColor("#BA8648"), Color.parseColor("#261D14"))
            ),
            vitalLiving = SliceColorSpec(Color.parseColor("#FCF5E8"), Color.parseColor("#F2E0BF"), Color.parseColor("#B45309"), Color.parseColor("#241D15")),
            vitalDeceased = SliceColorSpec(Color.parseColor("#EFECE6"), Color.parseColor("#DFDAD0"), Color.parseColor("#968D80"), Color.parseColor("#38322B")),
            bioEdge = SliceColorSpec(Color.parseColor("#FCF4E6"), Color.parseColor("#F0DCBA"), Color.parseColor("#B45309"), Color.parseColor("#241D15")),
            adoptiveEdge = SliceColorSpec(Color.parseColor("#F9ECE6"), Color.parseColor("#ECCFC2"), Color.parseColor("#BC6F52"), Color.parseColor("#291914"))
        )
    }

    companion object {
        private const val MIN_SCALE = 0.6f
        private const val MAX_SCALE = 8.0f
    }
}
