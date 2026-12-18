package me.tbsten.kotlindataflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import me.tbsten.kotlindataflow.graph.FlowOrientation
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.FlowGraphLayout
import me.tbsten.kotlindataflow.graph.FlowNode
import me.tbsten.kotlindataflow.graph.SliceDirection
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.IconActionButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.icons.AllIconsKeys
import kotlin.math.roundToInt

/**
 * The graph itself: nodes as boxes on a scrollable, zoomable canvas, edges as curves with arrowheads.
 * A toolbar above it zooms with +/- (and 100% / Fit); Ctrl or Cmd + wheel zooms too.
 */
@Composable
fun FlowGraphView(
    graph: FlowGraph,
    onNodeClick: (FlowNode) -> Unit,
    modifier: Modifier = Modifier,
    zoomState: FlowGraphZoomState = remember { FlowGraphZoomState() },
) {
    BoxWithConstraints(modifier) {
        // Flows left to right in a wide tool window and top to bottom in a tall, narrow one.
        val orientation = if (maxHeight > maxWidth) FlowOrientation.TOP_TO_BOTTOM else FlowOrientation.LEFT_TO_RIGHT
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowGraphZoomControls(zoomState, Modifier.align(Alignment.End))
            FlowGraphCanvas(graph, orientation, onNodeClick, zoomState, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** − / percent (click: back to 100%) / + / Fit. */
@OptIn(ExperimentalFoundationApi::class) // IconActionButton's tooltip
@Composable
fun FlowGraphZoomControls(zoomState: FlowGraphZoomState, modifier: Modifier = Modifier) {
    val zoom = zoomState.zoom
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconActionButton(
            key = AllIconsKeys.General.Remove,
            contentDescription = "Zoom out",
            onClick = zoomState::zoomOut,
            enabled = zoom > FlowGraphZoom.MIN,
            tooltip = { Text("Zoom out (Ctrl/Cmd + wheel down)") },
        )
        Text(
            text = FlowGraphZoom.percent(zoom),
            modifier = Modifier.width(44.dp).clickable(onClick = zoomState::reset),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        IconActionButton(
            key = AllIconsKeys.General.Add,
            contentDescription = "Zoom in",
            onClick = zoomState::zoomIn,
            enabled = zoom < FlowGraphZoom.MAX,
            tooltip = { Text("Zoom in (Ctrl/Cmd + wheel up)") },
        )
        IconActionButton(
            key = AllIconsKeys.General.FitContent,
            contentDescription = "Fit the whole graph in the window",
            onClick = zoomState::requestFit,
            tooltip = { Text("Fit the whole graph in the window") },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class) // pointer events, Tooltip
@Composable
private fun FlowGraphCanvas(
    graph: FlowGraph,
    orientation: FlowOrientation,
    onNodeClick: (FlowNode) -> Unit,
    zoomState: FlowGraphZoomState,
    modifier: Modifier,
) {
    val layout = remember(graph, orientation) { FlowGraphLayout.compute(graph, orientation) }
    val dark = JewelTheme.isDark
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val density = LocalDensity.current
    val zoom = zoomState.zoom
    val currentZoom by rememberUpdatedState(zoom)
    // Bring the node the user asked about into view: with sources on the left, the target of a
    // "to here" slice is at the far right, out of a narrow tool window.
    LaunchedEffect(layout, horizontal.viewportSize, vertical.viewportSize) {
        // Before the first layout the viewport is 0 and maxValue is unbounded: wait for real sizes.
        if (horizontal.viewportSize == 0 || vertical.viewportSize == 0) return@LaunchedEffect
        val target = layout.positions[graph.targetId] ?: return@LaunchedEffect
        with(density) {
            val centerX = ((target.x + layout.nodeWidth / 2) * currentZoom).dp.roundToPx()
            val centerY = ((target.y + layout.nodeHeight / 2) * currentZoom).dp.roundToPx()
            horizontal.scrollTo((centerX - horizontal.viewportSize / 2).coerceIn(0, horizontal.maxValue))
            vertical.scrollTo((centerY - vertical.viewportSize / 2).coerceIn(0, vertical.maxValue))
        }
    }

    // The zoom that the scroll offsets currently belong to. When the zoom changes, keep the point in
    // the middle of the viewport where it is.
    var scrollZoom by remember { mutableFloatStateOf(zoom) }
    LaunchedEffect(zoom) {
        val ratio = zoom / scrollZoom
        scrollZoom = zoom
        if (ratio == 1f || horizontal.viewportSize == 0 || vertical.viewportSize == 0) return@LaunchedEffect
        val centerX = (horizontal.value + horizontal.viewportSize / 2f) * ratio
        val centerY = (vertical.value + vertical.viewportSize / 2f) * ratio
        // The content only has its new size after the next layout; scrolling before it would be clamped to the old one.
        withFrameNanos { }
        horizontal.scrollTo((centerX - horizontal.viewportSize / 2f).roundToInt().coerceIn(0, horizontal.maxValue))
        vertical.scrollTo((centerY - vertical.viewportSize / 2f).roundToInt().coerceIn(0, vertical.maxValue))
    }

    // Fit: zoom so that the whole graph is visible, from its top-left corner.
    // A request made while no graph was shown (an IDE action) must not fit the next graph that appears.
    var handledFitRequest by remember { mutableIntStateOf(zoomState.fitRequest) }
    LaunchedEffect(zoomState.fitRequest) {
        if (zoomState.fitRequest == handledFitRequest || horizontal.viewportSize == 0 || vertical.viewportSize == 0) return@LaunchedEffect
        handledFitRequest = zoomState.fitRequest
        val fitted = with(density) {
            FlowGraphZoom.fit(layout.width, layout.height, horizontal.viewportSize.toDp().value, vertical.viewportSize.toDp().value)
        }
        zoomState.set(fitted)
        scrollZoom = fitted // the fit scrolls to the origin itself, so skip the keep-the-center logic
        withFrameNanos { }
        horizontal.scrollTo(0)
        vertical.scrollTo(0)
    }

    Box(
        modifier
            // Before the scroll modifiers, and on the Initial pass, so that Ctrl/Cmd + wheel zooms instead of scrolling.
            .pointerInput(zoomState) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val modifiers = event.keyboardModifiers
                        if (event.type == PointerEventType.Scroll && (modifiers.isCtrlPressed || modifiers.isMetaPressed)) {
                            zoomState.zoomBy(event.changes.first().scrollDelta.y)
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .verticalScroll(vertical)
            .horizontalScroll(horizontal),
    ) {
        // The content keeps its own size and is scaled from the top-left corner, while the scroll area
        // gets the scaled size (graphicsLayer alone would scale the drawing but not the layout).
        Box(Modifier.zoomed(zoom, layout.width.dp, layout.height.dp)) {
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

/** Lays the content out at [width] x [height] and draws it scaled by [zoom]; its own size becomes the scaled one. */
private fun Modifier.zoomed(zoom: Float, width: Dp, height: Dp): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixed(width.roundToPx(), height.roundToPx()))
    layout((placeable.width * zoom).roundToInt(), (placeable.height * zoom).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = zoom
            scaleY = zoom
            transformOrigin = TransformOrigin(0f, 0f)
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
