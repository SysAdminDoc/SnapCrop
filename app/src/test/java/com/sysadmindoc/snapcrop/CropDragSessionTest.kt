package com.sysadmindoc.snapcrop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Issue #5: the crop handle maths behind a drag, on the reporter's 1008 x 2244 screenshot. Its
 * guides reach 15 px across and 33 px down (1.5% of each side).
 */
class CropDragSessionTest {
    @Test
    fun slowDragKeepsEveryFractionOfAPixel() {
        val session = CropDragSession(DragHandle.BOTTOM, W, H)
        var box = CropBox(0, 0, W, 1300)

        repeat(400) { box = session.drag(box, 0f, -0.25f, null, snapToGuides = true) }

        assertEquals(CropBox(0, 0, W, 1200), box)
    }

    @Test
    fun edgeLeavesTheImageBorderUnderASlowFinger() {
        val session = CropDragSession(DragHandle.BOTTOM, W, H)
        var box = CropBox(0, 0, W, H)

        box = session.drag(box, 0f, -1f, null, snapToGuides = true)
        assertEquals("the first pixel of movement shows", H - 1, box.bottom)
        repeat(99) { box = session.drag(box, 0f, -1f, null, snapToGuides = true) }

        assertEquals(CropBox(0, 0, W, H - 100), box)
    }

    @Test
    fun edgeLeavesAGuideLineInEitherDirection() {
        val guide = H * 3 / 4
        for (step in listOf(1f, -1f)) {
            val session = CropDragSession(DragHandle.BOTTOM, W, H)
            var box = CropBox(0, 0, W, guide)

            repeat(20) { box = session.drag(box, 0f, step, null, snapToGuides = true) }

            assertEquals(guide + (20 * step).toInt(), box.bottom)
        }
    }

    @Test
    fun edgeSnapsToAGuideItReachesAndLetsGoPastItsReach() {
        val session = CropDragSession(DragHandle.BOTTOM, W, H)
        var box = CropBox(0, 0, W, 1600)

        box = session.drag(box, 0f, 40f, null, snapToGuides = true)
        assertEquals("43 px short of the 1683 guide", 1640, box.bottom)
        box = session.drag(box, 0f, 20f, null, snapToGuides = true)
        assertEquals("23 px short: inside its reach", 1683, box.bottom)
        box = session.drag(box, 0f, 40f, null, snapToGuides = true)
        assertEquals("17 px past: still inside", 1683, box.bottom)
        box = session.drag(box, 0f, 20f, null, snapToGuides = true)
        assertEquals("37 px past: free again, under the finger", 1720, box.bottom)
    }

    @Test
    fun switchingGuidesOffLeavesASnappedEdgeWhereItIs() {
        val session = CropDragSession(DragHandle.BOTTOM, W, H)
        var box = CropBox(0, 0, W, 1600)
        box = session.drag(box, 0f, 60f, null, snapToGuides = true)
        assertEquals(1683, box.bottom)

        box = session.drag(box, 0f, -1f, null, snapToGuides = false)
        assertEquals("no jump back to the finger's 1660", 1682, box.bottom)
        repeat(4) { box = session.drag(box, 0f, -0.25f, null, snapToGuides = false) }
        assertEquals(1681, box.bottom)
    }

    @Test
    fun windowMoveFollowsASlowFingerAndKeepsItsSize() {
        val session = CropDragSession(DragHandle.CENTER, W, H)
        var box = CropBox(100, 200, 500, 900)

        repeat(300) { box = session.drag(box, 0.3f, 0.3f, null, snapToGuides = true) }
        assertEquals(CropBox(190, 290, 590, 990), box)

        repeat(10) { box = session.drag(box, 400f, 400f, null, snapToGuides = true) }
        assertEquals("stopped in the corner", CropBox(W - 400, H - 700, W, H), box)
        box = session.drag(box, -5f, -5f, null, snapToGuides = true)
        assertEquals("turns back at once", CropBox(W - 405, H - 705, W - 5, H - 5), box)
    }

    @Test
    fun edgeStopsAtTheBorderAndTurnsBackAtOnce() {
        val session = CropDragSession(DragHandle.LEFT, W, H)
        var box = CropBox(300, 0, W, H)

        box = session.drag(box, -900f, 0f, null, snapToGuides = false)
        assertEquals(0, box.left)
        box = session.drag(box, 7f, 0f, null, snapToGuides = false)
        assertEquals(7, box.left)
    }

