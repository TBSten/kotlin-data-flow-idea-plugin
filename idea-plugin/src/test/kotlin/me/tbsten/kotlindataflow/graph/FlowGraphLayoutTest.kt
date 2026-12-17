package me.tbsten.kotlindataflow.graph

import junit.framework.TestCase

internal class FlowGraphLayoutTest : TestCase() {

    private fun graph(vararg edges: Pair<String, String>): FlowGraph {
        val ids = edges.flatMap { listOf(it.first, it.second) }.distinct()
        return FlowGraph(
            direction = SliceDirection.FROM_HERE,
            targetId = ids.first(),
            nodes = ids.map { FlowNode(it, it, null, NodeKind.OTHER, NodeRole.PASS_THROUGH, null) },
            edges = edges.map { FlowEdge(it.first, it.second) },
        )
    }

    fun `test a node sits one column right of its furthest predecessor`() {
        // a → b → c and a → c: c must be right of b.
        val columns = FlowGraphLayout.assignColumns(graph("a" to "b", "b" to "c", "a" to "c"))
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2), columns)
    }

    fun `test a cycle does not loop forever and keeps every node`() {
        val columns = FlowGraphLayout.assignColumns(graph("a" to "b", "b" to "c", "c" to "b"))
        assertEquals(setOf("a", "b", "c"), columns.keys)
        assertEquals(0, columns["a"])
    }

    fun `test nodes of one column do not overlap`() {
        val layout = FlowGraphLayout.compute(graph("a" to "b", "a" to "c", "a" to "d"))
        val ys = listOf("b", "c", "d").map { layout.positions.getValue(it).y }.sorted()
        ys.zipWithNext().forEach { (upper, lower) -> assertTrue(lower - upper >= FlowGraphLayout.NODE_HEIGHT) }
        assertTrue(layout.height >= ys.last() + FlowGraphLayout.NODE_HEIGHT)
    }
}
