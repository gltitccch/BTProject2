package com.example.btproject2.utils

import kotlin.math.max
import kotlin.math.min

/**
 * Single source of truth for smooth, glitch-free pinch-to-zoom, simultaneous two-finger midpoint
 * panning, and strict content-boundary clamping across all KinTrace interactive canvases:
 * - [com.example.btproject2.ui.views.GenerationBloodlineCanvasView] (World-ViewBox camera)
 * - [com.example.btproject2.ui.views.BloodlineFlowCanvasView] (Translate + Scale camera)
 * - [com.example.btproject2.ui.activities.FamilyTreeView] (Pivot-Offset + Scale camera)
 */
object CanvasCameraMath {

    const val MIN_FRAME_SCALE_FACTOR = 0.75f
    const val MAX_FRAME_SCALE_FACTOR = 1.33f
    const val POST_SCALE_PAN_COOLDOWN_MS = 90L

    data class WorldCamera(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float
    )

    data class PanScaleCamera(
        val panX: Float,
        val panY: Float,
        val scale: Float
    )

    data class PivotOffsetCamera(
        val offsetX: Float,
        val offsetY: Float,
        val scale: Float
    )

    /**
     * Guards against sudden Android ScaleGestureDetector factor spikes (NaN, <=0, or extreme jumps).
     */
    fun sanitizeScaleFactor(rawFactor: Float): Float {
        if (!rawFactor.isFinite() || rawFactor <= 0.01f) return 1f
        return rawFactor.coerceIn(MIN_FRAME_SCALE_FACTOR, MAX_FRAME_SCALE_FACTOR)
    }

    /**
     * Applies focal-anchored pinch zoom AND simultaneous two-finger midpoint panning to a
     * world-viewBox camera (`scale = viewW / camW`), then clamps strictly to [contentMinX..contentMaxX]
     * and [contentMinY..contentMaxY] so the family tree can never fly off-screen.
     */
    fun applyWorldPinchZoom(
        camera: WorldCamera,
        viewWidth: Float,
        viewHeight: Float,
        prevFocusX: Float,
        prevFocusY: Float,
        focusX: Float,
        focusY: Float,
        rawScaleFactor: Float,
        minCamW: Float,
        maxCamW: Float,
        contentMinX: Float,
        contentMaxX: Float,
        contentMinY: Float,
        contentMaxY: Float,
        padWorldX: Float = 88f,
        padWorldY: Float = 88f
    ): WorldCamera {
        val safeViewW = max(1f, viewWidth)
        val safeViewH = max(1f, viewHeight)
        val aspect = safeViewW / safeViewH
        val sf = sanitizeScaleFactor(rawScaleFactor)

        val safeMaxW = max(minCamW, maxCamW)
        val oldInvScale = camera.w / safeViewW
        val anchorWorldX = camera.x + prevFocusX * oldInvScale
        val anchorWorldY = camera.y + prevFocusY * oldInvScale

        val newW = (camera.w / sf).coerceIn(minCamW, safeMaxW)
        val newH = newW / aspect
        val newInvScale = newW / safeViewW

        val rawX = anchorWorldX - focusX * newInvScale
        val rawY = anchorWorldY - focusY * newInvScale

        return clampWorldCamera(
            camera = WorldCamera(rawX, rawY, newW, newH),
            contentMinX = contentMinX,
            contentMaxX = contentMaxX,
            contentMinY = contentMinY,
            contentMaxY = contentMaxY,
            padWorldX = padWorldX,
            padWorldY = padWorldY
        )
    }

    /**
     * Unified world-viewBox clamp:
     * - When zoomed OUT (tree fits inside viewport): keeps the entire padded tree inside the screen.
     * - When zoomed IN (tree wider/taller than viewport): stops cleanly at the tree's padded edges.
     */
    fun clampWorldCamera(
        camera: WorldCamera,
        contentMinX: Float,
        contentMaxX: Float,
        contentMinY: Float,
        contentMaxY: Float,
        padWorldX: Float = 88f,
        padWorldY: Float = 88f
    ): WorldCamera {
        if (!contentMinX.isFinite() || !contentMaxX.isFinite() ||
            !contentMinY.isFinite() || !contentMaxY.isFinite()
        ) {
            return camera
        }
        val pMinX = contentMinX - padWorldX
        val pMaxX = contentMaxX + padWorldX
        val pMinY = contentMinY - padWorldY
        val pMaxY = contentMaxY + padWorldY

        val loX = min(pMinX, pMaxX - camera.w)
        val hiX = max(pMinX, pMaxX - camera.w)
        val loY = min(pMinY, pMaxY - camera.h)
        val hiY = max(pMinY, pMaxY - camera.h)

        return camera.copy(
            x = camera.x.coerceIn(loX, hiX),
            y = camera.y.coerceIn(loY, hiY)
        )
    }

