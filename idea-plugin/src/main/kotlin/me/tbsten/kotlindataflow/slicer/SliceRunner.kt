package me.tbsten.kotlindataflow.slicer

import com.intellij.analysis.AnalysisScope
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.slicer.DuplicateMap
import com.intellij.slicer.LanguageSlicing
import com.intellij.slicer.SliceAnalysisParams
import com.intellij.slicer.SliceNode
import com.intellij.slicer.SliceLanguageSupportProvider
import com.intellij.slicer.SliceRootNode
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.graph.SliceTreeNode
import me.tbsten.kotlindataflow.graph.SliceTreeToGraph
import me.tbsten.kotlindataflow.graph.SourceAnchor
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPrimaryConstructor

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
        provider.getExpressionAtCaret(atCaret, direction == SliceDirection.TO_HERE)?.let(::wholeCall)
    }

    /**
     * With the caret on the name in `label("a", 2)` / `repository.getItem()` the slicer hands over
     * the bare name, which is no value at all; what the user means is the value of the call.
     */
    private fun wholeCall(target: PsiElement): PsiElement {
        val call = target.parent as? KtCallExpression ?: return target
        if (call.calleeExpression != target) return target
        val qualified = call.parent as? KtQualifiedExpression
        return if (qualified != null && qualified.selectorExpression == call) qualified else call
    }

    fun computeGraph(project: Project, target: PsiElement, direction: SliceDirection, limits: Limits = Limits()): FlowGraph? {
        ProgressManager.checkCanceled()
        return ReadAction.computeBlocking<FlowGraph?, RuntimeException> {
            val provider = LanguageSlicing.getProvider(target) ?: return@computeBlocking null
            val params = SliceAnalysisParams().apply {
                dataFlowToThis = direction == SliceDirection.TO_HERE
                scope = AnalysisScope(project)
            }
            val walker = Walker(project, provider, params, direction, limits)
            val first = walker.rootNode(target) ?: return@computeBlocking null
            val tree = walker.walk(first, depth = 0, derived = false) ?: return@computeBlocking null
            SliceTreeToGraph.convert(tree, direction, truncated = walker.truncated)
        }
    }

    /** The element's code on one line, without the comments in front of a declaration or its body. */
    internal fun codeOf(element: PsiElement): String {
        val range = highlightRange(element)
        val text = element.containingFile?.text?.substring(range.startOffset, range.endOffset) ?: element.text
        // `(val id: Int)` alone says nothing: name the class it constructs.
        val prefix = (element as? KtPrimaryConstructor)?.getContainingClassOrObject()?.name.orEmpty()
        return (prefix + text).lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").take(120)
    }

    /**
     * What a click on the node selects, and what its label shows: the code of the element
     * (`id.toInt()`, from the `i` to the closing parenthesis). A function or class is its signature
     * (not the body, not the comments in front).
     */
    internal fun highlightRange(element: PsiElement): TextRange {
        val firstCode = generateSequence(element.firstChild) { it.nextSibling }
            .firstOrNull { it !is PsiComment && it !is PsiWhiteSpace }
        val start = firstCode?.textRange?.startOffset ?: element.textRange.startOffset
        var end = signatureEnd(element) ?: element.textRange.endOffset
        val text = element.containingFile?.text ?: return TextRange(start, end)
        // Blanks before the body do not belong to the code.
        end = start + text.substring(start, end).trimEnd().length
        return TextRange(start, end)
    }

    /** Where the signature of a function / class ends, i.e. just before its body; null for anything else. */
    private fun signatureEnd(element: PsiElement): Int? = when (element) {
        is KtNamedFunction -> (element.bodyBlockExpression ?: element.equalsToken)?.textRange?.startOffset
        is KtClassOrObject -> element.body?.textRange?.startOffset
        else -> null
    }

    private class Walker(
        private val project: Project,
        private val provider: SliceLanguageSupportProvider,
        private val params: SliceAnalysisParams,
        private val direction: SliceDirection,
        private val limits: Limits,
    ) {
        var truncated = false
        private var visited = 0
        private val duplicates = DuplicateMap()

        /** Elements whose computation was already followed, so that a loop of derivations ends. */
        private val derivedFrom = HashSet<PsiElement>()

        private fun isProjectCode(element: PsiElement): Boolean {
            val file = element.containingFile?.virtualFile ?: return true
            return ProjectFileIndex.getInstance(project).isInContent(file)
        }

        /** The slicer node for [element]; the root node wraps the file, its only child is the element itself. */
        fun rootNode(element: PsiElement): SliceNode? {
            val rootUsage = provider.createRootUsage(element, params)
            return SliceRootNode(project, duplicates, rootUsage).children.singleOrNull()
        }

        fun walk(node: SliceNode, depth: Int, derived: Boolean): SliceTreeNode? {
            ProgressManager.checkCanceled()
            val usage = node.value ?: return null
            val element = usage.element ?: return null
            // The slicer also walks into library sources (stdlib's toInt() ends up in java.lang.Integer):
            // not our code. Stopping here makes the call a computation of its inputs instead.
            if (!isProjectCode(element)) return null
            visited++
            node.calculateDupNode()
            val isDuplicate = node.duplicate != null
            val children = when {
                isDuplicate -> emptyList() // already expanded elsewhere; the graph merges it by key
                depth >= limits.maxDepth || visited >= limits.maxNodes -> {
                    if (node.children.isNotEmpty() || computationsOf(element).isNotEmpty()) truncated = true
                    emptyList()
                }
                else -> {
                    val next = node.children.mapNotNull { walk(it, depth + 1, derived = false) }
                    // The slicer stops where the value is changed (a library call, an operator): go on
                    // through the values the computation reads / the computation the value feeds.
                    next.ifEmpty {
                        computationsOf(element)
                            .filter { derivedFrom.add(it) }
                            .mapNotNull { target -> rootNode(target)?.let { walk(it, depth + 1, derived = true) } }
                    }
                }
            }
            val file = element.containingFile
            val virtualFile = file?.virtualFile
            val document = file?.viewProvider?.document
            val range = highlightRange(element)
            return SliceTreeNode(
                code = codeOf(element),
                container = KotlinNodeKinds.containerOf(element),
                kind = KotlinNodeKinds.kindOf(element),
                anchor = virtualFile?.let {
                    SourceAnchor(
                        filePath = it.path,
                        fileName = it.name,
                        offset = range.startOffset,
                        endOffset = range.endOffset,
                        line = (document?.getLineNumber(range.startOffset.coerceAtMost(document.textLength)) ?: 0) + 1,
                    )
                },
                children = children,
                derived = derived,
            )
        }

        private fun computationsOf(element: PsiElement): List<PsiElement> = when (direction) {
            SliceDirection.TO_HERE -> KotlinDerivation.operandsOf(element)
            SliceDirection.FROM_HERE -> listOfNotNull(KotlinDerivation.resultOf(element))
            SliceDirection.CALLED_FROM -> error("calls are followed by CallerRunner, not the slicer")
        }
    }
}
