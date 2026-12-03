package com.example.btproject2.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import kotlin.math.abs

/**
 * Interactive gold framing overlay for the offline PSA Form 102 scanner.
 * Lets users drag or resize a clean gold crop rectangle directly over the certificate's
 * Header + Child's Name / Sex / Birth Date strip (Items 1–3) so offline ML Kit receives
 * full-size cropped letters free of outer SECPA margins.
 */
class PsaCropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity

    private var boundImageView: ImageView? = null
    private val imageBounds = RectF()
    private val cropPx = RectF()

    // Normalized crop bounds inside the displayed certificate image (0f..1f)
    private var normLeft = 0.06f
    private var normTop = 0.08f
    private var normRight = 0.94f
    private var normBottom = 0.50f

    private enum class DragMode { NONE, MOVE, TOP, BOTTOM, LEFT, RIGHT }
    private var dragMode = DragMode.NONE
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(128, 6, 13, 9)
        style = Paint.Style.FILL
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(24, 212, 175, 55)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * dp
    }

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * dp
        strokeCap = Paint.Cap.ROUND
    }

    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.FILL
    }

    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1710")
        textSize = 9.5f * sp
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.FILL
    }

    private val tagLabel = "FRAME HEADER + NAME & BIRTH DATE"
    private val pillRect = RectF()
    private val handleRect = RectF()

    fun bindToImageView(imageView: ImageView) {
        boundImageView = imageView
        resetToTopHalf()
    }

    fun resetToTopHalf() {
        normLeft = 0.06f
        normTop = 0.08f
        normRight = 0.94f
        normBottom = 0.50f
        invalidate()
    }

    fun getNormalizedCropRect(): RectF {
        return RectF(
            normLeft.coerceIn(0f, 0.85f),
            normTop.coerceIn(0f, 0.85f),
            normRight.coerceIn(normLeft + 0.14f, 1f),
            normBottom.coerceIn(normTop + 0.14f, 1f)
        )
    }

    private fun resolveImageBounds() {
        val iv = boundImageView
        val drawable = iv?.drawable
        if (iv == null || drawable == null || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0 || width <= 0 || height <= 0) {
            imageBounds.set(0f, 0f, width.toFloat(), height.toFloat())
            return
        }
        val m = iv.imageMatrix
        val mapped = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        m.mapRect(mapped)
        mapped.offset(iv.paddingLeft.toFloat(), iv.paddingTop.toFloat())
        mapped.left = mapped.left.coerceIn(0f, width.toFloat())
        mapped.top = mapped.top.coerceIn(0f, height.toFloat())
        mapped.right = mapped.right.coerceIn(mapped.left + 20f, width.toFloat())
        mapped.bottom = mapped.bottom.coerceIn(mapped.top + 20f, height.toFloat())
        imageBounds.set(mapped)
    }

    private fun syncCropPxFromNorm() {
        val iw = imageBounds.width().coerceAtLeast(1f)
        val ih = imageBounds.height().coerceAtLeast(1f)
        cropPx.set(
            imageBounds.left + normLeft * iw,
            imageBounds.top + normTop * ih,
            imageBounds.left + normRight * iw,
            imageBounds.top + normBottom * ih
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        resolveImageBounds()
        syncCropPxFromNorm()

        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Dark scrim outside the framed crop rectangle
        canvas.drawRect(0f, 0f, w, cropPx.top, scrimPaint)
        canvas.drawRect(0f, cropPx.bottom, w, h, scrimPaint)
        canvas.drawRect(0f, cropPx.top, cropPx.left, cropPx.bottom, scrimPaint)
        canvas.drawRect(cropPx.right, cropPx.top, w, cropPx.bottom, scrimPaint)

        // 2. Subtle warm gold interior tint + crisp rounded gold frame
        val radius = 10f * dp
        canvas.drawRoundRect(cropPx, radius, radius, fillPaint)
        canvas.drawRoundRect(cropPx, radius, radius, borderPaint)

        // 3. Corner L-brackets for clear framing feel
        val brk = 14f * dp
        // Top-left
        canvas.drawLine(cropPx.left, cropPx.top + brk, cropPx.left, cropPx.top, bracketPaint)
        canvas.drawLine(cropPx.left, cropPx.top, cropPx.left + brk, cropPx.top, bracketPaint)
        // Top-right
        canvas.drawLine(cropPx.right - brk, cropPx.top, cropPx.right, cropPx.top, bracketPaint)
        canvas.drawLine(cropPx.right, cropPx.top, cropPx.right, cropPx.top + brk, bracketPaint)
        // Bottom-left
        canvas.drawLine(cropPx.left, cropPx.bottom - brk, cropPx.left, cropPx.bottom, bracketPaint)
        canvas.drawLine(cropPx.left, cropPx.bottom, cropPx.left + brk, cropPx.bottom, bracketPaint)
        // Bottom-right
        canvas.drawLine(cropPx.right - brk, cropPx.bottom, cropPx.right, cropPx.bottom, bracketPaint)
        canvas.drawLine(cropPx.right, cropPx.bottom, cropPx.right, cropPx.bottom - brk, bracketPaint)

        // 4. Gold top pill tag ("FRAME HEADER + NAME & BIRTH DATE")
        val textW = pillTextPaint.measureText(tagLabel)
        val pillW = (textW + 16f * dp).coerceAtMost(w - 16f * dp)
        val pillH = 18f * dp
        val pillCx = cropPx.centerX().coerceIn(pillW / 2f + 8f * dp, w - pillW / 2f - 8f * dp)
        val pillCy = (cropPx.top).coerceAtLeast(pillH / 2f + 4f * dp)
        pillRect.set(pillCx - pillW / 2f, pillCy - pillH / 2f, pillCx + pillW / 2f, pillCy + pillH / 2f)
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBgPaint)
        val textBaseline = pillCy - (pillTextPaint.descent() + pillTextPaint.ascent()) / 2f
        canvas.drawText(tagLabel, pillCx, textBaseline, pillTextPaint)

        // 5. Bottom center drag handle bar
        val handleW = 40f * dp
        val handleH = 5f * dp
        handleRect.set(
            cropPx.centerX() - handleW / 2f,
            cropPx.bottom - handleH / 2f,
            cropPx.centerX() + handleW / 2f,
            cropPx.bottom + handleH / 2f
        )
        canvas.drawRoundRect(handleRect, handleH / 2f, handleH / 2f, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE) return false
        resolveImageBounds()
        syncCropPxFromNorm()

        val x = event.x
        val y = event.y
        val edgeSlop = 22f * dp

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val nearTop = abs(y - cropPx.top) <= edgeSlop && x in (cropPx.left - edgeSlop)..(cropPx.right + edgeSlop)
                val nearBottom = abs(y - cropPx.bottom) <= edgeSlop && x in (cropPx.left - edgeSlop)..(cropPx.right + edgeSlop)
                val nearLeft = abs(x - cropPx.left) <= edgeSlop && y in (cropPx.top - edgeSlop)..(cropPx.bottom + edgeSlop)
                val nearRight = abs(x - cropPx.right) <= edgeSlop && y in (cropPx.top - edgeSlop)..(cropPx.bottom + edgeSlop)
                val inside = cropPx.contains(x, y)

                dragMode = when {
                    nearTop -> DragMode.TOP
                    nearBottom -> DragMode.BOTTOM
                    nearLeft -> DragMode.LEFT
                    nearRight -> DragMode.RIGHT
                    inside -> DragMode.MOVE
                    else -> DragMode.NONE
                }
                if (dragMode != DragMode.NONE) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    lastTouchX = x
                    lastTouchY = y
                    return true
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragMode == DragMode.NONE) return false
                val iw = imageBounds.width().coerceAtLeast(1f)
                val ih = imageBounds.height().coerceAtLeast(1f)
                val dxNorm = (x - lastTouchX) / iw
                val dyNorm = (y - lastTouchY) / ih
                lastTouchX = x
                lastTouchY = y

                val minW = 0.18f
                val minH = 0.14f

                when (dragMode) {
                    DragMode.MOVE -> {
                        val boxW = normRight - normLeft
                        val boxH = normBottom - normTop
                        normLeft = (normLeft + dxNorm).coerceIn(0f, 1f - boxW)
                        normRight = normLeft + boxW
                        normTop = (normTop + dyNorm).coerceIn(0f, 1f - boxH)
                        normBottom = normTop + boxH
                    }
                    DragMode.TOP -> {
                        normTop = (normTop + dyNorm).coerceIn(0f, normBottom - minH)
                    }
                    DragMode.BOTTOM -> {
                        normBottom = (normBottom + dyNorm).coerceIn(normTop + minH, 1f)
                    }
                    DragMode.LEFT -> {
                        normLeft = (normLeft + dxNorm).coerceIn(0f, normRight - minW)
                    }
                    DragMode.RIGHT -> {
                        normRight = (normRight + dxNorm).coerceIn(normLeft + minW, 1f)
                    }
                    DragMode.NONE -> {}
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                dragMode = DragMode.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