    /**
     * Applies focal-anchored pinch zoom AND simultaneous two-finger midpoint panning to a
     * `translate(panX, panY); scale(scale, scale)` camera (`BloodlineFlowCanvasView`).
     */
    fun applyPanScalePinchZoom(
        camera: PanScaleCamera,
        viewWidth: Float,
        viewHeight: Float,
        prevFocusX: Float,
        prevFocusY: Float,
        focusX: Float,
        focusY: Float,
        rawScaleFactor: Float,
        minScale: Float,
        maxScale: Float,
        contentLeft: Float,
        contentTop: Float,
        contentRight: Float,
        contentBottom: Float
    ): PanScaleCamera {
        val sf = sanitizeScaleFactor(rawScaleFactor)
        val prevScale = max(0.001f, camera.scale)
        val nextScale = (prevScale * sf).coerceIn(minScale, max(minScale, maxScale))

        val worldX = (prevFocusX - camera.panX) / prevScale
        val worldY = (prevFocusY - camera.panY) / prevScale

        val rawPanX = focusX - worldX * nextScale
        val rawPanY = focusY - worldY * nextScale

        return clampPanScaleCamera(
            camera = PanScaleCamera(rawPanX, rawPanY, nextScale),
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            contentLeft = contentLeft,
            contentTop = contentTop,
            contentRight = contentRight,
            contentBottom = contentBottom
        )
    }

    /**
     * Keeps the content bounds comfortably anchored inside the screen for translate+scale views.
     */
    fun clampPanScaleCamera(
        camera: PanScaleCamera,
        viewWidth: Float,
        viewHeight: Float,
        contentLeft: Float,
        contentTop: Float,
        contentRight: Float,
        contentBottom: Float,
        marginFrac: Float = 0.32f
    ): PanScaleCamera {
        val w = max(1f, viewWidth)
        val h = max(1f, viewHeight)
        val padX = w * marginFrac
        val padY = h * marginFrac

        val edgeLeftX = padX - contentLeft * camera.scale
        val edgeRightX = (w - padX) - contentRight * camera.scale
        val edgeTopY = padY - contentTop * camera.scale
        val edgeBottomY = (h - padY) - contentBottom * camera.scale

        return camera.copy(
            panX = camera.panX.coerceIn(min(edgeLeftX, edgeRightX), max(edgeLeftX, edgeRightX)),
            panY = camera.panY.coerceIn(min(edgeTopY, edgeBottomY), max(edgeTopY, edgeBottomY))
        )
    }

    /**
     * Applies focal-anchored pinch zoom AND simultaneous two-finger midpoint panning to a
     * center-pivot camera (`FamilyTreeView`: `translate(pivot); scale(s); translate(-pivot + origin)`).
     */
    fun applyPivotOffsetPinchZoom(
        camera: PivotOffsetCamera,
        viewWidth: Float,
        viewHeight: Float,
        canvasW: Float,
        canvasH: Float,
        marginY: Float,
        prevFocusX: Float,
        prevFocusY: Float,
        focusX: Float,
        focusY: Float,
        rawScaleFactor: Float,
        minScale: Float,
        maxScale: Float,
        contentMinX: Float = 0f,
        contentMaxX: Float = canvasW,
        contentMinY: Float = 0f,
        contentMaxY: Float = canvasH
    ): PivotOffsetCamera {
        val sf = sanitizeScaleFactor(rawScaleFactor)
        val oldScale = max(0.001f, camera.scale)
        val newScale = (oldScale * sf).coerceIn(minScale, max(minScale, maxScale))
        val pivotX = viewWidth / 2f
        val pivotY = viewHeight / 2f

        // Preserve world point under (prevFocusX, prevFocusY) and place it under (focusX, focusY)
        val newOffsetX = camera.offsetX +
            (focusX - prevFocusX) / newScale +
            (prevFocusX - pivotX) * (1f / newScale - 1f / oldScale)
        val newOffsetY = camera.offsetY +
            (focusY - prevFocusY) / newScale +
            (prevFocusY - pivotY) * (1f / newScale - 1f / oldScale)

        return clampPivotOffsetCamera(
            camera = PivotOffsetCamera(newOffsetX, newOffsetY, newScale),
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            canvasW = canvasW,
            canvasH = canvasH,
            marginY = marginY,
            contentMinX = contentMinX,
            contentMaxX = contentMaxX,
            contentMinY = contentMinY,
            contentMaxY = contentMaxY
        )
    }

    /**
     * Keeps `FamilyTreeView`'s real node bounds `[contentMinX..contentMaxX, contentMinY..contentMaxY]`
     * cleanly inside the screen so the family tree can never wander off into blank empty space.
     */
    fun clampPivotOffsetCamera(
        camera: PivotOffsetCamera,
        viewWidth: Float,
        viewHeight: Float,
        canvasW: Float,
        canvasH: Float,
        marginY: Float,
        contentMinX: Float = 0f,
        contentMaxX: Float = canvasW,
        contentMinY: Float = 0f,
        contentMaxY: Float = canvasH,
        marginFrac: Float = 0.22f
    ): PivotOffsetCamera {
        val w = max(1f, viewWidth)
        val h = max(1f, viewHeight)
        val s = max(0.001f, camera.scale)
        val pivotX = w / 2f
        val pivotY = h / 2f
        val padX = w * marginFrac
        val padY = h * marginFrac

        val edgeLeftX = (padX - pivotX) / s + canvasW / 2f - contentMinX
        val edgeRightX = (w - padX - pivotX) / s + canvasW / 2f - contentMaxX
        val edgeTopY = (padY - pivotY) / s + pivotY - marginY / 2f - contentMinY
        val edgeBottomY = (h - padY - pivotY) / s + pivotY - marginY / 2f - contentMaxY

        return camera.copy(
            offsetX = camera.offsetX.coerceIn(min(edgeLeftX, edgeRightX), max(edgeLeftX, edgeRightX)),
            offsetY = camera.offsetY.coerceIn(min(edgeTopY, edgeBottomY), max(edgeTopY, edgeBottomY))
        )
    }
}
