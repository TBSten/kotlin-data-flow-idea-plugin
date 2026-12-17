package me.tbsten.kotlindataflow.graph

/**
 * A left-to-right layered layout: sources on the left, sinks on the right. Units are dp.
 *
 * Each node goes to the column of its longest path from a source (cycles are broken by ignoring
 * back edges), then the nodes of a column are ordered by the average row of their predecessors to
 * keep edges short.
 */
data class FlowGraphLayout(
    val positions: Map<String, NodePosition>,
    val width: Float,
    val height: Float,
) {
    data class NodePosition(val column: Int, val row: Int, val x: Float, val y: Float)

    companion object {
        const val NODE_WIDTH = 200f
        const val NODE_HEIGHT = 64f
        const val COLUMN_GAP = 56f
        const val ROW_GAP = 20f
        const val PADDING = 16f

        fun compute(graph: FlowGraph): FlowGraphLayout {
            val columns = assignColumns(graph)
            val rows = assignRows(graph, columns)
            val positions = graph.nodes.associate { node ->
                val column = columns.getValue(node.id)
                val row = rows.getValue(node.id)
                node.id to NodePosition(
                    column = column,
                    row = row,
                    x = PADDING + column * (NODE_WIDTH + COLUMN_GAP),
                    y = PADDING + row * (NODE_HEIGHT + ROW_GAP),
                )
            }
            val columnCount = (columns.values.maxOrNull() ?: 0) + 1
            val rowCount = (rows.values.maxOrNull() ?: 0) + 1
            return FlowGraphLayout(
                positions = positions,
                width = PADDING * 2 + columnCount * NODE_WIDTH + (columnCount - 1) * COLUMN_GAP,
                height = PADDING * 2 + rowCount * NODE_HEIGHT + (rowCount - 1) * ROW_GAP,
            )
        }

        /** Longest path from any node without predecessors, over the graph minus its back edges. */
        internal fun assignColumns(graph: FlowGraph): Map<String, Int> {
            val successors = graph.edges.groupBy({ it.from }, { it.to })
            val forwardEdges = mutableListOf<FlowEdge>()
            val state = HashMap<String, Int>() // 1 = on the DFS stack, 2 = done
            fun dfs(id: String) {
                state[id] = 1
                for (next in successors[id].orEmpty()) {
                    when (state[next]) {
                        null -> { forwardEdges += FlowEdge(id, next); dfs(next) }
                        2 -> forwardEdges += FlowEdge(id, next)
                        else -> Unit // back edge: dropped to break the cycle
                    }
                }
                state[id] = 2
            }
            val hasIncoming = graph.edges.map { it.to }.toSet()
            graph.nodes.filter { it.id !in hasIncoming }.forEach { if (it.id !in state) dfs(it.id) }
            graph.nodes.forEach { if (it.id !in state) dfs(it.id) } // nodes only reachable through a cycle

            val predecessors = forwardEdges.groupBy({ it.to }, { it.from })
            val memo = HashMap<String, Int>()
            fun column(id: String): Int = memo.getOrPut(id) {
                predecessors[id].orEmpty().maxOfOrNull { column(it) + 1 } ?: 0
            }
            return graph.nodes.associate { it.id to column(it.id) }
        }

        internal fun assignRows(graph: FlowGraph, columns: Map<String, Int>): Map<String, Int> {
            val predecessors = graph.edges.groupBy({ it.to }, { it.from })
            val rows = HashMap<String, Int>()
            val order = graph.nodes.withIndex().associate { (i, n) -> n.id to i }
            graph.nodes.groupBy { columns.getValue(it.id) }.toSortedMap().forEach { (_, nodesInColumn) ->
                nodesInColumn
                    .sortedWith(
                        compareBy<FlowNode> { node ->
                            predecessors[node.id].orEmpty().mapNotNull { rows[it] }.takeIf { it.isNotEmpty() }?.average()
                                ?: Double.MAX_VALUE
                        }.thenBy { order.getValue(it.id) },
                    )
                    .forEachIndexed { row, node -> rows[node.id] = row }
            }
            return rows
        }
    }
}
