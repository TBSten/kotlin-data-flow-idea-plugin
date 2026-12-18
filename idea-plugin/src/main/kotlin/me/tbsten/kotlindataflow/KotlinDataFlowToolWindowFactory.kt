package me.tbsten.kotlindataflow

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import me.tbsten.kotlindataflow.service.DataFlowGraphService
import me.tbsten.kotlindataflow.ui.KotlinDataFlowToolWindowContent
import org.jetbrains.jewel.bridge.addComposeTab

/**
 * Hosts the tool window's Compose (Jewel) UI.
 *
 * The Composable lives in `src/shared` so that the headless preview renders the same code.
 */
internal class KotlinDataFlowToolWindowFactory : ToolWindowFactory, DumbAware {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val service = project.service<DataFlowGraphService>()
        toolWindow.addComposeTab {
            val state by service.state.collectAsState()
            KotlinDataFlowToolWindowContent(
                state = state,
                onNodeClick = service::navigate,
                onDirectionChange = service::changeDirection,
                zoomState = service.zoomState,
            )
        }
    }

    companion object {
        /** Must match the `id` of `<toolWindow>` in plugin.xml. */
        const val TOOL_WINDOW_ID: String = "Kotlin Data Flow"
    }
}
