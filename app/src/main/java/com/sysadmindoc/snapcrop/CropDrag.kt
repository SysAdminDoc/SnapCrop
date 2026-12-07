package com.sysadmindoc.snapcrop

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How much of the finger's movement a handle takes in precision mode. */
internal const val PRECISION_DRAG_SCALE = 0.25f

/** A crop window in image pixels. */
internal data class CropBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * One finger drag of a crop handle.
 *
 * The finger's position is kept in unrounded image pixels, apart from the box the editor shows.
 * Rounding and guide snapping shape what is shown and are never written back, so a slow drag keeps
 * every fraction of a pixel and an edge resting on a guide (the image border is one) leaves it as
 * soon as the finger moves. Adding each event's rounded movement to the snapped edge, as the editor
 * used to, pulled a slow edge back to its guide on every event.
 */
internal class CropDragSession(
    private val handle: DragHandle,
    private val imageWidth: Int,
    private val imageHeight: Int,
) {
    private var left = 0f
    private var top = 0f
    private var right = 0f
    private var bottom = 0f
    private var minWidth = 1f
    private var minHeight = 1f
    private var middleX = 0f
    private var middleY = 0f
    private var shown: CropBox? = null
    private var snapping = false
    private val guidesX = GuideAxis(imageWidth)
    private val guidesY = GuideAxis(imageHeight)

    private val movesLeft = handle == DragHandle.LEFT || handle == DragHandle.TOP_LEFT || handle == DragHandle.BOTTOM_LEFT
    private val movesRight = handle == DragHandle.RIGHT || handle == DragHandle.TOP_RIGHT || handle == DragHandle.BOTTOM_RIGHT
    private val movesTop = handle == DragHandle.TOP || handle == DragHandle.TOP_LEFT || handle == DragHandle.TOP_RIGHT
    private val movesBottom = handle == DragHandle.BOTTOM || handle == DragHandle.BOTTOM_LEFT || handle == DragHandle.BOTTOM_RIGHT
    private val dragsOneEdge = handle == DragHandle.TOP || handle == DragHandle.BOTTOM || handle == DragHandle.LEFT || handle == DragHandle.RIGHT

    /**
     * Moves the handle by [dx], [dy] image pixels and returns the box to show. [current] is the box
     * the editor shows now: the drag restarts from it when something else has changed it. [ratio] is
     * the locked width / height, or null for a free crop. Guides only pull on a free crop.
     */
    fun drag(current: CropBox, dx: Float, dy: Float, ratio: Float?, snapToGuides: Boolean): CropBox {
        if (handle == DragHandle.NONE) return current
        // Guides switching off mid-drag also restarts it, so an edge held by a guide stays where it is.
        if (current != shown || (snapping && !snapToGuides)) restartFrom(current)
        snapping = snapToGuides
        val box = when {
            handle == DragHandle.CENTER -> moveWindow(current, dx, dy)
            ratio != null && dragsOneEdge -> {
                moveEdges(dx, dy)
                followEdge(ratio)
                edgeRatioBox(ratio)
            }
            ratio != null -> {
                moveEdges(dx, dy)
                fitRatio(ratio)
                ratioBox(ratio)
            }
            else -> {
                moveEdges(dx, dy)
                freeBox(snapToGuides)
            }
        }
        shown = box
        return box
    }

    private fun restartFrom(current: CropBox) {
        left = current.left.toFloat()
        top = current.top.toFloat()
        right = current.right.toFloat()
        bottom = current.bottom.toFloat()
        // A crop already under the usual minimum (a tiny image) keeps its size instead of jumping.
        minWidth = min(MIN_CROP_SIZE, current.width).coerceAtLeast(1).toFloat()
        minHeight = min(MIN_CROP_SIZE, current.height).coerceAtLeast(1).toFloat()
        middleX = (left + right) / 2f
        middleY = (top + bottom) / 2f
        guidesX.startAt(if (movesLeft) current.left else current.right)
        guidesY.startAt(if (movesTop) current.top else current.bottom)
    }

    private fun moveWindow(current: CropBox, dx: Float, dy: Float): CropBox {
        val width = current.width
        val height = current.height
        left = clamp(left + dx, 0f, (imageWidth - width).toFloat())
        top = clamp(top + dy, 0f, (imageHeight - height).toFloat())
        val l = clamp(left.roundToInt(), 0, imageWidth - width)
        val t = clamp(top.roundToInt(), 0, imageHeight - height)
        return CropBox(l, t, l + width, t + height)
    }

    private fun moveEdges(dx: Float, dy: Float) {
        if (movesLeft) left = clamp(left + dx, 0f, right - minWidth)
        if (movesRight) right = clamp(right + dx, left + minWidth, imageWidth.toFloat())
        if (movesTop) top = clamp(top + dy, 0f, bottom - minHeight)
        if (movesBottom) bottom = clamp(bottom + dy, top + minHeight, imageHeight.toFloat())
    }

    private fun freeBox(snapToGuides: Boolean): CropBox {
        var l = left.roundToInt()
        var t = top.roundToInt()
        var r = right.roundToInt()
        var b = bottom.roundToInt()
        if (snapToGuides) {
            if (movesLeft) l = guidesX.snap(left, 0, r - minWidth.toInt())
            if (movesRight) r = guidesX.snap(right, l + minWidth.toInt(), imageWidth)
            if (movesTop) t = guidesY.snap(top, 0, b - minHeight.toInt())
            if (movesBottom) b = guidesY.snap(bottom, t + minHeight.toInt(), imageHeight)
        }
        return CropBox(l, t, r, b)
    }

    /**
     * A single edge under a locked ratio: the dragged edge sets that side's length and the other side
     * follows, spread around where the crop's middle was when the drag began and kept inside the
     * image. Trimming the box the way a corner drag does can only shrink it, so an edge dragged
     * outward used to do nothing.
     */
    private fun followEdge(ratio: Float) {
        if (movesTop || movesBottom) {
            val room = if (movesTop) bottom else imageHeight - top
            val tallest = min(room, imageWidth / ratio)
            val height = clamp(bottom - top, min(max(minHeight, minWidth / ratio), tallest), tallest)
            if (movesTop) top = bottom - height else bottom = top + height
            val width = height * ratio
            left = clamp(middleX - width / 2f, 0f, imageWidth - width)
            right = left + width
        } else {
            val room = if (movesLeft) right else imageWidth - left
            val widest = min(room, imageHeight * ratio)
            val width = clamp(right - left, min(max(minWidth, minHeight * ratio), widest), widest)
            if (movesLeft) left = right - width else right = left + width
            val height = width / ratio
            top = clamp(middleY - height / 2f, 0f, imageHeight - height)
            bottom = top + height
        }
    }

    private fun edgeRatioBox(ratio: Float): CropBox {
        if (movesTop || movesBottom) {
            val t = top.roundToInt()
            val b = bottom.roundToInt()
            val width = ((b - t) * ratio).roundToInt().coerceIn(1, imageWidth)
            val l = clamp((middleX - width / 2f).roundToInt(), 0, imageWidth - width)
            return CropBox(l, t, l + width, b)
        }
        val l = left.roundToInt()
        val r = right.roundToInt()
        val height = ((r - l) / ratio).roundToInt().coerceIn(1, imageHeight)
        val t = clamp((middleY - height / 2f).roundToInt(), 0, imageHeight - height)
        return CropBox(l, t, r, t + height)
    }

    /** Trims the finger's box to [ratio] from the dragged side. */
    private fun fitRatio(ratio: Float) {
        val width = right - left
        val height = bottom - top
        if (width / height > ratio) {
            val target = max(height * ratio, minWidth)
            if (movesLeft) left = max(right - target, 0f) else right = min(left + target, imageWidth.toFloat())
        } else {
            val target = max(width / ratio, minHeight)
            if (movesTop) top = max(bottom - target, 0f) else bottom = min(top + target, imageHeight.toFloat())
        }
    }

    /** The whole-pixel box for a locked ratio: rounding each edge alone can leave it a pixel off. */
    private fun ratioBox(ratio: Float): CropBox {
        var l = left.roundToInt()
        var t = top.roundToInt()
        var r = right.roundToInt()
        var b = bottom.roundToInt()
        val width = r - l
        val height = b - t
        if (width.toFloat() / height > ratio) {
            val target = (height * ratio).toInt().coerceAtLeast(minWidth.toInt())
            if (movesLeft) l = (r - target).coerceAtLeast(0) else r = (l + target).coerceAtMost(imageWidth)
        } else {
            val target = (width / ratio).toInt().coerceAtLeast(minHeight.toInt())
            if (movesTop) t = (b - target).coerceAtLeast(0) else b = (t + target).coerceAtMost(imageHeight)
        }
        return CropBox(l, t, r, b)
    }

    /** The snap guides along one axis: both borders, the quarters, the thirds and the middle. */
    private class GuideAxis(size: Int) {
        private val reach = (size * 0.015f).toInt().coerceAtLeast(4)
        private val guides = intArrayOf(0, size / 4, size / 3, size / 2, size * 2 / 3, size * 3 / 4, size)

        // The guide the dragged edge started on or beside. It stays off until the finger has left its
        // reach, so an edge can be set a few pixels away from a guide.
        private var resting: Int? = null

        fun startAt(edge: Int) {
            resting = nearest(edge)
        }

        fun snap(raw: Float, lowest: Int, highest: Int): Int {
            val rounded = raw.roundToInt()
            resting?.let { if (abs(raw - it) <= reach) return rounded }
            resting = null
            val guide = nearest(rounded) ?: return rounded
            return if (guide in lowest..highest) guide else rounded
        }

        private fun nearest(value: Int): Int? {
            var best: Int? = null
            for (guide in guides) {
                val distance = abs(value - guide)
                if (distance <= reach && (best == null || distance < abs(value - best))) best = guide
            }
            return best
        }
    }

    private companion object {
        const val MIN_CROP_SIZE = 50

        // coerceIn throws on an empty range, which a crop narrower than the minimum used to hit.
        fun clamp(value: Float, lowest: Float, highest: Float): Float = if (highest < lowest) lowest else value.coerceIn(lowest, highest)

        fun clamp(value: Int, lowest: Int, highest: Int): Int = if (highest < lowest) lowest else value.coerceIn(lowest, highest)
    }
}

