package me.tbsten.kotlindataflow

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.components.service
import me.tbsten.kotlindataflow.actions.ZoomInAction
import me.tbsten.kotlindataflow.actions.ZoomOutAction
import me.tbsten.kotlindataflow.actions.ZoomResetAction
import me.tbsten.kotlindataflow.service.DataFlowGraphService

/** The zoom actions registered in plugin.xml move the same state that the toolbar buttons move. */
internal class ZoomActionsTest : AnalysisTestBase() {

    private val service get() = project.service<DataFlowGraphService>()

    fun `test zoom in and out move the zoom the tool window shows`() {
        service.zoomState.reset()
        myFixture.testAction(ZoomInAction())
        assertEquals("110%", service.zoomPercent())
        myFixture.testAction(ZoomOutAction())
        myFixture.testAction(ZoomOutAction())
        assertEquals("90%", service.zoomPercent())
        myFixture.testAction(ZoomResetAction())
        assertEquals("100%", service.zoomPercent())
    }

    fun `test the fit action asks the view to fit`() {
        val before = service.zoomState.fitRequest
        ActionManager.getInstance().getAction("KotlinDataFlow.ZoomFit").let { myFixture.testAction(it) }
        assertEquals(before + 1, service.zoomState.fitRequest)
    }

    fun `test every zoom action is registered under its id`() {
        val manager = ActionManager.getInstance()
        for (id in listOf("KotlinDataFlow.ZoomIn", "KotlinDataFlow.ZoomOut", "KotlinDataFlow.ZoomReset", "KotlinDataFlow.ZoomFit")) {
            assertNotNull("action $id is not registered in plugin.xml", manager.getAction(id))
        }
    }
}
