package me.tbsten.kotlindataflow.graph

import junit.framework.TestCase

internal class SliceTreeToGraphTest : TestCase() {

    private fun leaf(code: String, kind: NodeKind, offset: Int, vararg children: SliceTreeNode) =
        SliceTreeNode(code, container = null, kind = kind, anchor = SourceAnchor("/F.kt", "F.kt", offset, 1), children = children.toList())

    fun `test to here edges point from where the value comes from to the target`() {
        val literal = leaf("\"x\"", NodeKind.LITERAL, 1)
        val param = leaf("s: String", NodeKind.PARAMETER, 2, literal)
        val target = leaf("s.trim()", NodeKind.CALL, 3, param)

        val graph = SliceTreeToGraph.convert(target, SliceDirection.TO_HERE)

        assertEquals(listOf(FlowEdge(param.key, target.key), FlowEdge(literal.key, param.key)), graph.edges)
        assertEquals(NodeRole.SOURCE, graph.node(literal.key).role)
        assertEquals(NodeRole.PASS_THROUGH, graph.node(param.key).role)
        assertEquals(NodeRole.SINK, graph.node(target.key).role)
    }

    fun `test from here edges point from the target to where the value goes`() {
        val use = leaf("println(x)", NodeKind.ARGUMENT, 2)
        val target = leaf("val x", NodeKind.LOCAL_VARIABLE, 1, use)

        val graph = SliceTreeToGraph.convert(target, SliceDirection.FROM_HERE)

        assertEquals(listOf(FlowEdge(target.key, use.key)), graph.edges)
        assertEquals(NodeRole.SOURCE, graph.target.role)
        assertEquals(NodeRole.SINK, graph.node(use.key).role)
    }

    fun `test usages of the same code are merged into one node`() {
        val shared = leaf("val a", NodeKind.LOCAL_VARIABLE, 5)
        val left = leaf("f(a)", NodeKind.CALL, 6, shared)
        val right = leaf("g(a)", NodeKind.CALL, 7, shared.copy())
        val target = leaf("h(f, g)", NodeKind.CALL, 8, left, right)

        val graph = SliceTreeToGraph.convert(target, SliceDirection.TO_HERE)

        assertEquals(4, graph.nodes.size)
        assertEquals(2, graph.edges.count { it.from == shared.key })
    }

    fun `test a value changing node in the middle is a transform and a relay is a pass through`() {
        assertEquals(NodeRole.TRANSFORM, SliceTreeToGraph.classify(NodeKind.CALL, hasIncoming = true, hasOutgoing = true))
        assertEquals(NodeRole.PASS_THROUGH, SliceTreeToGraph.classify(NodeKind.ASSIGNMENT, hasIncoming = true, hasOutgoing = true))
        assertEquals(NodeRole.SOURCE, SliceTreeToGraph.classify(NodeKind.LITERAL, hasIncoming = true, hasOutgoing = true))
    }
}
