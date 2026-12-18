package me.tbsten.kotlindataflow.slicer

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Computable
import me.tbsten.kotlindataflow.AnalysisTestBase
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.NodeRole
import me.tbsten.kotlindataflow.graph.SliceDirection
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

/** "Where is this function called from, up to the UI?" on small sources. */
internal class CallerRunnerTest : AnalysisTestBase() {

    private val source = """
        data class CartItem(val id: Int, val name: String)
        class CartRepository {
            fun add(item: CartItem) {}
        }
        class CartViewModel(private val repository: CartRepository) {
            fun addToCart(id: Int) { repository.add(CartItem(id = id, name = "x")) }
            fun addTwice(id: Int) { addToCart(id); addToCart(id) }
        }
        class CartScreen(private val viewModel: CartViewModel) {
            fun render() {
                button("Add") { viewModel.addToCart(1) }
                button("Twice", onClick = { viewModel.addTwice(2) })
            }
            private fun button(label: String, onClick: () -> Unit) { onClick() }
        }
    """.trimIndent()

    fun `test callers of a view model function reach the click handlers of the screen`() {
        val graph = callersAt("fun <caret>addToCart")
        println(graph.dump())

        assertEquals("fun addToCart(id: Int)", graph.target.code)
        // The chain ends in the screen, which nothing calls: these are the entry points.
        val entries = graph.nodes.filter { it.role == NodeRole.SOURCE }
        assertTrue(graph.dump(), entries.all { it.container == "CartScreen.render()" })
        assertTrue(graph.dump(), entries.any { it.code == "viewModel.addToCart(1)" })
        assertTrue(graph.dump(), entries.any { it.code == "viewModel.addTwice(2)" })
        // addTwice() calls it twice; both call sites are on the way.
        assertEquals(graph.dump(), 2, graph.nodes.count { it.container == "CartViewModel.addTwice()" })
        assertEquals(NodeRole.SINK, graph.target.role)
    }

    fun `test callers of a class are the places it is constructed`() {
        val graph = callersAt("class <caret>CartItem")
        println(graph.dump())

        assertTrue(graph.dump(), graph.nodes.any { it.code == "CartItem(id = id, name = \"x\")" && it.container == "CartViewModel.addToCart()" })
        assertTrue("the chain goes up to the screen: ${graph.dump()}", graph.nodes.any { it.container == "CartScreen.render()" })
    }

    fun `test caret inside the body asks about the enclosing function`() {
        val graph = callersAt("repository.add(<caret>CartItem")
        // `CartItem(...)` resolves to the class: the callers are where it is built.
        assertEquals("CartItem", graph.target.container)
    }

    fun `test a function nobody calls is just itself`() {
        myFixture.configureByText("Lonely.kt", "fun <caret>lonely() {}")
        val graph = compute(myFixture.file.findElementAt(myFixture.caretOffset)!!)
        assertEquals(1, graph.nodes.size)
    }

    private fun callersAt(marker: String): FlowGraph {
        val text = source
        val index = text.indexOf(marker.replace("<caret>", ""))
        check(index >= 0) { marker }
        myFixture.configureByText("Cart.kt", text)
        return compute(myFixture.file.findElementAt(index + marker.indexOf("<caret>"))!!)
    }

    private fun compute(atCaret: com.intellij.psi.PsiElement): FlowGraph =
        ApplicationManager.getApplication().executeOnPooledThread(
            Callable {
                ProgressManager.getInstance().runProcess(
                    Computable {
                        val target = CallerRunner.targetOf(atCaret) ?: error("no target at the caret")
                        CallerRunner.computeGraph(project, target) ?: error("no graph")
                    },
                    EmptyProgressIndicator(),
                )
            },
        ).get(60, TimeUnit.SECONDS)

    private fun FlowGraph.dump(): String = buildString {
        appendLine("target=${target.code} direction=$direction")
        nodes.forEach { appendLine("  [${it.role}/${it.kind}] ${it.code}  (${it.container}) line=${it.anchor?.line}") }
        edges.forEach { e -> appendLine("  ${node(e.from).code} --> ${node(e.to).code}") }
    }
}