    @Test
    fun edgeStopsFiftyPixelsFromTheOppositeEdge() {
        val session = CropDragSession(DragHandle.TOP, W, H)
        var box = CropBox(0, 500, W, 900)

        box = session.drag(box, 0f, 2000f, null, snapToGuides = false)
        assertEquals(850, box.top)
        box = session.drag(box, 0f, -10f, null, snapToGuides = false)
        assertEquals(840, box.top)
    }

    @Test
    fun lockedRatioKeepsItsShapeOnASlowCornerDrag() {
        val session = CropDragSession(DragHandle.BOTTOM_RIGHT, W, H)
        var box = CropBox(100, 100, 600, 600)

        repeat(200) { box = session.drag(box, 0.25f, 0.25f, 1f, snapToGuides = true) }
        assertEquals(CropBox(100, 100, 650, 650), box)

        repeat(10) { box = session.drag(box, -10f, 0f, 1f, snapToGuides = true) }
        assertEquals("pulling one side in shrinks the square", CropBox(100, 100, 550, 550), box)
    }

    @Test
    fun lockedRatioShowsWholePixelBoxesOfThatRatio() {
        val session = CropDragSession(DragHandle.TOP_LEFT, W, H)
        var box = CropBox(400, 600, 800, 900)

        repeat(150) {
            box = session.drag(box, -0.7f, -0.7f, 4f / 3f, snapToGuides = true)
            assertTrue("4:3 box, got ${box.width} x ${box.height}", abs(box.width - box.height * 4f / 3f) < 1.5f)
            assertEquals("the far corner stays put", 800 to 900, box.right to box.bottom)
        }
        assertTrue("the box grew with the finger: $box", box.height in 370..380)
    }

    @Test
    fun edgeHandleGrowsAndShrinksALockedCropAboutItsMiddle() {
        val session = CropDragSession(DragHandle.TOP, W, H)
        var box = CropBox(300, 1000, 700, 1400)

        repeat(100) { box = session.drag(box, 0f, -1f, 1f, snapToGuides = true) }
        assertEquals("100 px taller, so 50 px wider on each side", CropBox(250, 900, 750, 1400), box)

        repeat(300) { box = session.drag(box, 0f, 1f, 1f, snapToGuides = true) }
        assertEquals("200 px shorter than it started", CropBox(400, 1200, 600, 1400), box)
    }

    @Test
    fun lockedEdgeDragStaysInsideTheImage() {
        // A 2:1 crop against the left border: growing it slides the box right instead of off the image.
        val session = CropDragSession(DragHandle.BOTTOM, W, H)
        var box = CropBox(0, 100, 400, 300)

        box = session.drag(box, 0f, 100f, 2f, snapToGuides = true)
        assertEquals(CropBox(0, 100, 600, 400), box)

        box = session.drag(box, 0f, 5000f, 2f, snapToGuides = true)
        assertEquals("as wide as the image, and no taller than that allows", CropBox(0, 100, W, 604), box)
        box = session.drag(box, 0f, -4f, 2f, snapToGuides = true)
        assertEquals("turns back at once", CropBox(0, 100, W - 8, 600), box)
    }

    @Test
    fun lockedSideEdgeSetsTheHeight() {
        val session = CropDragSession(DragHandle.RIGHT, W, H)
        var box = CropBox(100, 1000, 500, 1300)

        box = session.drag(box, 200f, 0f, 4f / 3f, snapToGuides = true)

        assertEquals("600 wide makes it 450 tall around the same middle", CropBox(100, 925, 700, 1375), box)
    }

    @Test
    fun cropUnderTheMinimumSizeNeitherThrowsNorJumps() {
        val tiny = CropDragSession(DragHandle.LEFT, 40, 40)
        assertEquals(CropBox(0, 0, 40, 40), tiny.drag(CropBox(0, 0, 40, 40), 5f, 0f, null, snapToGuides = true))

        val narrow = CropDragSession(DragHandle.RIGHT, W, H)
        var box = CropBox(200, 200, 230, 400)
        box = narrow.drag(box, 10f, 0f, null, snapToGuides = false)
        assertEquals(240, box.right)
        box = narrow.drag(box, -30f, 0f, null, snapToGuides = false)
        assertEquals("it can't get narrower than it started", 230, box.right)
    }

    private companion object {
        const val W = 1008
        const val H = 2244
    }
}
