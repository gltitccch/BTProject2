package com.example.btproject2.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying glitch-free pinch-to-zoom, simultaneous two-finger midpoint panning,
 * single-frame spike guarding, and strict family-tree boundary clamping across all 3 KinTrace
 * canvas camera models (`GenerationBloodlineCanvasView`, `BloodlineFlowCanvasView`, `FamilyTreeView`).
 */
class CanvasCameraMathTest {

    // -----------------------------------------------------------------------
    // 1. Scale-factor spike protection
    // -----------------------------------------------------------------------

    @Test
    fun sanitizeScaleFactor_guardsInvalidAndExtremeValues() {
        assertEquals(1f, CanvasCameraMath.sanitizeScaleFactor(Float.NaN), 0.0001f)
        assertEquals(1f, CanvasCameraMath.sanitizeScaleFactor(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(1f, CanvasCameraMath.sanitizeScaleFactor(0f), 0.0001f)
        assertEquals(1f, CanvasCameraMath.sanitizeScaleFactor(-3f), 0.0001f)
        assertEquals(CanvasCameraMath.MAX_FRAME_SCALE_FACTOR, CanvasCameraMath.sanitizeScaleFactor(45f), 0.0001f)
        assertEquals(CanvasCameraMath.MIN_FRAME_SCALE_FACTOR, CanvasCameraMath.sanitizeScaleFactor(0.05f), 0.0001f)
        assertEquals(1.12f, CanvasCameraMath.sanitizeScaleFactor(1.12f), 0.0001f)
        assertEquals(0.89f, CanvasCameraMath.sanitizeScaleFactor(0.89f), 0.0001f)
    }

    // -----------------------------------------------------------------------
    // 2. GenerationBloodlineCanvasView (WorldCamera)
    // -----------------------------------------------------------------------

    @Test
    fun worldPinchZoom_keepsExactTreePointAnchoredUnderFingers() {
        val viewW = 1080f
        val viewH = 1600f
        val aspect = viewW / viewH
        val startCam = CanvasCameraMath.WorldCamera(
            x = 200f,
            y = 120f,
            w = 600f,
            h = 600f / aspect
        )
        val focusX = 720f
        val focusY = 480f

        val worldBeforeX = startCam.x + focusX * (startCam.w / viewW)
        val worldBeforeY = startCam.y + focusY * (startCam.h / viewH)

        // Zoom in by 1.25x at off-center finger midpoint
        val zoomedIn = CanvasCameraMath.applyWorldPinchZoom(
            camera = startCam,
            viewWidth = viewW,
            viewHeight = viewH,
            prevFocusX = focusX,
            prevFocusY = focusY,
            focusX = focusX,
            focusY = focusY,
            rawScaleFactor = 1.25f,
            minCamW = 190f,
            maxCamW = 2200f,
            contentMinX = 0f,
            contentMaxX = 1600f,
            contentMinY = 0f,
            contentMaxY = 1400f
        )

        val worldAfterX = zoomedIn.x + focusX * (zoomedIn.w / viewW)
        val worldAfterY = zoomedIn.y + focusY * (zoomedIn.h / viewH)

        assertTrue("Camera width should narrow on zoom-in", zoomedIn.w < startCam.w)
        assertEquals("World X under pinch fingers must not drift", worldBeforeX, worldAfterX, 0.05f)
        assertEquals("World Y under pinch fingers must not drift", worldBeforeY, worldAfterY, 0.05f)
    }

    @Test
    fun worldPinchZoom_handlesSimultaneousTwoFingerPanAndZoomWithoutFighting() {
        val viewW = 1080f
        val viewH = 1600f
        val aspect = viewW / viewH
        val startCam = CanvasCameraMath.WorldCamera(300f, 200f, 600f, 600f / aspect)

        val prevFx = 500f
        val prevFy = 700f
        val newFx = 580f // fingers shifted right 80px while pinching in
        val newFy = 640f // fingers shifted up 60px while pinching in

        val anchorWorldX = startCam.x + prevFx * (startCam.w / viewW)
        val anchorWorldY = startCam.y + prevFy * (startCam.h / viewH)

        val next = CanvasCameraMath.applyWorldPinchZoom(
            camera = startCam,
            viewWidth = viewW,
            viewHeight = viewH,
            prevFocusX = prevFx,
            prevFocusY = prevFy,
            focusX = newFx,
            focusY = newFy,
            rawScaleFactor = 1.15f,
            minCamW = 190f,
            maxCamW = 2400f,
            contentMinX = 0f,
            contentMaxX = 1800f,
            contentMinY = 0f,
            contentMaxY = 1600f
        )

        val worldNowAtNewFocusX = next.x + newFx * (next.w / viewW)
        val worldNowAtNewFocusY = next.y + newFy * (next.h / viewH)

        assertEquals(anchorWorldX, worldNowAtNewFocusX, 0.05f)
        assertEquals(anchorWorldY, worldNowAtNewFocusY, 0.05f)
    }

    @Test
    fun worldClamp_preventsCameraEscapingTreeWhenZoomedInOrZoomedOut() {
        val minX = 100f
        val maxX = 900f
        val minY = 80f
        val maxY = 720f
        val pad = 96f

        // Case A: Zoomed IN and someone tries to fling camera 5,000px outside the tree
        val zoomedInEscaped = CanvasCameraMath.WorldCamera(x = 5000f, y = -4000f, w = 320f, h = 420f)
        val clampedIn = CanvasCameraMath.clampWorldCamera(
            camera = zoomedInEscaped,
            contentMinX = minX,
            contentMaxX = maxX,
            contentMinY = minY,
            contentMaxY = maxY,
            padWorldX = pad,
            padWorldY = pad
        )
        assertTrue("Camera right edge must stay within padded tree maxX", clampedIn.x + clampedIn.w <= maxX + pad + 0.01f)
        assertTrue("Camera top edge must stay within padded tree minY", clampedIn.y >= minY - pad - 0.01f)

        // Case B: Zoomed OUT wider than the entire tree — whole tree must stay strictly inside screen
        val zoomedOutEscaped = CanvasCameraMath.WorldCamera(x = -2500f, y = 2500f, w = 1400f, h = 1500f)
        val clampedOut = CanvasCameraMath.clampWorldCamera(
            camera = zoomedOutEscaped,
            contentMinX = minX,
            contentMaxX = maxX,
            contentMinY = minY,
            contentMaxY = maxY,
            padWorldX = pad,
            padWorldY = pad
        )
        assertTrue("Entire padded tree minX must remain visible", clampedOut.x <= minX - pad + 0.01f)
        assertTrue("Entire padded tree maxX must remain visible", clampedOut.x + clampedOut.w >= maxX + pad - 0.01f)
        assertTrue("Entire padded tree minY must remain visible", clampedOut.y <= minY - pad + 0.01f)
        assertTrue("Entire padded tree maxY must remain visible", clampedOut.y + clampedOut.h >= maxY + pad - 0.01f)
    }

    @Test
    fun worldPinchSequence_neverTeleportsOutsideTreeEvenWithExtremeSpikes() {
        val viewW = 1080f
        val viewH = 1600f
        val aspect = viewW / viewH
        val minX = 60f
        val maxX = 520f
        val minY = 60f
        val maxY = 480f
        val maxCamW = 900f

        var cam = CanvasCameraMath.WorldCamera(x = 0f, y = 0f, w = 580f, h = 580f / aspect)
        val factors = listOf(1.12f, 1.18f, 99f, 0.85f, 0.001f, Float.NaN, 0.80f, 0.78f, 1.25f)
        var fx = 540f
        var fy = 800f

        for ((idx, rawSf) in factors.withIndex()) {
            val nextFx = fx + if (idx % 2 == 0) 45f else -60f
            val nextFy = fy + if (idx % 2 == 0) -35f else 50f
            cam = CanvasCameraMath.applyWorldPinchZoom(
                camera = cam,
                viewWidth = viewW,
                viewHeight = viewH,
                prevFocusX = fx,
                prevFocusY = fy,
                focusX = nextFx,
                focusY = nextFy,
                rawScaleFactor = rawSf,
                minCamW = 190f,
                maxCamW = maxCamW,
                contentMinX = minX,
                contentMaxX = maxX,
                contentMinY = minY,
                contentMaxY = maxY,
                padWorldX = 96f,
                padWorldY = 96f
            )
            fx = nextFx
            fy = nextFy

            assertTrue("Camera X must be finite", cam.x.isFinite())
            assertTrue("Camera Y must be finite", cam.y.isFinite())
            // The tree's horizontal and vertical bounds must always overlap the camera viewport!
            val overlapsX = (cam.x + cam.w) >= minX && cam.x <= maxX
            val overlapsY = (cam.y + cam.h) >= minY && cam.y <= maxY
            assertTrue("Tree must never vanish horizontally at step $idx (cam=$cam)", overlapsX)
            assertTrue("Tree must never vanish vertically at step $idx (cam=$cam)", overlapsY)
        }
    }

    // -----------------------------------------------------------------------
    // 3. BloodlineFlowCanvasView (PanScaleCamera)
    // -----------------------------------------------------------------------

    @Test
    fun panScalePinchZoom_anchorsFocusAndNeverLosesDiagram() {
        val viewW = 1080f
        val viewH = 1600f
        val start = CanvasCameraMath.PanScaleCamera(panX = 120f, panY = 180f, scale = 1.5f)
        val fx = 620f
        val fy = 740f
        val worldBeforeX = (fx - start.panX) / start.scale
        val worldBeforeY = (fy - start.panY) / start.scale

        val zoomed = CanvasCameraMath.applyPanScalePinchZoom(
            camera = start,
            viewWidth = viewW,
            viewHeight = viewH,
            prevFocusX = fx,
            prevFocusY = fy,
            focusX = fx,
            focusY = fy,
            rawScaleFactor = 1.22f,
            minScale = 0.6f,
            maxScale = 5.0f,
            contentLeft = -200f,
            contentTop = -100f,
            contentRight = 1000f,
            contentBottom = 1400f
        )

        val worldAfterX = (fx - zoomed.panX) / zoomed.scale
        val worldAfterY = (fy - zoomed.panY) / zoomed.scale
        assertEquals(worldBeforeX, worldAfterX, 0.05f)
        assertEquals(worldBeforeY, worldAfterY, 0.05f)

        // Now try dragging 9,000px off-screen and verify clamp keeps diagram in viewport
        val escaped = CanvasCameraMath.clampPanScaleCamera(
            camera = CanvasCameraMath.PanScaleCamera(panX = -9000f, panY = 9000f, scale = 1.5f),
            viewWidth = viewW,
            viewHeight = viewH,
            contentLeft = 0f,
            contentTop = 0f,
            contentRight = 600f,
            contentBottom = 900f
        )
        val screenRight = escaped.panX + 600f * escaped.scale
        val screenTop = escaped.panY + 0f * escaped.scale
        assertTrue("Diagram right edge must stay visible inside viewport", screenRight >= viewW * 0.5f)
        assertTrue("Diagram top edge must stay visible inside viewport", screenTop <= viewH * 0.5f)
    }

    // -----------------------------------------------------------------------
    // 4. FamilyTreeView (PivotOffsetCamera)
    // -----------------------------------------------------------------------

    @Test
    fun pivotOffsetPinchZoom_matchesFamilyTreeToCanvasTransformExactly() {
        val viewW = 1080f
        val viewH = 1800f
        val canvasW = 2800f
        val canvasH = 2200f
        val marginY = 180f

        fun toCanvasX(cam: CanvasCameraMath.PivotOffsetCamera, screenX: Float): Float {
            val originX = cam.offsetX + (viewW - canvasW) / 2f
            val pivotX = viewW / 2f
            return (screenX - pivotX) / cam.scale + pivotX - originX
        }

        fun toCanvasY(cam: CanvasCameraMath.PivotOffsetCamera, screenY: Float): Float {
            val originY = cam.offsetY + marginY / 2f
            val pivotY = viewH / 2f
            return (screenY - pivotY) / cam.scale + pivotY - originY
        }

        val start = CanvasCameraMath.PivotOffsetCamera(offsetX = 40f, offsetY = -120f, scale = 1.0f)
        val prevFx = 340f
        val prevFy = 520f
        val nextFx = 390f
        val nextFy = 560f

        val worldBeforeX = toCanvasX(start, prevFx)
        val worldBeforeY = toCanvasY(start, prevFy)

        val updated = CanvasCameraMath.applyPivotOffsetPinchZoom(
            camera = start,
            viewWidth = viewW,
            viewHeight = viewH,
            canvasW = canvasW,
            canvasH = canvasH,
            marginY = marginY,
            prevFocusX = prevFx,
            prevFocusY = prevFy,
            focusX = nextFx,
            focusY = nextFy,
            rawScaleFactor = 1.20f,
            minScale = 0.15f,
            maxScale = 3.5f
        )

        val worldAfterX = toCanvasX(updated, nextFx)
        val worldAfterY = toCanvasY(updated, nextFy)

        assertEquals("FamilyTreeView canvas X under fingers must stay locked", worldBeforeX, worldAfterX, 0.05f)
        assertEquals("FamilyTreeView canvas Y under fingers must stay locked", worldBeforeY, worldAfterY, 0.05f)

        // Verify extreme pan/zoom clamp against actual node bounds (subset of larger canvas)
        // never lets the actual family members leave the screen!
        val nodeMinX = 350f
        val nodeMaxX = 1450f
        val nodeMinY = 260f
        val nodeMaxY = 1280f
        val escaped = CanvasCameraMath.clampPivotOffsetCamera(
            camera = CanvasCameraMath.PivotOffsetCamera(offsetX = -12000f, offsetY = -12000f, scale = 0.8f),
            viewWidth = viewW,
            viewHeight = viewH,
            canvasW = canvasW,
            canvasH = canvasH,
            marginY = marginY,
            contentMinX = nodeMinX,
            contentMaxX = nodeMaxX,
            contentMinY = nodeMinY,
            contentMaxY = nodeMaxY
        )
        val visLeft = toCanvasX(escaped, 0f)
        val visRight = toCanvasX(escaped, viewW)
        val visTop = toCanvasY(escaped, 0f)
        val visBottom = toCanvasY(escaped, viewH)
        assertTrue("Actual family tree nodes must stay visibly inside X window", visRight >= nodeMaxX && visLeft <= nodeMaxX)
        assertTrue("Actual family tree nodes must stay visibly inside Y window", visBottom >= nodeMaxY && visTop <= nodeMaxY)
    }
}
