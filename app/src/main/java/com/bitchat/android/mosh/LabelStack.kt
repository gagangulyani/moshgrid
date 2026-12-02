package com.bitchat.android.mosh

/**
 * Name labels on the compass and the map: two friends at the same spot would draw one label on top
 * of the other. Each label keeps its place unless it would cover one already placed; then it moves
 * down a row at a time until it is clear.
 */
object LabelStack {
    /** For each label's top-left point (in order), how many rows down to draw it. */
    fun rows(points: List<Pair<Float, Float>>, width: Float, height: Float): List<Int> {
        val placed = ArrayList<Pair<Float, Float>>()
        return points.map { (x, y) ->
            var row = 0
            while (placed.any { (px, py) -> Math.abs(px - x) < width && Math.abs(py - (y + row * height)) < height }) row++
            placed += x to (y + row * height)
            row
        }
    }
}
