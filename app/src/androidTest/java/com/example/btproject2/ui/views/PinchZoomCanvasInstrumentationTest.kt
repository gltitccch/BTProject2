package com.example.btproject2.ui.views

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.models.Person
import com.example.btproject2.ui.activities.FamilyTreeView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Live Android multi-touch instrumentation tests running directly through Android's real
 * [MotionEvent] + [android.view.ScaleGestureDetector] + [android.view.GestureDetector] pipeline
 * on all three interactive family-tree/bloodline canvases.
 *
 * Specifically reproduces the exact real-world bug pattern:
 * 1) 1-finger touch -> 2nd finger down -> 2-finger pinch IN
 * 2) Asymmetric 1-finger lift (Finger 1 lifts first while Finger 2 drifts 70px)
 * 3) Repeated 2-finger pinch OUT + aggressive drag
 */
@RunWith(AndroidJUnit4::class)
class PinchZoomCanvasInstrumentationTest {

    private fun sampleFamily(): List<Person> = listOf(
        Person(id = "p1", firstName = "Arthur", lastName = "Russell", gender = "Male", spouseId = "p2"),
        Person(id = "p2", firstName = "Eleanor", lastName = "Vance", gender = "Female", spouseId = "p1"),
        Person(id = "p3", firstName = "George", lastName = "Russell", gender = "Male", fatherId = "p1", motherId = "p2", spouseId = "p4"),
        Person(id = "p4", firstName = "Clara", lastName = "Hayes", gender = "Female", spouseId = "p3"),
        Person(id = "p5", firstName = "Edward", lastName = "Russell", gender = "Male", fatherId = "p1", motherId = "p2"),
        Person(id = "p6", firstName = "Augustine", lastName = "Russell", gender = "Male", fatherId = "p3", motherId = "p4"),
        Person(id = "p7", firstName = "Beatrice", lastName = "Russell", gender = "Female", fatherId = "p3", motherId = "p4"),
        Person(id = "p8", firstName = "Julian", lastName = "Russell", gender = "Male", fatherId = "p5"),
        Person(id = "p9", firstName = "Aria", lastName = "Russell", gender = "Female", fatherId = "p6"),
        Person(id = "p10", firstName = "Leo", lastName = "Russell", gender = "Male", fatherId = "p6")
    )

    private fun readFloatField(obj: Any, name: String): Float {
        val f = obj.javaClass.getDeclaredField(name)
        f.isAccessible = true
        return f.getFloat(obj)
    }

