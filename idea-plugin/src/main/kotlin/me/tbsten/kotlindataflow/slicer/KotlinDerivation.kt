package me.tbsten.kotlindataflow.slicer

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentList

/**
 * Where a value is *computed* from other values: `a.trim()`, `x + y`, `"id = $id"`.
 *
 * The slicer only follows a value while it is handed on unchanged, so it stops at a call into a
 * library or at an operator. The graph continues from there through these relations: the operands a
 * computation reads (TO_HERE), and the computation an operand feeds into (FROM_HERE). Purely
 * syntactic, like [KotlinNodeKinds].
 */
internal object KotlinDerivation {

    /** The values that [element] is computed from, or empty when it is not a computation. */
    fun operandsOf(element: PsiElement): List<PsiElement> {
        val e = withoutParentheses(normalize(element))
        val operands: List<KtExpression?> = when {
            e is KtQualifiedExpression -> {
                val call = e.selectorExpression as? KtCallExpression
                when {
                    call == null -> listOf(e.receiverExpression) // `user.name`: the owner it is read from
                    KotlinNodeKinds.isConstructorLike(call) -> emptyList()
                    else -> listOf(e.receiverExpression) + argumentsOf(call)
                }
            }
            e is KtCallExpression -> if (KotlinNodeKinds.isConstructorLike(e)) emptyList() else argumentsOf(e)
            e is KtBinaryExpression -> if (isAssignment(e)) emptyList() else listOf(e.left, e.right)
            e is KtPrefixExpression -> listOf(e.baseExpression)
            e is KtPostfixExpression -> listOf(e.baseExpression)
            e is KtBinaryExpressionWithTypeRHS -> listOf(e.left)
            e is KtStringTemplateExpression -> e.entries.filterIsInstance<KtStringTemplateEntryWithExpression>().map { it.expression }
            else -> emptyList()
        }
        val candidates = operands.filterNotNull().filter { it !is KtLambdaExpression }
        // `getValue("id")`, `x + 1`: a constant only parametrizes the computation. Keep it when it is all there is.
        val meaningful = candidates.filterNot { unwrap(it) is KtConstantExpression || isPlainString(unwrap(it)) }
        return meaningful.ifEmpty { candidates }
    }

    /** The computation that [element] is an operand of, i.e. where the value goes into a new value. */
    fun resultOf(element: PsiElement): PsiElement? {
        var operand: PsiElement = normalize(element)
        if (operand !is KtExpression) return null
        // `(x)` is the same operand as `x`.
        while (operand.parent is KtParenthesizedExpression) operand = operand.parent
        val parent = operand.parent
        return when {
            parent is KtQualifiedExpression && parent.receiverExpression == operand -> parent
            parent is KtValueArgument && parent.getArgumentExpression() == operand -> {
                val call = (parent.parent as? KtValueArgumentList)?.parent as? KtCallExpression
                call?.takeUnless { KotlinNodeKinds.isConstructorLike(it) }?.let(::normalize)
            }
            parent is KtBinaryExpression && !isAssignment(parent) -> parent
            parent is KtPrefixExpression || parent is KtPostfixExpression -> parent
            parent is KtBinaryExpressionWithTypeRHS && parent.left == operand -> parent
            parent is KtStringTemplateEntryWithExpression -> parent.parent as? KtStringTemplateExpression
            else -> null
        }
    }

    /**
     * The slicer may hand over the selector of `a.b()` / `a.b` instead of the whole qualified
     * expression, whose value is the one that matters.
     */
    private fun normalize(element: PsiElement): PsiElement {
        val parent = element.parent
        val isSelector = (element is KtCallExpression || element is KtNameReferenceExpression) &&
            parent is KtQualifiedExpression && parent.selectorExpression == element
        return if (isSelector) parent else element
    }

    private fun argumentsOf(call: KtCallExpression): List<KtExpression?> = call.valueArguments.map { it.getArgumentExpression() }

    private fun isAssignment(e: KtBinaryExpression): Boolean = e.operationToken in KtTokens.ALL_ASSIGNMENTS

    private fun isPlainString(e: KtExpression): Boolean = e is KtStringTemplateExpression && !e.hasInterpolation()

    private fun unwrap(e: KtExpression): KtExpression = withoutParentheses(e) as? KtExpression ?: e

    /** `(a - b)` is computed from the same operands as `a - b`. */
    private fun withoutParentheses(e: PsiElement): PsiElement {
        var current = e
        while (current is KtParenthesizedExpression) current = current.expression ?: return current
        return current
    }
}
