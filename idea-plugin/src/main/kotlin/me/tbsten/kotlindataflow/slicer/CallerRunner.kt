package me.tbsten.kotlindataflow.slicer

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiMethod
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.PsiTreeUtil
import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.NodeKind
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.graph.SliceTreeNode
import me.tbsten.kotlindataflow.graph.SliceTreeToGraph
import me.tbsten.kotlindataflow.graph.SourceAnchor
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.asJava.toLightMethods
import org.jetbrains.kotlin.asJava.unwrapped
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassInitializer
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType

/**
 * "Where is this function called from, and where is that called from, up to the UI?" Not a value
 * flow but a chain of call sites, which reads like a stack trace: the outermost call site first, the
 * function the user asked about last. For a class the "calls" are the places it is constructed
 * (where a data class field is set), for a property the places it is read.
 *
 * Must be called off the EDT, under a progress indicator.
 */
object CallerRunner {

    /** The function, class or property that the caret is on or in, or null when there is none. */
    fun targetOf(atCaret: PsiElement): PsiElement? = ReadAction.compute<PsiElement?, RuntimeException> {
        val reference = PsiTreeUtil.getParentOfType(atCaret, false, KtNameReferenceExpression::class.java)
        val resolved = reference?.takeIf { it.textRange.containsOffset(atCaret.textRange.startOffset) }?.let {
            runCatching { it.reference?.resolve() }.getOrNull()
        }
        val declaration = resolved ?: PsiTreeUtil.getParentOfType(
            atCaret, false, KtNamedFunction::class.java, KtProperty::class.java, KtParameter::class.java, KtClassOrObject::class.java,
        )
        normalizeTarget(declaration)
    }

    private fun normalizeTarget(element: PsiElement?): PsiElement? = when (element) {
        // `class Item(val id: Int)`: asking about a field of a class asks where the class is built.
        is KtParameter -> PsiTreeUtil.getParentOfType(element, KtClassOrObject::class.java)
        is KtConstructor<*> -> element.getContainingClassOrObject()
        is KtProperty -> if (element.isLocal) PsiTreeUtil.getParentOfType(element, KtNamedFunction::class.java, KtClassOrObject::class.java) else element
        is KtNamedFunction, is KtClassOrObject -> element
        else -> null
    }

    fun computeGraph(project: Project, target: PsiElement, limits: SliceRunner.Limits = SliceRunner.Limits()): FlowGraph? {
        ProgressManager.checkCanceled()
        return ReadAction.compute<FlowGraph?, RuntimeException> {
            val builder = Builder(project, limits)
            val root = builder.rootNode(target)
            val tree = builder.expand(root, target, depth = 0)
            SliceTreeToGraph.convert(tree, SliceDirection.CALLED_FROM, truncated = builder.truncated)
        }
    }

    private class Builder(private val project: Project, private val limits: SliceRunner.Limits) {
        var truncated = false
        private var sites = 0
        private val onPath = HashSet<PsiElement>()

        fun rootNode(target: PsiElement): SliceTreeNode = node(target, NodeKind.FUNCTION.takeIf { target is KtNamedFunction } ?: kindOfTarget(target), children = emptyList())

        /** [parent] with the call sites of [callee], and theirs in turn. */
        fun expand(parent: SliceTreeNode, callee: PsiElement, depth: Int): SliceTreeNode {
            val children = callSitesOf(callee, depth)
            return if (children.isEmpty()) parent else parent.copy(children = children)
        }

        private fun callSitesOf(callee: PsiElement, depth: Int): List<SliceTreeNode> {
            ProgressManager.checkCanceled()
            if (!onPath.add(callee)) return emptyList() // recursion
            try {
                val found = sitesOf(callee)
                if (depth >= limits.maxDepth || sites + found.size > limits.maxNodes) {
                    if (found.isNotEmpty()) truncated = true
                    if (depth >= limits.maxDepth) return emptyList()
                }
                return found.take((limits.maxNodes - sites).coerceAtLeast(0)).map { site ->
                    sites++
                    val caller = enclosingCallable(site)
                    val node = node(site, KotlinNodeKinds.kindOf(site), children = emptyList())
                    if (caller == null) node else node.copy(children = callSitesOf(caller, depth + 1))
                }
            } finally {
                onPath.remove(callee)
            }
        }