    /**
     * Dispatches a genuine 2-finger pinch gesture directly into [view.onTouchEvent],
     * including lifting Finger 0 FIRST while Finger 1 drifts (the exact gesture that used to teleport the camera).
     */
    private fun dispatchTwoFingerPinch(
        view: View,
        f0StartX: Float, f0StartY: Float,
        f1StartX: Float, f1StartY: Float,
        f0EndX: Float, f0EndY: Float,
        f1EndX: Float, f1EndY: Float,
        steps: Int = 14,
        driftRemainingDx: Float = 75f,
        driftRemainingDy: Float = -55f
    ) {
        val downTime = SystemClock.uptimeMillis()
        var t = downTime

        fun props(vararg ids: Int): Array<MotionEvent.PointerProperties> =
            ids.map { id ->
                MotionEvent.PointerProperties().apply {
                    this.id = id
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }.toTypedArray()

        fun coords(vararg pts: Pair<Float, Float>): Array<MotionEvent.PointerCoords> =
            pts.map { (x, y) ->
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 1f
                    size = 1f
                }
            }.toTypedArray()

        // 1. Finger 0 DOWN
        val evDown = MotionEvent.obtain(downTime, t, MotionEvent.ACTION_DOWN, 1, props(0), coords(f0StartX to f0StartY), 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(evDown)
        evDown.recycle()

        // 2. Finger 1 POINTER_DOWN
        t += 16L
        val actionPtr1Down = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val evPtrDown = MotionEvent.obtain(downTime, t, actionPtr1Down, 2, props(0, 1), coords(f0StartX to f0StartY, f1StartX to f1StartY), 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(evPtrDown)
        evPtrDown.recycle()

        // 3. Two-finger pinch MOVE frames
        for (i in 1..steps) {
            t += 16L
            val frac = i / steps.toFloat()
            val x0 = f0StartX + (f0EndX - f0StartX) * frac
            val y0 = f0StartY + (f0EndY - f0StartY) * frac
            val x1 = f1StartX + (f1EndX - f1StartX) * frac
            val y1 = f1StartY + (f1EndY - f1StartY) * frac
            val evMove = MotionEvent.obtain(downTime, t, MotionEvent.ACTION_MOVE, 2, props(0, 1), coords(x0 to y0, x1 to y1), 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(evMove)
            evMove.recycle()
        }

        // 4. Asymmetric lift: lift Finger 0 FIRST (pointer index 0) while Finger 1 stays down!
        t += 16L
        val actionPtr0Up = MotionEvent.ACTION_POINTER_UP or (0 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val evPtrUp = MotionEvent.obtain(downTime, t, actionPtr0Up, 2, props(0, 1), coords(f0EndX to f0EndY, f1EndX to f1EndY), 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(evPtrUp)
        evPtrUp.recycle()

        // 5. Remaining Finger 1 drifts right after Finger 0 lifted (4 frames within cooldown)
        for (k in 1..4) {
            t += 16L
            val frac = k / 4f
            val rx = f1EndX + driftRemainingDx * frac
            val ry = f1EndY + driftRemainingDy * frac
            val evDrift = MotionEvent.obtain(downTime, t, MotionEvent.ACTION_MOVE, 1, props(1), coords(rx to ry), 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(evDrift)
            evDrift.recycle()
        }

        // 6. Finger 1 UP
        t += 16L
        val evUp = MotionEvent.obtain(downTime, t, MotionEvent.ACTION_UP, 1, props(1), coords((f1EndX + driftRemainingDx) to (f1EndY + driftRemainingDy)), 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(evUp)
        evUp.recycle()
    }

    @Test
    fun generationBloodlineCanvas_twoFingerPinchInAndOutNeverTeleportsOutsideTree() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val family = sampleFamily()
        val state = requireNotNull(
            GenerationBloodlineExplorerEngine.buildState(
                persons = family,
                anchorId = "p1",
                requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.DESCENDANTS,
                requestedGenDepth = 4
            )
        )

        var camWBefore = 0f
        var camWAfterPinchIn = 0f
        var camXAfterPinchIn = 0f
        var camYAfterPinchIn = 0f
        var camHAfterPinchIn = 0f
        var camWAfterPinchOut = 0f
        var camXAfterPinchOut = 0f
        var camYAfterPinchOut = 0f
        var camHAfterPinchOut = 0f
        var minX = 0f
        var maxX = 0f
        var minY = 0f
        var maxY = 0f

        inst.runOnMainSync {
            val view = GenerationBloodlineCanvasView(ctx)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1350, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, 1080, 1350)
            view.setExplorerState(state, restartAnimation = false)
            view.skipToEnd()

            minX = readFloatField(view, "contentMinX")
            maxX = readFloatField(view, "contentMaxX")
            minY = readFloatField(view, "contentMinY")
            maxY = readFloatField(view, "contentMaxY")

            camWBefore = readFloatField(view, "camW")

            // Pinch IN (spread fingers apart) + lift finger 0 first while finger 1 drifts
            dispatchTwoFingerPinch(
                view,
                f0StartX = 460f, f0StartY = 675f,
                f1StartX = 620f, f1StartY = 675f,
                f0EndX = 160f, f0EndY = 675f,
                f1EndX = 920f, f1EndY = 675f
            )
            camWAfterPinchIn = readFloatField(view, "camW")
            camXAfterPinchIn = readFloatField(view, "camX")
            camYAfterPinchIn = readFloatField(view, "camY")
            camHAfterPinchIn = readFloatField(view, "camH")

            // Aggressive pinch OUT twice
            repeat(2) {
                dispatchTwoFingerPinch(
                    view,
                    f0StartX = 140f, f0StartY = 675f,
                    f1StartX = 940f, f1StartY = 675f,
                    f0EndX = 480f, f0EndY = 675f,
                    f1EndX = 600f, f1EndY = 675f
                )
            }
            camWAfterPinchOut = readFloatField(view, "camW")
            camXAfterPinchOut = readFloatField(view, "camX")
            camYAfterPinchOut = readFloatField(view, "camY")
            camHAfterPinchOut = readFloatField(view, "camH")
        }

        assertTrue("2-finger pinch-in must zoom IN (camW $camWAfterPinchIn < $camWBefore)", camWAfterPinchIn < camWBefore * 0.85f)
        assertTrue(
            "After pinch-in + finger lift, camera must still frame the family tree horizontally",
            (camXAfterPinchIn + camWAfterPinchIn) >= minX && camXAfterPinchIn <= maxX
        )
        assertTrue(
            "After pinch-in + finger lift, camera must still frame the family tree vertically",
            (camYAfterPinchIn + camHAfterPinchIn) >= minY && camYAfterPinchIn <= maxY
        )

        assertTrue("2-finger pinch-out must zoom OUT (camW $camWAfterPinchOut > $camWAfterPinchIn)", camWAfterPinchOut > camWAfterPinchIn * 1.15f)
        assertTrue(
            "After aggressive pinch-out, camera must still frame the family tree horizontally",
            (camXAfterPinchOut + camWAfterPinchOut) >= minX && camXAfterPinchOut <= maxX
        )
        assertTrue(
            "After aggressive pinch-out, camera must still frame the family tree vertically",
            (camYAfterPinchOut + camHAfterPinchOut) >= minY && camYAfterPinchOut <= maxY
        )
    }

    @Test
    fun bloodlineFlowCanvas_twoFingerPinchInAndOutStaysClamped() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val family = sampleFamily()
        val familyMap = family.associateBy { it.id }
        val trace = BloodlineTracer().trace("p1", "p9", familyMap)
        val model = BloodlineFlowGraphBuilder.build(trace, familyMap)

        var scaleBefore = 0f
        var scaleAfterIn = 0f
        var scaleAfterOut = 0f
        var panXAfterIn = 0f
        var panYAfterIn = 0f
        var panXAfterOut = 0f
        var panYAfterOut = 0f

        inst.runOnMainSync {
            val view = BloodlineFlowCanvasView(ctx)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1350, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, 1080, 1350)
            view.setGraph(model, startAtStage = model.stages.lastIndex, autoPlay = false)
            view.fitToScreen()
            // Snap camera immediately for deterministic start state
            val fitScale = readFloatField(view, "targetCamScale")
            val fitX = readFloatField(view, "targetCamPanX")
            val fitY = readFloatField(view, "targetCamPanY")
            view.javaClass.getDeclaredField("cameraScale").apply { isAccessible = true; setFloat(view, fitScale) }
            view.javaClass.getDeclaredField("cameraPanX").apply { isAccessible = true; setFloat(view, fitX) }
            view.javaClass.getDeclaredField("cameraPanY").apply { isAccessible = true; setFloat(view, fitY) }

            scaleBefore = readFloatField(view, "cameraScale")
            dispatchTwoFingerPinch(
                view,
                f0StartX = 460f, f0StartY = 675f,
                f1StartX = 620f, f1StartY = 675f,
                f0EndX = 180f, f0EndY = 675f,
                f1EndX = 900f, f1EndY = 675f
            )
            scaleAfterIn = readFloatField(view, "cameraScale")
            panXAfterIn = readFloatField(view, "cameraPanX")
            panYAfterIn = readFloatField(view, "cameraPanY")

            dispatchTwoFingerPinch(
                view,
                f0StartX = 160f, f0StartY = 675f,
                f1StartX = 920f, f1StartY = 675f,
                f0EndX = 470f, f0EndY = 675f,
                f1EndX = 610f, f1EndY = 675f
            )
            scaleAfterOut = readFloatField(view, "cameraScale")
            panXAfterOut = readFloatField(view, "cameraPanX")
            panYAfterOut = readFloatField(view, "cameraPanY")
        }

        assertTrue("BloodlineFlow pinch-in must zoom IN ($scaleAfterIn > $scaleBefore)", scaleAfterIn > scaleBefore * 1.15f)
        assertTrue("BloodlineFlow pinch-out must zoom OUT ($scaleAfterOut < $scaleAfterIn)", scaleAfterOut < scaleAfterIn * 0.90f)
        assertTrue("BloodlineFlow pan must remain finite and non-escaped", panXAfterIn.isFinite() && panYAfterIn.isFinite() && abs(panXAfterOut) < 5000f && abs(panYAfterOut) < 5000f)
    }

    @Test
    fun familyTreeView_twoFingerPinchInAndOutStaysClampedToRealNodes() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val family = sampleFamily()

        var scaleBefore = 0f
        var scaleAfterIn = 0f
        var scaleAfterOut = 0f
        var overlapsAfterIn = false
        var overlapsAfterOut = false

        inst.runOnMainSync {
            val view = FamilyTreeView(ctx)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, 1080, 1600)
            view.setPersons(family)
            view.resetView()

            @Suppress("UNCHECKED_CAST")
            val posMap = view.javaClass.getDeclaredField("posMap").let {
                it.isAccessible = true
                it.get(view) as Map<String, android.graphics.PointF>
            }
            val nodeMinX = posMap.values.minOf { it.x }
            val nodeMaxX = posMap.values.maxOf { it.x }
            val nodeMinY = posMap.values.minOf { it.y }
            val nodeMaxY = posMap.values.maxOf { it.y }

            scaleBefore = readFloatField(view, "scaleFactor")

            dispatchTwoFingerPinch(
                view,
                f0StartX = 460f, f0StartY = 800f,
                f1StartX = 620f, f1StartY = 800f,
                f0EndX = 160f, f0EndY = 800f,
                f1EndX = 920f, f1EndY = 800f
            )
            scaleAfterIn = readFloatField(view, "scaleFactor")
            val visL1 = view.toCanvasX(0f)
            val visR1 = view.toCanvasX(1080f)
            val visT1 = view.toCanvasY(0f)
            val visB1 = view.toCanvasY(1600f)
            overlapsAfterIn = (visR1 >= nodeMinX && visL1 <= nodeMaxX && visB1 >= nodeMinY && visT1 <= nodeMaxY)

            repeat(2) {
                dispatchTwoFingerPinch(
                    view,
                    f0StartX = 140f, f0StartY = 800f,
                    f1StartX = 940f, f1StartY = 800f,
                    f0EndX = 480f, f0EndY = 800f,
                    f1EndX = 600f, f1EndY = 800f
                )
            }
            scaleAfterOut = readFloatField(view, "scaleFactor")
            val visL2 = view.toCanvasX(0f)
            val visR2 = view.toCanvasX(1080f)
            val visT2 = view.toCanvasY(0f)
            val visB2 = view.toCanvasY(1600f)
            overlapsAfterOut = (visR2 >= nodeMinX && visL2 <= nodeMaxX && visB2 >= nodeMinY && visT2 <= nodeMaxY)
        }

        assertTrue("FamilyTreeView pinch-in must zoom IN ($scaleAfterIn > $scaleBefore)", scaleAfterIn > scaleBefore * 1.15f)
        assertTrue("FamilyTreeView pinch-out must zoom OUT ($scaleAfterOut < $scaleAfterIn)", scaleAfterOut < scaleAfterIn * 0.90f)
        assertTrue("FamilyTreeView must frame real family members after pinch-in + asymmetric lift", overlapsAfterIn)
        assertTrue("FamilyTreeView must frame real family members after aggressive pinch-out", overlapsAfterOut)
    }
}
