package me.tbsten.kotlindataflow.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * The zoom of the graph view, held outside the Composable so that it survives re-analysis (switching
 * To/From Here keeps the zoom) and so that IDE actions can drive it as well as the toolbar buttons.
 */
@Stable
class FlowGraphZoomState(initialZoom: Float = 1f) {

    var zoom: Float by mutableFloatStateOf(FlowGraphZoom.clamp(initialZoom))
        private set

    /** Bumped by [requestFit]; the view reacts because only it knows the viewport size. */
    var fitRequest: Int by mutableIntStateOf(0)
        private set

    fun zoomIn() { zoom = FlowGraphZoom.zoomIn(zoom) }

    fun zoomOut() { zoom = FlowGraphZoom.zoomOut(zoom) }

    fun reset() { zoom = 1f }

    fun zoomBy(wheelDelta: Float) { zoom = FlowGraphZoom.byWheel(zoom, wheelDelta) }

    fun set(newZoom: Float) { zoom = FlowGraphZoom.clamp(newZoom) }

    fun requestFit() { fitRequest++ }
}
