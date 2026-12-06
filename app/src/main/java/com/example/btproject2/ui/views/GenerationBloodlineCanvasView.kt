package com.example.btproject2.ui.views

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationAnimatedEdge
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationConsangUnion
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationExplorerState
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationGraphNode
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.ROW_PITCH_Y_DP
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.RolePillTone
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TOP_Y_DP
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.ThemePreferences
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 60fps Tree-Parity Animated Generation Bloodline Canvas View.
 *
 * Matches KinTrace's Interactive Family Tree (`FamilyTreeView`) and approved Prototype v6 1-to-1:
 * - Subtle heritage dot-grid + alternating generation bands + left G1..Gn badges
 * - Soft-shadow gender medallions with inner hairline ring, photo/initials, floating top role pills,
 *   2-line captions, gold spouse bars + ♥ pills, and 62dp caption clearance (zero pipe/text collisions)
 * - Full cumulative multi-path wave playback in `All` mode + dimming & orb isolation in Single-Target mode
 * - Smooth frame-rate-independent Camera Following (works in BOTH All & Single-Target modes + Replay)
 * - Live `0.5x` / `1x` / `2x` speed scaling + drag-to-pan, pinch-to-zoom, scrub, skip, and tap-to-trace
 * - Zero object allocations inside [onDraw]
 */
class GenerationBloodlineCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onNodeTapped: ((GenerationGraphNode) -> Unit)? = null
    var onAnimationProgressChanged: ((progress: Float, currStage: Int, totalStages: Int, isPlaying: Boolean) -> Unit)? = null
    var onCameraFollowChanged: ((isFollowing: Boolean) -> Unit)? = null

    private var state: GenerationExplorerState? = null

    // World geometry constants (matching Prototype v6 1-to-1 with crisp 3dp breathing gap above pills)
    private val medR = 24f
    private val captionClearY = 62f
    private val topPillClearY = 51f

    // Playback & speed state
    private var isPlaying = false
    private var animProgress = 1f
    private var playSpeed = 1.0f // 0.5f | 1.0f | 2.0f
    private var lastFrameWallMs = 0L
    private var isAnimLoopPosted = false
    private var lastReportedBucket = -1
    private var lastReportedPlaying = false

    // Camera state (world viewBox coordinates: x, y, w, h)
    private var camX = 0f
    private var camY = 0f
    private var camW = 480f
    private var camH = 400f
    private var targetCamX = 0f
    private var targetCamY = 0f
    private var targetCamW = 480f
    private var targetCamH = 400f
    private var hasInitializedCam = false

    private var cameraFollow = true
    private var userDisabledFollow = false

    // Precomputed paths (built in setExplorerState — ZERO allocations inside onDraw!)
    private class PreparedAnimEdge(
        val edge: GenerationAnimatedEdge,
        val path: Path,
        val measure: PathMeasure,
        val length: Float
    )

    private class PreparedBaseEdge(
        val path: Path,
        val isActive: Boolean,
        val isConsanguineous: Boolean = false,
        val overpassCrossings: List<Pair<Float, Float>> = emptyList()
    )

    private class PreparedConsangUnion(
        val union: GenerationConsangUnion,
        val isHorizontalAdjacent: Boolean,
        val farDropPath: Path,
        val closeDropPath: Path,
        val barMinX: Float,
        val barMaxX: Float,
        val barY: Float,
        val descentPath: Path,
        val corridorX: Float,
        val farOriginX: Float = 0f,
        val jogY: Float = 0f,
        val overpassCrossings: List<Pair<Float, Float>> = emptyList()
    )

    private var preparedBaseEdges: List<PreparedBaseEdge> = emptyList()
    private var preparedConsangUnions: List<PreparedConsangUnion> = emptyList()
    private var preparedAnimEdges: List<PreparedAnimEdge> = emptyList()
    private var totalStages = 1
    private var treeLeftPillX = 0f
    private var worldSpanW = 600f
    private var privacyHideIdentityIds: Set<String> = emptySet()
    private var pendingRestartOnLayout = false

    // Reusable scratch objects for zero-alloc onDraw
    private val segPath = Path()
    private val orbPos = FloatArray(2)
    private val scratchRect = RectF()
    private val scratchPhotoRect = RectF()
    private val haloAlphaById = HashMap<String, Float>()
    private val activeStageOrbXs = FloatArray(64)
    private val activeStageOrbYs = FloatArray(64)
    private val activeStageOrbDestIds = arrayOfNulls<String>(64)
    private val activeStageNodeXs = FloatArray(128)
    private val activeStageNodeYs = FloatArray(128)
    private val seenStageNodes = HashSet<String>(64)

    // Gesture state
    private var isDragging = false
    private var didMoveBeyondSlop = false
    private var downX = 0f
    private var downY = 0f
    private var downCamX = 0f
    private var downCamY = 0f
    private val touchSlopPx = 8f * resources.displayMetrics.density
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val sf = detector.scaleFactor
            if (sf <= 0.01f) return false
            if (cameraFollow) {
                cameraFollow = false
                onCameraFollowChanged?.invoke(false)
            }
            val focusWorldX = camX + detector.focusX * (camW / max(1f, width.toFloat()))
            val focusWorldY = camY + detector.focusY * (camH / max(1f, height.toFloat()))
            val aspect = getCanvasAspect()
            val maxCamW = max(2400f, worldSpanW * 1.45f)
            val newW = (camW / sf).coerceIn(210f, maxCamW)
            val newH = newW / aspect
            val fxFrac = detector.focusX / max(1f, width.toFloat())
            val fyFrac = detector.focusY / max(1f, height.toFloat())
            camW = newW
            camH = newH
            camX = focusWorldX - fxFrac * newW
            camY = focusWorldY - fyFrac * newH
            targetCamX = camX
            targetCamY = camY
            targetCamW = camW
            targetCamH = camH
            invalidate()
            return true
        }
    })

    // Theme Colors
    private var isDarkTheme = true
    private var colCanvasBg = Color.parseColor("#0C0B0A")
    private var colDotGrid = Color.parseColor("#2E2A25")
    private var colBandEven = Color.argb(11, 217, 138, 78)
    private var colHairline = Color.parseColor("#24211D")
    private var colSurface = Color.parseColor("#1A1816")
    private var colSurface2 = Color.parseColor("#23201D")
    private var colBorder = Color.parseColor("#2E2A25")
    private var colInk = Color.parseColor("#F2EDE6")
    private var colInk2 = Color.parseColor("#A89F94")
    private var colInk3 = Color.parseColor("#746B62")
    private var colAccent = Color.parseColor("#D98A4E")
    private var colAccentSoft = Color.argb(46, 217, 138, 78)
    private var colAccentGlow = Color.argb(90, 217, 138, 78)
    private var colAccentBright = Color.parseColor("#F6CE9C")
    private var colGoldHalo = Color.parseColor("#D4AF37")
    private var colGoldPillBg = Color.argb(46, 212, 175, 55)
    private var colGoldPillFg = Color.parseColor("#F5D77F")
    private var colSpouseGold = Color.parseColor("#D4A359")
    private var colPipeBase = Color.parseColor("#6B6257")
    private var colPipeDim = Color.parseColor("#3B342D")
    private var colHeart = Color.parseColor("#E07A8B")
    private var colMaleRing = Color.parseColor("#6C9AC4")
    private var colMaleFill = Color.parseColor("#17212B")
    private var colMaleInk = Color.parseColor("#C5DCEF")
    private var colFemaleRing = Color.parseColor("#C97893")
    private var colFemaleFill = Color.parseColor("#291B21")
    private var colFemaleInk = Color.parseColor("#F0C9D6")
    private var colShadow = Color.argb(105, 0, 0, 0)
    // Official NSGC Pedigree Collapse (Crimson Red) & Broken Link (Amber) Tokens — Zero color clash!
    private var colRedLine = Color.parseColor("#E85A50")
    private var colRedGlow = Color.argb(72, 232, 90, 80)
    private var colRedBright = Color.parseColor("#FFACA6")
    private var colRedPillBg = Color.parseColor("#331311")
    private var colRedPillFg = Color.parseColor("#FF9D96")
    private var colAmberLine = Color.parseColor("#E5A038")
    private var colAmberPillBg = Color.parseColor("#2E210B")
    private var colAmberPillFg = Color.parseColor("#F6C36B")
    private val brokenRingDash = DashPathEffect(floatArrayOf(5f, 3.5f), 0f)

    // Pre-allocated Paints (zero alloc in onDraw)
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pBmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val frameRunnable = object : Runnable {
        override fun run() {
            isAnimLoopPosted = false
            val now = SystemClock.uptimeMillis()
            val dt = (now - lastFrameWallMs).coerceIn(1L, 50L).toFloat()
            lastFrameWallMs = now

            val st = state
            if (isPlaying && st != null && preparedAnimEdges.isNotEmpty()) {
                val baseDur = max(1700f, totalStages * 1150f)
                animProgress = min(1f, animProgress + (dt * playSpeed) / baseDur)
                updateAnimationFrameState(st, animProgress)
                if (animProgress >= 1f) {
                    isPlaying = false
                    if (cameraFollow) {
                        setTargetOverview(forceEntire = false)
                    }
                }
                notifyProgressListener(force = !isPlaying)
            }

            dampCamera(dt)
            invalidate()

            if (isPlaying || !isCameraSettled()) {
                scheduleNextFrame()
            }
        }
    }

    init {
        refreshThemeColors()
    }

    fun refreshThemeColors() {
        isDarkTheme = ThemePreferences.isDarkTheme(context)
        if (isDarkTheme) {
            colCanvasBg = ContextCompat.getColor(context, R.color.trace_canvas_bg)
            colDotGrid = Color.argb(120, 46, 42, 37)
            colBandEven = Color.argb(11, 217, 138, 78)
            colHairline = ContextCompat.getColor(context, R.color.pillar_border_hair)
            colSurface = ContextCompat.getColor(context, R.color.pillar_surface)
            colSurface2 = ContextCompat.getColor(context, R.color.pillar_surface_2)
            colBorder = ContextCompat.getColor(context, R.color.pillar_border)
            colInk = ContextCompat.getColor(context, R.color.pillar_ink)
            colInk2 = ContextCompat.getColor(context, R.color.pillar_ink_2)
            colInk3 = ContextCompat.getColor(context, R.color.pillar_ink_3)
            colAccent = ContextCompat.getColor(context, R.color.pillar_accent)
            colAccentSoft = Color.argb(46, 217, 138, 78)
            colAccentGlow = Color.argb(92, 217, 138, 78)
            colAccentBright = Color.parseColor("#F6CE9C")
            colGoldHalo = Color.parseColor("#D4AF37")
            colGoldPillBg = Color.argb(46, 212, 175, 55)
            colGoldPillFg = Color.parseColor("#F5D77F")
            colSpouseGold = Color.parseColor("#D4A359")
            colPipeBase = Color.parseColor("#6B6257")
            colPipeDim = Color.parseColor("#3B342D")
            colHeart = Color.parseColor("#E07A8B")
            colMaleRing = ContextCompat.getColor(context, R.color.trace_male_ring)
            colMaleFill = ContextCompat.getColor(context, R.color.trace_male_fill)
            colMaleInk = ContextCompat.getColor(context, R.color.trace_male_ink)
            colFemaleRing = ContextCompat.getColor(context, R.color.trace_female_ring)
            colFemaleFill = ContextCompat.getColor(context, R.color.trace_female_fill)
            colFemaleInk = ContextCompat.getColor(context, R.color.trace_female_ink)
            colShadow = Color.argb(105, 0, 0, 0)
            colRedLine = Color.parseColor("#E85A50")
            colRedGlow = Color.argb(72, 232, 90, 80)
            colRedBright = Color.parseColor("#FFACA6")
            colRedPillBg = Color.parseColor("#331311")
            colRedPillFg = Color.parseColor("#FF9D96")
            colAmberLine = Color.parseColor("#E5A038")
            colAmberPillBg = Color.parseColor("#2E210B")
            colAmberPillFg = Color.parseColor("#F6C36B")
        } else {
            colCanvasBg = ContextCompat.getColor(context, R.color.trace_canvas_bg)
            colDotGrid = Color.argb(135, 200, 186, 165)
            colBandEven = Color.argb(13, 169, 77, 11)
            colHairline = ContextCompat.getColor(context, R.color.pillar_border_hair)
            colSurface = ContextCompat.getColor(context, R.color.pillar_surface)
            colSurface2 = ContextCompat.getColor(context, R.color.pillar_surface_2)
            colBorder = ContextCompat.getColor(context, R.color.pillar_border)
            colInk = ContextCompat.getColor(context, R.color.pillar_ink)
            colInk2 = ContextCompat.getColor(context, R.color.pillar_ink_2)
            colInk3 = ContextCompat.getColor(context, R.color.pillar_ink_3)
            colAccent = ContextCompat.getColor(context, R.color.pillar_accent)
            colAccentSoft = ContextCompat.getColor(context, R.color.pillar_accent_soft)
            colAccentGlow = Color.argb(66, 169, 77, 11)
            colAccentBright = Color.parseColor("#D97A34")
            colGoldHalo = Color.parseColor("#B8860B")
            colGoldPillBg = Color.parseColor("#FDF3D7")
            colGoldPillFg = Color.parseColor("#8C6206")
            colSpouseGold = Color.parseColor("#B8862D")
            colPipeBase = Color.parseColor("#A49684")
            colPipeDim = Color.parseColor("#CFC3B2")
            colHeart = Color.parseColor("#B84A70")
            colMaleRing = ContextCompat.getColor(context, R.color.trace_male_ring)
            colMaleFill = ContextCompat.getColor(context, R.color.trace_male_fill)
            colMaleInk = ContextCompat.getColor(context, R.color.trace_male_ink)
            colFemaleRing = ContextCompat.getColor(context, R.color.trace_female_ring)
            colFemaleFill = ContextCompat.getColor(context, R.color.trace_female_fill)
            colFemaleInk = ContextCompat.getColor(context, R.color.trace_female_ink)
            colShadow = Color.argb(44, 34, 27, 21)
            colRedLine = Color.parseColor("#C62E27")
            colRedGlow = Color.argb(56, 198, 46, 39)
            colRedBright = Color.parseColor("#F07B73")
            colRedPillBg = Color.parseColor("#FDECEB")
            colRedPillFg = Color.parseColor("#9E1F19")
            colAmberLine = Color.parseColor("#D98A1C")
            colAmberPillBg = Color.parseColor("#FFF3DC")
            colAmberPillFg = Color.parseColor("#945605")
        }
        invalidate()
    }

    fun setPrivacyHiddenIds(hiddenIds: Set<String>) {
        if (privacyHideIdentityIds != hiddenIds) {
            privacyHideIdentityIds = hiddenIds
            invalidate()
        }
    }

    fun setExplorerState(newState: GenerationExplorerState, restartAnimation: Boolean = true) {
        stopLoop()
        state = newState
        rebuildPreparedGeometry(newState)

        if (width <= 0 || height <= 0) {
            // Defer initial camera framing until view is measured with its real aspect ratio (zero Frame-1 jump!)
            pendingRestartOnLayout = restartAnimation
            animProgress = if (restartAnimation && preparedAnimEdges.isNotEmpty()) 0f else 1f
            isPlaying = false
            post {
                if (state === newState && width > 0 && height > 0) {
                    val shouldRestart = pendingRestartOnLayout
                    pendingRestartOnLayout = false
                    applyStateAfterLayout(newState, shouldRestart)
                }
            }
            return
        }
        pendingRestartOnLayout = false
        applyStateAfterLayout(newState, restartAnimation)
    }

    private fun applyStateAfterLayout(newState: GenerationExplorerState, restartAnimation: Boolean) {
        if (preparedAnimEdges.isEmpty()) {
            animProgress = 1f
            isPlaying = false
            haloAlphaById.clear()
            haloAlphaById[newState.anchor.id] = 0.92f
            setTargetOverview(forceEntire = false)
            snapCameraToTarget()
            notifyProgressListener(force = true)
            invalidate()
            return
        }

        if (restartAnimation) {
            startAnimation(isReplay = false)
        } else {
            updateAnimationFrameState(newState, animProgress)
            if (!hasInitializedCam) {
                setTargetOverview(forceEntire = false)
                snapCameraToTarget()
            }
            notifyProgressListener(force = true)
            invalidate()
        }
    }

    fun getPlaySpeed(): Float = playSpeed
    fun isCameraFollowing(): Boolean = cameraFollow
    fun isCurrentlyPlaying(): Boolean = isPlaying
    fun getAnimationProgress(): Float = animProgress

    fun setPlaySpeed(speed: Float) {
        playSpeed = speed.coerceIn(0.5f, 2.0f)
        if (isPlaying) {
            notifyProgressListener(force = true)
        }
    }

    fun startAnimation(isReplay: Boolean = true) {
        val st = state ?: return
        if (preparedAnimEdges.isEmpty()) return
        stopLoop()

        if (!userDisabledFollow) {
            if (!cameraFollow) {
                cameraFollow = true
                onCameraFollowChanged?.invoke(true)
            }
        }

        animProgress = 0f
        isPlaying = true
        lastReportedBucket = -1

        if (cameraFollow) {
            val anchorNode = st.nodesById[st.anchor.id]
            if (anchorNode != null) {
                computeBoxForSinglePoint(anchorNode.x, anchorNode.y, 110f, 95f, 310f, 270f)
                if (!isReplay || !hasInitializedCam) {
                    snapCameraToTarget()
                } else {
                    // Pre-blend 65% toward Anchor on Replay so even at 2x speed Stage 0 starts crisp up close!
                    camX += (targetCamX - camX) * 0.65f
                    camY += (targetCamY - camY) * 0.65f
                    camW += (targetCamW - camW) * 0.65f
                    camH += (targetCamH - camH) * 0.65f
                }
            }
        } else {
            setTargetOverview(forceEntire = false)
            if (!hasInitializedCam) snapCameraToTarget()
        }

        updateAnimationFrameState(st, 0f)
        notifyProgressListener(force = true)
        lastFrameWallMs = SystemClock.uptimeMillis()
        scheduleNextFrame()
        invalidate()
    }

    fun togglePlayPause() {
        val st = state ?: return
        if (preparedAnimEdges.isEmpty()) return
        if (animProgress >= 0.995f) {
            startAnimation(isReplay = true)
        } else {
            isPlaying = !isPlaying
            if (isPlaying) {
                if (!userDisabledFollow && !cameraFollow) {
                    cameraFollow = true
                    onCameraFollowChanged?.invoke(true)
                }
                lastFrameWallMs = SystemClock.uptimeMillis()
                scheduleNextFrame()
            }
            notifyProgressListener(force = true)
            invalidate()
        }
    }

    fun skipToEnd() {
        val st = state ?: return
        isPlaying = false
        animProgress = 1f
        updateAnimationFrameState(st, 1f)
        setTargetOverview(forceEntire = false)
        notifyProgressListener(force = true)
        lastFrameWallMs = SystemClock.uptimeMillis()
        scheduleNextFrame()
        invalidate()
    }

    fun scrubTo(fraction: Float) {
        val st = state ?: return
        if (preparedAnimEdges.isEmpty()) return
        isPlaying = false
        animProgress = fraction.coerceIn(0f, 1f)
        updateAnimationFrameState(st, animProgress)
        notifyProgressListener(force = true)
        lastFrameWallMs = SystemClock.uptimeMillis()
        scheduleNextFrame()
        invalidate()
    }

    fun toggleCameraFollowing() {
        val st = state ?: return
        cameraFollow = !cameraFollow
        userDisabledFollow = !cameraFollow
        onCameraFollowChanged?.invoke(cameraFollow)
        if (cameraFollow) {
            if (animProgress >= 0.99f && preparedAnimEdges.isNotEmpty()) {
                startAnimation(isReplay = true)
            } else {
                updateAnimationFrameState(st, animProgress)
                lastFrameWallMs = SystemClock.uptimeMillis()
                scheduleNextFrame()
            }
        } else {
            setTargetOverview(forceEntire = false)
            lastFrameWallMs = SystemClock.uptimeMillis()
            scheduleNextFrame()
        }
        invalidate()
    }

    fun fitEntireTree() {
        if (cameraFollow) {
            cameraFollow = false
            onCameraFollowChanged?.invoke(false)
        }
        setTargetOverview(forceEntire = true)
        lastFrameWallMs = SystemClock.uptimeMillis()
        scheduleNextFrame()
        invalidate()
    }

    fun zoomBy(factor: Float) {
        if (cameraFollow) {
            cameraFollow = false
            onCameraFollowChanged?.invoke(false)
        }
        val cx = targetCamX + targetCamW / 2f
        val cy = targetCamY + targetCamH / 2f
        val aspect = getCanvasAspect()
        val maxCamW = max(2400f, worldSpanW * 1.45f)
        val newW = (targetCamW * factor).coerceIn(210f, maxCamW)
        val newH = newW / aspect
        targetCamX = cx - newW / 2f
        targetCamY = cy - newH / 2f
        targetCamW = newW
        targetCamH = newH
        lastFrameWallMs = SystemClock.uptimeMillis()
        scheduleNextFrame()
        invalidate()
    }

    private fun stopLoop() {
        removeCallbacks(frameRunnable)
        isAnimLoopPosted = false
    }

    private fun scheduleNextFrame() {
        if (!isAnimLoopPosted) {
            isAnimLoopPosted = true
            postOnAnimation(frameRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopLoop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && state != null) {
            val aspect = getCanvasAspect()
            // Re-match height to aspect ratio cleanly
            val cy = camY + camH / 2f
            camH = camW / aspect
            camY = cy - camH / 2f
            val tcy = targetCamY + targetCamH / 2f
            targetCamH = targetCamW / aspect
            targetCamY = tcy - targetCamH / 2f
            invalidate()
        }
    }

    private fun getCanvasAspect(): Float {
        return if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 1.12f
    }

    private fun rebuildPreparedGeometry(st: GenerationExplorerState) {
        val minX = st.nodes.minOfOrNull { it.x } ?: 0f
        val maxX = st.nodes.maxOfOrNull { it.x } ?: 480f
        treeLeftPillX = minX - 68f
        worldSpanW = max(480f, (maxX - minX) + 220f)

        fun coupleCenterForParents(personId: String, allowedParentIds: List<String>? = null): Pair<Float, Float>? {
            val bar = st.coupleBars.firstOrNull { it.leftId == personId || it.rightId == personId } ?: return null
            val partnerId = if (bar.leftId == personId) bar.rightId else bar.leftId
            if (allowedParentIds != null && !allowedParentIds.contains(partnerId)) return null
            val n1 = st.nodesById[bar.leftId] ?: return null
            val n2 = st.nodesById[bar.rightId] ?: return null
            return ((n1.x + n2.x) / 2f) to (n1.y + 12f)
        }

        fun buildCleanOrthogonalPath(rawPts: List<Pair<Float, Float>>, cornerR: Float = 11f): Path {
            val dedup = ArrayList<Pair<Float, Float>>(rawPts.size)
            for (pt in rawPts) {
                val prev = dedup.lastOrNull()
                if (prev == null || hypot((pt.first - prev.first).toDouble(), (pt.second - prev.second).toDouble()) >= 0.5) {
                    dedup.add(pt)
                }
            }
            val pts = ArrayList<Pair<Float, Float>>(dedup.size)
            for (idx in dedup.indices) {
                if (idx == 0 || idx == dedup.lastIndex) {
                    pts.add(dedup[idx])
                } else {
                    val a = pts.last()
                    val b = dedup[idx]
                    val c = dedup[idx + 1]
                    val sameX = abs(a.first - b.first) < 0.5f && abs(b.first - c.first) < 0.5f
                    val sameY = abs(a.second - b.second) < 0.5f && abs(b.second - c.second) < 0.5f
                    if (!sameX && !sameY) pts.add(b)
                }
            }
            val p = Path()
            if (pts.size < 2) return p
            p.moveTo(pts[0].first, pts[0].second)
            if (pts.size == 2) {
                p.lineTo(pts[1].first, pts[1].second)
                return p
            }
            for (i in 1 until pts.lastIndex) {
                val (x0, y0) = pts[i - 1]
                val (x1, y1) = pts[i]
                val (x2, y2) = pts[i + 1]
                val dx1 = x1 - x0; val dy1 = y1 - y0
                val dx2 = x2 - x1; val dy2 = y2 - y1
                val len1 = hypot(dx1.toDouble(), dy1.toDouble()).toFloat()
                val len2 = hypot(dx2.toDouble(), dy2.toDouble()).toFloat()
                if (len1 < 0.1f || len2 < 0.1f) {
                    p.lineTo(x1, y1)
                    continue
                }
                val rr = min(cornerR, min(len1 * 0.45f, len2 * 0.45f))
                val ax = x1 - (dx1 / len1) * rr
                val ay = y1 - (dy1 / len1) * rr
                val bx = x1 + (dx2 / len2) * rr
                val by = y1 + (dy2 / len2) * rr
                p.lineTo(ax, ay)
                p.quadTo(x1, y1, bx, by)
            }
            p.lineTo(pts.last().first, pts.last().second)
            return p
        }

        // Collect existing normal vertical stems & horizontal bus bars on the Trace canvas so
        // cross-generation Pedigree Collapse lines route cleanly without cutting across couple heart stems!
        val traceVerticalStems = ArrayList<com.example.btproject2.engine.TreeGridLayoutEngine.VerticalStemObstacle>()
        val traceHorizontalBars = ArrayList<com.example.btproject2.engine.TreeGridLayoutEngine.HorizontalBarObstacle>()
        for (be in st.baseEdges) {
            val child = st.nodesById[be.childId] ?: continue
            if (child.isVerifiedConsanguineousBirth) continue
            val p0Id = be.parentIds.firstOrNull() ?: continue
            val p0 = st.nodesById[p0Id] ?: continue
            val cc = coupleCenterForParents(p0Id, be.parentIds)
            val ey = child.y - topPillClearY
            if (cc != null) {
                val busY = (p0.y + captionClearY + ey) / 2f
                traceVerticalStems.add(
                    com.example.btproject2.engine.TreeGridLayoutEngine.VerticalStemObstacle(
                        x = cc.first,
                        minY = min(cc.second, busY),
                        maxY = max(cc.second, busY)
                    )
                )
                if (abs(child.x - cc.first) > 1f) {
                    traceHorizontalBars.add(
                        com.example.btproject2.engine.TreeGridLayoutEngine.HorizontalBarObstacle(
                            minX = min(cc.first, child.x),
                            maxX = max(cc.first, child.x),
                            y = busY
                        )
                    )
                }
                traceVerticalStems.add(
                    com.example.btproject2.engine.TreeGridLayoutEngine.VerticalStemObstacle(
                        x = child.x,
                        minY = min(busY, ey),
                        maxY = max(busY, ey)
                    )
                )
            } else {
                for (pid in be.parentIds) {
                    val pNode = st.nodesById[pid] ?: continue
                    val sy = pNode.y + captionClearY
                    val busY = (sy + ey) / 2f
                    traceVerticalStems.add(
                        com.example.btproject2.engine.TreeGridLayoutEngine.VerticalStemObstacle(
                            x = pNode.x,
                            minY = min(sy, busY),
                            maxY = max(sy, busY)
                        )
                    )
                    if (abs(child.x - pNode.x) > 1f) {
                        traceHorizontalBars.add(
                            com.example.btproject2.engine.TreeGridLayoutEngine.HorizontalBarObstacle(
                                minX = min(pNode.x, child.x),
                                maxX = max(pNode.x, child.x),
                                y = busY
                            )
                        )
                    }
                    traceVerticalStems.add(
                        com.example.btproject2.engine.TreeGridLayoutEngine.VerticalStemObstacle(
                            x = child.x,
                            minY = min(busY, ey),
                            maxY = max(busY, ey)
                        )
                    )
                }
            }
        }

        fun safeCrossGenBusY(
            parentGen: Int,
            childGen: Int,
            startY: Float,
            endY: Float
        ): Float {
            val maxIntermediateBottomY = if (childGen > parentGen + 1) {
                st.nodes
                    .filter { it.treeGen in (parentGen + 1) until childGen }
                    .maxOfOrNull { it.y + captionClearY }
            } else {
                null
            }
            return com.example.btproject2.engine.TreeGridLayoutEngine.computeSafeCrossGenBusY(
                startY = startY,
                endY = endY,
                maxIntermediateBottomY = maxIntermediateBottomY,
                topMargin = 14f,
                bottomMargin = 14f
            )
        }

        fun pickClearCorridorX(
            farX: Float,
            farStartY: Float,
            targetX: Float,
            barY: Float,
            fromGen: Int,
            toGen: Int
        ): com.example.btproject2.engine.TreeGridLayoutEngine.CorridorRouteResult {
            val blockingXs = if (toGen > fromGen + 1) {
                st.nodes.filter { it.treeGen in (fromGen + 1) until toGen }.map { it.x }
            } else {
                emptyList()
            }
            return com.example.btproject2.engine.TreeGridLayoutEngine.pickObstacleAwareCorridor(
                farX = farX,
                farStartY = farStartY,
                targetX = targetX,
                barY = barY,
                blockingNodeXs = blockingXs,
                verticalStems = traceVerticalStems,
                horizontalBars = traceHorizontalBars,
                nodeClearance = 48f,
                stemClearance = 16f,
                outerPad = 62f,
                preferredJogY = farStartY + 14f
            )
        }

        // Official NSGC Consanguineous Unions (Double Parallel Solid Red Line ══)
        val railHalfGap = 2.6f
        val consangList = ArrayList<PreparedConsangUnion>(st.consanguineousUnions.size)
        val consangByChildId = HashMap<String, PreparedConsangUnion>(st.consanguineousUnions.size)
        st.consanguineousUnions.forEachIndexed { idx, cu ->
            val child = st.nodesById[cu.childId] ?: return@forEachIndexed
            val closeP = st.nodesById[cu.closeParentId] ?: return@forEachIndexed
            val farP = st.nodesById[cu.farParentId] ?: return@forEachIndexed

            val ey = child.y - topPillClearY
            val minPX = min(closeP.x, farP.x)
            val maxPX = max(closeP.x, farP.x)
            val hasNodeBetweenSameRow = cu.isSameGenParents && st.nodes.any { n ->
                n.treeGen == closeP.treeGen &&
                    n.person.id != cu.closeParentId &&
                    n.person.id != cu.farParentId &&
                    n.x > minPX + 4f && n.x < maxPX - 4f
            }
            val isHorizontalAdjacent = cu.isSameGenParents && !hasNodeBetweenSameRow && (maxPX - minPX) <= 165f

            val prepared = if (isHorizontalAdjacent) {
                val barY = (closeP.y + farP.y) / 2f
                val barMinX = minPX + medR + 4f
                val barMaxX = maxPX - medR - 4f
                val midX = (barMinX + barMaxX) / 2f
                val stepY = ((closeP.y + captionClearY + ey) / 2f).coerceIn(barY + 20f, max(barY + 20f, ey - 10f))
                val descentPath = if (abs(midX - child.x) < 2f) {
                    buildCleanOrthogonalPath(listOf(midX to (barY + railHalfGap), child.x to ey))
                } else {
                    buildCleanOrthogonalPath(
                        listOf(midX to (barY + railHalfGap), midX to stepY, child.x to stepY, child.x to ey)
                    )
                }
                PreparedConsangUnion(
                    union = cu,
                    isHorizontalAdjacent = true,
                    farDropPath = Path(),
                    closeDropPath = Path(),
                    barMinX = barMinX,
                    barMaxX = barMaxX,
                    barY = barY,
                    descentPath = descentPath,
                    corridorX = farP.x,
                    farOriginX = farP.x,
                    jogY = barY
                )
            } else {
                val closeStartY = closeP.y + captionClearY
                val farStartY = farP.y + captionClearY
                val laneNudge = (idx % 3) * 6f
                val safeBaseBarY = safeCrossGenBusY(closeP.treeGen, child.treeGen, closeStartY, ey)
                val barY = (safeBaseBarY + laneNudge)
                    .coerceIn(closeStartY + 12f, max(closeStartY + 12f, ey - 12f))
                val route = if (cu.isSameGenParents) {
                    com.example.btproject2.engine.TreeGridLayoutEngine.CorridorRouteResult(
                        corridorX = farP.x,
                        jogY = farStartY + 12f,
                        crossedHorizontalBars = emptyList()
                    )
                } else {
                    pickClearCorridorX(farP.x, farStartY, child.x, barY - railHalfGap, farP.treeGen, child.treeGen)
                }
                val corridorX = route.corridorX
                val jogY = route.jogY
                // If a normal brown solo stem also exits at farP.x, shift the red exit cleanly beside it
                // so the red Pedigree Collapse stem never starts underneath the brown stem!
                val hasSoloBrownStemAtFar = traceVerticalStems.any { s ->
                    abs(s.x - farP.x) < 4f && s.minY <= farStartY + 20f && s.maxY >= farStartY - 4f
                }
                val farOriginX = if (hasSoloBrownStemAtFar && abs(corridorX - farP.x) >= 4f) {
                    if (corridorX < farP.x) farP.x - 10f else farP.x + 10f
                } else {
                    farP.x
                }
                val farDropPts = if (abs(corridorX - farOriginX) < 2f) {
                    listOf(farOriginX to farStartY, farOriginX to (barY - railHalfGap))
                } else {
                    listOf(
                        farOriginX to farStartY,
                        farOriginX to jogY,
                        corridorX to jogY,
                        corridorX to (barY - railHalfGap)
                    )
                }
                val farDropPath = buildCleanOrthogonalPath(farDropPts)
                val closeDropPath = buildCleanOrthogonalPath(
                    listOf(closeP.x to closeStartY, closeP.x to (barY - railHalfGap))
                )
                val barMinX = min(corridorX, min(closeP.x, child.x))
                val barMaxX = max(corridorX, max(closeP.x, child.x))
                val descentPath = buildCleanOrthogonalPath(
                    listOf(child.x to (barY + railHalfGap), child.x to ey)
                )
                PreparedConsangUnion(
                    union = cu,
                    isHorizontalAdjacent = false,
                    farDropPath = farDropPath,
                    closeDropPath = closeDropPath,
                    barMinX = barMinX,
                    barMaxX = barMaxX,
                    barY = barY,
                    descentPath = descentPath,
                    corridorX = corridorX,
                    farOriginX = farOriginX,
                    jogY = jogY,
                    overpassCrossings = route.crossedHorizontalBars.map { corridorX to it.y }
                )
            }
            consangList.add(prepared)
            consangByChildId[cu.childId] = prepared
        }
        preparedConsangUnions = consangList

        // Base orthogonal rounded-elbow bus paths:
        // - Skips children rendered by the NSGC Double Red Line (══) layer above.
        // - When parents are NOT a married ♥ couple bar, draws a clean solid biological line for EVERY visible parent!
        val baseList = ArrayList<PreparedBaseEdge>(st.baseEdges.size)
        for (be in st.baseEdges) {
            if (consangByChildId.containsKey(be.childId)) continue
            val child = st.nodesById[be.childId] ?: continue
            val p0Id = be.parentIds.firstOrNull() ?: continue
            val p0 = st.nodesById[p0Id] ?: continue
            val cc = coupleCenterForParents(p0Id, be.parentIds)
            val ex = child.x
            val ey = child.y - topPillClearY
            if (cc != null) {
                val busY = safeCrossGenBusY(p0.treeGen, child.treeGen, p0.y + captionClearY, ey)
                baseList.add(PreparedBaseEdge(makeBusPath(cc.first, cc.second, ex, ey, busY), be.isActive, child.isVerifiedConsanguineousBirth))
            } else {
                for (pid in be.parentIds) {
                    val pNode = st.nodesById[pid] ?: continue
                    val sx = pNode.x
                    val sy = pNode.y + captionClearY
                    val busY = safeCrossGenBusY(pNode.treeGen, child.treeGen, sy, ey)
                    val route = pickClearCorridorX(sx, sy, ex, busY, pNode.treeGen, child.treeGen)
                    val corridorX = route.corridorX
                    val path = if (abs(corridorX - sx) < 2f) {
                        makeBusPath(sx, sy, ex, ey, busY)
                    } else {
                        val jogY = route.jogY
                        buildCleanOrthogonalPath(listOf(sx to sy, sx to jogY, corridorX to jogY, corridorX to busY, ex to busY, ex to ey))
                    }
                    val crossings = if (abs(corridorX - sx) >= 2f) {
                        route.crossedHorizontalBars.map { corridorX to it.y }
                    } else {
                        emptyList()
                    }
                    baseList.add(PreparedBaseEdge(path, be.isActive, child.isVerifiedConsanguineousBirth, crossings))
                }
            }
        }
        preparedBaseEdges = baseList

        // Animated bloodline paths + PathMeasures (routing consanguineous edges cleanly along the NSGC corridor!)
        val animList = ArrayList<PreparedAnimEdge>(st.animatedEdges.size)
        for (ae in st.animatedEdges) {
            val u = st.nodesById[ae.uId] ?: continue
            val v = st.nodesById[ae.vId] ?: continue
            val consangGeom = if (ae.isDownward) consangByChildId[ae.vId] else consangByChildId[ae.uId]
            val path = if (consangGeom != null) {
                val child = if (ae.isDownward) v else u
                val parent = if (ae.isDownward) u else v
                val ey = child.y - topPillClearY
                val ptsDown: List<Pair<Float, Float>> = if (consangGeom.isHorizontalAdjacent) {
                    val midX = (consangGeom.barMinX + consangGeom.barMaxX) / 2f
                    val barY = consangGeom.barY
                    val stepY = ((parent.y + captionClearY + ey) / 2f).coerceIn(barY + 20f, max(barY + 20f, ey - 10f))
                    val startX = if (parent.x < midX) parent.x + medR + 4f else parent.x - medR - 4f
                    if (abs(midX - child.x) < 2f) {
                        listOf(startX to barY, midX to barY, child.x to ey)
                    } else {
                        listOf(startX to barY, midX to barY, midX to stepY, child.x to stepY, child.x to ey)
                    }
                } else {
                    val pStartY = parent.y + captionClearY
                    val barY = consangGeom.barY
                    val isFar = parent.person.id == consangGeom.union.farParentId
                    val originX = if (isFar && consangGeom.farOriginX != 0f) consangGeom.farOriginX else parent.x
                    if (isFar && abs(consangGeom.corridorX - originX) >= 2f) {
                        val jogY = if (consangGeom.jogY > 0f) consangGeom.jogY else min(barY - 14f, pStartY + 14f)
                        listOf(
                            originX to pStartY,
                            originX to jogY,
                            consangGeom.corridorX to jogY,
                            consangGeom.corridorX to barY,
                            child.x to barY,
                            child.x to ey
                        )
                    } else {
                        listOf(
                            originX to pStartY,
                            originX to barY,
                            child.x to barY,
                            child.x to ey
                        )
                    }
                }
                buildCleanOrthogonalPath(if (ae.isDownward) ptsDown else ptsDown.reversed())
            } else if (ae.isDownward) {
                val cc = if (ae.useCoupleCenter) coupleCenterForParents(ae.uId, null) else null
                val sx = cc?.first ?: u.x
                val sy = cc?.second ?: (u.y + captionClearY)
                val ex = v.x
                val ey = v.y - topPillClearY
                val busY = safeCrossGenBusY(u.treeGen, v.treeGen, u.y + captionClearY, ey)
                val route = if (cc != null) null else pickClearCorridorX(sx, sy, ex, busY, u.treeGen, v.treeGen)
                val corridorX = route?.corridorX ?: sx
                if (abs(corridorX - sx) < 2f) {
                    makeBusPath(sx, sy, ex, ey, busY)
                } else {
                    val jogY = route?.jogY ?: min(busY - 10f, sy + 14f)
                    buildCleanOrthogonalPath(listOf(sx to sy, sx to jogY, corridorX to jogY, corridorX to busY, ex to busY, ex to ey))
                }
            } else {
                val cc = if (ae.useCoupleCenter) coupleCenterForParents(ae.vId, null) else null
                val sx = u.x
                val sy = u.y - topPillClearY
                val ex = cc?.first ?: v.x
                val ey = cc?.second ?: (v.y + captionClearY)
                val busY = safeCrossGenBusY(v.treeGen, u.treeGen, v.y + captionClearY, sy)
                if (cc != null && ae.partnerToLightId == null) {
                    // Single-parent upward trace through a married couple: ride the EXACT original ♥ pipe
                    // up to the heart (cc.first, v.y) and then turn smoothly along the marriage bar directly
                    // into the highlighted parent's circle (zero duplicate ghost lines!).
                    val parentEdgeX = if (v.x < cc.first) v.x + medR + 2f else v.x - medR - 2f
                    buildCleanOrthogonalPath(
                        listOf(
                            sx to sy,
                            sx to busY,
                            cc.first to busY,
                            cc.first to v.y,
                            parentEdgeX to v.y
                        )
                    )
                } else {
                    val route = if (cc != null) null else pickClearCorridorX(ex, ey, sx, busY, v.treeGen, u.treeGen)
                    val corridorX = route?.corridorX ?: ex
                    if (abs(corridorX - ex) < 2f) {
                        makeBusPath(sx, sy, ex, ey, busY)
                    } else {
                        val jogY = route?.jogY ?: min(busY - 10f, ey + 14f)
                        buildCleanOrthogonalPath(listOf(sx to sy, sx to busY, corridorX to busY, corridorX to jogY, ex to jogY, ex to ey))
                    }
                }
            }
            val pm = PathMeasure(path, false)
            animList.add(PreparedAnimEdge(ae, path, pm, max(1f, pm.length)))
        }
        preparedAnimEdges = animList
        totalStages = max(1, animList.maxOfOrNull { it.edge.totalStages } ?: 1)
    }

    private fun makeBusPath(x1: Float, y1: Float, x2: Float, y2: Float, busY: Float): Path {
        val p = Path()
        p.moveTo(x1, y1)
        if (abs(x1 - x2) < 2f) {
            p.lineTo(x2, y2)
            return p
        }
        val r = min(12f, min(abs(x2 - x1) / 2f, min(abs(busY - y1) / 2f, abs(y2 - busY) / 2f)))
        val sx = if (x2 > x1) 1f else -1f
        val sy1 = if (busY >= y1) 1f else -1f
        val sy2 = if (y2 >= busY) 1f else -1f

        p.lineTo(x1, busY - sy1 * r)
        p.quadTo(x1, busY, x1 + sx * r, busY)
        p.lineTo(x2 - sx * r, busY)
        p.quadTo(x2, busY, x2, busY + sy2 * r)
        p.lineTo(x2, y2)
        return p
    }

    private fun updateAnimationFrameState(st: GenerationExplorerState, prog: Float) {
        haloAlphaById.clear()
        haloAlphaById[st.anchor.id] = 0.92f

        val scaled = prog * totalStages
        val currStage = min(totalStages - 1, scaled.toInt())

        var orbCount = 0
        var stageNodeCount = 0
        seenStageNodes.clear()

        fun addStageNode(id: String?) {
            if (id == null || stageNodeCount >= activeStageNodeXs.size || !seenStageNodes.add(id)) return
            val n = st.nodesById[id] ?: return
            activeStageNodeXs[stageNodeCount] = n.x
            activeStageNodeYs[stageNodeCount] = n.y
            stageNodeCount++
        }

        for (pa in preparedAnimEdges) {
            val e = pa.edge
            val localT = when {
                e.stepIndex < currStage -> 1f
                e.stepIndex == currStage -> if (prog >= 1f) 1f else (scaled - currStage).coerceIn(0f, 1f)
                else -> 0f
            }
            if (localT >= 0.92f) {
                haloAlphaById[e.vId] = 0.88f
                e.partnerToLightId?.let { haloAlphaById[it] = 0.88f }
            }
            if (e.stepIndex == currStage && prog < 0.99f && orbCount < activeStageOrbXs.size) {
                addStageNode(e.uId)
                addStageNode(e.vId)
                addStageNode(e.partnerToLightId)
                val dist = pa.length * localT.coerceIn(0.001f, 0.999f)
                if (pa.measure.getPosTan(dist, orbPos, null)) {
                    activeStageOrbXs[orbCount] = orbPos[0]
                    activeStageOrbYs[orbCount] = orbPos[1]
                    activeStageOrbDestIds[orbCount] = e.vId
                    orbCount++
                }
            }
        }

        if (cameraFollow) {
            updateFollowTargetBox(st, prog, orbCount, stageNodeCount)
        }
    }

    private fun updateFollowTargetBox(
        st: GenerationExplorerState,
        prog: Float,
        orbCount: Int,
        stageNodeCount: Int
    ) {
        if (prog >= 0.96f) {
            setTargetOverview(forceEntire = false)
            return
        }
        val anchorNode = st.nodesById[st.anchor.id]
        if (prog <= 0.015f && anchorNode != null) {
            computeBoxForSinglePoint(anchorNode.x, anchorNode.y, 110f, 95f, 310f, 270f)
            return
        }

        val isSingleTarget = st.focusedTargetId != null
        if (isSingleTarget) {
            if (orbCount > 0) {
                val ox = activeStageOrbXs[0]
                val oy = activeStageOrbYs[0]
                val dest = activeStageOrbDestIds[0]?.let { st.nodesById[it] }
                val cx = if (dest != null) (ox * 0.80f + dest.x * 0.20f) else ox
                val cy = if (dest != null) (oy * 0.80f + dest.y * 0.20f) else oy
                computeBoxForSinglePoint(cx, cy, 115f, 95f, 320f, 275f)
                return
            }
            if (stageNodeCount > 0) {
                computeBoxFromArrays(activeStageNodeXs, activeStageNodeYs, stageNodeCount, 100f, 88f, 325f, 280f)
                return
            }
            setTargetOverview(forceEntire = false)
        } else {
            // ALL-GENERATION WAVE FOLLOW: smoothly frame active frontier (live orbs + stage endpoints)
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var any = false
            for (i in 0 until orbCount) {
                minX = min(minX, activeStageOrbXs[i])
                maxX = max(maxX, activeStageOrbXs[i])
                minY = min(minY, activeStageOrbYs[i])
                maxY = max(maxY, activeStageOrbYs[i])
                any = true
            }
            for (i in 0 until stageNodeCount) {
                minX = min(minX, activeStageNodeXs[i])
                maxX = max(maxX, activeStageNodeXs[i])
                minY = min(minY, activeStageNodeYs[i])
                maxY = max(maxY, activeStageNodeYs[i])
                any = true
            }
            if (!any && anchorNode != null) {
                computeBoxForSinglePoint(anchorNode.x, anchorNode.y, 110f, 95f, 320f, 275f)
                return
            }
            applyBoxBounds(minX, maxX, minY, maxY, 92f, 84f, 345f, 295f)
        }
    }

    private fun setTargetOverview(forceEntire: Boolean) {
        val st = state ?: return
        if (st.nodes.isEmpty()) return
        val useActiveOnly = !forceEntire && st.focusedTargetId != null && st.activeNodeIds.size >= 2
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (n in st.nodes) {
            if (useActiveOnly && !st.activeNodeIds.contains(n.person.id)) continue
            minX = min(minX, n.x)
            maxX = max(maxX, n.x)
            minY = min(minY, n.y)
            maxY = max(maxY, n.y)
        }
        if (minX.isInfinite()) return
        val padX = when {
            forceEntire -> 82f
            st.focusedTargetId == null -> 88f
            else -> 135f
        }
        applyBoxBounds(minX, maxX, minY, maxY + 46f, padX, 82f, 360f, 320f)
    }

    private fun computeBoxForSinglePoint(cx: Float, cy: Float, padX: Float, padY: Float, minW: Float, minH: Float) {
        applyBoxBounds(cx, cx, cy, cy, padX, padY, minW, minH)
    }

    private fun computeBoxFromArrays(
        xs: FloatArray, ys: FloatArray, count: Int,
        padX: Float, padY: Float, minW: Float, minH: Float
    ) {
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            minX = min(minX, xs[i]); maxX = max(maxX, xs[i])
            minY = min(minY, ys[i]); maxY = max(maxY, ys[i])
        }
        applyBoxBounds(minX, maxX, minY, maxY, padX, padY, minW, minH)
    }

    private fun applyBoxBounds(
        minXRaw: Float, maxXRaw: Float, minYRaw: Float, maxYRaw: Float,
        padX: Float, padY: Float, minW: Float, minH: Float
    ) {
        val aspect = getCanvasAspect()
        val minX = minXRaw - padX
        val maxX = maxXRaw + padX
        val minY = minYRaw - padY
        val maxY = maxYRaw + (padY + 30f)
        var bw = max(minW, maxX - minX)
        var bh = max(minH, maxY - minY)
        if (bw / bh > aspect) bh = bw / aspect else bw = bh * aspect
        targetCamX = (minX + maxX) / 2f - bw / 2f
        targetCamY = (minY + maxY) / 2f - bh / 2f
        targetCamW = bw
        targetCamH = bh
    }

    private fun snapCameraToTarget() {
        camX = targetCamX
        camY = targetCamY
        camW = targetCamW
        camH = targetCamH
        hasInitializedCam = true
    }

    private fun dampCamera(dtMs: Float) {
        val rate = if (isPlaying) 0.0085f * max(0.75f, playSpeed) else 0.011f
        val alpha = 1f - exp(-dtMs * rate)
        camX += (targetCamX - camX) * alpha
        camY += (targetCamY - camY) * alpha
        camW += (targetCamW - camW) * alpha
        camH += (targetCamH - camH) * alpha
        hasInitializedCam = true
    }

    private fun isCameraSettled(): Boolean {
        return abs(targetCamX - camX) < 0.35f &&
            abs(targetCamY - camY) < 0.35f &&
            abs(targetCamW - camW) < 0.35f &&
            abs(targetCamH - camH) < 0.35f
    }

    private fun notifyProgressListener(force: Boolean) {
        val bucket = (animProgress * 200f).toInt()
        if (!force && bucket == lastReportedBucket && isPlaying == lastReportedPlaying) return
        lastReportedBucket = bucket
        lastReportedPlaying = isPlaying
        val currStage = min(totalStages - 1, (animProgress * totalStages).toInt())
        onAnimationProgressChanged?.invoke(animProgress, currStage, totalStages, isPlaying)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isDragging = true
                didMoveBeyondSlop = false
                downX = event.x
                downY = event.y
                downCamX = camX
                downCamY = camY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!didMoveBeyondSlop && hypot(dx.toDouble(), dy.toDouble()) > touchSlopPx) {
                        didMoveBeyondSlop = true
                        if (cameraFollow) {
                            cameraFollow = false
                            onCameraFollowChanged?.invoke(false)
                        }
                    }
                    if (didMoveBeyondSlop) {
                        val wxPerPx = camW / max(1f, width.toFloat())
                        val wyPerPx = camH / max(1f, height.toFloat())
                        camX = downCamX - dx * wxPerPx
                        camY = downCamY - dy * wyPerPx
                        targetCamX = camX
                        targetCamY = camY
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasTap = isDragging && !didMoveBeyondSlop && !scaleDetector.isInProgress
                isDragging = false
                if (wasTap) {
                    handleTapAt(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTapAt(screenX: Float, screenY: Float) {
        val st = state ?: return
        if (width <= 0 || height <= 0) return
        val wx = camX + screenX * (camW / width.toFloat())
        val wy = camY + screenY * (camH / height.toFloat())

        // Generous circular + caption hit area for comfortable mobile tapping
        var bestNode: GenerationGraphNode? = null
        var bestDist = Float.MAX_VALUE
        for (n in st.nodes) {
            val dx = wx - n.x
            val dy = wy - (n.y + 4f)
            val d = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (d <= 40f && d < bestDist) {
                bestDist = d
                bestNode = n
            }
        }
        if (bestNode != null) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onNodeTapped?.invoke(bestNode)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Canvas background
        pFill.color = colCanvasBg
        pFill.alpha = 255
        canvas.drawRect(0f, 0f, w, h, pFill)

        val st = state ?: return
        val scale = w / max(1f, camW)

        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-camX, -camY)

        // 2. Heritage dot-grid (clipped cleanly to visible viewBox!)
        val gridStep = 22f
        val startGx = ((camX / gridStep).toInt() - 1) * gridStep
        val endGx = camX + camW + gridStep
        val startGy = ((camY / gridStep).toInt() - 1) * gridStep
        val endGy = camY + camH + gridStep
        pDot.color = colDotGrid
        var gx = startGx
        while (gx <= endGx) {
            var gy = startGy
            while (gy <= endGy) {
                canvas.drawCircle(gx, gy, 1.05f, pDot)
                gy += gridStep
            }
            gx += gridStep
        }

        // 3. Alternating generation bands + horizontal dividers + left G1..Gn pills
        val bandLeft = camX - 100f
        val bandRight = camX + camW + 100f
        for (rowIdx in st.visibleTreeGens.indices) {
            val g = st.visibleTreeGens[rowIdx]
            val rowY = TOP_Y_DP + rowIdx * ROW_PITCH_Y_DP
            val bandTop = rowY - ROW_PITCH_Y_DP / 2f
            if (rowIdx % 2 == 1) {
                pFill.color = colBandEven
                canvas.drawRect(bandLeft, bandTop, bandRight, bandTop + ROW_PITCH_Y_DP, pFill)
            }
            pStroke.color = colHairline
            pStroke.strokeWidth = 1f
            pStroke.alpha = 255
            canvas.drawLine(bandLeft, bandTop, bandRight, bandTop, pStroke)

            // Left G1..Gn pill
            val pillLeft = treeLeftPillX - 24f
            scratchRect.set(pillLeft, rowY - 10f, pillLeft + 38f, rowY + 10f)
            pFill.color = colSurface
            pFill.alpha = 255
            canvas.drawRoundRect(scratchRect, 10f, 10f, pFill)
            pStroke.color = colBorder
            pStroke.strokeWidth = 1f
            canvas.drawRoundRect(scratchRect, 10f, 10f, pStroke)

            pText.color = colInk3
            pText.textSize = 9.5f
            pText.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("G$g", pillLeft + 19f, rowY + 3.5f, pText)
        }

        // 4. Married Couple Bars + ♥ Pills
        for (cb in st.coupleBars) {
            val n1 = st.nodesById[cb.leftId] ?: continue
            val n2 = st.nodesById[cb.rightId] ?: continue
            val mx = (n1.x + n2.x) / 2f
            val my = n1.y
            val alphaInt = if (cb.isActive) 235 else 64

            pStroke.color = if (cb.isActive) colSpouseGold else colPipeDim
            pStroke.strokeWidth = 2.3f
            pStroke.alpha = alphaInt
            canvas.drawLine(n1.x + medR, my, n2.x - medR, my, pStroke)

            pFill.color = colSurface2
            pFill.alpha = if (cb.isActive) 255 else 72
            canvas.drawCircle(mx, my, 9f, pFill)
            pStroke.color = colAccent
            pStroke.strokeWidth = 1.6f
            pStroke.alpha = if (cb.isActive) 255 else 72
            canvas.drawCircle(mx, my, 9f, pStroke)

            pText.color = colHeart
            pText.alpha = if (cb.isActive) 255 else 72
            pText.textSize = 10.5f
            pText.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("♥", mx, my + 3.7f, pText)
        }

        // 5. Base Parent-Child Connectors
        for (be in preparedBaseEdges) {
            for (oi in 0 until be.overpassCrossings.size) {
                val (ox, oy) = be.overpassCrossings[oi]
                val rowIdxAtCross = ((oy - (TOP_Y_DP - ROW_PITCH_Y_DP / 2f)) / ROW_PITCH_Y_DP).toInt()
                pStroke.color = if (rowIdxAtCross >= 0 && (rowIdxAtCross and 1) == 1) colBandEven else colCanvasBg
                pStroke.alpha = 255
                pStroke.strokeWidth = 9.5f
                canvas.drawLine(ox, oy - 4.5f, ox, oy + 4.5f, pStroke)
            }
            pStroke.color = if (be.isConsanguineous) colRedLine else colPipeBase
            pStroke.strokeWidth = if (be.isConsanguineous) 2.6f else 2.2f
            pStroke.alpha = if (be.isActive) (if (be.isConsanguineous) 225 else 128) else 50
            canvas.drawPath(be.path, pStroke)
        }

        // 5b. Official NSGC Double Parallel Solid Red Lines (══) for Pedigree Collapse / Prohibited Biological Unions
        val railHalfGapDraw = 2.6f
        for (pcu in preparedConsangUnions) {
            val isAct = pcu.union.isActive
            val lineAlpha = if (isAct) 235 else 68
            if (!pcu.isHorizontalAdjacent) {
                for (oi in 0 until pcu.overpassCrossings.size) {
                    val (ox, oy) = pcu.overpassCrossings[oi]
                    val rowIdxAtCross = ((oy - (TOP_Y_DP - ROW_PITCH_Y_DP / 2f)) / ROW_PITCH_Y_DP).toInt()
                    pStroke.color = if (rowIdxAtCross >= 0 && (rowIdxAtCross and 1) == 1) colBandEven else colCanvasBg
                    pStroke.alpha = 255
                    pStroke.strokeWidth = 9.5f
                    canvas.drawLine(ox, oy - 4.5f, ox, oy + 4.5f, pStroke)
                }
                if (isAct) {
                    pStroke.color = colRedGlow
                    pStroke.strokeWidth = 7.5f
                    canvas.drawPath(pcu.farDropPath, pStroke)
                    canvas.drawPath(pcu.closeDropPath, pStroke)
                }
                pStroke.color = colRedLine
                pStroke.alpha = lineAlpha
                pStroke.strokeWidth = 2.6f
                canvas.drawPath(pcu.farDropPath, pStroke)
                canvas.drawPath(pcu.closeDropPath, pStroke)
            }
            if (pcu.barMaxX > pcu.barMinX + 1f) {
                if (isAct) {
                    pStroke.color = colRedGlow
                    pStroke.strokeWidth = 9.0f
                    canvas.drawLine(pcu.barMinX, pcu.barY, pcu.barMaxX, pcu.barY, pStroke)
                }
                pStroke.color = colCanvasBg
                pStroke.alpha = 255
                pStroke.strokeWidth = 3.2f
                canvas.drawLine(pcu.barMinX, pcu.barY, pcu.barMaxX, pcu.barY, pStroke)

                pStroke.color = colRedLine
                pStroke.alpha = lineAlpha
                pStroke.strokeWidth = 2.1f
                canvas.drawLine(pcu.barMinX, pcu.barY - railHalfGapDraw, pcu.barMaxX, pcu.barY - railHalfGapDraw, pStroke)
                canvas.drawLine(pcu.barMinX, pcu.barY + railHalfGapDraw, pcu.barMaxX, pcu.barY + railHalfGapDraw, pStroke)
            }
            if (isAct) {
                pStroke.color = colRedGlow
                pStroke.strokeWidth = 7.5f
                canvas.drawPath(pcu.descentPath, pStroke)
            }
            pStroke.color = colRedLine
            pStroke.alpha = lineAlpha
            pStroke.strokeWidth = 2.8f
            canvas.drawPath(pcu.descentPath, pStroke)
        }

        // 6. Animated 3-Layer Bloodline Flows (Burnished Copper OR Crimson Red for Pedigree Collapse!)
        val scaled = animProgress * totalStages
        val currStage = min(totalStages - 1, scaled.toInt())

        for (pa in preparedAnimEdges) {
            val e = pa.edge
            val localT = when {
                e.stepIndex < currStage -> 1f
                e.stepIndex == currStage -> if (animProgress >= 1f) 1f else (scaled - currStage).coerceIn(0f, 1f)
                else -> 0f
            }
            if (localT <= 0.002f) continue

            val useRed = e.isConsanguineousEdge
            val glowCol = if (useRed) colRedGlow else colAccentGlow
            val coreCol = if (useRed) colRedLine else colAccent
            val shineCol = if (useRed) colRedBright else colAccentBright

            segPath.reset()
            pa.measure.getSegment(0f, pa.length * localT, segPath, true)

            // Outer soft glow aura
            pStroke.color = glowCol
            pStroke.strokeWidth = 9.5f
            canvas.drawPath(segPath, pStroke)

            // Core solid bloodline pipe
            pStroke.color = coreCol
            pStroke.alpha = 255
            pStroke.strokeWidth = if (useRed) 3.4f else 4.2f
            canvas.drawPath(segPath, pStroke)

            // Inner specular highlight shine
            pStroke.color = shineCol
            pStroke.alpha = 205
            pStroke.strokeWidth = 1.4f
            canvas.drawPath(segPath, pStroke)

            // Traveling glowing orb at live wave tip
            if (localT > 0.01f && localT < 0.99f && animProgress < 0.99f) {
                if (pa.measure.getPosTan(pa.length * localT, orbPos, null)) {
                    pFill.color = glowCol
                    canvas.drawCircle(orbPos[0], orbPos[1], 9.5f, pFill)
                    pFill.color = shineCol
                    pFill.alpha = 255
                    canvas.drawCircle(orbPos[0], orbPos[1], 5.2f, pFill)
                    pStroke.color = coreCol
                    pStroke.alpha = 255
                    pStroke.strokeWidth = 1.8f
                    canvas.drawCircle(orbPos[0], orbPos[1], 5.2f, pStroke)
                }
            }
        }

        // 6b. Re-stroke NSGC Double Parallel Solid Red Bar (══) rails AND red overpass bridge cutouts
        // cleanly ABOVE animated brown beams so red Pedigree Collapse lines always bridge cleanly over
        // horizontal brown bars without ever getting painted over!
        for (pcu in preparedConsangUnions) {
            val isAct = pcu.union.isActive
            val lineAlpha = if (isAct) 245 else 72
            if (!pcu.isHorizontalAdjacent && pcu.overpassCrossings.isNotEmpty()) {
                for (oi in 0 until pcu.overpassCrossings.size) {
                    val (ox, oy) = pcu.overpassCrossings[oi]
                    val rowIdxAtCross = ((oy - (TOP_Y_DP - ROW_PITCH_Y_DP / 2f)) / ROW_PITCH_Y_DP).toInt()
                    pStroke.color = if (rowIdxAtCross >= 0 && (rowIdxAtCross and 1) == 1) colBandEven else colCanvasBg
                    pStroke.alpha = 255
                    pStroke.strokeWidth = 10.5f
                    canvas.drawLine(ox, oy - 6f, ox, oy + 6f, pStroke)

                    pStroke.color = colRedLine
                    pStroke.alpha = lineAlpha
                    pStroke.strokeWidth = if (isAct) 3.4f else 2.6f
                    canvas.drawLine(ox, oy - 8f, ox, oy + 8f, pStroke)
                }
            }
            if (pcu.barMaxX <= pcu.barMinX + 1f) continue
            pStroke.color = colCanvasBg
            pStroke.alpha = 255
            pStroke.strokeWidth = 3.2f
            canvas.drawLine(pcu.barMinX, pcu.barY, pcu.barMaxX, pcu.barY, pStroke)

            pStroke.color = colRedLine
            pStroke.alpha = lineAlpha
            pStroke.strokeWidth = 2.1f
            canvas.drawLine(pcu.barMinX, pcu.barY - railHalfGapDraw, pcu.barMaxX, pcu.barY - railHalfGapDraw, pStroke)
            canvas.drawLine(pcu.barMinX, pcu.barY + railHalfGapDraw, pcu.barMaxX, pcu.barY + railHalfGapDraw, pStroke)
        }

        for (be in preparedBaseEdges) {
            if (!be.isConsanguineous || be.overpassCrossings.isEmpty()) continue
            val lineAlpha = if (be.isActive) 245 else 72
            for (oi in 0 until be.overpassCrossings.size) {
                val (ox, oy) = be.overpassCrossings[oi]
                val rowIdxAtCross = ((oy - (TOP_Y_DP - ROW_PITCH_Y_DP / 2f)) / ROW_PITCH_Y_DP).toInt()
                pStroke.color = if (rowIdxAtCross >= 0 && (rowIdxAtCross and 1) == 1) colBandEven else colCanvasBg
                pStroke.alpha = 255
                pStroke.strokeWidth = 10.5f
                canvas.drawLine(ox, oy - 6f, ox, oy + 6f, pStroke)

                pStroke.color = colRedLine
                pStroke.alpha = lineAlpha
                pStroke.strokeWidth = if (be.isActive) 3.4f else 2.6f
                canvas.drawLine(ox, oy - 8f, ox, oy + 8f, pStroke)
            }
        }

        // 6c. Re-stroke ♥ heart badges cleanly above animated beams so single-parent beams turning
        // through the couple heart tuck seamlessly beneath the crisp ♥ medallion!
        for (cb in st.coupleBars) {
            val n1 = st.nodesById[cb.leftId] ?: continue
            val n2 = st.nodesById[cb.rightId] ?: continue
            val mx = (n1.x + n2.x) / 2f
            val my = n1.y
            pFill.color = colSurface2
            pFill.alpha = if (cb.isActive) 255 else 72
            canvas.drawCircle(mx, my, 9f, pFill)
            pStroke.color = colAccent
            pStroke.strokeWidth = 1.6f
            pStroke.alpha = if (cb.isActive) 255 else 72
            canvas.drawCircle(mx, my, 9f, pStroke)
            pText.color = colHeart
            pText.alpha = if (cb.isActive) 255 else 72
            pText.textSize = 10.5f
            pText.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("♥", mx, my + 3.7f, pText)
        }

        // 7. Family Tree Medallions (Identical to Interactive FamilyTreeView!)
        for (n in st.nodes) {
            drawMedallionNode(canvas, n)
        }

        canvas.restore()
    }

    private fun drawMedallionNode(canvas: Canvas, n: GenerationGraphNode) {
        val alphaFactor = if (n.isActive) 1f else 0.23f
        val baseAlpha = (255 * alphaFactor).toInt().coerceIn(30, 255)
        val isFemale = n.person.gender.equals("Female", ignoreCase = true)

        val ringCol = if (isFemale) colFemaleRing else colMaleRing
        val fillCol = if (isFemale) colFemaleFill else colMaleFill
        val inkCol = if (isFemale) colFemaleInk else colMaleInk

        // Floating top relationship pill
        if (n.rolePillText.isNotEmpty()) {
            pText.textSize = 7.6f
            pText.typeface = Typeface.DEFAULT_BOLD
            val txtW = pText.measureText(n.rolePillText)
            val pw = max(48f, txtW + 15f)
            val pillTop = n.y - medR - 23f
            scratchRect.set(n.x - pw / 2f, pillTop, n.x + pw / 2f, pillTop + 15.5f)

            val pillBg: Int
            val pillBorder: Int
            val pillText: Int
            when (n.rolePillTone) {
                RolePillTone.ACCENT -> {
                    pillBg = colAccentSoft; pillBorder = colAccent; pillText = colAccent
                }
                RolePillTone.GOLD -> {
                    pillBg = colGoldPillBg; pillBorder = colGoldPillFg; pillText = colGoldPillFg
                }
                RolePillTone.FEMALE -> {
                    pillBg = colFemaleFill; pillBorder = colFemaleRing; pillText = colFemaleInk
                }
                RolePillTone.MALE -> {
                    pillBg = colMaleFill; pillBorder = colMaleRing; pillText = colMaleInk
                }
            }

            pFill.color = pillBg
            pFill.alpha = (Color.alpha(pillBg) * alphaFactor).toInt().coerceIn(24, 255)
            canvas.drawRoundRect(scratchRect, 7.75f, 7.75f, pFill)

            pStroke.color = pillBorder
            pStroke.strokeWidth = 1f
            pStroke.alpha = baseAlpha
            canvas.drawRoundRect(scratchRect, 7.75f, 7.75f, pStroke)

            pText.color = pillText
            pText.alpha = baseAlpha
            canvas.drawText(n.rolePillText, n.x, pillTop + 10.6f, pText)
        }

        // Outer halo: Crimson ring for Pedigree Collapse, Dashed Amber ring for Broken Link, or Gold arrival halo
        val haloFrac = haloAlphaById[n.person.id] ?: if (n.isAnchor) 0.92f else 0f
        if (n.brokenLinkTag != null) {
            pStroke.color = colAmberLine
            pStroke.strokeWidth = 2.2f
            pStroke.alpha = baseAlpha
            pStroke.pathEffect = brokenRingDash
            canvas.drawCircle(n.x, n.y, medR + 4.8f, pStroke)
            pStroke.pathEffect = null
        } else if (n.isVerifiedConsanguineousBirth && n.isActive) {
            pStroke.color = colRedLine
            pStroke.strokeWidth = 2.4f
            pStroke.alpha = 240
            canvas.drawCircle(n.x, n.y, medR + 4.4f, pStroke)
        } else if (haloFrac > 0.01f && n.isActive) {
            pStroke.color = colGoldHalo
            pStroke.strokeWidth = 2.4f
            pStroke.alpha = (255 * haloFrac).toInt().coerceIn(0, 255)
            canvas.drawCircle(n.x, n.y, medR + 4.2f, pStroke)
        }

        // Soft drop shadow
        pFill.color = colShadow
        pFill.alpha = (Color.alpha(colShadow) * alphaFactor).toInt()
        canvas.drawCircle(n.x, n.y + 2.5f, medR + 0.5f, pFill)

        // Main medallion circle fill
        pFill.color = fillCol
        pFill.alpha = baseAlpha
        canvas.drawCircle(n.x, n.y, medR, pFill)

        val hideIdentity = privacyHideIdentityIds.contains(n.person.id)

        // Optional member profile photo (circular cached bitmap matching FamilyTreeView!)
        val photoBmp = if (!hideIdentity) {
            n.person.photoBase64.takeIf { it.isNotBlank() }?.let {
                DocumentHelper.getCachedCircularAvatar(it, 112)
            }
        } else null
        if (photoBmp != null && !photoBmp.isRecycled) {
            val innerR = medR - 2.2f
            scratchPhotoRect.set(n.x - innerR, n.y - innerR, n.x + innerR, n.y + innerR)
            pBmp.alpha = baseAlpha
            canvas.drawBitmap(photoBmp, null, scratchPhotoRect, pBmp)
        } else {
            // Exact FamilyTreeView monogram consistency (avatarMonogram, scaled cleanly for 2 vs 3 letters!)
            val initials = if (hideIdentity) "PR" else n.person.avatarMonogram
            pText.color = inkCol
            pText.alpha = baseAlpha
            pText.textSize = if (initials.length >= 3) 11.4f else 13.5f
            pText.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText(initials, n.x, n.y + (if (initials.length >= 3) 4.2f else 4.8f), pText)
        }

        // Outer gender ring + inner hairline ring
        pStroke.color = ringCol
        pStroke.strokeWidth = 2.4f
        pStroke.alpha = baseAlpha
        canvas.drawCircle(n.x, n.y, medR, pStroke)

        pStroke.color = ringCol
        pStroke.strokeWidth = 0.9f
        pStroke.alpha = (108 * alphaFactor).toInt().coerceIn(16, 120)
        canvas.drawCircle(n.x, n.y, medR - 3.6f, pStroke)

        // 2-Line Captions strictly below medallion (First Name + Last Name — respects privacy!)
        val firstLine = if (hideIdentity) "Private" else n.person.firstName.trim().ifEmpty { "Member" }
        val secondLine = if (hideIdentity) "Member" else listOf(n.person.lastName.trim(), n.person.suffix.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifEmpty { "Gen ${n.treeGen}" }

        pText.color = if (n.isActive) colInk else colInk3
        pText.alpha = baseAlpha
        pText.textSize = 11.5f
        pText.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(ellipsizeName(firstLine, 13), n.x, n.y + medR + 16f, pText)

        pText.color = if (n.isActive) colInk2 else colInk3
        pText.alpha = baseAlpha
        pText.textSize = 9.5f
        pText.typeface = Typeface.DEFAULT
        canvas.drawText(ellipsizeName(secondLine, 15), n.x, n.y + medR + 29f, pText)

        // Bottom Badges strictly below Last Name (zero overlap!)
        var badgeTopY = n.y + medR + 34.5f
        val consangPill = n.prohibitedBadgeText
        if (n.isVerifiedConsanguineousBirth && !consangPill.isNullOrEmpty() && n.isActive) {
            pText.textSize = 7.4f
            pText.typeface = Typeface.DEFAULT_BOLD
            val bw = max(92f, pText.measureText(consangPill) + 14f)
            val bh = 14.5f
            scratchRect.set(n.x - bw / 2f, badgeTopY, n.x + bw / 2f, badgeTopY + bh)
            pFill.color = colRedPillBg
            pFill.alpha = 255
            canvas.drawRoundRect(scratchRect, bh / 2f, bh / 2f, pFill)
            pStroke.color = colRedLine
            pStroke.strokeWidth = 1.15f
            pStroke.alpha = 255
            canvas.drawRoundRect(scratchRect, bh / 2f, bh / 2f, pStroke)
            pText.color = colRedPillFg
            pText.alpha = 255
            canvas.drawText(consangPill, n.x, badgeTopY + 10.0f, pText)
            badgeTopY += bh + 3f
        }

        val brokenPill = n.brokenLinkTag
        if (!brokenPill.isNullOrEmpty()) {
            pText.textSize = 7.4f
            pText.typeface = Typeface.DEFAULT_BOLD
            val bw = max(68f, pText.measureText(brokenPill) + 14f)
            val bh = 14.5f
            scratchRect.set(n.x - bw / 2f, badgeTopY, n.x + bw / 2f, badgeTopY + bh)
            pFill.color = colAmberPillBg
            pFill.alpha = baseAlpha
            canvas.drawRoundRect(scratchRect, bh / 2f, bh / 2f, pFill)
            pStroke.color = colAmberLine
            pStroke.strokeWidth = 1.1f
            pStroke.alpha = baseAlpha
            canvas.drawRoundRect(scratchRect, bh / 2f, bh / 2f, pStroke)
            pText.color = colAmberPillFg
            pText.alpha = baseAlpha
            canvas.drawText(brokenPill, n.x, badgeTopY + 10.0f, pText)
        }
    }

    private fun buildMedallionInitials(p: com.example.btproject2.models.Person): String {
        val f = p.firstName.trim().firstOrNull()?.uppercaseChar()
        val l = p.lastName.trim().firstOrNull()?.uppercaseChar()
        return when {
            f != null && l != null -> "$f$l"
            f != null -> "$f"
            l != null -> "$l"
            else -> "?"
        }
    }

    private fun ellipsizeName(text: String, maxChars: Int): String {
        return if (text.length <= maxChars) text else text.substring(0, maxChars - 1) + "…"
    }
}
