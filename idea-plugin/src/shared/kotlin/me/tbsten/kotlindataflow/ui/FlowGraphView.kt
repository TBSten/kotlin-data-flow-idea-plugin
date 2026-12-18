package me.tbsten.kotlindataflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import me.tbsten.kotlindataflow.graph.FlowOrientation
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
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
import org.jetbrains.jewel.ui.component.Tooltip

/**
 * The graph itself: nodes as boxes on a scrollable canvas, edges as curves with arrowheads. Flows
 * left to right in a wide tool window and top to bottom in a tall, narrow one.
 */
@Composable
fun FlowGraphView(graph: FlowGraph, onNodeClick: (FlowNode) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val orientation = if (maxHeight > maxWidth) FlowOrientation.TOP_TO_BOTTOM else FlowOrientation.LEFT_TO_RIGHT
        FlowGraphScroller(graph, orientation, onNodeClick, Modifier.fillMaxSize())
    }
}

@OptIn(ExperimentalFoundationApi::class) // Tooltip
@Composable
private fun FlowGraphScroller(graph: FlowGraph, orientation: FlowOrientation, onNodeClick: (FlowNode) -> Unit, modifier: Modifier) {
    val layout = remember(graph, orientation) { FlowGraphLayout.compute(graph, orientation) }
    val dark = JewelTheme.isDark
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val density = LocalDensity.current
    // Bring the node the user asked about into view: the target of a "to here" slice is at the far
    // end of the flow, out of a small tool window.
    LaunchedEffect(layout, horizontal.viewportSize, vertical.viewportSize) {
        // Before the first layout the viewport is 0 and maxValue is unbounded: wait for real sizes.
        if (horizontal.viewportSize == 0 || vertical.viewportSize == 0) return@LaunchedEffect
        val target = layout.positions[graph.targetId] ?: return@LaunchedEffect
        with(density) {
            val centerX = (target.x + layout.nodeWidth / 2).dp.roundToPx()
            val centerY = (target.y + layout.nodeHeight / 2).dp.roundToPx()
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
                    drawEdge(layout, from, to, edgeColor(dark), edge.derived)
                }
            }
            graph.nodes.forEach { node ->
                val position = layout.positions.getValue(node.id)
                // The box cuts long code short: the tooltip has all of it.
                Tooltip(
                    tooltip = { Text(nodeTooltip(node, graph.direction)) },
                    modifier = Modifier.offset(position.x.dp, position.y.dp).size(layout.nodeWidth.dp, layout.nodeHeight.dp),
                ) {
                    FlowNodeBox(
                        node = node,
                        isTarget = node.id == graph.targetId,
                        dark = dark,
                        direction = graph.direction,
                        modifier = Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Hand).clickable { onNodeClick(node) },
                    )
                }
            }
        }
    }
}

private fun nodeTooltip(node: FlowNode, direction: SliceDirection): String = buildString {
    append(node.code)
    node.container?.let { append("\nin ").append(it) }
    node.anchor?.let { append("\n").append(it.fileName).append(':').append(it.line) }
    append("\n").append(roleLabel(node.role, direction)).append(" · ").append(node.kind.label)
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

private fun DrawScope.drawEdge(layout: FlowGraphLayout, from: FlowGraphLayout.NodePosition, to: FlowGraphLayout.NodePosition, color: Color, derived: Boolean) {
    val w = layout.nodeWidth.dp.toPx()
    val h = layout.nodeHeight.dp.toPx()
    val vertical = layout.orientation == FlowOrientation.TOP_TO_BOTTOM
    val backwards = to.column <= from.column // a cycle or a same-level edge: route it around
    val fx = from.x.dp.toPx()
    val fy = from.y.dp.toPx()
    val tx = to.x.dp.toPx()
    val ty = to.y.dp.toPx()
    // Where the edge leaves the source and enters the target: the side facing the flow, or, for a
    // backwards edge, the side facing away from it so that it loops around the nodes.
    val start: Offset
    val end: Offset
    val startControl: Offset
    val endControl: Offset
    val bend = if (backwards) 48.dp.toPx() else 0f
    if (vertical) {
        start = Offset(fx + w / 2, fy + h)
        end = if (backwards) Offset(tx + w, ty + h / 2) else Offset(tx + w / 2, ty)
        val gap = ((end.y - start.y) / 2).coerceAtLeast(12.dp.toPx())
        startControl = Offset(start.x, start.y + if (backwards) bend else gap)
        endControl = if (backwards) Offset(end.x + bend, end.y) else Offset(end.x, end.y - gap)
    } else {
        start = Offset(fx + w, fy + h / 2)
        end = if (backwards) Offset(tx + w, ty + h / 2) else Offset(tx, ty + h / 2)
        val half = if (backwards) bend else (end.x - start.x) / 2
        startControl = Offset(start.x + half, start.y)
        endControl = Offset(if (backwards) end.x + bend else end.x - half, end.y)
    }
    val path = Path().apply {
        moveTo(start.x, start.y)
        cubicTo(startControl.x, startControl.y, endControl.x, endControl.y, end.x, end.y)
    }
    drawPath(path, color, style = Stroke(width = 1.5.dp.toPx(), pathEffect = if (derived) derivedEdgeDash(this) else null))
    // Arrowhead pointing into the target node, along the way the edge arrives.
    val a = 7.dp.toPx()
    val arrives = Offset(end.x - endControl.x, end.y - endControl.y)
    val length = kotlin.math.sqrt(arrives.x * arrives.x + arrives.y * arrives.y).takeIf { it > 0f } ?: 1f
    val dx = arrives.x / length
    val dy = arrives.y / length
    val head = Path().apply {
        moveTo(end.x, end.y)
        lineTo(end.x - dx * a - dy * a / 2, end.y - dy * a + dx * a / 2)
        lineTo(end.x - dx * a + dy * a / 2, end.y - dy * a - dx * a / 2)
        close()
    }
    drawPath(head, color)
}
