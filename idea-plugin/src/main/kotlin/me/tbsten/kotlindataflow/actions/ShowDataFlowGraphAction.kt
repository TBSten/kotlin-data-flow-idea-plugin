package me.tbsten.kotlindataflow.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.service.DataFlowGraphService
import org.jetbrains.kotlin.idea.KotlinLanguage

/** Editor action: slice the element at the caret and show the result as a graph. */
abstract class ShowDataFlowGraphAction(private val direction: SliceDirection) : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val file = e.getData(CommonDataKeys.PSI_FILE)
        e.presentation.isEnabledAndVisible =
            e.project != null && e.getData(CommonDataKeys.EDITOR) != null && file?.language == KotlinLanguage.INSTANCE
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val file = e.getData(CommonDataKeys.PSI_FILE) ?: return
        val element = file.findElementAt(editor.caretModel.offset) ?: return
        project.service<DataFlowGraphService>().analyze(element, direction)
    }
}

class ShowDataFlowToHereGraphAction : ShowDataFlowGraphAction(SliceDirection.TO_HERE)

class ShowDataFlowFromHereGraphAction : ShowDataFlowGraphAction(SliceDirection.FROM_HERE)

class ShowCalledFromGraphAction : ShowDataFlowGraphAction(SliceDirection.CALLED_FROM)