        /**
         * The references that call (or read) [callee], in source order. A call made through the
         * interface or base class that [callee] implements may end up in [callee], so those count too.
         */
        private fun sitesOf(callee: PsiElement): List<PsiElement> {
            val scope = GlobalSearchScope.projectScope(project)
            return (listOf(callee) + overriddenBy(callee)).asSequence()
                .flatMap { declaration -> ReferencesSearch.search(declaration, scope).findAll().asSequence().map { it to declaration } }
                .mapNotNull { (reference, declaration) -> siteOf(reference.element, declaration) }
                .distinct()
                .sortedWith(compareBy({ it.containingFile?.virtualFile?.path }, { it.textRange.startOffset }))
                .toList()
        }

        /** The declarations that [callee] overrides or implements, from the nearest up: `Repository.load()` for `RepositoryImpl.load()`. */
        private fun overriddenBy(callee: PsiElement): List<PsiElement> {
            if (callee !is KtNamedFunction && callee !is KtProperty) return emptyList()
            val seen = LinkedHashSet<PsiElement>()
            // Through the light (Java view) methods: the same hierarchy walk that the IDE's gutter icons use.
            // findSuperMethods() gives the nearest ones only, so walk up until there are no more.
            val pending = ArrayDeque<PsiMethod>((callee as? KtDeclaration)?.toLightMethods().orEmpty())
            val visited = HashSet<PsiMethod>()
            while (pending.isNotEmpty()) {
                val method = pending.removeFirst()
                if (!visited.add(method)) continue
                method.findSuperMethods().forEach { superMethod ->
                    pending += superMethod
                    val declaration = superMethod.unwrapped ?: superMethod
                    // A getter or setter of a property stands for the property.
                    val target = if (declaration is KtPropertyAccessor) declaration.property else declaration
                    if (target != callee) seen += target
                }
            }
            return seen.toList()
        }

        /** The expression that uses [reference] as a call / read, or null for imports, type references and the like. */
        private fun siteOf(reference: PsiElement, callee: PsiElement): PsiElement? {
            if (PsiTreeUtil.getParentOfType(reference, false, KtImportDirective::class.java) != null) return null
            if (PsiTreeUtil.getParentOfType(reference, false, KtTypeReference::class.java) != null && reference.parent is KtUserType) return null
            val name = reference as? KtNameReferenceExpression ?: return null
            val parent = name.parent
            val expression: KtExpression = when {
                parent is KtCallExpression && parent.calleeExpression == name -> parent
                parent is KtCallableReferenceExpression -> parent
                callee is KtProperty -> name
                else -> return null // e.g. the class named as a type, a super type or a receiver of a companion
            }
            val outer = expression.parent
            return if (outer is KtQualifiedExpression && outer.selectorExpression == expression) outer else expression
        }

        /** The function, property or class that [site] sits in; the next step up the chain. */
        private fun enclosingCallable(site: PsiElement): PsiElement? {
            var current: PsiElement? = site
            while (current != null) {
                current = PsiTreeUtil.getParentOfType(current, KtNamedFunction::class.java, KtProperty::class.java, KtClassInitializer::class.java, KtClassOrObject::class.java)
                when (current) {
                    is KtNamedFunction -> return current
                    is KtProperty -> if (!current.isLocal) return current
                    // An init block, a property initializer or a constructor is run when the class is built.
                    is KtClassInitializer -> return PsiTreeUtil.getParentOfType(current, KtClassOrObject::class.java)
                    is KtClassOrObject -> return current
                    else -> Unit
                }
            }
            return null
        }

        private fun kindOfTarget(target: PsiElement): NodeKind = when (target) {
            is KtClassOrObject -> NodeKind.CONSTRUCTOR_CALL
            is KtProperty -> NodeKind.PROPERTY
            else -> NodeKind.FUNCTION
        }

        private fun node(element: PsiElement, kind: NodeKind, children: List<SliceTreeNode>): SliceTreeNode {
            val file = element.containingFile
            val virtualFile = file?.virtualFile
            val document = file?.viewProvider?.document
            val range = SliceRunner.highlightRange(element)
            return SliceTreeNode(
                code = SliceRunner.codeOf(element),
                container = KotlinNodeKinds.containerOf(element),
                kind = kind,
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
            )
        }
    }
}
