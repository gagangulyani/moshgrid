package com.bitchat.android.mosh

/**
 * Name labels on the compass and the map: two friends at the same spot would draw one label on top
 * of the other. Each label keeps its place unless it would cover one already placed; then it moves
 * down a row at a time until it is clear.
 */
object LabelStack {
    /**
     * For each label's top-left point (in order), how many rows down to draw it; -1 when it would move more than
     * [maxRows] (too far from its face to tell whose it is): that label isn't drawn and takes no room.
     */
    fun rows(points: List<Pair<Float, Float>>, width: Float, height: Float, maxRows: Int = Int.MAX_VALUE): List<Int> {
        val placed = ArrayList<Pair<Float, Float>>()
        return points.map { (x, y) ->
            var row = 0
            while (placed.any { (px, py) -> Math.abs(px - x) < width && Math.abs(py - (y + row * height)) < height }) row++
            if (row > maxRows) return@map -1
            placed += x to (y + row * height)
            row
        }
    }
}
