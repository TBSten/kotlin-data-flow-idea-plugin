package me.tbsten.kotlindataflow

import com.intellij.openapi.components.service
import com.intellij.testFramework.PlatformTestUtil
import me.tbsten.kotlindataflow.actions.ShowDataFlowToHereGraphAction
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.service.DataFlowGraphService
import me.tbsten.kotlindataflow.ui.DataFlowUiState

/** The editor action → service → slicer path, as the user triggers it. */
internal class ShowDataFlowGraphActionTest : AnalysisTestBase() {

    fun `test the to here action fills the tool window state with a graph`() {
        myFixture.configureByText(
            "Flow.kt",
            """
            fun use() {
                val a = "raw"
                println(<caret>a)
            }
            """.trimIndent(),
        )
        myFixture.testAction(ShowDataFlowToHereGraphAction())

        val service = project.service<DataFlowGraphService>()
        val deadline = System.currentTimeMillis() + 30_000
        while (service.state.value is DataFlowUiState.Loading && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }

        val state = service.state.value
        assertTrue("expected a graph, got $state", state is DataFlowUiState.Ready)
        val graph = (state as DataFlowUiState.Ready).graph
        assertEquals(SliceDirection.TO_HERE, graph.direction)
        assertTrue(graph.nodes.any { it.code == "\"raw\"" })
    }

    fun `test the action is hidden outside Kotlin files`() {
        myFixture.configureByText("notes.txt", "plain <caret>text")
        val presentation = myFixture.testAction(ShowDataFlowToHereGraphAction())
        assertFalse(presentation.isEnabledAndVisible)
    }
}
