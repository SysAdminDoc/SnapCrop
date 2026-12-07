package com.sysadmindoc.snapcrop

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.min

/**
 * Issue #5: crop handles stuck or fell behind a slow finger. An edge resting on a snap guide (the
 * image border is one) was pulled back on every touch event, every drag dropped to quarter speed
 * 0.8 s after it started, and each event's movement was rounded to whole pixels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w420dp-h900dp-mdpi")
class EditorCropDragTest {
    @get:Rule
    val compose = createComposeRule()

    private var draftProvider: (() -> EditorDraft)? = null
    private var rootView: android.view.View? = null

    @Test
    fun slowDragMovesAnEdgeOffTheImageBorder() {
        val canvas = open(Rect(0, 0, 400, 800))
        val fit = fit(canvas)

        // Half a pixel per event: every step is far inside the border's snap distance.
        canvas.performTouchInput { drag(Offset(fit.x(200), fit.y(800) - 6f), Offset(0f, -100f), steps = 200) }

        val crop = crop()
        assertFollowed((800 - crop.bottom) * fit.scale, 100f)
        assertEquals("only the bottom edge moved", Rect(0, 0, 400, crop.bottom), crop)
    }

    @Test
    fun slowDragMovesAnEdgeOffAGuideLine() {
        // 600 is the three-quarter guide of an 800 px tall image.
        val canvas = open(Rect(0, 0, 400, 600))
        val fit = fit(canvas)

        canvas.performTouchInput { drag(Offset(fit.x(200), fit.y(600)), Offset(0f, 60f), steps = 120) }

        assertFollowed((crop().bottom - 600) * fit.scale, 60f)
    }

    @Test
    fun slowWindowMoveKeepsUpWithTheFinger() {
        val canvas = open(Rect(50, 100, 350, 500))
        val fit = fit(canvas)

        canvas.performTouchInput { drag(Offset(fit.x(200), fit.y(300)), Offset(0f, 60f), steps = 300) }

        val crop = crop()
        assertFollowed((crop.top - 100) * fit.scale, 60f)
        assertEquals("the window kept its place across and its size", Rect(50, crop.top, 350, crop.top + 400), crop)
    }

    @Test
    fun aLongDragIsNotSlowedPartWay() {
        val canvas = open(Rect(0, 0, 400, 780))
        val fit = fit(canvas)
        val step = Offset(0f, -5f)

        canvas.performTouchInput {
            down(Offset(fit.x(200), fit.y(780)))
            repeat(6) { moveBy(step) }
        }
        // The drag used to be timed with the wall clock, so let more than 0.8 s of real time pass.
        Thread.sleep(900)
        canvas.performTouchInput {
            repeat(18) { moveBy(step) }
            up()
        }

        assertFollowed((780 - crop().bottom) * fit.scale, 120f)
    }

    @Test
    fun holdingAnEdgeStillSwitchesToPrecisionMode() {
        val canvas = open(Rect(0, 0, 400, 500))
        val fit = fit(canvas)
        val step = Offset(0f, -5f)

        canvas.performTouchInput {
            down(Offset(fit.x(200), fit.y(500)))
            repeat(6) { moveBy(step) }
            advanceEventTime(900)
            repeat(8) { moveBy(step) }
            up()
        }

        // 30 px at full speed (less the touch slop), then 40 px at a quarter of the finger's speed.
        val moved = (500 - crop().bottom) * fit.scale
        assertTrue("edge moved $moved px: 30 px before the hold and 40 px after it", moved in 22f..48f)
    }

    @Test
    fun draggingAnEdgeOfATinyImageKeepsTheCropInsideIt() {
        val canvas = open(Rect(0, 0, 40, 40), whiteTestBitmap(40, 40))
        val fit = fit(canvas, 40, 40)

        canvas.performTouchInput { drag(Offset(fit.x(0) + 4f, fit.y(20)), Offset(30f, 0f), steps = 6) }

        val crop = crop()
        assertTrue("crop $crop stays inside the 40 px image", crop.left >= 0 && crop.top >= 0 && crop.right <= 40 && crop.bottom <= 40)
        assertTrue("crop $crop is not empty", crop.width() >= 1 && crop.height() >= 1)
    }

    @Test
    fun anEdgeHandleGrowsARatioLockedCrop() {
        val canvas = open(Rect(100, 300, 300, 500))
        compose.onAllNodes(hasText("1:1") and hasClickAction()).onFirst().performClick()
        compose.waitForIdle()
        assertEquals("the square crop is unchanged by the 1:1 lock", Rect(100, 300, 300, 500), crop())
        val fit = fit(canvas)

        canvas.performTouchInput { drag(Offset(fit.x(200), fit.y(300)), Offset(0f, -50f), steps = 10) }

        val crop = crop()
        assertFollowed((300 - crop.top) * fit.scale, 50f)
        assertEquals("the bottom edge stayed put", 500, crop.bottom)
        assertEquals("the crop is still square: $crop", crop.width(), crop.height())
        assertTrue("the crop grew about its middle: $crop", abs((crop.left + crop.right) / 2 - 200) <= 1)
    }

    /** Where the editor draws the image: fitted inside the canvas and centred. */
    private class Fit(val scale: Float, val ox: Float, val oy: Float) {
        fun x(imageX: Int) = ox + imageX * scale
        fun y(imageY: Int) = oy + imageY * scale
    }

    private fun fit(canvas: SemanticsNodeInteraction, imageWidth: Int = 400, imageHeight: Int = 800): Fit {
        val size = canvas.fetchSemanticsNode().size
        assertTrue("canvas big enough for the gestures: $size", size.width >= 300 && size.height >= 300)
        val scale = min(size.width / imageWidth.toFloat(), size.height / imageHeight.toFloat())
        return Fit(scale, (size.width - imageWidth * scale) / 2f, (size.height - imageHeight * scale) / 2f)
    }

    private fun open(crop: Rect, bitmap: Bitmap = whiteTestBitmap()): SemanticsNodeInteraction {
        compose.hostEditor(
            bitmap = bitmap,
            cropRect = mutableStateOf(crop),
            registerStateProvider = { draftProvider = it },
            onRootView = { rootView = it },
        )
        compose.waitForIdle()
        // The editor works out where the image sits while it draws, and Robolectric never draws on
        // its own: without this every touch is mapped as if the image were unscaled at the origin.
        compose.runOnIdle {
            val view = rootView!!
            view.draw(android.graphics.Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
        }
        compose.waitForIdle()
        assertEquals("the editor opened on the test crop", crop, crop())
        return compose.onNodeWithContentDescription("Editor canvas")
    }

    private fun crop(): Rect = compose.runOnIdle { draftProvider!!().crop }

    private fun TouchInjectionScope.drag(start: Offset, total: Offset, steps: Int) {
        down(start)
        repeat(steps) { moveBy(total / steps.toFloat()) }
        up()
    }

    /**
     * The edge went where the finger went. The touch slop is lost before a drag starts, and a snap
     * guide near the end can pull the edge a few pixels either way.
     */
    private fun assertFollowed(movedPx: Float, fingerPx: Float) {
        assertTrue("edge moved $movedPx px under a $fingerPx px drag", movedPx in (fingerPx - 22f)..(fingerPx + 12f))
    }
}
