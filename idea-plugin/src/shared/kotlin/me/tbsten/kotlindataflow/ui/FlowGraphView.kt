package me.tbsten.kotlindataflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.FlowGraphLayout
import me.tbsten.kotlindataflow.graph.FlowNode
import me.tbsten.kotlindataflow.graph.SliceDirection
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.Text

/** The graph itself: nodes as boxes on a scrollable canvas, edges as curves with arrowheads. */
@Composable
fun FlowGraphView(graph: FlowGraph, onNodeClick: (FlowNode) -> Unit, modifier: Modifier = Modifier) {
    val layout = remember(graph) { FlowGraphLayout.compute(graph) }
    val dark = JewelTheme.isDark
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val density = LocalDensity.current
    // Bring the node the user asked about into view: with sources on the left, the target of a
    // "to here" slice is at the far right, out of a narrow tool window.
    LaunchedEffect(graph, horizontal.viewportSize, vertical.viewportSize) {
        // Before the first layout the viewport is 0 and maxValue is unbounded: wait for real sizes.
        if (horizontal.viewportSize == 0 || vertical.viewportSize == 0) return@LaunchedEffect
        val target = layout.positions[graph.targetId] ?: return@LaunchedEffect
        with(density) {
            val centerX = (target.x + FlowGraphLayout.NODE_WIDTH / 2).dp.roundToPx()
            val centerY = (target.y + FlowGraphLayout.NODE_HEIGHT / 2).dp.roundToPx()
            horizontal.scrollTo((centerX - horizontal.viewportSize / 2).coerceIn(0, horizontal.maxValue))
            vertical.scrollTo((centerY - vertical.viewportSize / 2).coerceIn(0, vertical.maxValue))
        }
    }
    Box(modifier.verticalScroll(vertical).horizontalScroll(horizontal)) {
        Box(Modifier.size(layout.width.dp, layout.height.dp)) {
            Canvas(Modifier.size(layout.width.dp, layout.height.dp)) {
                graph.edges.forEach { edge ->
                    val from = layout.positions.getValue(edge.from)
                    val to = layout.positions.getValue(edge.to)
                    drawEdge(from, to, edgeColor(dark), edge.derived)
                }
            }
            graph.nodes.forEach { node ->
                val position = layout.positions.getValue(node.id)
                FlowNodeBox(
                    node = node,
                    isTarget = node.id == graph.targetId,
                    dark = dark,
                    direction = graph.direction,
                    modifier = Modifier
                        .offset(position.x.dp, position.y.dp)
                        .size(FlowGraphLayout.NODE_WIDTH.dp, FlowGraphLayout.NODE_HEIGHT.dp)
                        .clickable { onNodeClick(node) },
                )
            }
        }
    }
}

@Composable
private fun FlowNodeBox(node: FlowNode, isTarget: Boolean, dark: Boolean, direction: SliceDirection, modifier: Modifier) {
    val style = roleStyle(node.role, dark)
    val ring = targetRingColor(dark)
    Box(
        modifier.drawBehind {
            val radius = CornerRadius(8.dp.toPx())
            if (isTarget) {
                val inset = -3.dp.toPx()
                drawRoundRect(
                    color = ring,
                    topLeft = Offset(inset, inset),
                    size = size.copy(width = size.width - inset * 2, height = size.height - inset * 2),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            drawRoundRect(color = style.fill, cornerRadius = radius)
            drawRoundRect(
                color = style.border,
                cornerRadius = radius,
                style = Stroke(
                    width = style.borderWidth.dp.toPx(),
                    pathEffect = if (style.dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null,
                ),
            )
        },
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).alpha(style.contentAlpha)) {
            Text(
                text = "${roleLabel(node.role, direction)} · ${node.kind.label}",
                fontSize = 10.sp,
                color = style.border,
                maxLines = 1,
            )
            Text(text = node.code, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = listOfNotNull(node.container, node.anchor?.let { "${it.fileName}:${it.line}" }).joinToString("  "),
                fontSize = 10.sp,
                color = JewelTheme.globalColors.text.info,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun DrawScope.drawEdge(from: FlowGraphLayout.NodePosition, to: FlowGraphLayout.NodePosition, color: Color, derived: Boolean) {
    val w = FlowGraphLayout.NODE_WIDTH.dp.toPx()
    val h = FlowGraphLayout.NODE_HEIGHT.dp.toPx()
    val backwards = to.column <= from.column // a cycle or a same-column edge: route it around
    val start = Offset(from.x.dp.toPx() + w, from.y.dp.toPx() + h / 2)
    val end = if (backwards) Offset(to.x.dp.toPx() + w, to.y.dp.toPx() + h / 2) else Offset(to.x.dp.toPx(), to.y.dp.toPx() + h / 2)
    val bend = if (backwards) 48.dp.toPx() else (end.x - start.x) / 2
    val path = Path().apply {
        moveTo(start.x, start.y)
        cubicTo(start.x + bend, start.y, if (backwards) end.x + bend else end.x - bend, end.y, end.x, end.y)
    }
    drawPath(path, color, style = Stroke(width = 1.5.dp.toPx(), pathEffect = if (derived) derivedEdgeDash(this) else null))
    // Arrowhead pointing into the target node.
    val dir = if (backwards) -1f else 1f
    val a = 7.dp.toPx()
    val head = Path().apply {
        moveTo(end.x, end.y)
        lineTo(end.x - dir * a, end.y - a / 2)
        lineTo(end.x - dir * a, end.y + a / 2)
        close()
    }
    drawPath(head, color)
}
