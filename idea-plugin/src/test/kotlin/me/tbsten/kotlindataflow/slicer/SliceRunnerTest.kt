package me.tbsten.kotlindataflow.slicer

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Computable
import me.tbsten.kotlindataflow.AnalysisTestBase
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.NodeKind
import me.tbsten.kotlindataflow.graph.NodeRole
import me.tbsten.kotlindataflow.graph.SliceDirection
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

/** Runs the real slicer of the bundled Kotlin plugin (K2) on small sources and checks the graph. */
internal class SliceRunnerTest : AnalysisTestBase() {

    fun `test data flow to here goes back through functions and parameters to the literal`() {
        myFixture.configureByText(
            "Flow.kt",
            """
            fun source(): String = "raw"
            fun relay(s: String): String = s
            fun use() {
                val a = source()
                val b = relay(a)
                println(<caret>b)
            }
            """.trimIndent(),
        )
        val graph = sliceAtCaret(SliceDirection.TO_HERE)
        println(graph.dump())

        val literal = graph.nodes.single { it.code == "\"raw\"" }
        assertEquals(NodeRole.SOURCE, literal.role)
        // Every edge points the way the data moves, so the literal only has outgoing edges.
        assertTrue(graph.edges.none { it.to == literal.id })
        assertTrue("the parameter of relay() is on the path: ${graph.dump()}", graph.nodes.any { it.kind == NodeKind.PARAMETER && it.container == "relay()" })
        // Calling a function only hands its result on; the function body is where it is made.
        assertTrue(graph.nodes.filter { it.code == "relay(a)" || it.code == "source()" }.all { it.role == NodeRole.PASS_THROUGH })
    }

    fun `test a library call is a computation of its receiver, which the graph goes on to`() {
        myFixture.configureByText(
            "Flow.kt",
            """
            fun use(a: String) {
                val b = a.trim()
                println(<caret>b)
            }
            """.trimIndent(),
        )
        val graph = sliceAtCaret(SliceDirection.TO_HERE)
        println(graph.dump())

        // trim() is not followed into the library; it is a transform of what it is called on.
        assertEquals(NodeRole.TRANSFORM, graph.nodes.single { it.code == "a.trim()" }.role)
        assertEquals(NodeRole.SOURCE, graph.nodes.single { it.kind == NodeKind.PARAMETER }.role)
    }

    fun `test data flow from here reaches every consumer of a function result`() {
        myFixture.configureByText(
            "Flow.kt",
            """
            class Item(val name: String)
            // Loads the item.
            fun <caret>load(): Item = Item("x")
            fun show(text: String) = println(text)
            fun a() { val item = load(); show(item.name) }
            fun b() { val other = load(); println(other) }
            """.trimIndent(),
        )
        val graph = sliceAtCaret(SliceDirection.FROM_HERE)
        println(graph.dump())

        assertEquals(NodeRole.SOURCE, graph.target.role)
        assertTrue("both callers are reached: ${graph.dump()}", graph.nodes.any { it.container == "a()" } && graph.nodes.any { it.container == "b()" })
        assertTrue("something ends the flow: ${graph.dump()}", graph.nodes.any { it.role == NodeRole.SINK })
        assertEquals("the function names itself as its container", "load()", graph.target.container)
        assertEquals("neither the comment in front nor the body is part of the label", "fun load(): Item", graph.target.code)
    }

    private fun sliceAtCaret(direction: SliceDirection): FlowGraph {
        val atCaret = myFixture.file.findElementAt(myFixture.caretOffset) ?: error("nothing at the caret")
        // The slicer must run off the EDT and under a progress indicator, as in the plugin.
        return ApplicationManager.getApplication().executeOnPooledThread(
            Callable {
                ProgressManager.getInstance().runProcess(
                    Computable {
                        val target = SliceRunner.sliceTarget(atCaret, direction) ?: error("the slicer rejected the caret element")
                        SliceRunner.computeGraph(project, target, direction) ?: error("no graph")
                    },
                    EmptyProgressIndicator(),
                )
            },
        ).get(60, TimeUnit.SECONDS)
    }

    private fun FlowGraph.dump(): String = buildString {
        appendLine("target=${target.code} direction=$direction")
        nodes.forEach { appendLine("  [${it.role}/${it.kind}] ${it.code}  (${it.container})") }
        edges.forEach { e -> appendLine("  ${node(e.from).code} -> ${node(e.to).code}") }
    }
}
