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

/**
 * The slicer stops where a value is computed (`id.toInt()`, `a + b`, a template). The graph goes on
 * through the inputs of the computation (to here) and the computation the value feeds (from here).
 */
internal class DerivationTest : AnalysisTestBase() {

    private val mapping = """
        data class ItemApiResponse(val id: String, val name: String)
        data class Item(val id: Int, val name: String)
        fun ItemApiResponse.toDomain(): Item = Item(id = id.toInt(), name = name.trim())
        fun api(): ItemApiResponse = ItemApiResponse(id = "42", name = "  x ")
        fun screen() { val item = api().toDomain(); println("id = ${'$'}{item.id}") }
    """.trimIndent()

    fun `test to here on a mapped field goes through the call into the field it is read from`() {
        val graph = sliceAt(mapping, "class Item(val <caret>id", SliceDirection.TO_HERE)
        println(graph.dump())

        val call = graph.nodes.single { it.code == "id.toInt()" }
        assertEquals(NodeRole.TRANSFORM, call.role)
        // The origin is `ItemApiResponse.id`, reached through the receiver of toInt() ...
        val apiField = graph.nodes.single { it.kind == NodeKind.PARAMETER && it.code == "val id: String" }
        val receiver = graph.nodes.single { it.code == "id" && it.kind == NodeKind.REFERENCE }
        assertTrue(graph.dump(), graph.edges.any { it.from == receiver.id && it.to == call.id && it.derived })
        assertTrue(graph.dump(), graph.edges.any { it.from == apiField.id && it.to == receiver.id && !it.derived })
        // ... back to where the value is born.
        assertEquals(NodeRole.SOURCE, graph.nodes.single { it.code == "\"42\"" }.role)
    }

    fun `test a click on the call selects all of it, from the i of id to the closing parenthesis`() {
        val graph = sliceAt(mapping, "class Item(val <caret>id", SliceDirection.TO_HERE)

        val anchor = graph.nodes.single { it.code == "id.toInt()" }.anchor!!
        assertEquals("id.toInt()", mapping.substring(anchor.offset, anchor.endOffset))
    }

    fun `test from here on the api field reaches the mapped field and where it is shown`() {
        val graph = sliceAt(mapping, "class ItemApiResponse(val <caret>id", SliceDirection.FROM_HERE)
        println(graph.dump())

        val call = graph.nodes.single { it.code == "id.toInt()" }
        assertTrue(graph.dump(), graph.edges.any { it.to == call.id && it.derived })
        assertTrue("the mapped field is reached: ${graph.dump()}", graph.nodes.any { it.kind == NodeKind.PARAMETER && it.code == "val id: Int" })
        // The value ends up in a string template that is printed.
        assertTrue("the template is reached: ${graph.dump()}", graph.nodes.any { it.kind == NodeKind.STRING_TEMPLATE })
    }

    fun `test operands of an operator are both origins`() {
        val graph = sliceAt(
            """
            fun total(price: Int, quantity: Int): Int = price * quantity
            fun show() { println(total(3, 4)) }
            """.trimIndent(),
            "fun total(<caret>price", SliceDirection.FROM_HERE,
        )
        println(graph.dump())
        // price flows into `price * quantity`, which is returned and then printed.
        val product = graph.nodes.single { it.code == "price * quantity" }
        assertEquals(NodeRole.TRANSFORM, product.role)
        assertTrue(graph.dump(), graph.edges.any { it.to == product.id && it.derived })
    }

    fun `test to here on a template lists what it is built from`() {
        val graph = sliceAt(
            """
            fun label(name: String, count: Int): String = "${'$'}name has ${'$'}{count + 1} items"
            fun use() { println(<caret>label("a", 2)) }
            """.trimIndent(),
            "println(<caret>label", SliceDirection.TO_HERE,
        )
        println(graph.dump())
        val template = graph.nodes.single { it.kind == NodeKind.STRING_TEMPLATE }
        val inputs = graph.edges.filter { it.to == template.id && it.derived }.map { graph.node(it.from).code }
        assertTrue(graph.dump(), "name" in inputs && "count + 1" in inputs)
        // `count + 1` is computed from `count`; the constant `1` only parametrizes it.
        assertTrue(graph.dump(), graph.nodes.none { it.code == "1" })
    }

    fun `test a parenthesized computation is followed into its operands`() {
        val graph = sliceAt(
            """
            fun clamp(a: Int, b: Int): Int = (a - b).coerceAtLeast(0)
            fun use() { println(<caret>clamp(5, 3)) }
            """.trimIndent(),
            "println(<caret>clamp", SliceDirection.TO_HERE,
        )
        println(graph.dump())
        val sub = graph.nodes.single { it.code == "(a - b)" }
        val inputs = graph.edges.filter { it.to == sub.id && it.derived }.map { graph.node(it.from).code }
        // `(a - b)` itself is a computation of a and b.
        assertTrue(graph.dump(), "a" in inputs && "b" in inputs)
    }

    fun `test a computation is followed once even when values loop`() {
        val graph = sliceAt(
            """
            fun loop(n: Int): Int { var x = n; x = x + n; return x * 2 }
            fun use() { println(<caret>loop(1)) }
            """.trimIndent(),
            "println(<caret>loop", SliceDirection.TO_HERE,
        )
        assertTrue(graph.dump(), graph.nodes.size < 40)
    }

    private fun sliceAt(text: String, marker: String, direction: SliceDirection): FlowGraph {
        val clean = text.replace("<caret>", "")
        val index = clean.indexOf(marker.replace("<caret>", ""))
        check(index >= 0) { "marker $marker" }
        myFixture.configureByText("Flow.kt", clean)
        val atCaret = myFixture.file.findElementAt(index + marker.indexOf("<caret>")) ?: error("nothing at caret")
        return ApplicationManager.getApplication().executeOnPooledThread(
            Callable {
                ProgressManager.getInstance().runProcess(
                    Computable {
                        val target = SliceRunner.sliceTarget(atCaret, direction) ?: error("the slicer rejected the caret element")
                        SliceRunner.computeGraph(myFixture.project, target, direction) ?: error("no graph")
                    },
                    EmptyProgressIndicator(),
                )
            },
        ).get(60, TimeUnit.SECONDS)
    }

    private fun FlowGraph.dump(): String = buildString {
        appendLine("target=${target.code} direction=$direction")
        nodes.forEach { appendLine("  [${it.role}/${it.kind}] ${it.code}  (${it.container}) line=${it.anchor?.line}") }
        edges.forEach { e -> appendLine("  ${node(e.from).code} ${if (e.derived) "~~>" else "-->"} ${node(e.to).code}") }
    }
}
