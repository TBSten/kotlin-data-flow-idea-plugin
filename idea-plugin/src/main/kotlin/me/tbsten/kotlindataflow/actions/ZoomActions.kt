package me.tbsten.kotlindataflow.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import me.tbsten.kotlindataflow.service.DataFlowGraphService
import me.tbsten.kotlindataflow.ui.FlowGraphZoomState

/** Drives the graph's zoom from the IDE (Find Action, key bindings), like the toolbar buttons do. */
abstract class ZoomAction(private val zoom: FlowGraphZoomState.() -> Unit) : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        project.service<DataFlowGraphService>().zoomState.zoom()
    }
}

class ZoomInAction : ZoomAction(FlowGraphZoomState::zoomIn)

class ZoomOutAction : ZoomAction(FlowGraphZoomState::zoomOut)

class ZoomResetAction : ZoomAction(FlowGraphZoomState::reset)

class ZoomFitAction : ZoomAction(FlowGraphZoomState::requestFit)
