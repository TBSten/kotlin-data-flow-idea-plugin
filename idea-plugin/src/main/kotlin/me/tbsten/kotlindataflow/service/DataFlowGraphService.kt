package me.tbsten.kotlindataflow.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.tbsten.kotlindataflow.KotlinDataFlowToolWindowFactory
import me.tbsten.kotlindataflow.graph.FlowNode
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.slicer.SliceRunner
import me.tbsten.kotlindataflow.ui.DataFlowUiState
import me.tbsten.kotlindataflow.ui.FlowGraphZoom
import me.tbsten.kotlindataflow.ui.FlowGraphZoomState

/** Holds what the tool window shows and runs the slicer in the background. */
@Service(Service.Level.PROJECT)
class DataFlowGraphService(private val project: Project) {

    private val _state = MutableStateFlow<DataFlowUiState>(DataFlowUiState.Empty)
    val state: StateFlow<DataFlowUiState> = _state.asStateFlow()

    /** The zoom of the graph view. Held here so that it survives re-analysis and so that IDE actions can drive it. */
    val zoomState: FlowGraphZoomState = FlowGraphZoomState()

    /** The element at the caret when the user asked, kept to re-run in the other direction. */
    private var lastAtCaret: SmartPsiElementPointer<PsiElement>? = null

    /** Called on the EDT by the actions. */
    fun analyze(atCaret: PsiElement, direction: SliceDirection) {
        lastAtCaret = SmartPointerManager.createPointer(atCaret)
        ToolWindowManager.getInstance(project).getToolWindow(KotlinDataFlowToolWindowFactory.TOOL_WINDOW_ID)?.show()
        val label = atCaret.text.take(40)
        _state.value = DataFlowUiState.Loading(label, direction)
        object : Task.Backgroundable(project, "Analyzing ${direction.title.lowercase()}", true) {
            override fun run(indicator: ProgressIndicator) {
                val target = SliceRunner.sliceTarget(atCaret, direction)
                if (target == null) {
                    _state.value = DataFlowUiState.Failed("The slicer cannot analyze \"$label\". Put the caret on a variable, property, parameter, function or expression.")
                    return
                }
                val graph = SliceRunner.computeGraph(project, target, direction)
                _state.value = graph?.let { DataFlowUiState.Ready(it) }
                    ?: DataFlowUiState.Failed("No data flow found for \"$label\".")
            }

            override fun onThrowable(error: Throwable) {
                _state.value = DataFlowUiState.Failed("Analysis failed: ${error.message ?: error::class.simpleName}")
            }

            override fun onCancel() {
                _state.value = DataFlowUiState.Empty
            }
        }.queue()
    }

    fun changeDirection(direction: SliceDirection) {
        val element = lastAtCaret?.let { pointer -> ReadAction.compute<PsiElement?, RuntimeException> { pointer.element } } ?: return
        analyze(element, direction)
    }

    /**
     * A one-line description of [state] for the end-to-end tests, which read it through the Driver
     * (`@Remote` proxies can only pass simple values).
     */
    fun debugSummary(): String = when (val s = _state.value) {
        DataFlowUiState.Empty -> "Empty"
        is DataFlowUiState.Loading -> "Loading"
        is DataFlowUiState.Failed -> "Failed: ${s.message}"
        is DataFlowUiState.Ready -> buildString {
            append("Ready direction=${s.graph.direction} nodes=${s.graph.nodes.size} edges=${s.graph.edges.size}")
            append(" roles=" + s.graph.nodes.groupingBy { it.role }.eachCount().toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" })
            append(" codes=" + s.graph.nodes.joinToString("|") { it.code })
        }
    }

    /** The zoom as the toolbar shows it, e.g. "110%". For the end-to-end tests. */
    fun zoomPercent(): String = FlowGraphZoom.percent(zoomState.zoom)

    fun navigate(node: FlowNode) {
        val anchor = node.anchor ?: return
        ApplicationManager.getApplication().invokeLater {
            val file = LocalFileSystem.getInstance().findFileByPath(anchor.filePath) ?: return@invokeLater
            OpenFileDescriptor(project, file, anchor.offset).navigate(true)
        }
    }
}
