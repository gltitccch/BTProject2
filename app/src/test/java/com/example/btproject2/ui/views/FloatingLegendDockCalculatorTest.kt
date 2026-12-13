package com.example.btproject2.ui.views

import com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.Bounds
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.DisplayMode
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.DockEdge
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.ZoomDodgeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingLegendDockCalculatorTest {

    private val phoneBounds = Bounds(
        parentWidth = 1080,
        parentHeight = 1800,
        topSafePx = 168,
        bottomSafePx = 216,
        sideMarginPx = 30
    )

    @Test
    fun dropOnLeftHalfSnapsLeft() {
        val edge = FloatingLegendDockCalculator.resolveDropZone(
            hostLeftPx = 60f,
            hostTopPx = 300f,
            hostWidthPx = 198,
            hostHeightPx = 900,
            bounds = phoneBounds,
            bottomZoneBandPx = 168,
            sideGuardPx = 222
        )
        assertEquals(DockEdge.LEFT, edge)
    }

    @Test
    fun dropOnBottomRightCornerStaysRightInsteadOfBottomMorph() {
        val edge = FloatingLegendDockCalculator.resolveDropZone(
            hostLeftPx = 860f,
            hostTopPx = 660f,
            hostWidthPx = 198,
            hostHeightPx = 900,
            bounds = phoneBounds,
            bottomZoneBandPx = 168,
            sideGuardPx = 222
        )
        assertEquals(DockEdge.RIGHT, edge)
    }

    @Test
    fun dropInBottomCenterMorphsToBottomHorizontalBar() {
        val edge = FloatingLegendDockCalculator.resolveDropZone(
            hostLeftPx = 440f,
            hostTopPx = 660f,
            hostWidthPx = 198,
            hostHeightPx = 900,
            bounds = phoneBounds,
            bottomZoneBandPx = 168,
            sideGuardPx = 222
        )
        assertEquals(DockEdge.BOTTOM, edge)
    }

    @Test
    fun clampVerticalTopRespectsSafeInsets() {
        val clampedLow = FloatingLegendDockCalculator.clampVerticalTop(-50f, 900, phoneBounds)
        assertEquals(168, clampedLow)

        val clampedHigh = FloatingLegendDockCalculator.clampVerticalTop(1500f, 900, phoneBounds)
        assertEquals(1800 - 216 - 900, clampedHigh)
    }

    @Test
    fun zoomStackDodgesUpForBottomBarAndLeftForBottomRightRail() {
        assertEquals(
            ZoomDodgeMode.DODGE_UP,
            FloatingLegendDockCalculator.resolveZoomDodge(
                dock = DockEdge.BOTTOM,
                mode = DisplayMode.EXPOSED,
                hostTopPx = 1434,
                hostHeightPx = 150,
                parentHeightPx = 1800,
                zoomStackBottomSafePx = 234,
                zoomStackHeightPx = 408
            )
        )

        // Top-Right rail safely above Zoom stack -> NONE
        assertEquals(
            ZoomDodgeMode.NONE,
            FloatingLegendDockCalculator.resolveZoomDodge(
                dock = DockEdge.RIGHT,
                mode = DisplayMode.EXPOSED,
                hostTopPx = 168,
                hostHeightPx = 700,
                parentHeightPx = 1800,
                zoomStackBottomSafePx = 234,
                zoomStackHeightPx = 408
            )
        )

        // Bottom-Right rail overlapping Zoom stack -> DODGE_LEFT
        assertEquals(
            ZoomDodgeMode.DODGE_LEFT,
            FloatingLegendDockCalculator.resolveZoomDodge(
                dock = DockEdge.RIGHT,
                mode = DisplayMode.EXPOSED,
                hostTopPx = 684,
                hostHeightPx = 900,
                parentHeightPx = 1800,
                zoomStackBottomSafePx = 234,
                zoomStackHeightPx = 408
            )
        )

        // Left rail never moves Zoom stack -> NONE
        assertEquals(
            ZoomDodgeMode.NONE,
            FloatingLegendDockCalculator.resolveZoomDodge(
                dock = DockEdge.LEFT,
                mode = DisplayMode.DRAWER,
                hostTopPx = 168,
                hostHeightPx = 1400,
                parentHeightPx = 1800,
                zoomStackBottomSafePx = 234,
                zoomStackHeightPx = 408
            )
        )
    }

    @Test
    fun normalizedRatioRoundTripsAccurately() {
        val top = 510
        val ratio = FloatingLegendDockCalculator.topToNormalizedRatio(top, 900, phoneBounds)
        val restored = FloatingLegendDockCalculator.normalizedRatioToTop(ratio, 900, phoneBounds)
        assertTrue(kotlin.math.abs(restored - top) <= 1)
    }

    @Test
    fun wideBottomBarDraggedToLeftEdgeUsesFingerXAndSnapsLeft() {
        val edge = FloatingLegendDockCalculator.resolveDropZone(
            hostLeftPx = 120f,
            hostTopPx = 420f,
            hostWidthPx = 1,
            hostHeightPx = 150,
            bounds = phoneBounds,
            bottomZoneBandPx = 168,
            sideGuardPx = 222
        )
        assertEquals(DockEdge.LEFT, edge)
    }

    @Test
    fun sharedLegendCatalogContainsAll16SyncedItemsWithBiologicalSpelledOut() {
        val darkItems = TreeLegendBottomSheetHelper.getAllLegendItems(isDark = true)
        val lightItems = TreeLegendBottomSheetHelper.getAllLegendItems(isDark = false)
        assertEquals(16, darkItems.size)
        assertEquals(16, lightItems.size)
        assertEquals(8, TreeLegendBottomSheetHelper.getLineItems(true).size)
        assertEquals(5, TreeLegendBottomSheetHelper.getPeopleItems().size)
        assertEquals(3, TreeLegendBottomSheetHelper.getClanItems().size)
        assertTrue(darkItems.any { it.shortLabel == "Biological" })
        assertTrue(darkItems.none { it.shortLabel.equals("Bio", ignoreCase = true) })
    }
}
