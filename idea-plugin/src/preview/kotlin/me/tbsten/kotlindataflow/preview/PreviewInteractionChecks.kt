@file:OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)

package me.tbsten.kotlindataflow.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.use
import me.tbsten.kotlindataflow.graph.FlowNode
import me.tbsten.kotlindataflow.graph.NodeRole
import me.tbsten.kotlindataflow.ui.DataFlowUiState
import me.tbsten.kotlindataflow.ui.FlowGraphZoom
import me.tbsten.kotlindataflow.ui.FlowGraphZoomState
import me.tbsten.kotlindataflow.ui.KotlinDataFlowToolWindowContent
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.intui.standalone.theme.IntUiTheme

/**
 * Drives the real UI with pointer events in a headless scene: the zoom toolbar, Ctrl + wheel and
 * clicking a node while zoomed. The screenshots show what it looks like; this shows it works.
 *
 * Coordinates assume the scene below (900 px wide, density 1): the toolbar sits at the right edge of
 * the content, so its buttons are measured from there. If the layout above the graph changes, these
 * checks fail loudly and the numbers are the thing to update.
 */
internal object PreviewInteractionChecks {
    private const val WIDTH = 900
    private const val HEIGHT = 300
    private const val TOOLBAR_Y = 120f
    private const val CONTENT_RIGHT = WIDTH - 12f // the tool window content has 12dp of padding
    private val zoomOutButton = Offset(CONTENT_RIGHT - 111f, TOOLBAR_Y)
    private val percentLabel = Offset(CONTENT_RIGHT - 76f, TOOLBAR_Y)
    private val zoomInButton = Offset(CONTENT_RIGHT - 39f, TOOLBAR_Y)
    private val fitButton = Offset(CONTENT_RIGHT - 12f, TOOLBAR_Y)

    /** Returns readable problems (empty = all interactions worked). */
    fun run(): List<String> {
        val problems = mutableListOf<String>()
        val zoom = FlowGraphZoomState()
        val clicked = mutableListOf<FlowNode>()
        ImageComposeScene(WIDTH, HEIGHT) {
            IntUiTheme(isDark = false) {
                Box(Modifier.fillMaxSize().background(JewelTheme.globalColors.panelBackground)) {
                    KotlinDataFlowToolWindowContent(
                        state = DataFlowUiState.Ready(SampleGraphs.toHere),
                        onNodeClick = { clicked += it },
                        zoomState = zoom,
                    )
                }
            }
        }.use { scene ->
            var now = 0L
            fun frames() { repeat(4) { now += 16_000_000; scene.render(now) } }
            fun click(at: Offset) {
                scene.sendPointerEvent(PointerEventType.Move, at)
                scene.sendPointerEvent(PointerEventType.Press, at, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release, at, button = PointerButton.Primary)
                frames()
            }
            frames()

            fun expect(what: String, actual: Float, expected: Float) {
                if (kotlin.math.abs(actual - expected) > 0.001f) problems += "$what: zoom is $actual, expected $expected"
            }

            click(zoomInButton)
            expect("the + button", zoom.zoom, 1.1f)
            click(zoomOutButton)
            click(zoomOutButton)
            expect("the − button twice", zoom.zoom, 0.9f)
            click(percentLabel)
            expect("the percent label", zoom.zoom, 1f)

            scene.sendPointerEvent(
                PointerEventType.Scroll, Offset(WIDTH / 2f, 200f), scrollDelta = Offset(0f, -1f),
                keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = true),
            )
            frames()
            if (zoom.zoom <= 1f) problems += "Ctrl + wheel up: zoom is ${zoom.zoom}, expected above 1"
            click(percentLabel)

            // The to-here sample is 1768 dp wide, so in this scene it has to shrink to fit.
            click(fitButton)
            frames()
            if (zoom.zoom >= 1f || zoom.zoom < FlowGraphZoom.MIN) problems += "Fit: zoom is ${zoom.zoom}, expected a shrink below 1"

            // At 50% the whole graph is visible and nothing is scrolled: the first node's center is at
            // (12 + 16 + 100) * 0.5 dp from the left of the content, below the toolbar and the header/legend rows (40 dp taller than before the call-site view).
            zoom.set(0.5f)
            frames()
            click(Offset(12f + (16f + 100f) * 0.5f, 12f + 28f + 8f + 14f + 8f + 24f + 4f + 40f + (16f + 32f) * 0.5f))
            val source = SampleGraphs.toHere.nodes.first { it.role == NodeRole.SOURCE }
            if (clicked.singleOrNull() != source) problems += "clicking the source node at 50% reached $clicked: hit testing does not follow the zoom"
        }
        return problems
    }
}
