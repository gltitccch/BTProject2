package com.example.btproject2.ui.views

/**
 * Pure geometry and magnetic edge-snap calculator for KinTrace's Floating Tree Legend.
 * Kept Android-free so every snap threshold, bottom morph boundary, safe vertical clamp,
 * and smart Zoom-stack dodge calculation is 100% covered by JVM unit tests.
 */
object FloatingLegendDockCalculator {

    enum class DockEdge { LEFT, RIGHT, BOTTOM }

    enum class DisplayMode { EXPOSED, DRAWER, PILL }

    enum class ZoomDodgeMode { NONE, DODGE_LEFT, DODGE_UP }

    data class Bounds(
        val parentWidth: Int,
        val parentHeight: Int,
        val topSafePx: Int,
        val bottomSafePx: Int,
        val sideMarginPx: Int
    )

    /**
     * Resolves whether a dragged legend host should magnetically snap to LEFT edge,
     * RIGHT edge (Top-Right through Bottom-Right), or auto-morph into BOTTOM horizontal bar mode.
     */
    fun resolveDropZone(
        hostLeftPx: Float,
        hostTopPx: Float,
        hostWidthPx: Int,
        hostHeightPx: Int,
        bounds: Bounds,
        bottomZoneBandPx: Int,
        sideGuardPx: Int
    ): DockEdge {
        if (bounds.parentWidth <= 0 || bounds.parentHeight <= 0) return DockEdge.LEFT
        val centerX = hostLeftPx + hostWidthPx / 2f
        val bottomEdge = hostTopPx + hostHeightPx
        val bottomThreshold = (bounds.parentHeight - bounds.bottomSafePx - bottomZoneBandPx).toFloat()

        val insideHorizontalMiddle = centerX > sideGuardPx && centerX < (bounds.parentWidth - sideGuardPx)
        if (bottomEdge >= bottomThreshold && insideHorizontalMiddle) {
            return DockEdge.BOTTOM
        }
        return if (centerX > bounds.parentWidth / 2f) DockEdge.RIGHT else DockEdge.LEFT
    }

    /**
     * Clamps the vertical Y top position of a side-docked vertical rail or pill so it can
     * freely travel all the way from Top-Edge to Bottom-Edge (including Bottom-Right!)
     * without ever colliding with the top Search Omnibar or bottom Island Dock.
     */
    fun clampVerticalTop(
        requestedTopPx: Float,
        hostHeightPx: Int,
        bounds: Bounds
    ): Int {
        val minTop = bounds.topSafePx
        val maxTop = (bounds.parentHeight - bounds.bottomSafePx - hostHeightPx).coerceAtLeast(minTop)
        return requestedTopPx.toInt().coerceIn(minTop, maxTop)
    }

    /**
     * Computes whether the Interactive Tree's right-edge Zoom stack (+ / − / ⟲) should stay put,
     * sidestep left beside a Bottom-Right docked Legend, or lift upward above a Bottom-mode Legend.
     */
    fun resolveZoomDodge(
        dock: DockEdge,
        mode: DisplayMode,
        hostTopPx: Int,
        hostHeightPx: Int,
        parentHeightPx: Int,
        zoomStackBottomSafePx: Int,
        zoomStackHeightPx: Int
    ): ZoomDodgeMode {
        if (parentHeightPx <= 0) return ZoomDodgeMode.NONE
        if (dock == DockEdge.BOTTOM) {
            return ZoomDodgeMode.DODGE_UP
        }
        if (dock == DockEdge.RIGHT) {
            if (mode == DisplayMode.DRAWER) return ZoomDodgeMode.DODGE_LEFT
            val zoomTopY = parentHeightPx - zoomStackBottomSafePx - zoomStackHeightPx
            val hostBottomY = hostTopPx + hostHeightPx
            if (hostBottomY > zoomTopY - 8) {
                return ZoomDodgeMode.DODGE_LEFT
            }
        }
        return ZoomDodgeMode.NONE
    }

    /**
     * Converts a clamped vertical top position into a normalized [0f..1f] vertical ratio
     * so saved user preferences scale cleanly across different screen heights & orientations.
     */
    fun topToNormalizedRatio(topPx: Int, hostHeightPx: Int, bounds: Bounds): Float {
        val minTop = bounds.topSafePx
        val maxTop = (bounds.parentHeight - bounds.bottomSafePx - hostHeightPx).coerceAtLeast(minTop)
        val span = maxTop - minTop
        if (span <= 0) return 0f
        return ((topPx - minTop).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    fun normalizedRatioToTop(ratio: Float, hostHeightPx: Int, bounds: Bounds): Int {
        val minTop = bounds.topSafePx
        val maxTop = (bounds.parentHeight - bounds.bottomSafePx - hostHeightPx).coerceAtLeast(minTop)
        val span = maxTop - minTop
        if (span <= 0) return minTop
        return (minTop + span * ratio.coerceIn(0f, 1f)).toInt()
    }
}
