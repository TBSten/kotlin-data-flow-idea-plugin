package me.tbsten.kotlindataflow.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.tbsten.kotlindataflow.KotlinDataFlowToolWindowFactory
import me.tbsten.kotlindataflow.graph.FlowNode
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.slicer.CallerRunner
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

    /** The analysis that is still running, cancelled when the user asks for another one. */
    @Volatile
    private var running: ProgressIndicator? = null

    /** How many analyses ended with a graph or a failure; the end-to-end tests wait for it to grow. */
    private val finishedRuns = AtomicInteger()

    fun debugFinishedRuns(): Int = finishedRuns.get()

    /** Numbers the analyses so that a slow, superseded one cannot overwrite the newer result. */
    private val generation = AtomicInteger()

    /** Called on the EDT by the actions. */
    fun analyze(atCaret: PsiElement, direction: SliceDirection) {
        lastAtCaret = SmartPointerManager.createPointer(atCaret)
        ToolWindowManager.getInstance(project).getToolWindow(KotlinDataFlowToolWindowFactory.TOOL_WINDOW_ID)?.show()
        // A comment or a blank has no code to show: do not put its text into the messages.
        val inComment = PsiTreeUtil.getParentOfType(atCaret, PsiComment::class.java, false) != null // also KDoc
        val label = atCaret.text.trim().take(40).takeUnless { inComment || atCaret is PsiWhiteSpace }
            ?.ifEmpty { null } ?: "the element at the caret"
        val id = generation.incrementAndGet()
        running?.cancel()
        if (DumbService.isDumb(project)) {
            _state.value = DataFlowUiState.Failed("Indexing is in progress. Try again when it has finished.")
            return
        }
        _state.value = DataFlowUiState.Loading(label, direction)
        object : Task.Backgroundable(project, "Analyzing ${direction.title.lowercase()}", true) {
            private fun publish(state: DataFlowUiState) {
                if (generation.get() != id) return
                _state.value = state
                if (state is DataFlowUiState.Ready || state is DataFlowUiState.Failed) finishedRuns.incrementAndGet()
            }

            override fun run(indicator: ProgressIndicator) {
                running = indicator
                val graph = when (direction) {
                    SliceDirection.CALLED_FROM -> {
                        val target = CallerRunner.targetOf(atCaret)
                            ?: return publish(DataFlowUiState.Failed("No function, class or property to find the callers of at \"$label\"."))
                        CallerRunner.computeGraph(project, target)
                    }
                    else -> {
                        val target = SliceRunner.sliceTarget(atCaret, direction)
                            ?: return publish(
                                DataFlowUiState.Failed("The slicer cannot analyze \"$label\". Put the caret on a variable, property, parameter, function or expression."),
                            )
                        SliceRunner.computeGraph(project, target, direction)
                    }
                }
                publish(graph?.let { DataFlowUiState.Ready(it) } ?: DataFlowUiState.Failed("No ${direction.title.lowercase()} found for \"$label\"."))
            }

            override fun onThrowable(error: Throwable) {
                publish(DataFlowUiState.Failed("Analysis failed: ${error.message ?: error::class.simpleName}"))
            }

            override fun onCancel() {
                // Only the user cancelling (the progress bar) lands here as the newest analysis.
                publish(DataFlowUiState.Empty)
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
            append(" edges=" + s.graph.edges.joinToString("|") { e -> "${s.graph.node(e.from).code}${if (e.derived) "~>" else "->"}${s.graph.node(e.to).code}" })
        }
    }

    /** The zoom as the toolbar shows it, e.g. "110%". For the end-to-end tests. */
    fun zoomPercent(): String = FlowGraphZoom.percent(zoomState.zoom)

    /** Clicks the node whose code contains [codePart], as the end-to-end tests do. Returns false when there is none. */
    fun debugClickNode(codePart: String): Boolean {
        val graph = (_state.value as? DataFlowUiState.Ready)?.graph ?: return false
        val node = graph.nodes.firstOrNull { it.code.contains(codePart) } ?: return false
        navigate(node)
        return true
    }

    /** The text selected in the editor that is in front, once the navigation of [debugClickNode] has run. */
    fun debugSelectedText(): String {
        var text = ""
        ApplicationManager.getApplication().invokeAndWait {
            text = FileEditorManager.getInstance(project).selectedTextEditor?.selectionModel?.selectedText.orEmpty()
        }
        return text
    }

    fun navigate(node: FlowNode) {
        val anchor = node.anchor ?: return
        ApplicationManager.getApplication().invokeLater {
            val file = LocalFileSystem.getInstance().findFileByPath(anchor.filePath) ?: return@invokeLater
            // Select the whole code of the node (`id.toInt()`), not just put the caret at its start.
            val editor = FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, file, anchor.offset), true)
            editor?.selectionModel?.setSelection(anchor.offset, anchor.endOffset)
        }
    }
}
