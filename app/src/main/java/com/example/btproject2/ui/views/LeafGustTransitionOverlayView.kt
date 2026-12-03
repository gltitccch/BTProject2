package com.example.btproject2.ui.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Native 60fps Canvas overlay for KinTrace's signature "Gust of Heritage Leaves" Light <-> Dark transition.
 *
 * Holds a 1-frame snapshot of the outgoing screen on top while the newly themed Activity renders live
 * underneath, then physically wipes the snapshot away diagonally from top-right to bottom-left behind
 * a lush swirling breeze of 52 sculpted, veined heritage leaves, two curved wind ribbons, and 20
 * softly glowing pollen / firefly motes.
 *
 * Uses wall-clock Choreographer frames so the animation stays smooth even if Battery Saver or
 * developer animator_duration_scale settings are active.
 */
class LeafGustTransitionOverlayView(
    context: Context,
    private var oldSnapshot: Bitmap?,
    private val toLight: Boolean,
    private val onFinished: () -> Unit
) : View(context) {

    private data class LeafParticle(
        val isHero: Boolean,
        val perpPosDp: Float,
        val bandOffsetDp: Float,
        val sizeDp: Float,
        val spinSpeed: Float,
        val flipSpeed: Float,
        val phase: Float,
        val swirlAmpDp: Float,
        val color: Int
    )

    private data class MoteParticle(
        val perpPosDp: Float,
        val bandOffsetDp: Float,
        val radiusDp: Float,
        val phase: Float
    )

    private val density = resources.displayMetrics.density
    private val durationMs = 940L

    private val leaves: List<LeafParticle>
    private val motes: List<MoteParticle>

    // Pre-allocated drawing primitives (zero allocation in onDraw)
    private val clipPath = Path()
    private val windPath = Path()
    private val leafBodyPath = Path()
    private val leafShadowPath = Path()
    private val leafVeinPath = Path()
    private val snapshotSrcRect = Rect()
    private val snapshotDstRect = RectF()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val leafFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val leafShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(38, 0, 0, 0)
    }
    private val leafVeinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = if (toLight) Color.argb(170, 255, 244, 220) else Color.argb(150, 245, 224, 175)
    }
    private val windPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var startTimeMs = 0L
    private var hasStartedClock = false
    private var rawProgress = 0f
    private var isRunning = false
    private var isCleanedUp = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning || isCleanedUp) return
            if (width > 0 && height > 0 && isShown) {
                if (!hasStartedClock) {
                    hasStartedClock = true
                    startTimeMs = SystemClock.uptimeMillis()
                    rawProgress = 0f
                } else {
                    val elapsed = SystemClock.uptimeMillis() - startTimeMs
                    rawProgress = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                }
            }
            invalidate()
            if (!hasStartedClock || rawProgress < 1f) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                finishAndCleanup()
            }
        }
    }

    init {
        isClickable = false
        isFocusable = false
        elevation = 1000f * density
        translationZ = 1000f * density
        setBackgroundColor(Color.TRANSPARENT)

        // Palette tuned to POP both on Light Linen (autumn copper & sun-gold) and on Warm Obsidian (archival sage & burnished copper)
        val palette = if (toLight) {
            intArrayOf(
                Color.parseColor("#D98A4E"),
                Color.parseColor("#E8B059"),
                Color.parseColor("#B85B1A"),
                Color.parseColor("#5E9C76"),
                Color.parseColor("#F2C97D"),
                Color.parseColor("#C96D2E")
            )
        } else {
            intArrayOf(
                Color.parseColor("#5FA882"),
                Color.parseColor("#3D8060"),
                Color.parseColor("#D98A4E"),
                Color.parseColor("#E9AE7D"),
                Color.parseColor("#78C29B"),
                Color.parseColor("#B56A33")
            )
        }

        val rng = Random(SystemClock.uptimeMillis())
        leaves = List(52) { i ->
            val isHero = i >= 44
            LeafParticle(
                isHero = isHero,
                perpPosDp = (rng.nextFloat() - 0.5f) * 660f,
                bandOffsetDp = if (isHero) -(46f + rng.nextFloat() * 120f) else (rng.nextFloat() - 0.5f) * 96f,
                sizeDp = if (isHero) (15f + rng.nextFloat() * 8.5f) else (13f + rng.nextFloat() * 16f),
                spinSpeed = (if (rng.nextBoolean()) 1f else -1f) * (4f + rng.nextFloat() * 7f),
                flipSpeed = 5f + rng.nextFloat() * 8f,
                phase = rng.nextFloat() * (PI.toFloat() * 2f),
                swirlAmpDp = if (isHero) (26f + rng.nextFloat() * 24f) else (10f + rng.nextFloat() * 22f),
                color = palette[i % palette.size]
            )
        }

        motes = List(20) {
            MoteParticle(
                perpPosDp = (rng.nextFloat() - 0.5f) * 580f,
                bandOffsetDp = (rng.nextFloat() - 0.5f) * 125f,
                radiusDp = 1.6f + rng.nextFloat() * 2.5f,
                phase = rng.nextFloat() * (PI.toFloat() * 2f)
            )
        }

        buildUnitLeafPaths()
    }

    private fun buildUnitLeafPaths() {
        // Sculpted pointed almond/acacia leaf built at 40f reference radius so HWUI Skia tessellates razor-sharp curves
        val u = 40f
        leafBodyPath.reset()
        leafBodyPath.moveTo(-0.90f * u, 0f)
        leafBodyPath.cubicTo(-0.35f * u, -0.62f * u, 0.42f * u, -0.52f * u, 1.05f * u, 0f)
        leafBodyPath.cubicTo(0.42f * u, 0.52f * u, -0.35f * u, 0.62f * u, -0.90f * u, 0f)
        leafBodyPath.close()

        leafShadowPath.reset()
        leafShadowPath.moveTo(-0.90f * u, 0f)
        leafShadowPath.cubicTo(-0.35f * u, 0.62f * u, 0.42f * u, 0.52f * u, 1.05f * u, 0f)
        leafShadowPath.close()

        leafVeinPath.reset()
        leafVeinPath.moveTo(-1.18f * u, 0f)
        leafVeinPath.lineTo(0.82f * u, 0f)
        leafVeinPath.moveTo(-0.15f * u, 0f)
        leafVeinPath.lineTo(0.25f * u, -0.24f * u)
        leafVeinPath.moveTo(-0.15f * u, 0f)
        leafVeinPath.lineTo(0.25f * u, 0.24f * u)
    }

    fun startGust() {
        if (isRunning || isCleanedUp) return
        isRunning = true
        hasStartedClock = false
        startTimeMs = 0L
        rawProgress = 0f
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onDetachedFromWindow() {
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        recycleSnapshotSafely()
        super.onDetachedFromWindow()
    }

    private fun finishAndCleanup() {
        if (isCleanedUp) return
        isCleanedUp = true
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        recycleSnapshotSafely()
        onFinished()
    }

    private fun recycleSnapshotSafely() {
        val bmp = oldSnapshot
        oldSnapshot = null
        if (bmp != null && !bmp.isRecycled) {
            try {
                bmp.recycle()
            } catch (_: Throwable) {
            }
        }
    }

    private fun easeInOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return if (c < 0.5f) {
            4f * c * c * c
        } else {
            val k = -2f * c + 2f
            1f - (k * k * k) / 2f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val raw = rawProgress
        // Diagonal wipe finishes cleanly by 84%, leaving 16% for the 8 stray hero leaves to drift and dissolve!
        val wipeP = easeInOutCubic((raw / 0.84f).coerceIn(0f, 1f))
        val leadMargin = 42f * density
        val trailMargin = 135f * density
        val d = -leadMargin + wipeP * (w + h + leadMargin + trailMargin)

        // 1. Draw the outgoing screen snapshot ONLY in the bottom-left un-wiped region ((w - x) + y >= d),
        //    so the live brand-new themed Activity underneath is cleanly revealed from Top-Right -> Bottom-Left!
        val bmp = oldSnapshot
        if (bmp != null && !bmp.isRecycled && wipeP < 0.995f) {
            snapshotSrcRect.set(0, 0, bmp.width, bmp.height)
            snapshotDstRect.set(0f, 0f, w, h)

            canvas.save()
            if (d > 0f) {
                val xTop = w - d
                val yRight = d
                clipPath.reset()
                if (xTop > 0f) {
                    clipPath.moveTo(0f, 0f)
                    clipPath.lineTo(xTop, 0f)
                } else {
                    val yLeft = (d - w).coerceIn(0f, h)
                    clipPath.moveTo(0f, yLeft)
                }
                if (yRight < h) {
                    clipPath.lineTo(w, yRight)
                    clipPath.lineTo(w, h)
                } else {
                    val xBot = (w - (d - h)).coerceIn(0f, w)
                    clipPath.lineTo(xBot, h)
                }
                clipPath.lineTo(0f, h)
                clipPath.close()
                canvas.clipPath(clipPath)
            }
            canvas.drawBitmap(bmp, snapshotSrcRect, snapshotDstRect, bitmapPaint)
            canvas.restore()
        }

        // Diagonal axis center sweeping from top-right (w, 0) -> bottom-left (0, h)
        val cx = w - d * 0.5f
        val cy = d * 0.5f
        val invSqrt2 = 0.70710677f
        val sdx = -invSqrt2
        val sdy = invSqrt2
        val pdx = invSqrt2
        val pdy = invSqrt2

        val windFade = sin((raw / 0.88f).coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)

        // 2. Two silky curved wind ribbons swirling along the gust frontier
        if (windFade > 0.02f) {
            val spanPx = 280f * density
            val stepPx = 24f * density
            for (r in 0..1) {
                windPath.reset()
                val offPx = (if (r == 0) -18f else 22f) * density
                var first = true
                var k = -spanPx
                while (k <= spanPx) {
                    val wavePx = sin((k / density) * 0.022f + raw * 10f + r * 2f) * 18f * density
                    val rx = cx + pdx * k + sdx * (offPx + wavePx)
                    val ry = cy + pdy * k + sdy * (offPx + wavePx)
                    if (first) {
                        windPath.moveTo(rx, ry)
                        first = false
                    } else {
                        windPath.lineTo(rx, ry)
                    }
                    k += stepPx
                }
                val alphaInt = ((if (toLight) 0.44f else 0.40f) * windFade * 255f).toInt().coerceIn(0, 255)
                windPaint.color = if (toLight) {
                    Color.argb(alphaInt, 244, 194, 108)
                } else {
                    if (r == 0) Color.argb(alphaInt, 95, 168, 130) else Color.argb(alphaInt, 233, 174, 125)
                }
                windPaint.strokeWidth = (if (r == 0) 3.0f else 1.8f) * density
                canvas.drawPath(windPath, windPaint)
            }
        }

        // 3. Twenty glowing pollen / firefly motes drifting along the breeze
        if (windFade > 0.02f) {
            for (m in motes) {
                val perpPx = m.perpPosDp * density
                val bandPx = m.bandOffsetDp * density
                val mx = cx + pdx * perpPx + sdx * (bandPx + sin(raw * 8f + m.phase) * 14f * density)
                val my = cy + pdy * perpPx + sdy * (bandPx + cos(raw * 7f + m.phase) * 14f * density)
                if (mx < -20f || mx > w + 20f || my < -20f || my > h + 20f) continue
                val pulse = 0.55f + 0.45f * sin(raw * 14f + m.phase)
                val ma = (windFade * pulse * 235f).toInt().coerceIn(0, 255)
                motePaint.color = if (toLight) {
                    Color.argb(ma, 255, 226, 138)
                } else {
                    Color.argb(ma, 233, 174, 125)
                }
                canvas.drawCircle(mx, my, m.radiusDp * density, motePaint)
            }
        }

        // 4. Fifty-two sculpted, veined, 3D-tumbling heritage leaves
        val boundMargin = 48f * density
        val mainFade = (sin((raw / 0.90f).coerceIn(0f, 1f) * PI.toFloat()) * 1.45f).coerceIn(0f, 1f)
        val heroFade = (1f - ((raw - 0.72f) / 0.28f).coerceAtLeast(0f)).coerceIn(0f, 1f)

        for (lf in leaves) {
            val prog = if (lf.isHero) raw else wipeP
            val dLeaf = -leadMargin + prog * (w + h + leadMargin + trailMargin + 20f * density) + (lf.bandOffsetDp * density)
            val lcx = w - dLeaf * 0.5f
            val lcy = dLeaf * 0.5f
            val swirlPx = sin(raw * 9f + lf.phase) * lf.swirlAmpDp * density
            val perpPx = lf.perpPosDp * density + swirlPx
            val lx = lcx + pdx * perpPx + sdx * (cos(raw * 7f + lf.phase) * 12f * density)
            val ly = lcy + pdy * perpPx + sdy * (sin(raw * 6f + lf.phase) * 12f * density)
            if (lx < -boundMargin || lx > w + boundMargin || ly < -boundMargin || ly > h + boundMargin) continue

            val alpha = if (lf.isHero) heroFade else mainFade
            if (alpha <= 0.01f) continue

            val sizePx = lf.sizeDp * density
            val scaleFactor = sizePx / 40f
            val angleDeg = Math.toDegrees((lf.phase + raw * lf.spinSpeed).toDouble()).toFloat()
            val flipY = max(0.22f, abs(cos(raw * lf.flipSpeed + lf.phase)))
            val alphaInt = (alpha * 255f).toInt().coerceIn(0, 255)

            canvas.save()
            canvas.translate(lx, ly)
            canvas.rotate(angleDeg)
            canvas.scale(scaleFactor, scaleFactor * flipY)

            leafFillPaint.color = lf.color
            leafFillPaint.alpha = alphaInt
            canvas.drawPath(leafBodyPath, leafFillPaint)

            leafShadowPaint.alpha = (42 * alpha).toInt().coerceIn(0, 255)
            canvas.drawPath(leafShadowPath, leafShadowPaint)

            leafVeinPaint.alpha = ((if (toLight) 185 else 165) * alpha).toInt().coerceIn(0, 255)
            leafVeinPaint.strokeWidth = 3.2f
            canvas.drawPath(leafVeinPath, leafVeinPaint)

            canvas.restore()
        }
    }
}
