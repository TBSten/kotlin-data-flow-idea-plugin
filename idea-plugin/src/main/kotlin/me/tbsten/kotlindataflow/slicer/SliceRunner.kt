package me.tbsten.kotlindataflow.slicer

import com.intellij.analysis.AnalysisScope
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.slicer.DuplicateMap
import com.intellij.slicer.LanguageSlicing
import com.intellij.slicer.SliceAnalysisParams
import com.intellij.slicer.SliceNode
import com.intellij.slicer.SliceRootNode
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.graph.SliceTreeNode
import me.tbsten.kotlindataflow.graph.SliceTreeToGraph
import me.tbsten.kotlindataflow.graph.SourceAnchor

/**
 * Runs IntelliJ's own Data Flow slicer ("Analyze Data Flow to / from Here") and reduces its tree to
 * a [FlowGraph].
 *
 * Must be called off the EDT, under a progress indicator (the slicer calls checkCanceled() on the
 * current indicator): from a `Task.Backgroundable`, or in tests through
 * `ProgressManager.runProcess`.
 */
object SliceRunner {

    data class Limits(val maxDepth: Int = 12, val maxNodes: Int = 150)

    /** The element the slicer would start from for [atCaret], or null when it cannot slice it. */
    fun sliceTarget(atCaret: PsiElement, direction: SliceDirection): PsiElement? = ReadAction.computeBlocking<PsiElement?, RuntimeException> {
        val provider = LanguageSlicing.getProvider(atCaret) ?: return@computeBlocking null
        provider.getExpressionAtCaret(atCaret, direction == SliceDirection.TO_HERE)
    }

    fun computeGraph(project: Project, target: PsiElement, direction: SliceDirection, limits: Limits = Limits()): FlowGraph? {
        ProgressManager.checkCanceled()
        return ReadAction.computeBlocking<FlowGraph?, RuntimeException> {
            val provider = LanguageSlicing.getProvider(target) ?: return@computeBlocking null
            val params = SliceAnalysisParams().apply {
                dataFlowToThis = direction == SliceDirection.TO_HERE
                scope = AnalysisScope(project)
            }
            val rootUsage = provider.createRootUsage(target, params)
            val root = SliceRootNode(project, DuplicateMap(), rootUsage)
            // The root node wraps the file; its only child is the usage for the target itself.
            val first = root.children.singleOrNull() ?: return@computeBlocking null
            val walker = Walker(limits)
            val tree = walker.walk(first, depth = 0) ?: return@computeBlocking null
            SliceTreeToGraph.convert(tree, direction, truncated = walker.truncated)
        }
    }

    /** The element's code on one line, without the comments in front of a declaration. */
    internal fun codeOf(element: PsiElement): String {
        val firstCode = generateSequence(element.firstChild) { it.nextSibling }
            .firstOrNull { it !is PsiComment && it !is PsiWhiteSpace }
        val start = firstCode?.textRange?.startOffset ?: element.textRange.startOffset
        val text = element.containingFile?.text?.substring(start, element.textRange.endOffset) ?: element.text
        return text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").take(120)
    }

    private class Walker(private val limits: Limits) {
        var truncated = false
        private var visited = 0

        fun walk(node: SliceNode, depth: Int): SliceTreeNode? {
            ProgressManager.checkCanceled()
            val usage = node.value ?: return null
            val element = usage.element ?: return null
            visited++
            node.calculateDupNode()
            val isDuplicate = node.duplicate != null
            val children = when {
                isDuplicate -> emptyList() // already expanded elsewhere; the graph merges it by key
                depth >= limits.maxDepth || visited >= limits.maxNodes -> {
                    if (node.children.isNotEmpty()) truncated = true
                    emptyList()
                }
                else -> node.children.mapNotNull { walk(it, depth + 1) }
            }
            val file = element.containingFile
            val virtualFile = file?.virtualFile
            val document = file?.viewProvider?.document
            val offset = usage.navigationOffset.takeIf { it >= 0 } ?: element.textOffset
            return SliceTreeNode(
                code = codeOf(element),
                container = KotlinNodeKinds.containerOf(element),
                kind = KotlinNodeKinds.kindOf(element),
                anchor = virtualFile?.let {
                    SourceAnchor(
                        filePath = it.path,
                        fileName = it.name,
                        offset = offset,
                        line = (document?.getLineNumber(offset.coerceAtMost(document.textLength)) ?: 0) + 1,
                    )
                },
                children = children,
            )
        }
    }
}
