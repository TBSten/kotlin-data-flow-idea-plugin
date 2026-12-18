package me.tbsten.kotlindataflow.ui

import kotlin.math.exp
import kotlin.math.roundToInt

/** The zoom rules of the graph view, kept free of Compose so that plain unit tests cover them. */
object FlowGraphZoom {
    const val MIN = 0.25f
    const val MAX = 3f

    /** What the +/- buttons step through. 1.0 is in the list so that 100% is always reachable. */
    val levels: List<Float> = listOf(MIN, 0.33f, 0.5f, 0.67f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f, MAX)

    private const val EPSILON = 0.001f

    /** Per wheel notch (scrollDelta of 1), the zoom changes by this factor in the exponent. */
    private const val WHEEL_SENSITIVITY = 0.1f

    fun clamp(zoom: Float): Float = zoom.coerceIn(MIN, MAX)

    /** The next level above [zoom]; [MAX] when there is none. */
    fun zoomIn(zoom: Float): Float = levels.firstOrNull { it > zoom + EPSILON } ?: MAX

    /** The next level below [zoom]; [MIN] when there is none. */
    fun zoomOut(zoom: Float): Float = levels.lastOrNull { it < zoom - EPSILON } ?: MIN

    /**
     * The zoom at which the whole content fits the viewport. Never above 100%: fitting a small graph
     * should not blow its nodes up.
     */
    fun fit(contentWidth: Float, contentHeight: Float, viewportWidth: Float, viewportHeight: Float): Float {
        if (contentWidth <= 0f || contentHeight <= 0f || viewportWidth <= 0f || viewportHeight <= 0f) return 1f
        return minOf(1f, viewportWidth / contentWidth, viewportHeight / contentHeight).coerceIn(MIN, MAX)
    }

    /** Smooth zoom for a Ctrl/Cmd + wheel: a negative [scrollDelta] (wheel up) zooms in. */
    fun byWheel(zoom: Float, scrollDelta: Float): Float = clamp(zoom * exp(-scrollDelta * WHEEL_SENSITIVITY))

    fun percent(zoom: Float): String = "${(zoom * 100).roundToInt()}%"
}
