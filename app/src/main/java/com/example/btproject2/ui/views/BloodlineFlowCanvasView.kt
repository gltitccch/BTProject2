package com.example.btproject2.ui.views

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.example.btproject2.engine.*
import com.example.btproject2.utils.CanvasCameraMath
import com.example.btproject2.utils.ThemePreferences
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * High-craft 60fps Fluid Water-Flow Bloodline Canvas View.
 *
 * Visualizes multi-path biological bloodlines, generation bands (GEN 1..20+),
 * animated marriage bridge hearts (♥), Legal Adoption dotted arcs,
 * Heritage Slate-Blue (Male) / Rose-Pink (Female) circular medallions,
 * and silky 60fps droplet-tracking camera with zero per-frame allocations in [onDraw].
 */
class BloodlineFlowCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onNodeTapped: ((FlowNode) -> Unit)? = null
    var onPlaybackStateChanged: ((stageIndex: Int, isPlaying: Boolean, timelineFraction: Float) -> Unit)? = null
    var onCameraFollowChanged: ((isFollowing: Boolean) -> Unit)? = null

    private var model: FlowGraphModel? = null
    private var showContextNodes: Boolean = true
    private var softHapticEnabled: Boolean = true
    private var speedMultiplier: Float = 1.0f
    private var isPreviewPlateMode: Boolean = false

    // Playback timeline state (milliseconds)
    private var isPlaying: Boolean = false
    private var timelineMs: Float = 0f
    private var lastFrameWallMs: Long = 0L
    private var currentStageIdx: Int = 0
    private var lastReportedStageIdx: Int = -1
    private var postFinishSettleUntilMs: Long = 0L

    private val stageOverlapMs = 0f

    // Node impact & marriage heart animations
    private val litNodeIds = HashSet<String>()
    private val nodeImpactStartWallMs = HashMap<String, Long>()
    private val marriageHeartImpactWallMs = HashMap<String, Long>()
    private val marriageHeartActiveIds = HashSet<String>()

    // Precomputed edge world Paths & Lengths (built on setGraph, zero alloc in onDraw)
    private var cachedEdgePaths: List<Path> = emptyList()
    private var cachedEdgeMeasures: List<PathMeasure> = emptyList()
    private var cachedEdgeLengths: FloatArray = FloatArray(0)
    private var cachedNodeLookup: Map<String, FlowNode> = emptyMap()

    // Smooth camera state (continuous 60fps damping)
    private var cameraScale = 1f
    private var targetCamScale = 1f
    private var cameraPanX = 0f
    private var cameraPanY = 0f
    private var targetCamPanX = 0f
    private var targetCamPanY = 0f
    private var cameraFollowing = false
    private var userTookCameraControl = false
    private var hasInitializedCamera = false
    private var isDraggingScrollbar = false
    private var isScaling = false
    private var hadMultiTouchInGesture = false
    private var lastScaleEndMs = 0L
    private var lastFocusX = 0f
    private var lastFocusY = 0f

    // Theme palette colors (Light Linen & Warm Obsidian)
    private var isDarkMode = true
    private var colorCanvasBg = Color.parseColor("#11100E")
    private var colorSurfaceBg = Color.parseColor("#1A1816")
    private var colorBandEvenTint = Color.argb(14, 164, 128, 86)
    private var colorBandOddTint = Color.TRANSPARENT
    private var colorGenDivider = Color.parseColor("#2E2A25")
    private var colorGenBadgeText = Color.parseColor("#746B62")
    private var colorPipeInactive = Color.parseColor("#2E2A25")
    private var colorBioDark = Color.parseColor("#8A6238")
    private var colorBioMid = Color.parseColor("#D98A4E")
    private var colorBioCrest = Color.parseColor("#F5C794")
    private var colorWaterAura = Color.argb(72, 217, 138, 78)
    private var colorWaterDropRim = Color.parseColor("#FFF4E6")
    private var colorAccent = Color.parseColor("#D98A4E")
    private var colorAccentSoft = Color.argb(38, 217, 138, 78)
    private var colorWarn = Color.parseColor("#E06C62")
    private var colorLegacy = Color.parseColor("#746B62")
    private var colorCardBg = Color.parseColor("#1A1816")
    private var colorCardUnreachedBg = Color.parseColor("#161412")
    private var colorDimRing = Color.parseColor("#38332D")
    private var colorDimInk = Color.parseColor("#746B62")
    private var colorTextPrimary = Color.parseColor("#F2EDE6")
    private var colorTextSecondary = Color.parseColor("#A89F94")
    private var colorPopText = Color.parseColor("#14100C")
    private var colorScrollTrack = Color.argb(42, 217, 138, 78)
    private var colorScrollThumb = Color.parseColor("#D98A4E")

    // Gender Medallion & Marriage Colors
    private var colorMaleRing = Color.parseColor("#79AEDD")
    private var colorMaleFill = Color.parseColor("#1C2530")
    private var colorMaleInk = Color.parseColor("#C8E0F7")
    private var colorFemaleRing = Color.parseColor("#DC8EA4")
    private var colorFemaleFill = Color.parseColor("#2D1D24")
    private var colorFemaleInk = Color.parseColor("#F4D2DC")
    private var colorMarriageAura = Color.argb(66, 201, 120, 147)
    private var colorMarriageDropCore = Color.parseColor("#FFF5F8")
    private var colorSeparatorRim = Color.parseColor("#11100E")

    private var bioShader: LinearGradient? = null
    private var warnShader: LinearGradient? = null

    // Pre-allocated Paints & Geometry Buffers (ZERO allocations inside onDraw)
    private val density = resources.displayMetrics.density
    private val pBg = Paint()
    private val pBandFill = Paint()
    private val pDivider = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pGenTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        textSize = 9.2f
    }
    private val pPipeTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.9f
    }
    private val pStreamAura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 7.6f
    }
    private val pStreamCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.6f
    }
    private val pWaterShimmer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.65f
    }
    private val pDottedLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.2f
    }
    private val pTetherLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
    }
    private val pDroplet = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pDropletStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val pHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pRipple = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pCardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pCardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pNodeInitials = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 12f
    }
    private val pNodeName = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 10.5f
    }
    private val pNodeRole = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 8.6f
    }
    private val pEdgePillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 8.4f
    }
    private val pHeartIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 9.5f
    }
    private val pPopBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pPopText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 8.4f
    }
    private val pScrollTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pScrollThumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pBmpNormal = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pBmpDim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 150 }
    private val pBmpDeceased = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    private val pBmpDeceasedDim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 140
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    private val pPhotoSepRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f
    }
    private val tempPhotoRect = RectF()

    private val dashDividers = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    private val dashIdleDotted = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    private val dashTether = DashPathEffect(floatArrayOf(4f, 4f), 0f)
    private val marchingDashEffects = Array(12) { i ->
        DashPathEffect(floatArrayOf(8f, 6f), 14f - i * (14f / 12f))
    }
    private val waterShimmerEffects = Array(24) { i ->
        DashPathEffect(floatArrayOf(11f, 21f), 32f - i * (32f / 24f))
    }

    private val segmentPath = Path()
    private val tetherPath = Path()
    private val tempRect = RectF()
    private val contentBoundsRect = RectF()
    private val pillRect = RectF()
    private val scrollTrackRect = RectF()
    private val scrollThumbRect = RectF()
    private val posTan = FloatArray(2)
    private val velTan = FloatArray(2)

    private val frameRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val m = model ?: return
            if (lastFrameWallMs == 0L) lastFrameWallMs = now
            val dt = min(50L, max(0L, now - lastFrameWallMs)).toFloat()
            lastFrameWallMs = now

            if (isPreviewPlateMode) {
                invalidate()
                if (isAttachedToWindow && visibility == VISIBLE) {
                    postOnAnimation(this)
                }
                return
            }

            val maxMs = getTotalTimelineMs(m)
            var justFinished = false
            if (isPlaying) {
                timelineMs += dt * speedMultiplier
                if (timelineMs >= maxMs) {
                    timelineMs = maxMs
                    isPlaying = false
                    justFinished = true
                    postFinishSettleUntilMs = now + 2400L
                }
            }

            advanceAnimationLogic(m, now)

            // Silky critically-damped 60fps camera tracking along droplet + zoom smoothing
            if (cameraFollowing && !userTookCameraControl && !isDraggingScrollbar && width > 0 && height > 0) {
                updateContinuousDropletCameraTarget(m)
            }
            val lerp = 1f - exp(-7.5f * (dt / 1000f))
            val camMoving = !isScaling && (
                abs(targetCamPanX - cameraPanX) > 0.35f ||
                abs(targetCamPanY - cameraPanY) > 0.35f ||
                abs(targetCamScale - cameraScale) > 0.002f
            )
            if (camMoving) {
                cameraPanX += (targetCamPanX - cameraPanX) * lerp
                cameraPanY += (targetCamPanY - cameraPanY) * lerp
                cameraScale += (targetCamScale - cameraScale) * lerp
            } else if (!isScaling) {
                cameraPanX = targetCamPanX
                cameraPanY = targetCamPanY
                cameraScale = targetCamScale
            }

            if (justFinished) {
                notifyStateChanged()
            }
            invalidate()

            val activeRipples = hasActiveImpactAnimations(now)
            val inSettle = now < postFinishSettleUntilMs
            val hasAnyAnimatedStream = m.edges.isNotEmpty() && !isPreviewPlateMode
            if (isAttachedToWindow && visibility == VISIBLE &&
                (isPlaying || activeRipples || inSettle || camMoving || hasAnyAnimatedStream)
            ) {
                postOnAnimation(this)
            } else {
                lastFrameWallMs = 0L
            }
        }
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            if (isPreviewPlateMode) return false
            isScaling = true
            hadMultiTouchInGesture = true
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            // Freeze any in-flight follow glide so it never fights the pinch
            targetCamPanX = cameraPanX
            targetCamPanY = cameraPanY
            targetCamScale = cameraScale
            setInternalUserCameraControl(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (isPreviewPlateMode || width <= 0 || height <= 0) return false
            val m = model ?: return false
            val bounds = computeContentBounds(m)
            val updated = CanvasCameraMath.applyPanScalePinchZoom(
                camera = CanvasCameraMath.PanScaleCamera(cameraPanX, cameraPanY, cameraScale),
                viewWidth = width.toFloat(),
                viewHeight = height.toFloat(),
                prevFocusX = lastFocusX,
                prevFocusY = lastFocusY,
                focusX = detector.focusX,
                focusY = detector.focusY,
                rawScaleFactor = detector.scaleFactor,
                minScale = 0.28f * density,
                maxScale = 2.2f * density,
                contentLeft = bounds.left,
                contentTop = bounds.top,
                contentRight = bounds.right,
                contentBottom = bounds.bottom
            )
            cameraPanX = updated.panX
            cameraPanY = updated.panY
            cameraScale = updated.scale
            targetCamPanX = cameraPanX
            targetCamPanY = cameraPanY
            targetCamScale = cameraScale
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            isScaling = false
            lastScaleEndMs = SystemClock.uptimeMillis()
        }
    }).apply {
        isQuickScaleEnabled = false
    }

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = !isPreviewPlateMode

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (isPreviewPlateMode || isDraggingScrollbar) return false
            if (isScaling || scaleDetector.isInProgress || e2.pointerCount > 1) return false
            if (SystemClock.uptimeMillis() - lastScaleEndMs < CanvasCameraMath.POST_SCALE_PAN_COOLDOWN_MS) return false
            setInternalUserCameraControl(true)
            cameraPanX -= distanceX
            cameraPanY -= distanceY
            clampPan()
            targetCamPanX = cameraPanX
            targetCamPanY = cameraPanY
            invalidate()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (isPreviewPlateMode || hadMultiTouchInGesture) return false
            fitToScreen()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (isPreviewPlateMode || hadMultiTouchInGesture || isScaling) return false
            if (SystemClock.uptimeMillis() - lastScaleEndMs < 120L) return false
            val m = model ?: return false
            val wx = (e.x - cameraPanX) / cameraScale
            val wy = (e.y - cameraPanY) / cameraScale
            val candidates = (if (showContextNodes) m.contextNodes else emptyList()) + m.primaryNodes
            for (n in candidates.asReversed()) {
                val isCtx = n.role == FlowNodeRole.CONTEXT_NEIGHBOR || n.isMissingParentGhost
                val r = if (isCtx) 19f else 24f
                val dx = wx - n.x
                val dy = wy - n.y
                val inCircle = (dx * dx + dy * dy) <= r * r
                val labelW = 92f
                val labelTop = n.y + r
                val labelBottom = n.y + r + 32f
                val inLabel = wx in (n.x - labelW * 0.5f)..(n.x + labelW * 0.5f) && wy in labelTop..labelBottom
                if (inCircle || inLabel) {
                    onNodeTapped?.invoke(n)
                    return true
                }
            }
            return false
        }
    })

    init {
        updateThemeColors()
        pDivider.pathEffect = dashDividers
        pTetherLine.pathEffect = dashTether
    }

    fun updateThemeColors() {
        isDarkMode = ThemePreferences.isDarkTheme(context)
        if (isDarkMode) {
            colorCanvasBg = Color.parseColor("#0D0C0B")
            colorSurfaceBg = Color.parseColor("#1A1816")
            colorBandEvenTint = Color.argb(12, 217, 138, 78)
            colorBandOddTint = Color.TRANSPARENT
            colorGenDivider = Color.parseColor("#24211D")
            colorGenBadgeText = Color.parseColor("#746B62")
            colorPipeInactive = Color.parseColor("#2E2A25")
            colorBioDark = Color.parseColor("#D98A4E")
            colorBioMid = Color.parseColor("#D98A4E")
            colorBioCrest = Color.parseColor("#F0C18C")
            colorWaterAura = Color.argb(66, 217, 138, 78)
            colorWaterDropRim = Color.parseColor("#FFF4E6")
            colorAccent = Color.parseColor("#D98A4E")
            colorAccentSoft = Color.argb(38, 217, 138, 78)
            colorWarn = Color.parseColor("#E06C6C")
            colorLegacy = Color.parseColor("#746B62")
            colorCardBg = Color.parseColor("#1A1816")
            colorCardUnreachedBg = Color.parseColor("#141210")
            colorDimRing = Color.parseColor("#342F2A")
            colorDimInk = Color.parseColor("#746B62")
            colorTextPrimary = Color.parseColor("#F2EDE6")
            colorTextSecondary = Color.parseColor("#A89F94")
            colorPopText = Color.parseColor("#14100C")
            colorScrollTrack = Color.argb(42, 217, 138, 78)
            colorScrollThumb = Color.parseColor("#D98A4E")
            // Distinct Men (Steel Blue) & Women (Dusty Rose) synced 1-to-1 with GenderMedallionPalette
            val mSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = true)
            val fSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Female", isLiving = true, isDark = true)
            colorMaleRing = mSpec.ring
            colorMaleFill = mSpec.fill
            colorMaleInk = mSpec.ink
            colorFemaleRing = fSpec.ring
            colorFemaleFill = fSpec.fill
            colorFemaleInk = fSpec.ink
            colorSeparatorRim = mSpec.separatorRim
            colorMarriageAura = Color.argb(66, 201, 120, 147)
            colorMarriageDropCore = Color.parseColor("#FFF5F8")
        } else {
            // Pure Warm Linen & Heritage Blue / Dusty Rose Pink (Zero Green Leaks)
            colorCanvasBg = Color.parseColor("#EFECE4")
            colorSurfaceBg = Color.parseColor("#FFFFFF")
            colorBandEvenTint = Color.argb(14, 164, 128, 86)
            colorBandOddTint = Color.TRANSPARENT
            colorGenDivider = Color.parseColor("#EAE4D9")
            colorGenBadgeText = Color.parseColor("#837C73")
            colorPipeInactive = Color.parseColor("#D6CFC1")
            colorBioDark = Color.parseColor("#92400E")
            colorBioMid = Color.parseColor("#B45309")
            colorBioCrest = Color.parseColor("#FBBF24")
            colorWaterAura = Color.argb(54, 180, 83, 9)
            colorWaterDropRim = Color.parseColor("#FEF3C7")
            colorAccent = Color.parseColor("#A94D0B")
            colorAccentSoft = Color.parseColor("#F9EFE2")
            colorWarn = Color.parseColor("#B42318")
            colorLegacy = Color.parseColor("#837C73")
            colorCardBg = Color.parseColor("#FFFFFF")
            colorCardUnreachedBg = Color.parseColor("#F8F6F1")
            colorDimRing = Color.parseColor("#CFC8BA")
            colorDimInk = Color.parseColor("#928B81")
            colorTextPrimary = Color.parseColor("#1F1D1A")
            colorTextSecondary = Color.parseColor("#57524C")
            colorPopText = Color.WHITE
            colorScrollTrack = Color.argb(42, 180, 83, 9)
            colorScrollThumb = Color.parseColor("#A94D0B")
            // Distinct Men (Heritage Slate Blue) & Women (Dusty Rose Pink) synced 1-to-1 with GenderMedallionPalette
            val mSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = false)
            val fSpec = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Female", isLiving = true, isDark = false)
            colorMaleRing = mSpec.ring
            colorMaleFill = mSpec.fill
            colorMaleInk = mSpec.ink
            colorFemaleRing = fSpec.ring
            colorFemaleFill = fSpec.fill
            colorFemaleInk = fSpec.ink
            colorSeparatorRim = mSpec.separatorRim
            colorMarriageAura = Color.argb(56, 184, 74, 112)
            colorMarriageDropCore = Color.parseColor("#FFF5F8")
        }

        rebuildShaders()
        invalidate()
    }

    private fun rebuildShaders() {
        val m = model
        val w = m?.worldWidth ?: 440f
        val h = m?.worldHeight ?: 500f
        bioShader = LinearGradient(
            0f, h, w, 0f,
            intArrayOf(colorBioDark, colorBioMid, colorBioCrest),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        warnShader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(colorAccent, colorWarn),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    fun setPreviewPlateMode(enabled: Boolean) {
        isPreviewPlateMode = enabled
        if (enabled) {
            isClickable = false
            isFocusable = false
            cameraFollowing = false
        }
        invalidate()
    }

    fun setGraph(newModel: FlowGraphModel, startAtStage: Int = 0, autoPlay: Boolean = true) {
        model = newModel
        val allList = newModel.primaryNodes + newModel.contextNodes
        cachedNodeLookup = allList.associateBy { it.id }

        val paths = ArrayList<Path>(newModel.edges.size)
        val measures = ArrayList<PathMeasure>(newModel.edges.size)
        val lengths = FloatArray(newModel.edges.size)

        // Schedule collision-free multi-lane bus Y per generation gap using shared BloodlinePipeNetworkEngine!
        val laneRequests = ArrayList<com.example.btproject2.engine.BloodlinePipeNetworkEngine.HorizontalChannelRequest>()
        val groupKeyByEdgeIdx = HashMap<Int, String>(newModel.edges.size)
        val spanByGroupKey = LinkedHashMap<String, Pair<Float, Float>>()
        val metaByGroupKey = LinkedHashMap<String, Triple<String, Float, Pair<Float, Float>>>() // gapKey, prefY, (minY, maxY)
        newModel.edges.forEachIndexed { idx, edge ->
            if (edge.kind == FlowEdgeKind.LEGAL_ADOPTION_OVERLAY || edge.kind == FlowEdgeKind.MARRIAGE_BRIDGE) return@forEachIndexed
            val n1 = cachedNodeLookup[edge.fromId] ?: return@forEachIndexed
            val n2 = cachedNodeLookup[edge.toId] ?: return@forEachIndexed
            if (abs(n2.y - n1.y) < 18f) return@forEachIndexed
            val upper = if (n1.y < n2.y) n1 else n2
            val lower = if (n1.y < n2.y) n2 else n1
            val parentUnion = newModel.coupleUnions.firstOrNull { u ->
                !u.isMarriageBridge && (u.leftNodeId == upper.id || u.rightNodeId == upper.id)
            }
            val upperX = parentUnion?.unionX ?: upper.x
            val upperY = if (parentUnion != null) parentUnion.unionY + 8f else upper.y + 50f
            val lowerY = lower.y - 23f
            val maxInterBot = newModel.primaryNodes
                .filter { it.id != upper.id && it.id != lower.id && it.y > upper.y + 24f && it.y < lower.y - 24f }
                .maxOfOrNull { it.y + 52f }
            val prefY = com.example.btproject2.engine.TreeGridLayoutEngine.computeSafeCrossGenBusY(
                startY = upperY,
                endY = lowerY,
                maxIntermediateBottomY = maxInterBot,
                topMargin = 14f,
                bottomMargin = 14f
            )
            val srcKey = parentUnion?.let { "U:${minOf(it.leftNodeId, it.rightNodeId)}|${maxOf(it.leftNodeId, it.rightNodeId)}" } ?: "P:${upper.id}"
            val gapKey = "${(upper.y / 60f).toInt()}->${(lower.y / 60f).toInt()}"
            val gKey = "$srcKey:$gapKey"
            groupKeyByEdgeIdx[idx] = gKey
            val eMin = min(upperX, lower.x)
            val eMax = max(upperX, lower.x)
            val prev = spanByGroupKey[gKey]
            spanByGroupKey[gKey] = if (prev == null) eMin to eMax else min(prev.first, eMin) to max(prev.second, eMax)
            if (!metaByGroupKey.containsKey(gKey)) {
                val minAllow = (maxInterBot ?: upperY) + 10f
                val maxAllow = max(minAllow, lowerY - 10f)
                metaByGroupKey[gKey] = Triple(gapKey, prefY, minAllow to maxAllow)
            }
        }
        for ((gKey, span) in spanByGroupKey) {
            val (gapKey, prefY, bounds) = metaByGroupKey[gKey] ?: continue
            laneRequests.add(
                com.example.btproject2.engine.BloodlinePipeNetworkEngine.HorizontalChannelRequest(
                    id = gKey,
                    gapKey = gapKey,
                    minX = span.first,
                    maxX = span.second,
                    preferredY = prefY,
                    minAllowedY = bounds.first,
                    maxAllowedY = bounds.second,
                    laneSpacing = 14f,
                    horizontalCushion = 10f
                )
            )
        }
        val scheduledMidYByGroup = com.example.btproject2.engine.BloodlinePipeNetworkEngine.assignHorizontalLanes(laneRequests)

        newModel.edges.forEachIndexed { idx, edge ->
            val n1 = cachedNodeLookup[edge.fromId]
            val n2 = cachedNodeLookup[edge.toId]
            val path = Path()
            if (n1 != null && n2 != null) {
                val forcedMidY = groupKeyByEdgeIdx[idx]?.let { scheduledMidYByGroup[it] }
                buildWorldEdgePath(newModel, n1, n2, edge, path, forcedMidY)
            }
            val pm = PathMeasure(path, false)
            paths.add(path)
            measures.add(pm)
            lengths[idx] = pm.length
        }
        cachedEdgePaths = paths
        cachedEdgeMeasures = measures
        cachedEdgeLengths = lengths

        rebuildShaders()
        userTookCameraControl = false
        hasInitializedCamera = false
        marriageHeartImpactWallMs.clear()
        marriageHeartActiveIds.clear()

        if (isPreviewPlateMode) {
            val endStage = newModel.stages.lastIndex.coerceAtLeast(0)
            jumpToStage(endStage)
            fitToScreenImmediate()
            removeCallbacks(frameRunnable)
            postOnAnimation(frameRunnable)
            return
        }

        configureInitialCamera(newModel)
        if (autoPlay && newModel.stages.size > 1) {
            replay()
        } else {
            jumpToStage(startAtStage)
        }
    }

    fun play() {
        val m = model ?: return
        val maxMs = getTotalTimelineMs(m)
        if (timelineMs >= maxMs - 10f) {
            replay()
            return
        }
        isPlaying = true
        setCameraFollowing(true)
        lastFrameWallMs = System.currentTimeMillis()
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
        notifyStateChanged()
    }

    fun pause() {
        isPlaying = false
        postFinishSettleUntilMs = System.currentTimeMillis() + 500L
        notifyStateChanged()
        invalidate()
    }

    fun togglePlay() {
        if (isPlaying) pause() else play()
    }

    fun replay() {
        val m = model ?: return
        userTookCameraControl = false
        cameraFollowing = true
        onCameraFollowChanged?.invoke(true)
        timelineMs = 0f
        currentStageIdx = 0
        lastReportedStageIdx = -1
        litNodeIds.clear()
        nodeImpactStartWallMs.clear()
        marriageHeartImpactWallMs.clear()
        marriageHeartActiveIds.clear()
        val now = System.currentTimeMillis()
        m.primaryNodes.firstOrNull()?.let { startNode ->
            litNodeIds.add(startNode.id)
            nodeImpactStartWallMs[startNode.id] = now
        }
        configureInitialCamera(m)
        isPlaying = m.stages.size > 1
        lastFrameWallMs = now
        postFinishSettleUntilMs = now + 1400L
        advanceAnimationLogic(m, now)
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
        notifyStateChanged()
        invalidate()
    }

    fun jumpToStage(stageIdx: Int) {
        val m = model ?: return
        val clamped = stageIdx.coerceIn(0, max(0, m.stages.lastIndex))
        val stageDur = effectiveStageDurationMs(m)
        isPlaying = false
        currentStageIdx = clamped
        timelineMs = if (clamped == 0) 0f else getStageStartMs(m, clamped) + stageDur

        litNodeIds.clear()
        m.primaryNodes.firstOrNull()?.let { litNodeIds.add(it.id) }
        val now = System.currentTimeMillis()
        nodeImpactStartWallMs.clear()
        marriageHeartImpactWallMs.clear()
        marriageHeartActiveIds.clear()
        m.edges.filter { it.stageIndex <= clamped }.forEach { e ->
            litNodeIds.add(e.fromId)
            litNodeIds.add(e.toId)
            if (e.stageIndex == clamped && !isPreviewPlateMode) {
                nodeImpactStartWallMs[e.toId] = now
            }
            if (e.kind == FlowEdgeKind.MARRIAGE_BRIDGE) {
                findUnionForEdge(m, e)?.let { u ->
                    marriageHeartActiveIds.add(u.id)
                    if (e.stageIndex == clamped && !isPreviewPlateMode) {
                        marriageHeartImpactWallMs[u.id] = now
                    }
                }
            }
        }
        if (clamped == 0 && !isPreviewPlateMode) {
            m.primaryNodes.firstOrNull()?.let { nodeImpactStartWallMs[it.id] = now }
        }

        if (!isPreviewPlateMode) {
            userTookCameraControl = false
            cameraFollowing = true
            onCameraFollowChanged?.invoke(true)
            val minFollowScale = preferredFollowScale() * 0.85f
            if (targetCamScale < minFollowScale) {
                targetCamScale = preferredFollowScale()
            }
            updateCameraTargetForStage(m, clamped)
            postFinishSettleUntilMs = now + 1300L
            removeCallbacks(frameRunnable)
            postOnAnimation(frameRunnable)
        }
        lastReportedStageIdx = clamped
        notifyStateChanged()
        invalidate()
    }

    fun skipToEnd() {
        val m = model ?: return
        jumpToStage(m.stages.lastIndex.coerceAtLeast(0))
    }

    fun jumpToSharedRoot() {
        val m = model ?: return
        jumpToStage(m.rootStageIndex.coerceIn(0, m.stages.lastIndex.coerceAtLeast(0)))
    }

    fun scrubToFraction(fraction: Float) {
        val m = model ?: return
        val total = getTotalTimelineMs(m)
        val stageDur = effectiveStageDurationMs(m)
        isPlaying = false
        timelineMs = fraction.coerceIn(0f, 1f) * total
        litNodeIds.clear()
        marriageHeartActiveIds.clear()
        m.primaryNodes.firstOrNull()?.let { litNodeIds.add(it.id) }
        val now = System.currentTimeMillis()
        m.edges.forEach { edge ->
            val p = ((timelineMs - getStageStartMs(m, edge.stageIndex)) / stageDur).coerceIn(0f, 1f)
            if (p > 0.02f) litNodeIds.add(edge.fromId)
            if (p >= 0.96f) litNodeIds.add(edge.toId)
            if (edge.kind == FlowEdgeKind.MARRIAGE_BRIDGE && p >= 0.48f) {
                findUnionForEdge(m, edge)?.let { marriageHeartActiveIds.add(it.id) }
            }
        }
        var headerStage = 0
        for (st in 1..m.stages.lastIndex) {
            if (timelineMs >= getStageStartMs(m, st) + 50f) headerStage = st
        }
        currentStageIdx = headerStage
        lastReportedStageIdx = headerStage
        postFinishSettleUntilMs = now + 700L
        if (!isPreviewPlateMode) {
            userTookCameraControl = false
            cameraFollowing = true
            onCameraFollowChanged?.invoke(true)
            val minFollowScale = preferredFollowScale() * 0.85f
            if (targetCamScale < minFollowScale) {
                targetCamScale = preferredFollowScale()
            }
            updateContinuousDropletCameraTarget(m)
        }
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
        notifyStateChanged()
        invalidate()
    }

    fun nextStage() = jumpToStage(currentStageIdx + 1)
    fun prevStage() = jumpToStage(currentStageIdx - 1)

    fun setSpeedMultiplier(mult: Float) {
        speedMultiplier = mult.coerceIn(0.5f, 2.0f)
    }

    fun setShowContextNodes(show: Boolean) {
        showContextNodes = show
        invalidate()
    }

    fun setSoftHapticEnabled(enabled: Boolean) {
        softHapticEnabled = enabled
    }

    fun isCameraFollowing(): Boolean = cameraFollowing && !userTookCameraControl

    fun setCameraFollowing(enabled: Boolean) {
        userTookCameraControl = !enabled
        cameraFollowing = enabled
        onCameraFollowChanged?.invoke(enabled)
        if (enabled && model != null) {
            val minFollowScale = preferredFollowScale() * 0.85f
            if (targetCamScale < minFollowScale) {
                targetCamScale = preferredFollowScale()
            }
            updateContinuousDropletCameraTarget(model!!)
            removeCallbacks(frameRunnable)
            postOnAnimation(frameRunnable)
        }
        invalidate()
    }

    fun zoomIn() = adjustZoomBy(1.16f)
    fun zoomOut() = adjustZoomBy(0.86f)

    private fun adjustZoomBy(factor: Float) {
        val m = model ?: return
        if (width <= 0 || height <= 0) return
        val next = (targetCamScale * factor).coerceIn(0.28f * density, 2.2f * density)
        val cx = (width * 0.5f - targetCamPanX) / targetCamScale.coerceAtLeast(0.01f)
        val cy = (height * 0.45f - targetCamPanY) / targetCamScale.coerceAtLeast(0.01f)
        targetCamScale = next
        if (cameraFollowing && !userTookCameraControl) {
            updateContinuousDropletCameraTarget(m)
        } else {
            val bounds = computeContentBounds(m)
            val clamped = CanvasCameraMath.clampPanScaleCamera(
                camera = CanvasCameraMath.PanScaleCamera(
                    panX = width * 0.5f - cx * targetCamScale,
                    panY = height * 0.45f - cy * targetCamScale,
                    scale = targetCamScale
                ),
                viewWidth = width.toFloat(),
                viewHeight = height.toFloat(),
                contentLeft = bounds.left,
                contentTop = bounds.top,
                contentRight = bounds.right,
                contentBottom = bounds.bottom
            )
            targetCamPanX = clamped.panX
            targetCamPanY = clamped.panY
        }
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
    }

    private fun computeContentBounds(m: FlowGraphModel): RectF {
        val nodes = if (showContextNodes) m.primaryNodes + m.contextNodes else m.primaryNodes
        if (nodes.isEmpty()) {
            contentBoundsRect.set(0f, 0f, m.worldWidth, m.worldHeight)
            return contentBoundsRect
        }
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        nodes.forEach { n ->
            if (n.x < minX) minX = n.x
            if (n.x > maxX) maxX = n.x
            if (n.y < minY) minY = n.y
            if (n.y > maxY) maxY = n.y
        }
        contentBoundsRect.set(minX - 50f, minY - 46f, maxX + 50f, maxY + 62f)
        return contentBoundsRect
    }

    private fun preferredFollowScale(): Float {
        return if (width > 0) (width / 374f).coerceIn(0.88f * density, 1.32f * density) else 1.0f * density
    }

    fun fitToScreen() {
        val m = model ?: return
        if (width <= 0 || height <= 0) return
        setInternalUserCameraControl(true)
        val bounds = computeContentBounds(m)
        val leftPad = 46f * density
        val rightPad = 14f * density
        val topPad = if (isPreviewPlateMode) 20f * density else 52f * density
        val bottomPad = 18f * density
        val availW = (width - leftPad - rightPad).coerceAtLeast(1f)
        val availH = (height - topPad - bottomPad).coerceAtLeast(1f)
        val scaleX = availW / bounds.width().coerceAtLeast(1f)
        val scaleY = availH / bounds.height().coerceAtLeast(1f)
        targetCamScale = min(scaleX, scaleY).coerceIn(0.28f * density, 1.32f * density)
        targetCamPanX = leftPad + (availW - bounds.width() * targetCamScale) * 0.5f - bounds.left * targetCamScale
        targetCamPanY = topPad + (availH - bounds.height() * targetCamScale) * 0.5f - bounds.top * targetCamScale
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
    }

    private fun fitToScreenImmediate() {
        val m = model ?: return
        if (width <= 0 || height <= 0) return
        val bounds = computeContentBounds(m)
        val leftPad = 46f * density
        val rightPad = 14f * density
        val topPad = if (isPreviewPlateMode) 20f * density else 52f * density
        val bottomPad = 18f * density
        val availW = (width - leftPad - rightPad).coerceAtLeast(1f)
        val availH = (height - topPad - bottomPad).coerceAtLeast(1f)
        val scaleX = availW / bounds.width().coerceAtLeast(1f)
        val scaleY = availH / bounds.height().coerceAtLeast(1f)
        cameraScale = min(scaleX, scaleY).coerceIn(0.28f * density, 1.32f * density)
        targetCamScale = cameraScale
        cameraPanX = leftPad + (availW - bounds.width() * cameraScale) * 0.5f - bounds.left * cameraScale
        cameraPanY = topPad + (availH - bounds.height() * cameraScale) * 0.5f - bounds.top * cameraScale
        targetCamPanX = cameraPanX
        targetCamPanY = cameraPanY
        invalidate()
    }

    private fun setInternalUserCameraControl(userControlled: Boolean) {
        if (userTookCameraControl != userControlled) {
            userTookCameraControl = userControlled
            cameraFollowing = !userControlled
            onCameraFollowChanged?.invoke(!userControlled)
        }
    }

    private fun configureInitialCamera(m: FlowGraphModel) {
        if (width <= 0 || height <= 0) return
        if (isPreviewPlateMode) {
            fitToScreenImmediate()
            hasInitializedCamera = true
            return
        }
        cameraScale = preferredFollowScale()
        targetCamScale = cameraScale
        val firstNode = m.stages.firstOrNull()?.focusNodeIds
            ?.mapNotNull { cachedNodeLookup[it] }?.firstOrNull()
            ?: m.primaryNodes.firstOrNull()
        val fx = firstNode?.x ?: (m.worldWidth * 0.5f)
        val fy = firstNode?.y ?: (m.worldHeight * 0.5f)
        cameraPanX = width * 0.5f - fx * cameraScale
        cameraPanY = height * 0.45f - fy * cameraScale
        targetCamPanX = cameraPanX
        targetCamPanY = cameraPanY
        cameraFollowing = true
        userTookCameraControl = false
        onCameraFollowChanged?.invoke(true)
        hasInitializedCamera = true
    }

    private fun updateCameraTargetForStage(m: FlowGraphModel, stageIdx: Int) {
        if (isPreviewPlateMode || userTookCameraControl || width <= 0 || height <= 0) return
        val st = m.stages.getOrNull(stageIdx) ?: return
        val targetNode = st.focusNodeIds.lastOrNull()?.let { cachedNodeLookup[it] }
        val fx = targetNode?.x
            ?: st.focusNodeIds.mapNotNull { cachedNodeLookup[it]?.x }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: (m.worldWidth * 0.5f)
        val fy = targetNode?.y
            ?: st.focusNodeIds.mapNotNull { cachedNodeLookup[it]?.y }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: return
        targetCamPanX = width * 0.5f - fx * targetCamScale
        targetCamPanY = height * 0.45f - fy * targetCamScale
        cameraFollowing = true
    }

    private fun updateContinuousDropletCameraTarget(m: FlowGraphModel) {
        if (width <= 0 || height <= 0) return
        val stageDur = effectiveStageDurationMs(m)
        var foundActive = false
        for (idx in m.edges.indices) {
            if (idx >= cachedEdgeMeasures.size) break
            val edge = m.edges[idx]
            val rawP = ((timelineMs - getStageStartMs(m, edge.stageIndex)) / stageDur).coerceIn(0f, 1f)
            if (rawP > 0.001f && rawP < 0.995f && cachedEdgeLengths[idx] > 1f) {
                val ep = fluidEase(rawP)
                val pm = cachedEdgeMeasures[idx]
                if (pm.getPosTan(ep * cachedEdgeLengths[idx], posTan, velTan)) {
                    val dest = cachedNodeLookup[edge.toId]
                    val lookX = if (dest != null) posTan[0] + (dest.x - posTan[0]) * 0.18f else posTan[0]
                    val lookY = if (dest != null) posTan[1] + (dest.y - posTan[1]) * 0.18f else posTan[1]
                    targetCamPanX = width * 0.5f - lookX * targetCamScale
                    targetCamPanY = height * 0.45f - lookY * targetCamScale
                    foundActive = true
                    break
                }
            }
        }
        if (!foundActive) {
            updateCameraTargetForStage(m, currentStageIdx)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val m = model ?: return
        if (isPreviewPlateMode && w > 0 && h > 0) {
            fitToScreenImmediate()
            return
        }
        if (!hasInitializedCamera && w > 0 && h > 0) {
            configureInitialCamera(m)
            if (isPlaying) {
                removeCallbacks(frameRunnable)
                postOnAnimation(frameRunnable)
            }
        } else {
            clampPan()
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            removeCallbacks(frameRunnable)
        } else if (model != null && isAttachedToWindow) {
            lastFrameWallMs = System.currentTimeMillis()
            removeCallbacks(frameRunnable)
            postOnAnimation(frameRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameRunnable)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isPreviewPlateMode) return false
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        val m = model
        if (m != null && shouldShowScrollbar(m)) {
            val stripLeft = width - 28f * density
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    if (event.x >= stripLeft) {
                        isDraggingScrollbar = true
                        setInternalUserCameraControl(true)
                        applyScrollbarDrag(m, event.y)
                        return true
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isDraggingScrollbar) {
                        applyScrollbarDrag(m, event.y)
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDraggingScrollbar) {
                        isDraggingScrollbar = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                        invalidate()
                        return true
                    }
                }
            }
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> hadMultiTouchInGesture = false
            MotionEvent.ACTION_POINTER_DOWN -> hadMultiTouchInGesture = true
            MotionEvent.ACTION_POINTER_UP -> lastScaleEndMs = SystemClock.uptimeMillis()
        }

        scaleDetector.onTouchEvent(event)
        // Always forward to GestureDetector so its internal pointer anchor (mLastFocusX/Y)
        // stays continuously synced across pointer add/lift; onScroll/tap guards block any drag during pinch.
        gestureDetector.onTouchEvent(event)

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isScaling = false
            hadMultiTouchInGesture = false
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private fun applyScrollbarDrag(m: FlowGraphModel, touchY: Float) {
        val trackTop = 16f * density
        val trackBottom = height - 16f * density
        val frac = ((touchY - trackTop) / (trackBottom - trackTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val scaledH = m.worldHeight * cameraScale
        val minY = height - scaledH - 16f * density
        val maxY = 16f * density
        cameraPanY = maxY + frac * (minY - maxY)
        targetCamPanY = cameraPanY
        invalidate()
    }

    private fun clampPan() {
        val m = model ?: return
        if (width <= 0 || height <= 0) return
        val bounds = computeContentBounds(m)
        val clamped = CanvasCameraMath.clampPanScaleCamera(
            camera = CanvasCameraMath.PanScaleCamera(cameraPanX, cameraPanY, cameraScale),
            viewWidth = width.toFloat(),
            viewHeight = height.toFloat(),
            contentLeft = bounds.left,
            contentTop = bounds.top,
            contentRight = bounds.right,
            contentBottom = bounds.bottom
        )
        cameraPanX = clamped.panX
        cameraPanY = clamped.panY
    }

    private fun shouldShowScrollbar(m: FlowGraphModel): Boolean {
        if (isPreviewPlateMode || width <= 0 || height <= 0) return false
        return m.generationBands.size >= 6
    }

    private fun effectiveStageDurationMs(m: FlowGraphModel): Float = when {
        m.stages.size >= 11 -> 860f
        m.stages.size >= 7 -> 1020f
        else -> 1250f
    }

    private fun getStageStartMs(m: FlowGraphModel, stageNum: Int): Float {
        if (stageNum <= 1) return 0f
        val dur = effectiveStageDurationMs(m)
        return (stageNum - 1) * (dur - stageOverlapMs)
    }

    private fun getTotalTimelineMs(m: FlowGraphModel): Float {
        val dur = effectiveStageDurationMs(m)
        val maxStage = max(1, m.stages.lastIndex)
        return getStageStartMs(m, maxStage) + dur
    }

    private fun fluidEase(t: Float): Float {
        return if (t < 0.5f) 2f * t * t else {
            val inv = -2f * t + 2f
            1f - (inv * inv) * 0.5f
        }
    }

    private fun findUnionForEdge(m: FlowGraphModel, edge: FlowEdge): FlowCoupleUnion? {
        return m.coupleUnions.firstOrNull { u ->
            (u.leftNodeId == edge.fromId && u.rightNodeId == edge.toId) ||
                (u.leftNodeId == edge.toId && u.rightNodeId == edge.fromId)
        }
    }

    private fun advanceAnimationLogic(m: FlowGraphModel, nowWall: Long) {
        val stageDur = effectiveStageDurationMs(m)
        var headerStage = 0
        for (st in 1..m.stages.lastIndex) {
            if (timelineMs >= getStageStartMs(m, st) + 50f) {
                headerStage = st
            }
        }
        currentStageIdx = headerStage

        var anyNewImpact = false
        m.edges.forEach { edge ->
            val p = ((timelineMs - getStageStartMs(m, edge.stageIndex)) / stageDur).coerceIn(0f, 1f)
            if (p >= 0.96f && !litNodeIds.contains(edge.toId)) {
                litNodeIds.add(edge.toId)
                nodeImpactStartWallMs[edge.toId] = nowWall
                anyNewImpact = true
            }
            if (edge.kind == FlowEdgeKind.MARRIAGE_BRIDGE) {
                findUnionForEdge(m, edge)?.let { union ->
                    if (p >= 0.48f) {
                        if (marriageHeartActiveIds.add(union.id)) {
                            marriageHeartImpactWallMs[union.id] = nowWall
                        }
                    } else {
                        marriageHeartActiveIds.remove(union.id)
                    }
                }
            }
        }

        if (anyNewImpact && softHapticEnabled) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        if (headerStage != lastReportedStageIdx) {
            lastReportedStageIdx = headerStage
            updateCameraTargetForStage(m, headerStage)
            notifyStateChanged()
        } else if (isPlaying) {
            notifyStateChanged()
        }
    }

    private fun notifyStateChanged() {
        val m = model ?: return
        val total = getTotalTimelineMs(m).coerceAtLeast(1f)
        val frac = (timelineMs / total).coerceIn(0f, 1f)
        onPlaybackStateChanged?.invoke(currentStageIdx, isPlaying, frac)
    }

    private fun hasActiveImpactAnimations(nowWall: Long): Boolean {
        return nodeImpactStartWallMs.values.any { nowWall - it < 1300L } ||
            marriageHeartImpactWallMs.values.any { nowWall - it < 1000L } ||
            marriageHeartActiveIds.isNotEmpty()
    }

    private fun buildWorldEdgePath(
        m: FlowGraphModel?,
        n1: FlowNode,
        n2: FlowNode,
        edge: FlowEdge,
        out: Path,
        overrideMidY: Float? = null
    ) {
        out.reset()
        if (edge.kind == FlowEdgeKind.LEGAL_ADOPTION_OVERLAY) {
            val bowX = max(n1.x, n2.x) + 112f
            out.moveTo(n1.x + 20f, n1.y)
            out.quadTo(bowX, (n1.y + n2.y) * 0.5f, n2.x + 20f, n2.y)
            return
        }
        val dx = n2.x - n1.x
        val dy = n2.y - n1.y
        if (edge.kind == FlowEdgeKind.MARRIAGE_BRIDGE && abs(dy) < 18f) {
            out.moveTo(n1.x, n1.y)
            out.lineTo(n2.x, n2.y)
            return
        }
        if (abs(dy) < 18f) {
            out.moveTo(n1.x, n1.y)
            out.quadTo((n1.x + n2.x) * 0.5f, n1.y - 34f, n2.x, n2.y)
            return
        }
        val upper = if (n1.y < n2.y) n1 else n2
        val lower = if (n1.y < n2.y) n2 else n1
        val parentUnion = m?.coupleUnions?.firstOrNull { u ->
            !u.isMarriageBridge && (u.leftNodeId == upper.id || u.rightNodeId == upper.id)
        }
        val upperX = parentUnion?.unionX ?: upper.x
        val upperY = if (parentUnion != null) parentUnion.unionY + 8f else upper.y + 50f
        val lowerX = lower.x
        val lowerY = lower.y - 23f

        val isAscent = n2.y < n1.y
        val startX = if (isAscent) lowerX else upperX
        val startY = if (isAscent) lowerY else upperY
        val endX = if (isAscent) upperX else lowerX
        val endY = if (isAscent) upperY else lowerY
        val maxIntermediateBottomY = m?.primaryNodes
            ?.filter { it.id != upper.id && it.id != lower.id && it.y > upper.y + 24f && it.y < lower.y - 24f }
            ?.maxOfOrNull { it.y + 52f }
        val midY = overrideMidY ?: com.example.btproject2.engine.TreeGridLayoutEngine.computeSafeCrossGenBusY(
            startY = upperY,
            endY = lowerY,
            maxIntermediateBottomY = maxIntermediateBottomY,
            topMargin = 14f,
            bottomMargin = 14f
        )

        val segDx = endX - startX
        if (abs(segDx) < 6f) {
            out.moveTo(startX, startY)
            out.lineTo(endX, endY)
            return
        }
        val r = min(11f, min(abs(segDx) * 0.42f, min(abs(midY - startY) * 0.42f, abs(endY - midY) * 0.42f)))
        val dirX = if (segDx > 0f) 1f else -1f
        val dirY1 = if (midY > startY) 1f else -1f
        val dirY2 = if (endY > midY) 1f else -1f

        out.moveTo(startX, startY)
        out.lineTo(startX, midY - dirY1 * r)
        out.quadTo(startX, midY, startX + dirX * r, midY)
        out.lineTo(endX - dirX * r, midY)
        out.quadTo(endX, midY, endX, midY + dirY2 * r)
        out.lineTo(endX, endY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        pBg.color = colorCanvasBg
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), pBg)

        val m = model ?: return
        val nowWall = System.currentTimeMillis()
        val marchIdx = ((nowWall / 55L) % marchingDashEffects.size.toLong()).toInt()
        val activeDash = marchingDashEffects[marchIdx]

        canvas.save()
        canvas.translate(cameraPanX, cameraPanY)
        canvas.scale(cameraScale, cameraScale)

        // 1. Clean Generation Bands & Hairline Dividers
        drawGenerationBands(canvas, m)

        // 2. Dimmed Context Tether Lines & Off-path Couple Bars
        drawCoupleBaseBars(canvas, m)
        if (showContextNodes) {
            drawContextTethers(canvas, m)
        }

        // 3. Dry Pipes, Liquid Water Streams, Animated Dashed Marriage/Adoption Links & Shimmer
        drawEdgesAndStreams(canvas, m, nowWall, activeDash)

        // 4. Context Medallions (Spouses, Siblings, Ghost Slots)
        if (showContextNodes) {
            drawContextNodes(canvas, m)
        }

        // 5. Primary Gendered Medallions + Arrival Ripples + Floating Callouts
        drawPrimaryNodes(canvas, m, nowWall)

        // 6. Couple Union Hearts (♥) Painted ON TOP so lines never slice across the heart badge!
        drawCoupleUnionHearts(canvas, m, nowWall)

        // 7. Traveling Droplet Tip ON TOP
        if (!isPreviewPlateMode) {
            drawActiveTravelingDroplet(canvas, m)
        }

        canvas.restore()

        if (shouldShowScrollbar(m)) {
            drawVerticalScrollbar(canvas, m)
        }
    }

    private fun drawGenerationBands(canvas: Canvas, m: FlowGraphModel) {
        val bandH = BloodlineFlowGraphBuilder.GEN_ROW_HEIGHT
        val safeScale = cameraScale.coerceAtLeast(0.15f)
        val viewLeftWorld = -cameraPanX / safeScale
        val viewRightWorld = (width - cameraPanX) / safeScale
        val fillLeft = min(-200f, viewLeftWorld - 40f)
        val fillRight = max(m.worldWidth + 200f, viewRightWorld + 40f)
        val labelX = viewLeftWorld + (12f * density) / safeScale

        pGenTxt.textSize = (9.5f * density / safeScale).coerceIn(8.5f, 16f)
        m.generationBands.forEachIndexed { idx, band ->
            val top = band.centerY - bandH * 0.5f + 14f
            pBandFill.color = if (idx % 2 == 1) colorBandEvenTint else colorBandOddTint
            if (pBandFill.color != Color.TRANSPARENT) {
                canvas.drawRect(fillLeft, top, fillRight, top + bandH, pBandFill)
            }
            if (idx > 0) {
                pDivider.color = colorGenDivider
                pDivider.strokeWidth = 1.2f
                pDivider.pathEffect = null
                canvas.drawLine(fillLeft, top, fillRight, top, pDivider)
            }
            pGenTxt.color = colorGenBadgeText
            canvas.drawText(band.label, labelX, top + pGenTxt.textSize + 6f, pGenTxt)
        }
        pDivider.pathEffect = dashDividers
    }

    private fun drawCoupleBaseBars(canvas: Canvas, m: FlowGraphModel) {
        m.coupleUnions.forEach { union ->
            val n1 = cachedNodeLookup[union.leftNodeId] ?: return@forEach
            val n2 = cachedNodeLookup[union.rightNodeId] ?: return@forEach
            val startX = min(n1.x, n2.x) + 22f
            val endX = max(n1.x, n2.x) - 22f
            if (endX <= startX) return@forEach
            pTetherLine.color = if (union.isMarriageBridge) colorFemaleRing else colorPipeInactive
            pTetherLine.alpha = if (union.isMarriageBridge) 110 else 190
            pTetherLine.pathEffect = if (union.isMarriageBridge) dashIdleDotted else null
            canvas.drawLine(startX, union.unionY, endX, union.unionY, pTetherLine)
        }
        pTetherLine.pathEffect = dashTether
        pTetherLine.alpha = 255
    }

    private fun drawContextTethers(canvas: Canvas, m: FlowGraphModel) {
        m.contextNodes.forEach { cn ->
            val anchor = cachedNodeLookup[cn.anchorNodeId] ?: return@forEach
            val alreadyInCoupleUnion = m.coupleUnions.any { u ->
                (u.leftNodeId == anchor.id && u.rightNodeId == cn.id) ||
                    (u.leftNodeId == cn.id && u.rightNodeId == anchor.id)
            }
            if (alreadyInCoupleUnion) return@forEach

            pTetherLine.color = when {
                cn.isMissingParentGhost -> colorAccent
                cn.roleLabel.contains("Blocked", ignoreCase = true) -> colorWarn
                else -> colorPipeInactive
            }
            pTetherLine.alpha = 155
            pTetherLine.pathEffect = if (cn.isMissingParentGhost) dashTether else null
            tetherPath.reset()
            if (cn.roleLabel.contains("Sibling", ignoreCase = true)) {
                val parentUnion = m.coupleUnions.firstOrNull { u ->
                    !u.isMarriageBridge && abs(u.unionY - (cn.y - BloodlineFlowGraphBuilder.GEN_ROW_HEIGHT)) < 25f
                }
                if (parentUnion != null) {
                    val sy = parentUnion.unionY + 8f
                    val ey = cn.y - 20f
                    val my = (sy + ey) * 0.5f
                    tetherPath.moveTo(parentUnion.unionX, sy)
                    tetherPath.lineTo(parentUnion.unionX, my)
                    tetherPath.lineTo(cn.x, my)
                    tetherPath.lineTo(cn.x, ey)
                } else {
                    val archY = min(anchor.y, cn.y) - 40f
                    tetherPath.moveTo(anchor.x, anchor.y - 24f)
                    tetherPath.lineTo(anchor.x, archY)
                    tetherPath.lineTo(cn.x, archY)
                    tetherPath.lineTo(cn.x, cn.y - 20f)
                }
            } else if (cn.roleLabel.equals("Shared Child", ignoreCase = true)) {
                val parentUnion = m.coupleUnions.firstOrNull { u ->
                    abs(u.unionY - (cn.y - BloodlineFlowGraphBuilder.GEN_ROW_HEIGHT)) < 25f
                }
                if (parentUnion != null) {
                    val sy = parentUnion.unionY + 9f
                    val ey = cn.y - 20f
                    val my = (sy + ey) * 0.5f
                    tetherPath.moveTo(parentUnion.unionX, sy)
                    tetherPath.lineTo(parentUnion.unionX, my)
                    tetherPath.lineTo(cn.x, my)
                    tetherPath.lineTo(cn.x, ey)
                } else {
                    tetherPath.moveTo(anchor.x, anchor.y + 22f)
                    tetherPath.lineTo(cn.x, cn.y - 20f)
                }
            } else {
                tetherPath.moveTo(anchor.x, anchor.y)
                tetherPath.lineTo(cn.x, cn.y)
            }
            canvas.drawPath(tetherPath, pTetherLine)
        }
        pTetherLine.pathEffect = dashTether
    }

    private fun drawEdgesAndStreams(
        canvas: Canvas,
        m: FlowGraphModel,
        nowWall: Long,
        activeDash: DashPathEffect
    ) {
        val stageDur = effectiveStageDurationMs(m)
        // Pass 1: Idle guide tracks
        pPipeTrack.color = colorPipeInactive
        m.edges.forEachIndexed { idx, edge ->
            if (idx >= cachedEdgePaths.size) return@forEachIndexed
            val isDotted = edge.kind == FlowEdgeKind.MARRIAGE_BRIDGE || edge.kind == FlowEdgeKind.LEGAL_ADOPTION_OVERLAY
            pPipeTrack.pathEffect = if (isDotted) dashIdleDotted else null
            pPipeTrack.alpha = if (isDotted) 150 else 190
            canvas.drawPath(cachedEdgePaths[idx], pPipeTrack)
        }
        pPipeTrack.pathEffect = null
        pPipeTrack.alpha = 255

        // Pass 2: Active water streams & animated marching dashes + continuous forward water shimmer
        val shimmerIdx = ((nowWall / 38L) % waterShimmerEffects.size.toLong()).toInt()
        val activeShimmer = waterShimmerEffects[shimmerIdx]
        m.edges.forEachIndexed { idx, edge ->
            if (idx >= cachedEdgeMeasures.size) return@forEachIndexed
            val pm = cachedEdgeMeasures[idx]
            val totalLen = cachedEdgeLengths[idx]
            val rawP = if (isPreviewPlateMode) 1f else ((timelineMs - getStageStartMs(m, edge.stageIndex)) / stageDur).coerceIn(0f, 1f)

            if (rawP > 0f && totalLen > 1f) {
                val ep = fluidEase(rawP)
                val segLen = totalLen * ep
                segmentPath.reset()
                pm.getSegment(0f, segLen, segmentPath, true)

                when (edge.kind) {
                    FlowEdgeKind.MARRIAGE_BRIDGE -> {
                        pStreamAura.shader = null
                        pStreamAura.color = colorMarriageAura
                        pStreamAura.alpha = 165
                        canvas.drawPath(segmentPath, pStreamAura)

                        pDottedLine.color = colorFemaleRing
                        pDottedLine.alpha = 250
                        pDottedLine.pathEffect = activeDash
                        canvas.drawPath(segmentPath, pDottedLine)
                    }
                    FlowEdgeKind.LEGAL_ADOPTION_OVERLAY -> {
                        pStreamAura.shader = null
                        pStreamAura.color = colorAccentSoft
                        pStreamAura.alpha = 220
                        canvas.drawPath(segmentPath, pStreamAura)

                        pDottedLine.color = colorAccent
                        pDottedLine.alpha = 245
                        pDottedLine.pathEffect = activeDash
                        canvas.drawPath(segmentPath, pDottedLine)
                    }
                    FlowEdgeKind.LEGACY_NON_BLOOD -> {
                        pStreamAura.shader = null
                        pStreamAura.color = colorLegacy
                        pStreamAura.alpha = 46
                        canvas.drawPath(segmentPath, pStreamAura)

                        pDottedLine.color = colorLegacy
                        pDottedLine.alpha = 230
                        pDottedLine.pathEffect = activeDash
                        canvas.drawPath(segmentPath, pDottedLine)
                    }
                    FlowEdgeKind.POLICY_WARNING_BLOOD -> {
                        pStreamAura.shader = null
                        pStreamAura.color = colorWarn
                        pStreamAura.alpha = 52
                        canvas.drawPath(segmentPath, pStreamAura)

                        pStreamCore.shader = warnShader
                        pStreamCore.alpha = 250
                        canvas.drawPath(segmentPath, pStreamCore)

                        if (rawP > 0.08f) {
                            pWaterShimmer.color = Color.parseColor("#FECACA")
                            pWaterShimmer.alpha = if (isDarkMode) 205 else 225
                            pWaterShimmer.pathEffect = activeShimmer
                            canvas.drawPath(segmentPath, pWaterShimmer)
                        }
                    }
                    else -> {
                        pStreamAura.shader = null
                        pStreamAura.color = colorWaterAura
                        pStreamAura.alpha = 255
                        canvas.drawPath(segmentPath, pStreamAura)

                        pStreamCore.shader = bioShader
                        pStreamCore.alpha = 255
                        canvas.drawPath(segmentPath, pStreamCore)

                        if (rawP > 0.08f) {
                            pWaterShimmer.color = colorBioCrest
                            pWaterShimmer.alpha = if (isDarkMode) 205 else 225
                            pWaterShimmer.pathEffect = activeShimmer
                            canvas.drawPath(segmentPath, pWaterShimmer)
                        }
                    }
                }
            }
        }
        pDottedLine.pathEffect = null
        pWaterShimmer.pathEffect = null

        // Pass 3: Draw only special overlay pills (Legal Adoptive), keeping blood streams ultra-clean without % clutter
        m.edges.forEachIndexed { idx, edge ->
            if (idx >= cachedEdgeLengths.size || cachedEdgeLengths[idx] <= 1f) return@forEachIndexed
            if (edge.kind != FlowEdgeKind.LEGAL_ADOPTION_OVERLAY) return@forEachIndexed
            if (edge.pillLabel.isNotBlank()) {
                val rawP = if (isPreviewPlateMode) 1f else ((timelineMs - getStageStartMs(m, edge.stageIndex)) / stageDur).coerceIn(0f, 1f)
                val pillW = max(54f, pEdgePillText.measureText(edge.pillLabel) + 14f)
                pillRect.set(edge.labelX - pillW * 0.5f, edge.labelY - 8.5f, edge.labelX + pillW * 0.5f, edge.labelY + 8.5f)
                val activeAlpha = if (rawP > 0.05f) 245 else 115
                pCardFill.color = colorAccentSoft
                pCardFill.alpha = 255
                pCardStroke.color = colorAccent
                pCardStroke.strokeWidth = 1.15f
                pCardStroke.alpha = activeAlpha
                canvas.drawRoundRect(pillRect, 8.5f, 8.5f, pCardFill)
                canvas.drawRoundRect(pillRect, 8.5f, 8.5f, pCardStroke)
                pEdgePillText.color = colorAccent
                pEdgePillText.alpha = activeAlpha
                canvas.drawText(edge.pillLabel, edge.labelX, edge.labelY + 3f, pEdgePillText)
            }
        }
    }

    private fun drawActiveTravelingDroplet(canvas: Canvas, m: FlowGraphModel) {
        val stageDur = effectiveStageDurationMs(m)
        for (idx in m.edges.indices) {
            if (idx >= cachedEdgeMeasures.size) break
            val edge = m.edges[idx]
            val rawP = ((timelineMs - getStageStartMs(m, edge.stageIndex)) / stageDur).coerceIn(0f, 1f)
            if (rawP > 0.01f && rawP < 0.99f && cachedEdgeLengths[idx] > 1f) {
                val ep = fluidEase(rawP)
                val pm = cachedEdgeMeasures[idx]
                if (pm.getPosTan(ep * cachedEdgeLengths[idx], posTan, velTan)) {
                    val (auraCol, coreCol, rimCol) = when (edge.kind) {
                        FlowEdgeKind.MARRIAGE_BRIDGE -> Triple(colorMarriageAura, colorFemaleRing, colorMarriageDropCore)
                        FlowEdgeKind.LEGAL_ADOPTION_OVERLAY -> Triple(colorAccentSoft, colorAccent, colorWaterDropRim)
                        FlowEdgeKind.POLICY_WARNING_BLOOD -> Triple(colorMarriageAura, colorWarn, colorMarriageDropCore)
                        else -> Triple(colorWaterAura, colorBioCrest, colorWaterDropRim)
                    }
                    pHalo.color = auraCol
                    pHalo.alpha = 210
                    canvas.drawCircle(posTan[0], posTan[1], 10f, pHalo)

                    pDroplet.color = coreCol
                    pDroplet.alpha = 255
                    canvas.drawCircle(posTan[0], posTan[1], 4.8f, pDroplet)

                    pDropletStroke.color = rimCol
                    pDropletStroke.alpha = 240
                    canvas.drawCircle(posTan[0], posTan[1], 4.8f, pDropletStroke)
                }
            }
        }
    }

    private fun genderColorsFor(gender: String, dimmed: Boolean): Triple<Int, Int, Int> {
        if (dimmed) return Triple(colorDimRing, colorCardUnreachedBg, colorDimInk)
        return when {
            gender.equals("Female", ignoreCase = true) -> Triple(colorFemaleRing, colorFemaleFill, colorFemaleInk)
            gender.equals("Male", ignoreCase = true) -> Triple(colorMaleRing, colorMaleFill, colorMaleInk)
            else -> Triple(colorBioMid, colorCardBg, colorTextPrimary)
        }
    }

    private fun drawMedallionPortraitOrInitials(
        canvas: Canvas,
        node: FlowNode,
        r: Float,
        fillCol: Int,
        ringCol: Int,
        inkCol: Int,
        strokeWidthPx: Float,
        alpha: Int,
        dimmed: Boolean,
        strokeDash: PathEffect? = null
    ) {
        val person = node.person
        val photoBmp = person?.photoBase64?.takeIf { it.isNotBlank() }?.let {
            com.example.btproject2.utils.DocumentHelper.getCachedCircularAvatar(it, 112)
        }
        pCardFill.color = fillCol
        pCardFill.alpha = if (dimmed) 225 else 255
        canvas.drawCircle(node.x, node.y, r, pCardFill)

        if (photoBmp != null && !photoBmp.isRecycled) {
            val isDead = person?.isLiving == false
            val bmpPaint = when {
                isDead && dimmed -> pBmpDeceasedDim
                isDead -> pBmpDeceased
                dimmed -> pBmpDim
                else -> pBmpNormal
            }
            val inset = 1.4f
            tempPhotoRect.set(node.x - r + inset, node.y - r + inset, node.x + r - inset, node.y + r - inset)
            canvas.drawBitmap(photoBmp, null, tempPhotoRect, bmpPaint)
            pPhotoSepRing.color = colorSeparatorRim
            pPhotoSepRing.alpha = if (dimmed) 180 else 255
            canvas.drawCircle(node.x, node.y, r - inset, pPhotoSepRing)
        } else {
            pNodeInitials.color = inkCol
            pNodeInitials.alpha = alpha
            canvas.drawText(node.initials, node.x, node.y + 4f, pNodeInitials)
        }

        pCardStroke.color = ringCol
        pCardStroke.strokeWidth = strokeWidthPx
        pCardStroke.alpha = alpha
        pCardStroke.pathEffect = strokeDash
        canvas.drawCircle(node.x, node.y, r, pCardStroke)
        pCardStroke.pathEffect = null
    }

    private fun drawContextNodes(canvas: Canvas, m: FlowGraphModel) {
        m.contextNodes.forEach { cn ->
            val r = 19.5f
            val (ringCol, fillCol, inkCol) = if (cn.isMissingParentGhost) {
                Triple(colorAccent, colorCardUnreachedBg, colorAccent)
            } else {
                genderColorsFor(cn.gender, dimmed = true)
            }
            val strokeCol = if (cn.roleLabel.contains("Blocked", ignoreCase = true)) colorWarn else ringCol
            drawMedallionPortraitOrInitials(
                canvas = canvas,
                node = cn,
                r = r,
                fillCol = fillCol,
                ringCol = strokeCol,
                inkCol = inkCol,
                strokeWidthPx = 1.5f,
                alpha = 195,
                dimmed = true,
                strokeDash = if (cn.isMissingParentGhost) dashTether else null
            )

            // Crisp centered text below (zero chunky rectangle boxes)
            pNodeName.color = colorDimInk
            pNodeName.alpha = 215
            canvas.drawText(cn.shortName, cn.x, cn.y + r + 13f, pNodeName)

            pNodeRole.color = colorDimInk
            pNodeRole.alpha = 185
            val cnRole = if (cn.roleLabel.length > 22) cn.roleLabel.take(21) + "…" else cn.roleLabel
            canvas.drawText(cnRole, cn.x, cn.y + r + 24f, pNodeRole)
        }
    }

    private fun drawPrimaryNodes(canvas: Canvas, m: FlowGraphModel, nowWall: Long) {
        val activeFocusId = m.stages.getOrNull(currentStageIdx)?.focusNodeIds?.lastOrNull()
        m.primaryNodes.forEach { node ->
            val isLit = isPreviewPlateMode || litNodeIds.contains(node.id)
            val impactStart = nodeImpactStartWallMs[node.id]
            val elapsedImpact = if (impactStart != null) (nowWall - impactStart).coerceAtLeast(0L) else -1L
            val (ringCol, fillCol, inkCol) = genderColorsFor(node.gender, dimmed = false)
            val isEndpointOrPeak = node.role == FlowNodeRole.PERSON_A ||
                node.role == FlowNodeRole.PERSON_B ||
                node.role == FlowNodeRole.PEAK_ANCESTOR

            val rippleColor = when {
                node.isVerifiedConsanguineousBirth -> colorWarn
                node.gender.equals("Female", ignoreCase = true) -> colorFemaleRing
                else -> colorBioCrest
            }

            // Concentric arrival ripple on medallion
            if (!isPreviewPlateMode && elapsedImpact in 0L..1100L) {
                for (rIdx in 0..1) {
                    val delay = rIdx * 120f
                    val t = ((elapsedImpact - delay) / 900f).coerceIn(0f, 1f)
                    if (t > 0f && t < 1f) {
                        val rr = 22f + t * 24f
                        pRipple.color = rippleColor
                        pRipple.alpha = ((1f - t) * 200f).toInt().coerceIn(0, 210)
                        pRipple.strokeWidth = 2.6f - t * 2.0f
                        canvas.drawCircle(node.x, node.y, rr, pRipple)
                    }
                }
            }

            val scale = if (!isPreviewPlateMode && elapsedImpact in 0L..320L) {
                1f + sin((elapsedImpact / 320f) * Math.PI).toFloat() * 0.08f
            } else 1f

            canvas.save()
            canvas.scale(scale, scale, node.x, node.y)

            val alpha = if (isLit) 255 else 135
            val r = 22f

            // Delicate breathing outline ring on active focused node + heritage outer ring on endpoints/root
            if (!isPreviewPlateMode && isLit && node.id == activeFocusId) {
                val breath = 0.5f + 0.5f * sin(nowWall * 0.0035).toFloat()
                pRipple.color = if (node.gender.equals("Female", ignoreCase = true)) colorFemaleRing else colorAccent
                pRipple.strokeWidth = 1.5f
                pRipple.alpha = (42 + breath * 56).toInt()
                canvas.drawCircle(node.x, node.y, r + 7f + breath * 4.5f, pRipple)
            }
            if (isLit && isEndpointOrPeak) {
                pCardStroke.color = if (node.isVerifiedConsanguineousBirth) colorWarn else colorAccent
                pCardStroke.strokeWidth = 1.4f
                pCardStroke.alpha = 155
                canvas.drawCircle(node.x, node.y, r + 4.5f, pCardStroke)
            }

            drawMedallionPortraitOrInitials(
                canvas = canvas,
                node = node,
                r = r,
                fillCol = fillCol,
                ringCol = if (node.isVerifiedConsanguineousBirth) colorWarn else ringCol,
                inkCol = inkCol,
                strokeWidthPx = if (isLit) 2.2f else 1.5f,
                alpha = alpha,
                dimmed = !isLit
            )

            // Crisp centered name + role right underneath the circular medallion (clears accented outer ring)
            val displayNameShort = node.shortName.take(14)
            val displayRole = if (node.roleLabel.length > 22) node.roleLabel.take(21) + "…" else node.roleLabel
            pNodeName.color = colorTextPrimary
            pNodeName.alpha = alpha
            canvas.drawText(displayNameShort, node.x, node.y + r + 15.5f, pNodeName)

            pNodeRole.color = inkCol
            pNodeRole.alpha = alpha
            canvas.drawText(displayRole, node.x, node.y + r + 25.5f, pNodeRole)

            canvas.restore()

            if (!isPreviewPlateMode && elapsedImpact in 0L..1200L && node.popCallout.isNotBlank()) {
                val pt = elapsedImpact / 1200f
                val riseY = node.y - 32f - pt * 18f
                val alphaPop = when {
                    pt < 0.2f -> (pt / 0.2f * 255f).toInt()
                    pt > 0.72f -> ((1f - pt) / 0.28f * 255f).toInt()
                    else -> 255
                }.coerceIn(0, 255)
                val popW = max(52f, pPopText.measureText(node.popCallout) + 16f)
                tempRect.set(node.x - popW * 0.5f, riseY - 8.5f, node.x + popW * 0.5f, riseY + 8.5f)
                pPopBg.color = ringCol
                pPopBg.alpha = alphaPop
                canvas.drawRoundRect(tempRect, 8.5f, 8.5f, pPopBg)
                pPopText.color = Color.WHITE
                pPopText.alpha = alphaPop
                canvas.drawText(node.popCallout, node.x, riseY + 3f, pPopText)
            }
        }
    }

    private fun drawCoupleUnionHearts(canvas: Canvas, m: FlowGraphModel, nowWall: Long) {
        m.coupleUnions.forEach { union ->
            val isBridge = union.isMarriageBridge
            val isActive = isBridge && (isPreviewPlateMode || marriageHeartActiveIds.contains(union.id))
            val impactStart = marriageHeartImpactWallMs[union.id]
            val elapsed = if (impactStart != null) (nowWall - impactStart).coerceAtLeast(0L) else -1L

            // Expanding rose ripple ring when the stream crosses this ♥
            if (!isPreviewPlateMode && elapsed in 0L..880L) {
                val rt = (elapsed / 880f).coerceIn(0f, 1f)
                pRipple.color = colorFemaleRing
                pRipple.alpha = ((1f - rt) * 215f).toInt().coerceIn(0, 220)
                pRipple.strokeWidth = 2.4f - rt * 1.9f
                canvas.drawCircle(union.unionX, union.unionY, 9f + rt * 16f, pRipple)
            }

            // Gentle breathing outer halo when married bridge is active
            if (isActive) {
                val breath = 0.5f + 0.5f * sin(nowWall * 0.003).toFloat()
                pHalo.color = colorMarriageAura
                pHalo.alpha = (95 + breath * 95).toInt()
                canvas.drawCircle(union.unionX, union.unionY, 10.5f + breath * 2.5f, pHalo)
            }

            // Heartbeat pop curve on marriage impact: 1.0 -> 1.34 -> 1.03 -> 1.18 -> 1.0
            val heartScale = if (!isPreviewPlateMode && elapsed in 0L..620L) {
                val ht = elapsed / 620f
                when {
                    ht < 0.25f -> 1f + 0.34f * (ht / 0.25f)
                    ht < 0.50f -> 1.34f - 0.31f * ((ht - 0.25f) / 0.25f)
                    ht < 0.72f -> 1.03f + 0.15f * ((ht - 0.50f) / 0.22f)
                    else -> 1.18f - 0.18f * ((ht - 0.72f) / 0.28f)
                }
            } else 1f

            canvas.save()
            canvas.scale(heartScale, heartScale, union.unionX, union.unionY)

            val badgeR = if (isBridge) 9f else 7.5f
            pCardFill.color = if (isActive) colorFemaleRing else colorSurfaceBg
            pCardFill.alpha = 255
            pCardStroke.color = if (isActive) colorSurfaceBg else if (isBridge) colorFemaleRing else colorAccent
            pCardStroke.strokeWidth = if (isBridge) 1.5f else 1.2f
            pCardStroke.alpha = 255
            canvas.drawCircle(union.unionX, union.unionY, badgeR, pCardFill)
            canvas.drawCircle(union.unionX, union.unionY, badgeR, pCardStroke)

            pHeartIcon.textSize = if (isBridge) 9f else 7.8f
            pHeartIcon.color = if (isActive) Color.WHITE else if (isBridge) colorFemaleRing else colorAccent
            canvas.drawText("♥", union.unionX, union.unionY + (if (isBridge) 3.2f else 2.8f), pHeartIcon)

            canvas.restore()
        }
    }

    private fun drawVerticalScrollbar(canvas: Canvas, m: FlowGraphModel) {
        val scaledH = (m.worldHeight * cameraScale).coerceAtLeast(height.toFloat())
        val trackTop = 16f * density
        val trackBottom = height - 16f * density
        val trackH = (trackBottom - trackTop).coerceAtLeast(24f)
        val rightX = width - 8f * density
        val trackW = 3f * density

        scrollTrackRect.set(rightX - trackW, trackTop, rightX, trackBottom)
        pScrollTrack.color = colorScrollTrack
        pScrollTrack.alpha = 50
        canvas.drawRoundRect(scrollTrackRect, trackW, trackW, pScrollTrack)
        pScrollTrack.alpha = 255

        val visibleFrac = (height.toFloat() / scaledH).coerceIn(0.12f, 1f)
        val thumbH = max(28f * density, trackH * visibleFrac)
        val minPanY = height - scaledH - 18f * density
        val maxPanY = 18f * density
        val scrollProgress = ((maxPanY - cameraPanY) / (maxPanY - minPanY).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val thumbTop = trackTop + scrollProgress * (trackH - thumbH)

        scrollThumbRect.set(rightX - trackW, thumbTop, rightX, thumbTop + thumbH)
        pScrollThumb.color = colorScrollThumb
        pScrollThumb.alpha = 150
        canvas.drawRoundRect(scrollThumbRect, trackW, trackW, pScrollThumb)
        pScrollThumb.alpha = 255
    }
}