/**
 * Precision mode for edge and corner drags. Once the finger has stayed within [stillRadius] of one
 * spot for [holdMillis], the rest of the drag moves the handle at [PRECISION_DRAG_SCALE] of the
 * finger's speed. Times are pointer event uptimes.
 *
 * The hold used to be counted from the start of the drag, whatever the finger was doing, so every
 * drag longer than the hold time dropped to quarter speed part way.
 */
internal class PrecisionHold(
    x: Float,
    y: Float,
    uptimeMillis: Long,
    private val stillRadius: Float,
    private val holdMillis: Long = 800L,
) {
    private var anchorX = x
    private var anchorY = y
    private var anchorTime = uptimeMillis

    var engaged = false
        private set

    /** Takes one pointer position. True at the moment precision mode switches on. */
    fun sample(x: Float, y: Float, uptimeMillis: Long): Boolean {
        if (engaged) return false
        if (hypot(x - anchorX, y - anchorY) > stillRadius) {
            anchorX = x
            anchorY = y
            anchorTime = uptimeMillis
            return false
        }
        if (uptimeMillis - anchorTime < holdMillis) return false
        engaged = true
        return true
    }

    /** How much longer the finger has to stay put, counted from [uptimeMillis]. Null once precision mode is on. */
    fun millisUntilEngaged(uptimeMillis: Long): Long? =
        if (engaged) null else (anchorTime + holdMillis - uptimeMillis).coerceAtLeast(1L)

    /** The wait from [millisUntilEngaged] ran out with no pointer event: a still finger sends none. */
    fun engage() {
        engaged = true
    }
}
