package me.tbsten.kotlindataflow.graph

/**
 * Turns a slice tree into a [FlowGraph]: merges usages of the same code into one node, points every
 * edge the way the data moves, and gives each node a [NodeRole].
 */
object SliceTreeToGraph {

    fun convert(root: SliceTreeNode, direction: SliceDirection, truncated: Boolean = false): FlowGraph {
        val nodes = LinkedHashMap<String, SliceTreeNode>()
        val edges = LinkedHashSet<FlowEdge>()

        fun visit(node: SliceTreeNode) {
            nodes.putIfAbsent(node.key, node)
            for (child in node.children) {
                if (child.key == node.key) continue // the slicer sometimes repeats a usage as its own child
                edges += when (direction) {
                    // The child is where the value comes from / the call site that leads here.
                    SliceDirection.TO_HERE, SliceDirection.CALLED_FROM -> FlowEdge(from = child.key, to = node.key, derived = child.derived)
                    // The child is where the value goes.
                    SliceDirection.FROM_HERE -> FlowEdge(from = node.key, to = child.key, derived = child.derived)
                }
                visit(child)
            }
        }
        visit(root)

        val incoming = edges.groupingBy { it.to }.eachCount()
        val outgoing = edges.groupingBy { it.from }.eachCount()
        val functionNeighbours = edges
            .flatMap { listOf(it.from to it.to, it.to to it.from) }
            .filter { (_, neighbour) -> nodes.getValue(neighbour).kind == NodeKind.FUNCTION }
            .map { (key, _) -> key }
            .toSet()
        val flowNodes = nodes.map { (key, node) ->
            FlowNode(
                id = key,
                code = node.code,
                container = node.container,
                kind = node.kind,
                role = if (direction == SliceDirection.CALLED_FROM) classifyCallSite(
                    hasIncoming = (incoming[key] ?: 0) > 0,
                    hasOutgoing = (outgoing[key] ?: 0) > 0,
                ) else classify(
                    node.kind,
                    hasIncoming = (incoming[key] ?: 0) > 0,
                    hasOutgoing = (outgoing[key] ?: 0) > 0,
                    relaysFunctionResult = key in functionNeighbours,
                ),
                anchor = node.anchor,
            )
        }
        return FlowGraph(direction, targetId = root.key, nodes = flowNodes, edges = edges.toList(), truncated = truncated)
    }

    /** A call site: the outermost ones are where the call chain starts, the callee at the end is where it lands. */
    fun classifyCallSite(hasIncoming: Boolean, hasOutgoing: Boolean): NodeRole = when {
        !hasIncoming -> NodeRole.SOURCE
        !hasOutgoing -> NodeRole.SINK
        else -> NodeRole.PASS_THROUGH
    }

    /**
     * - Nothing flows in → the value is born here ([NodeRole.SOURCE]); a literal is always one.
     * - Nothing flows out → the value ends here ([NodeRole.SINK]).
     * - Otherwise a node whose kind changes the value is a [NodeRole.TRANSFORM], the rest only relay it.
     *   A call next to the function it calls ([relaysFunctionResult]) only hands the function's result
     *   on: the function body is where the value is made.
     */
    fun classify(kind: NodeKind, hasIncoming: Boolean, hasOutgoing: Boolean, relaysFunctionResult: Boolean = false): NodeRole = when {
        kind == NodeKind.LITERAL || !hasIncoming -> NodeRole.SOURCE
        !hasOutgoing -> NodeRole.SINK
        kind.transformsValue && !(kind == NodeKind.CALL && relaysFunctionResult) -> NodeRole.TRANSFORM
        else -> NodeRole.PASS_THROUGH
    }
}
