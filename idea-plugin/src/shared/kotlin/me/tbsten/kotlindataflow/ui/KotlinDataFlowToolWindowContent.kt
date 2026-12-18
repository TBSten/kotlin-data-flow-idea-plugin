package me.tbsten.kotlindataflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.FlowNode
import me.tbsten.kotlindataflow.graph.NodeRole
import me.tbsten.kotlindataflow.graph.SliceDirection
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text

/** What the tool window shows. PSI-free so that the preview can build it. */
sealed interface DataFlowUiState {
    data object Empty : DataFlowUiState
    data class Loading(val target: String, val direction: SliceDirection) : DataFlowUiState
    data class Ready(val graph: FlowGraph) : DataFlowUiState
    data class Failed(val message: String) : DataFlowUiState
}

/**
 * Compiled into both the plugin (bundled Jewel) and the preview (standalone Jewel), so it may
 * only use Jewel/Compose API present in both.
 */
@Composable
fun KotlinDataFlowToolWindowContent(
    state: DataFlowUiState,
    onNodeClick: (FlowNode) -> Unit = {},
    onDirectionChange: (SliceDirection) -> Unit = {},
    modifier: Modifier = Modifier,
    zoomState: FlowGraphZoomState = remember { FlowGraphZoomState() },
) {
    Column(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            DataFlowUiState.Empty -> Text(
                "Put the caret on a Kotlin variable, property, parameter or function and run " +
                    "\"Data Flow Graph: To Here / From Here\" from the editor's context menu.",
                color = JewelTheme.globalColors.text.info,
            )
            is DataFlowUiState.Loading -> Text("Analyzing ${state.direction.title.lowercase()}: ${state.target} …")
            is DataFlowUiState.Failed -> Text(state.message, color = JewelTheme.globalColors.text.error)
            is DataFlowUiState.Ready -> {
                Header(state.graph, onDirectionChange)
                Legend()
                FlowGraphView(state.graph, onNodeClick, Modifier.weight(1f).fillMaxWidth(), zoomState)
            }
        }
    }
}

@Composable
private fun Header(graph: FlowGraph, onDirectionChange: (SliceDirection) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SliceDirection.entries.forEach { direction ->
            if (direction == graph.direction) {
                DefaultButton(onClick = {}) { Text(direction.title) }
            } else {
                OutlinedButton(onClick = { onDirectionChange(direction) }) { Text(direction.title) }
            }
        }
        Text(
            buildString {
                append(graph.target.code)
                append("  ·  ${graph.nodes.size} nodes")
                if (graph.truncated) append(" (cut at the limit)")
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun Legend() {
    val dark = JewelTheme.isDark
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        NodeRole.entries.forEach { role ->
            val style = roleStyle(role, dark)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp, 10.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRoundRect(style.fill, cornerRadius = CornerRadius(3.dp.toPx()))
                        drawRoundRect(
                            style.border,
                            cornerRadius = CornerRadius(3.dp.toPx()),
                            style = Stroke(
                                width = style.borderWidth.dp.toPx().coerceAtMost(2.dp.toPx()),
                                pathEffect = if (style.dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())) else null,
                            ),
                        )
                    }
                }
                Text(role.label, fontSize = 11.sp)
            }
        }
    }
}
