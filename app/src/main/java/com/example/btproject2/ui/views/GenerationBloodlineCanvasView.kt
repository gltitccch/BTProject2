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
import com.example.btproject2.engine.BloodlinePipeNetworkEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationAnimatedEdge
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationConsangUnion
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationExplorerState
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationGraphNode
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.ROW_PITCH_Y_DP
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.RolePillTone
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TOP_Y_DP
import com.example.btproject2.utils.CanvasCameraMath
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
    var onNodeDoubleTapped: ((GenerationGraphNode) -> Unit)? = null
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
    private var preparedDownwardWaves: List<BloodlinePipeNetworkEngine.DownwardWaveGroup> = emptyList()
    private var preparedDownwardFullPaths: List<Path> = emptyList()
    private var preparedAnimEdges: List<PreparedAnimEdge> = emptyList()
    private var activeOverpassBridges: List<BloodlinePipeNetworkEngine.OverpassBridge> = emptyList()
    private var totalStages = 1

    private fun hasAnyAnimatedWaves(): Boolean =
        preparedDownwardWaves.isNotEmpty() || preparedAnimEdges.isNotEmpty()
    private var treeLeftPillX = 0f
    private var worldSpanW = 600f
    private var worldSpanH = 480f
    private var contentMinX = 0f
    private var contentMaxX = 480f
    private var contentMinY = 0f
    private var contentMaxY = 400f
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
    private val frameOrbXs = FloatArray(128)
    private val frameOrbYs = FloatArray(128)
    private val frameOrbIsRed = BooleanArray(128)

    // Gesture state (multi-touch safe: active-pointer incremental tracking + post-pinch pan cooldown)
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var isDragging = false
    private var didMoveBeyondSlop = false
    private var tapStartX = 0f
    private var tapStartY = 0f
    private var lastTouchX = 0f

    // Double-tap node-switch detection & golden ripple state (zero-alloc in onDraw)
    private var lastTappedNodeId: String? = null
    private var lastTapUptimeMs: Long = 0L
    private var pendingSingleTapRunnable: Runnable? = null
    private var switchRippleX: Float = 0f
    private var switchRippleY: Float = 0f
    private var switchRippleStartMs: Long = 0L
    private val doubleTapWindowMs: Long = 230L
    private val switchRippleDurationMs: Long = 480L
    private var lastTouchY = 0f
    private var isScaling = false
    private var hadMultiTouchInGesture = false
    private var lastScaleEndMs = 0L
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private val touchSlopPx = 8f * resources.displayMetrics.density
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            isScaling = true
            hadMultiTouchInGesture = true
            isDragging = false
            didMoveBeyondSlop = true
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            // Freeze any in-flight camera glide immediately so it never fights the user's fingers
            targetCamX = camX
            targetCamY = camY
            targetCamW = camW
            targetCamH = camH
            if (cameraFollow) {
                cameraFollow = false
                userDisabledFollow = true
                onCameraFollowChanged?.invoke(false)
            }
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (width <= 0 || height <= 0) return false
            if (cameraFollow) {
                cameraFollow = false
                userDisabledFollow = true
                onCameraFollowChanged?.invoke(false)
            }
            val updated = CanvasCameraMath.applyWorldPinchZoom(
                camera = CanvasCameraMath.WorldCamera(camX, camY, camW, camH),
                viewWidth = width.toFloat(),
                viewHeight = height.toFloat(),
                prevFocusX = lastFocusX,
                prevFocusY = lastFocusY,
                focusX = detector.focusX,
                focusY = detector.focusY,
                rawScaleFactor = detector.scaleFactor,
                minCamW = 190f,
                maxCamW = computeMaxCamW(),
                contentMinX = contentMinX,
                contentMaxX = contentMaxX,
                contentMinY = contentMinY,
                contentMaxY = contentMaxY,
                padWorldX = 96f,
                padWorldY = 96f
            )
            camX = updated.x
            camY = updated.y
            camW = updated.w
            camH = updated.h
            targetCamX = camX
            targetCamY = camY
            targetCamW = camW
            targetCamH = camH
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            isScaling = false
            lastScaleEndMs = SystemClock.uptimeMillis()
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
            if (isPlaying && st != null && hasAnyAnimatedWaves()) {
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
        scaleDetector.isQuickScaleEnabled = false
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
            animProgress = if (restartAnimation && hasAnyAnimatedWaves()) 0f else 1f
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
        if (!hasAnyAnimatedWaves()) {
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
        if (!hasAnyAnimatedWaves()) return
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
        if (!hasAnyAnimatedWaves()) return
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
        if (!hasAnyAnimatedWaves()) return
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
            if (animProgress >= 0.99f && hasAnyAnimatedWaves()) {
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

    private fun computeMaxCamW(): Float {
        val aspect = getCanvasAspect()
        return max(560f, max(worldSpanW * 1.35f, worldSpanH * aspect * 1.35f))
    }

    private fun clampCurrentCamera() {
        val clamped = CanvasCameraMath.clampWorldCamera(
            camera = CanvasCameraMath.WorldCamera(camX, camY, camW, camH),
            contentMinX = contentMinX,
            contentMaxX = contentMaxX,
            contentMinY = contentMinY,
            contentMaxY = contentMaxY,
            padWorldX = 96f,
            padWorldY = 96f
        )
        camX = clamped.x
        camY = clamped.y
        targetCamX = camX
        targetCamY = camY
    }

    fun zoomBy(factor: Float) {
        if (cameraFollow) {
            cameraFollow = false
            userDisabledFollow = true
            onCameraFollowChanged?.invoke(false)
        }
        val cx = targetCamX + targetCamW / 2f
        val cy = targetCamY + targetCamH / 2f
        val aspect = getCanvasAspect()
        val newW = (targetCamW * factor).coerceIn(190f, computeMaxCamW())
        val newH = newW / aspect
        val clamped = CanvasCameraMath.clampWorldCamera(
            camera = CanvasCameraMath.WorldCamera(
                x = cx - newW / 2f,
                y = cy - newH / 2f,
                w = newW,
                h = newH
            ),
            contentMinX = contentMinX,
            contentMaxX = contentMaxX,
            contentMinY = contentMinY,
            contentMaxY = contentMaxY,
            padWorldX = 96f,
            padWorldY = 96f
        )
        targetCamX = clamped.x
        targetCamY = clamped.y
        targetCamW = clamped.w
        targetCamH = clamped.h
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
        cancelPendingSingleTap()
        stopLoop()
    }

    /** Plays a brief golden ring ripple around the newly focused anchor medallion. */
    fun triggerSwitchRippleAtNode(personId: String) {
        val node = state?.nodesById?.get(personId) ?: return
        triggerSwitchRipple(node.x, node.y)
    }

    private fun triggerSwitchRipple(worldX: Float, worldY: Float) {
        switchRippleX = worldX
        switchRippleY = worldY
        switchRippleStartMs = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    private fun cancelPendingSingleTap() {
        pendingSingleTapRunnable?.let { removeCallbacks(it) }
        pendingSingleTapRunnable = null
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
        val minY = st.nodes.minOfOrNull { it.y } ?: 0f
        val maxY = (st.nodes.maxOfOrNull { it.y } ?: 320f) + 46f
        contentMinX = minX
        contentMaxX = maxX
        contentMinY = minY
        contentMaxY = maxY
        treeLeftPillX = minX - 68f
        worldSpanW = max(360f, (maxX - minX) + 220f)
        worldSpanH = max(320f, (maxY - minY) + 220f)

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

        fun buildPipePtsPath(pts: List<BloodlinePipeNetworkEngine.PipePoint>, cornerR: Float = 11f): Path =
            buildCleanOrthogonalPath(pts.map { it.x to it.y }, cornerR)

        // Build ONE single-source-of-truth pipe network (true parent-source grouping, automatic
        // multi-lane highway stacking, zero self-collision loops, and physics-synced junction waves!)
        val network = BloodlinePipeNetworkEngine.buildNetwork(
            st = st,
            medR = medR,
            captionClearY = captionClearY,
            topPillClearY = topPillClearY
        )

        // 1. Official NSGC Double Parallel Solid Red Unions (══) — supports sibling-grouped multi-child drops!
        val consangList = ArrayList<PreparedConsangUnion>(network.consangUnions.size)
        for (cu in network.consangUnions) {
            val dropsPath = if (cu.childDrops.size > 1) {
                val p = Path()
                if (cu.isHorizontalAdjacent) {
                    val midX = (cu.barMinX + cu.barMaxX) / 2f
                    val stepY = cu.jogY
                    val hMinX = min(midX, cu.childDrops.minOf { it.x })
                    val hMaxX = max(midX, cu.childDrops.maxOf { it.x })
                    p.moveTo(midX, cu.barY + BloodlinePipeNetworkEngine.RAIL_HALF_GAP_DP)
                    p.lineTo(midX, stepY)
                    p.moveTo(hMinX, stepY)
                    p.lineTo(hMaxX, stepY)
                    for (d in cu.childDrops) {
                        p.moveTo(d.x, stepY)
                        p.lineTo(d.x, d.topY)
                    }
                } else {
                    val startY = cu.barY + BloodlinePipeNetworkEngine.RAIL_HALF_GAP_DP
                    for (d in cu.childDrops) {
                        p.moveTo(d.x, startY)
                        p.lineTo(d.x, d.topY)
                    }
                }
                p
            } else {
                buildPipePtsPath(cu.descentPoints)
            }
            consangList.add(
                PreparedConsangUnion(
                    union = cu.union,
                    isHorizontalAdjacent = cu.isHorizontalAdjacent,
                    farDropPath = buildPipePtsPath(cu.farDropPoints),
                    closeDropPath = buildPipePtsPath(cu.closeDropPoints),
                    barMinX = cu.barMinX,
                    barMaxX = cu.barMaxX,
                    barY = cu.barY,
                    descentPath = dropsPath,
                    corridorX = cu.corridorX,
                    farOriginX = cu.farOriginX,
                    jogY = cu.jogY,
                    overpassCrossings = cu.overpassCrossings.map { it.x to it.y }
                )
            )
        }
        preparedConsangUnions = consangList

        // Keep G1..G4 pills strictly left of the outermost routed pipe & include outer corridors in Fit bounds!
        val minConsangX = network.consangUnions.minOfOrNull { min(it.corridorX, it.barMinX) } ?: minX
        val maxConsangX = network.consangUnions.maxOfOrNull { max(it.corridorX, it.barMaxX) } ?: maxX
        val minCrossX = network.crossGenPipes.flatMap { it.points }.minOfOrNull { it.x } ?: minX
        val maxCrossX = network.crossGenPipes.flatMap { it.points }.maxOfOrNull { it.x } ?: maxX
        val minRoutedX = min(minX, min(minConsangX, minCrossX))
        val maxRoutedX = max(maxX, max(maxConsangX, maxCrossX))
        contentMinX = minRoutedX
        contentMaxX = maxRoutedX
        treeLeftPillX = min(minX - 68f, minRoutedX - 38f)
        worldSpanW = max(360f, (maxRoutedX - minRoutedX) + 220f)

        // 2. Resting Base Pipes: each FamilyPipeGroup builds ONE connected non-overlapping pipe tree
        //    (1 trunk + 1 horizontal spine + N crisp child drops — zero duplicate overdraw!)
        fun buildFamilyGroupPath(srcX: Float, srcY: Float, busY: Float, childDrops: List<BloodlinePipeNetworkEngine.ChildDrop>): Path {
            val path = Path()
            if (childDrops.size == 1) {
                val d = childDrops.first()
                path.set(makeBusPath(srcX, srcY, d.x, d.topY, busY))
            } else if (childDrops.isNotEmpty()) {
                // Single vertical parent trunk (drawn ONCE!)
                path.moveTo(srcX, srcY)
                path.lineTo(srcX, busY)

                // Single horizontal spine with smooth rounded outer corners (drawn ONCE!)
                val leftMost = childDrops.first()
                val rightMost = childDrops.last()
                val spineStartX = min(srcX, leftMost.x)
                val spineEndX = max(srcX, rightMost.x)
                val rLeft = if (abs(leftMost.x - spineStartX) < 1f && spineEndX - spineStartX > 4f) {
                    min(10f, min((spineEndX - spineStartX) * 0.4f, abs(leftMost.topY - busY) * 0.4f))
                } else 0f
                val rRight = if (abs(rightMost.x - spineEndX) < 1f && spineEndX - spineStartX > 4f) {
                    min(10f, min((spineEndX - spineStartX) * 0.4f, abs(rightMost.topY - busY) * 0.4f))
                } else 0f

                if (rLeft > 1f) {
                    path.moveTo(leftMost.x, leftMost.topY)
                    path.lineTo(leftMost.x, busY + rLeft)
                    path.quadTo(leftMost.x, busY, leftMost.x + rLeft, busY)
                } else {
                    path.moveTo(spineStartX, busY)
                }
                if (rRight > 1f) {
                    path.lineTo(rightMost.x - rRight, busY)
                    path.quadTo(rightMost.x, busY, rightMost.x, busY + rRight)
                    path.lineTo(rightMost.x, rightMost.topY)
                } else {
                    path.lineTo(spineEndX, busY)
                }

                // Interior child drops (plus any outer drop whose corner wasn't rounded above)
                for (d in childDrops) {
                    val alreadyDrawnLeft = (d === leftMost && rLeft > 1f)
                    val alreadyDrawnRight = (d === rightMost && rRight > 1f)
                    if (!alreadyDrawnLeft && !alreadyDrawnRight) {
                        path.moveTo(d.x, busY)
                        path.lineTo(d.x, d.topY)
                    }
                }
            }
            return path
        }

        val baseList = ArrayList<PreparedBaseEdge>(network.familyGroups.size + network.crossGenPipes.size)
        for (grp in network.familyGroups) {
            baseList.add(
                PreparedBaseEdge(
                    path = buildFamilyGroupPath(grp.srcX, grp.srcY, grp.busY, grp.childDrops),
                    isActive = grp.isActive,
                    isConsanguineous = grp.isConsanguineous,
                    overpassCrossings = grp.overpassCrossings.map { it.x to it.y }
                )
            )
        }
        for (xp in network.crossGenPipes) {
            baseList.add(
                PreparedBaseEdge(
                    path = buildPipePtsPath(xp.points),
                    isActive = xp.isActive,
                    isConsanguineous = xp.isConsanguineous,
                    overpassCrossings = xp.overpassCrossings.map { it.x to it.y }
                )
            )
        }
        preparedBaseEdges = baseList

        // 3. Physics-Synced Downward Junction Wave Groups + Exact Upward / Cross-Gen / NSGC Polyline Waves
        preparedDownwardWaves = network.downwardWaveGroups
        preparedDownwardFullPaths = network.downwardWaveGroups.map { dw ->
            buildFamilyGroupPath(dw.srcX, dw.srcY, dw.busY, dw.childDrops)
        }
        val animList = ArrayList<PreparedAnimEdge>(network.polylineWaveEdges.size)
        for (pe in network.polylineWaveEdges) {
            val path = buildPipePtsPath(pe.points)
            val pm = PathMeasure(path, false)
            animList.add(PreparedAnimEdge(pe.edge, path, pm, max(1f, pm.length)))
        }
        preparedAnimEdges = animList
        val activeBridges = ArrayList<BloodlinePipeNetworkEngine.OverpassBridge>()
        for (grp in network.familyGroups) {
            if (grp.isActive) activeBridges.addAll(grp.overpassCrossings)
        }
        for (xp in network.crossGenPipes) {
            if (xp.isActive) activeBridges.addAll(xp.overpassCrossings)
        }
        for (cu in network.consangUnions) {
            if (cu.union.isActive) activeBridges.addAll(cu.overpassCrossings)
        }
        activeOverpassBridges = activeBridges
        totalStages = network.totalStages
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

        // 1. Physics-synced downward junction wave groups (strictly 1 orb on trunk -> clean Left/Right split!)
        for (gi in 0 until preparedDownwardWaves.size) {
            val grp = preparedDownwardWaves[gi]
            val localT = when {
                grp.stepIndex < currStage -> 1f
                grp.stepIndex == currStage -> if (prog >= 1f) 1f else (scaled - currStage).coerceIn(0f, 1f)
                else -> 0f
            }
            if (localT <= 0.002f) continue
            val waveDist = localT * grp.maxTotalDistance
            val afterTrunk = waveDist - grp.trunkLen

            for (di in 0 until grp.childDrops.size) {
                val d = grp.childDrops[di]
                val dropLen = max(1f, abs(d.topY - grp.busY))
                val dropReach = afterTrunk - abs(d.x - grp.srcX)
                if (dropReach >= dropLen * 0.92f || localT >= 0.99f) {
                    haloAlphaById[d.childId] = 0.88f
                }
            }

            if (grp.stepIndex == currStage && prog < 0.99f) {
                addStageNode(grp.sourceParentId)
                for (di in 0 until grp.childDrops.size) {
                    addStageNode(grp.childDrops[di].childId)
                }
                if (waveDist < grp.trunkLen) {
                    if (orbCount < activeStageOrbXs.size) {
                        val dir = if (grp.busY >= grp.srcY) 1f else -1f
                        activeStageOrbXs[orbCount] = grp.srcX
                        activeStageOrbYs[orbCount] = grp.srcY + dir * waveDist
                        activeStageOrbDestIds[orbCount] = grp.childDrops.firstOrNull()?.childId
                        orbCount++
                    }
                } else {
                    if (grp.leftSpan > 1f && afterTrunk < grp.leftSpan && orbCount < activeStageOrbXs.size) {
                        activeStageOrbXs[orbCount] = grp.srcX - afterTrunk
                        activeStageOrbYs[orbCount] = grp.busY
                        activeStageOrbDestIds[orbCount] = grp.childDrops.firstOrNull { it.x < grp.srcX }?.childId
                        orbCount++
                    }
                    if (grp.rightSpan > 1f && afterTrunk < grp.rightSpan && orbCount < activeStageOrbXs.size) {
                        activeStageOrbXs[orbCount] = grp.srcX + afterTrunk
                        activeStageOrbYs[orbCount] = grp.busY
                        activeStageOrbDestIds[orbCount] = grp.childDrops.lastOrNull { it.x > grp.srcX }?.childId
                        orbCount++
                    }
                    for (di in 0 until grp.childDrops.size) {
                        val d = grp.childDrops[di]
                        val dropLen = max(1f, abs(d.topY - grp.busY))
                        val dropReach = afterTrunk - abs(d.x - grp.srcX)
                        if (dropReach > 0.5f && dropReach < dropLen && orbCount < activeStageOrbXs.size) {
                            val dir = if (d.topY >= grp.busY) 1f else -1f
                            activeStageOrbXs[orbCount] = d.x
                            activeStageOrbYs[orbCount] = grp.busY + dir * dropReach
                            activeStageOrbDestIds[orbCount] = d.childId
                            orbCount++
                        }
                    }
                }
            }
        }

        // 2. Single-strand upward / cross-gen / consanguineous animated polylines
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
        if (!useActiveOnly) {
            // Frame left G1..Gn badges + BOTH left/right outer routed corridors + widest node pills cleanly!
            minX = min(minX - 52f, min(contentMinX - 16f, treeLeftPillX - 24f))
            maxX = max(maxX + 52f, contentMaxX + 16f)
        }
        val padX = when {
            !useActiveOnly -> 20f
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
        if (isScaling || (isDragging && didMoveBeyondSlop)) return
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
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        scaleDetector.onTouchEvent(event)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                isDragging = true
                didMoveBeyondSlop = false
                hadMultiTouchInGesture = false
                tapStartX = event.x
                tapStartY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Second finger touched down: immediately lock out single-finger pan and tap
                cancelPendingSingleTap()
                lastTappedNodeId = null
                hadMultiTouchInGesture = true
                isDragging = false
                didMoveBeyondSlop = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1 || isScaling || scaleDetector.isInProgress) {
                    hadMultiTouchInGesture = true
                    isDragging = false
                    return true
                }
                val ptrIdx = event.findPointerIndex(activePointerId).takeIf { it >= 0 } ?: 0
                activePointerId = event.getPointerId(ptrIdx)
                val currX = event.getX(ptrIdx)
                val currY = event.getY(ptrIdx)

                // During the brief cooldown right after a two-finger pinch ends, absorb pointer drift
                // by advancing the anchor without panning so the camera never jumps on finger lift.
                if (SystemClock.uptimeMillis() - lastScaleEndMs < CanvasCameraMath.POST_SCALE_PAN_COOLDOWN_MS) {
                    lastTouchX = currX
                    lastTouchY = currY
                    return true
                }

                if (!isDragging) {
                    isDragging = true
                    lastTouchX = currX
                    lastTouchY = currY
                    return true
                }

                val totalDx = currX - tapStartX
                val totalDy = currY - tapStartY
                if (!didMoveBeyondSlop && hypot(totalDx.toDouble(), totalDy.toDouble()) > touchSlopPx) {
                    didMoveBeyondSlop = true
                    cancelPendingSingleTap()
                    lastTappedNodeId = null
                    if (cameraFollow) {
                        cameraFollow = false
                        userDisabledFollow = true
                        onCameraFollowChanged?.invoke(false)
                    }
                    // Freeze any in-flight glide cleanly when manual drag starts
                    targetCamX = camX
                    targetCamY = camY
                    targetCamW = camW
                    targetCamH = camH
                    lastTouchX = currX
                    lastTouchY = currY
                    return true
                }

                if (didMoveBeyondSlop) {
                    val stepDx = currX - lastTouchX
                    val stepDy = currY - lastTouchY
                    val wxPerPx = camW / max(1f, width.toFloat())
                    val wyPerPx = camH / max(1f, height.toFloat())
                    camX -= stepDx * wxPerPx
                    camY -= stepDy * wyPerPx
                    clampCurrentCamera()
                    invalidate()
                }
                lastTouchX = currX
                lastTouchY = currY
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Re-anchor smoothly to the remaining finger so lifting one finger after a pinch never teleports
                val liftedIndex = event.actionIndex
                val liftedId = event.getPointerId(liftedIndex)
                val remainingIndex = if (liftedIndex == 0) 1 else 0
                if (remainingIndex < event.pointerCount) {
                    activePointerId = event.getPointerId(remainingIndex)
                    lastTouchX = event.getX(remainingIndex)
                    lastTouchY = event.getY(remainingIndex)
                } else if (liftedId == activePointerId) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                }
                isDragging = false
                lastScaleEndMs = SystemClock.uptimeMillis()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasTap = !hadMultiTouchInGesture &&
                    !didMoveBeyondSlop &&
                    !isScaling &&
                    !scaleDetector.isInProgress
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isDragging = false
                isScaling = false
                hadMultiTouchInGesture = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasTap) {
                    handleTapAt(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelPendingSingleTap()
                lastTappedNodeId = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isDragging = false
                isScaling = false
                hadMultiTouchInGesture = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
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
            val tapped = bestNode
            val nowMs = SystemClock.uptimeMillis()
            val canDoubleTap = onNodeDoubleTapped != null && !tapped.isAnchor
            if (canDoubleTap &&
                lastTappedNodeId == tapped.person.id &&
                (nowMs - lastTapUptimeMs) <= doubleTapWindowMs
            ) {
                // Confirmed double-tap on the same non-anchor relative -> instant bloodline switch!
                cancelPendingSingleTap()
                lastTappedNodeId = null
                lastTapUptimeMs = 0L
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                triggerSwitchRipple(tapped.x, tapped.y)
                onNodeDoubleTapped?.invoke(tapped)
                return
            }

            if (canDoubleTap) {
                cancelPendingSingleTap()
                lastTappedNodeId = tapped.person.id
                lastTapUptimeMs = nowMs
                val runnable = Runnable {
                    pendingSingleTapRunnable = null
                    lastTappedNodeId = null
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onNodeTapped?.invoke(tapped)
                }
                pendingSingleTapRunnable = runnable
                postDelayed(runnable, doubleTapWindowMs)
            } else {
                cancelPendingSingleTap()
                lastTappedNodeId = null
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onNodeTapped?.invoke(tapped)
            }
        } else {
            cancelPendingSingleTap()
            lastTappedNodeId = null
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
                if (pcu.union.isPedigreeCollapse) {
                    pStroke.color = colCanvasBg
                    pStroke.alpha = 255
                    pStroke.strokeWidth = 3.2f
                    canvas.drawLine(pcu.barMinX, pcu.barY, pcu.barMaxX, pcu.barY, pStroke)

                    pStroke.color = colRedLine
                    pStroke.alpha = lineAlpha
                    pStroke.strokeWidth = 2.1f
                    canvas.drawLine(pcu.barMinX, pcu.barY - railHalfGapDraw, pcu.barMaxX, pcu.barY - railHalfGapDraw, pStroke)
                    canvas.drawLine(pcu.barMinX, pcu.barY + railHalfGapDraw, pcu.barMaxX, pcu.barY + railHalfGapDraw, pStroke)
                } else {
                    pStroke.color = colRedLine
                    pStroke.alpha = lineAlpha
                    pStroke.strokeWidth = 2.8f
                    canvas.drawLine(pcu.barMinX, pcu.barY, pcu.barMaxX, pcu.barY, pStroke)
                }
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

        // 6. Animated 3-Layer Bloodline Flows (Physics-Synced Junction-Split Waves + Polyline Waves)
        //    Every shared trunk & spine draws ONCE (zero muddy over-glow!) and emits ZERO colliding orbs.
        val scaled = animProgress * totalStages
        val currStage = min(totalStages - 1, scaled.toInt())
        var frameOrbCount = 0

        fun addFrameOrb(x: Float, y: Float, isRed: Boolean) {
            if (frameOrbCount < frameOrbXs.size) {
                frameOrbXs[frameOrbCount] = x
                frameOrbYs[frameOrbCount] = y
                frameOrbIsRed[frameOrbCount] = isRed
                frameOrbCount++
            }
        }

        fun strokeAnimatedBeam(path: Path, useRed: Boolean) {
            val glowCol = if (useRed) colRedGlow else colAccentGlow
            val coreCol = if (useRed) colRedLine else colAccent
            val shineCol = if (useRed) colRedBright else colAccentBright

            // Outer soft glow aura
            pStroke.color = glowCol
            pStroke.strokeWidth = 9.5f
            canvas.drawPath(path, pStroke)

            // Core solid bloodline pipe
            pStroke.color = coreCol
            pStroke.alpha = 255
            pStroke.strokeWidth = if (useRed) 3.4f else 4.2f
            canvas.drawPath(path, pStroke)

            // Inner specular highlight shine
            pStroke.color = shineCol
            pStroke.alpha = 205
            pStroke.strokeWidth = 1.4f
            canvas.drawPath(path, pStroke)
        }

        // 6a. Downward Physics-Synced Junction-Split Wave Groups
        for (gi in 0 until preparedDownwardWaves.size) {
            val grp = preparedDownwardWaves[gi]
            val localT = when {
                grp.stepIndex < currStage -> 1f
                grp.stepIndex == currStage -> if (animProgress >= 1f) 1f else (scaled - currStage).coerceIn(0f, 1f)
                else -> 0f
            }
            if (localT <= 0.002f) continue

            val showTip = localT > 0.01f && localT < 0.99f && animProgress < 0.99f
            val waveDist = localT * grp.maxTotalDistance
            val trunkDir = if (grp.busY >= grp.srcY) 1f else -1f
            segPath.reset()

            if (waveDist >= grp.maxTotalDistance * 0.995f && gi < preparedDownwardFullPaths.size) {
                // Completed wave: 1-to-1 pixel parity with the silky rounded resting family pipe!
                segPath.set(preparedDownwardFullPaths[gi])
            } else {
                // 1. Vertical trunk (drawn ONCE!)
                val trunkReach = min(grp.trunkLen, waveDist)
                val singleChildOffsetX = if (grp.childDrops.size == 1) grp.childDrops[0].x - grp.srcX else 0f
                val rTrunk = if (grp.childDrops.size == 1 && abs(singleChildOffsetX) > 4f) {
                    min(10f, min(abs(singleChildOffsetX) * 0.4f, grp.trunkLen * 0.4f))
                } else 0f
                if (trunkReach > 0.4f) {
                    if (waveDist < grp.trunkLen) {
                        val ty = grp.srcY + trunkDir * trunkReach
                        segPath.moveTo(grp.srcX, grp.srcY)
                        segPath.lineTo(grp.srcX, ty)
                        if (showTip) addFrameOrb(grp.srcX, ty, grp.isConsanguineous)
                        strokeAnimatedBeam(segPath, grp.isConsanguineous)
                        continue
                    } else if (rTrunk > 1f) {
                        val dirX = if (singleChildOffsetX > 0f) 1f else -1f
                        segPath.moveTo(grp.srcX, grp.srcY)
                        segPath.lineTo(grp.srcX, grp.busY - trunkDir * rTrunk)
                        segPath.quadTo(grp.srcX, grp.busY, grp.srcX + dirX * rTrunk, grp.busY)
                    } else {
                        segPath.moveTo(grp.srcX, grp.srcY)
                        segPath.lineTo(grp.srcX, grp.busY)
                    }
                }

                // 2. Synchronized Left & Right horizontal spine split (drawn ONCE, with silky rounded outer corners!)
                val afterTrunk = waveDist - grp.trunkLen
                val leftMost = grp.childDrops.firstOrNull()
                val rightMost = grp.childDrops.lastOrNull()
                val spineSpan = grp.rightMostX - grp.leftMostX
                val rLeft = if (leftMost != null && leftMost.x < grp.srcX - 2f && spineSpan > 4f) {
                    min(10f, min(grp.leftSpan * 0.4f, abs(leftMost.topY - grp.busY) * 0.4f))
                } else 0f
                val rRight = if (rightMost != null && rightMost.x > grp.srcX + 2f && spineSpan > 4f) {
                    min(10f, min(grp.rightSpan * 0.4f, abs(rightMost.topY - grp.busY) * 0.4f))
                } else 0f

                if (afterTrunk > 0.4f) {
                    if (grp.leftSpan > 1f) {
                        val startSpineX = if (rTrunk > 1f && singleChildOffsetX < 0f) grp.srcX - rTrunk else grp.srcX
                        val reachL = min(grp.leftSpan, afterTrunk)
                        val endSpineX = if (rLeft > 1f && afterTrunk >= grp.leftSpan) grp.leftMostX + rLeft else grp.srcX - reachL
                        if (startSpineX > endSpineX + 0.3f) {
                            segPath.moveTo(startSpineX, grp.busY)
                            segPath.lineTo(endSpineX, grp.busY)
                        }
                        if (showTip && afterTrunk < grp.leftSpan) {
                            addFrameOrb(grp.srcX - reachL, grp.busY, grp.isConsanguineous)
                        }
                    }
                    if (grp.rightSpan > 1f) {
                        val startSpineX = if (rTrunk > 1f && singleChildOffsetX > 0f) grp.srcX + rTrunk else grp.srcX
                        val reachR = min(grp.rightSpan, afterTrunk)
                        val endSpineX = if (rRight > 1f && afterTrunk >= grp.rightSpan) grp.rightMostX - rRight else grp.srcX + reachR
                        if (endSpineX > startSpineX + 0.3f) {
                            segPath.moveTo(startSpineX, grp.busY)
                            segPath.lineTo(endSpineX, grp.busY)
                        }
                        if (showTip && afterTrunk < grp.rightSpan) {
                            addFrameOrb(grp.srcX + reachR, grp.busY, grp.isConsanguineous)
                        }
                    }
                }

                // 3. Synchronized downward child drops (each peels off cleanly at arrival!)
                for (di in 0 until grp.childDrops.size) {
                    val d = grp.childDrops[di]
                    val horizDist = abs(d.x - grp.srcX)
                    val dropReach = afterTrunk - horizDist
                    val dropLen = max(1f, abs(d.topY - grp.busY))
                    if (dropReach > 0.4f) {
                        val clamped = min(dropLen, dropReach)
                        val dropDir = if (d.topY >= grp.busY) 1f else -1f
                        val tipY = grp.busY + dropDir * clamped
                        val isOuterLeft = (d === leftMost && rLeft > 1f)
                        val isOuterRight = (d === rightMost && rRight > 1f)
                        if (isOuterLeft && clamped >= rLeft) {
                            segPath.moveTo(d.x + rLeft, grp.busY)
                            segPath.quadTo(d.x, grp.busY, d.x, grp.busY + dropDir * rLeft)
                            segPath.lineTo(d.x, tipY)
                        } else if (isOuterRight && clamped >= rRight) {
                            segPath.moveTo(d.x - rRight, grp.busY)
                            segPath.quadTo(d.x, grp.busY, d.x, grp.busY + dropDir * rRight)
                            segPath.lineTo(d.x, tipY)
                        } else {
                            segPath.moveTo(d.x, grp.busY)
                            segPath.lineTo(d.x, tipY)
                        }
                        val isInteriorTJunction = (d.x < grp.srcX && horizDist < grp.leftSpan - 1f) ||
                            (d.x > grp.srcX && horizDist < grp.rightSpan - 1f) ||
                            (abs(d.x - grp.srcX) <= 1f && (grp.leftSpan > 1f || grp.rightSpan > 1f))
                        val minDropForOrb = if (isInteriorTJunction) 9f else 0.4f
                        if (showTip && clamped < dropLen && clamped >= minDropForOrb) {
                            addFrameOrb(d.x, tipY, grp.isConsanguineous)
                        }
                    }
                }
            }
            strokeAnimatedBeam(segPath, grp.isConsanguineous)
        }

        // 6b-pre. Upward, Cross-Gen & Consanguineous Polyline Waves
        for (pa in preparedAnimEdges) {
            val e = pa.edge
            val localT = when {
                e.stepIndex < currStage -> 1f
                e.stepIndex == currStage -> if (animProgress >= 1f) 1f else (scaled - currStage).coerceIn(0f, 1f)
                else -> 0f
            }
            if (localT <= 0.002f) continue

            segPath.reset()
            pa.measure.getSegment(0f, pa.length * localT, segPath, true)
            strokeAnimatedBeam(segPath, e.isConsanguineousEdge)

            if (localT > 0.01f && localT < 0.99f && animProgress < 0.99f) {
                if (pa.measure.getPosTan(pa.length * localT, orbPos, null)) {
                    addFrameOrb(orbPos[0], orbPos[1], e.isConsanguineousEdge)
                }
            }
        }

        // 6c. Preserve razor-sharp NSGC Double Parallel Solid Red Rails (══) ONLY for true blood Pedigree Collapse!
        // 0%-blood Art. 38 statutory bars stay a crisp single solid red line (─).
        for (pcu in preparedConsangUnions) {
            if (!pcu.union.isActive || !pcu.union.isPedigreeCollapse || pcu.barMaxX <= pcu.barMinX + 1f) continue
            val rowIdxAtBar = ((pcu.barY - (TOP_Y_DP - ROW_PITCH_Y_DP / 2f)) / ROW_PITCH_Y_DP).toInt()
            val gapFill = if (rowIdxAtBar >= 0 && (rowIdxAtBar and 1) == 1) colBandEven else colCanvasBg

            pStroke.color = gapFill
            pStroke.alpha = 255
            pStroke.strokeWidth = 3.4f
            canvas.drawLine(pcu.barMinX, pcu.barY, pcu.barMaxX, pcu.barY, pStroke)

            pStroke.color = colRedLine
            pStroke.alpha = 255
            pStroke.strokeWidth = 2.2f
            canvas.drawLine(pcu.barMinX, pcu.barY - railHalfGapDraw, pcu.barMaxX, pcu.barY - railHalfGapDraw, pStroke)
            canvas.drawLine(pcu.barMinX, pcu.barY + railHalfGapDraw, pcu.barMaxX, pcu.barY + railHalfGapDraw, pStroke)

            pStroke.color = colRedBright
            pStroke.alpha = 185
            pStroke.strokeWidth = 0.9f
            canvas.drawLine(pcu.barMinX, pcu.barY - railHalfGapDraw, pcu.barMaxX, pcu.barY - railHalfGapDraw, pStroke)
            canvas.drawLine(pcu.barMinX, pcu.barY + railHalfGapDraw, pcu.barMaxX, pcu.barY + railHalfGapDraw, pStroke)
        }

        // 6d. Crisp Active Overpass Bridges so animated copper/red beams never muddy horizontal crossings
        if (animProgress >= 0.92f && activeOverpassBridges.isNotEmpty()) {
            for (bi in 0 until activeOverpassBridges.size) {
                val br = activeOverpassBridges[bi]
                val rowIdxAtCross = ((br.y - (TOP_Y_DP - ROW_PITCH_Y_DP / 2f)) / ROW_PITCH_Y_DP).toInt()
                val maskCol = if (rowIdxAtCross >= 0 && (rowIdxAtCross and 1) == 1) colBandEven else colCanvasBg
                pStroke.color = maskCol
                pStroke.alpha = 255
                pStroke.strokeWidth = 9.5f
                canvas.drawLine(br.x - 5.5f, br.y, br.x + 5.5f, br.y, pStroke)

                pStroke.color = if (br.isRed) colRedLine else colAccent
                pStroke.alpha = 255
                pStroke.strokeWidth = if (br.isRed) 3.4f else 4.2f
                canvas.drawLine(br.x, br.y - 7.5f, br.x, br.y + 7.5f, pStroke)

                pStroke.color = if (br.isRed) colRedBright else colAccentBright
                pStroke.alpha = 205
                pStroke.strokeWidth = 1.4f
                canvas.drawLine(br.x, br.y - 7.5f, br.x, br.y + 7.5f, pStroke)
            }
        }

        // 6a-orbs. Render all live wave-tip orbs cleanly ON TOP of every glowing pipe!
        for (oi in 0 until frameOrbCount) {
            val ox = frameOrbXs[oi]
            val oy = frameOrbYs[oi]
            val useRed = frameOrbIsRed[oi]
            val glowCol = if (useRed) colRedGlow else colAccentGlow
            val coreCol = if (useRed) colRedLine else colAccent
            val shineCol = if (useRed) colRedBright else colAccentBright

            pFill.color = glowCol
            canvas.drawCircle(ox, oy, 9.5f, pFill)
            pFill.color = shineCol
            pFill.alpha = 255
            canvas.drawCircle(ox, oy, 5.2f, pFill)
            pStroke.color = coreCol
            pStroke.alpha = 255
            pStroke.strokeWidth = 1.8f
            canvas.drawCircle(ox, oy, 5.2f, pStroke)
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

        // 8. Expanding golden switch ripple (zero-alloc) when double-tapping a relative to switch trace
        if (switchRippleStartMs > 0L) {
            val elapsed = SystemClock.uptimeMillis() - switchRippleStartMs
            if (elapsed in 0L until switchRippleDurationMs) {
                val t = elapsed.toFloat() / switchRippleDurationMs.toFloat()
                val eased = 1f - (1f - t) * (1f - t)
                val radius = medR + eased * 28f
                pStroke.color = colAccent
                pStroke.strokeWidth = 3.2f - 2.2f * eased
                pStroke.alpha = ((1f - eased) * 235f).toInt().coerceIn(0, 255)
                canvas.drawCircle(switchRippleX, switchRippleY, radius, pStroke)
                postInvalidateOnAnimation()
            } else {
                switchRippleStartMs = 0L
            }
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

        // Floating top relationship pill (auto-scales slightly for dual Pedigree Collapse pills so adjacent G4 pills never touch!)
        if (n.rolePillText.isNotEmpty()) {
            pText.typeface = Typeface.DEFAULT_BOLD
            var pillFont = 7.6f
            pText.textSize = pillFont
            var txtW = pText.measureText(n.rolePillText)
            val maxSafePillW = 124f
            while (txtW + 12f > maxSafePillW && pillFont > 5.4f) {
                pillFont -= 0.4f
                pText.textSize = pillFont
                txtW = pText.measureText(n.rolePillText)
            }
            val pw = max(48f, txtW + 13f)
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
