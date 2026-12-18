package me.tbsten.kotlindataflow.slicer

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import me.tbsten.kotlindataflow.graph.NodeKind
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * Reads what a slice usage is from its PSI. Purely syntactic, so it can be wrong for e.g. a call
 * that only returns its argument; the role still falls back on the graph's shape.
 */
internal object KotlinNodeKinds {

    fun kindOf(element: PsiElement): NodeKind {
        val e = unwrap(element)
        val parent = e.parent
        return when {
            e is KtConstantExpression -> NodeKind.LITERAL
            e is KtStringTemplateExpression -> if (e.hasInterpolation()) NodeKind.STRING_TEMPLATE else NodeKind.LITERAL
            e is KtParameter -> NodeKind.PARAMETER
            e is KtProperty -> if (e.isLocal) NodeKind.LOCAL_VARIABLE else NodeKind.PROPERTY
            e is KtFunctionLiteral || e is KtNamedFunction || e is KtConstructor<*> -> NodeKind.FUNCTION
            e is KtCallExpression -> callKind(e)
            e is KtDotQualifiedExpression || e is KtSafeQualifiedExpression -> qualifiedKind(e)
            e is KtBinaryExpression && e.operationToken == KtTokens.EQ -> NodeKind.ASSIGNMENT
            e is KtBinaryExpression || e is KtPrefixExpression || e is KtPostfixExpression ||
                e is KtBinaryExpressionWithTypeRHS || e is KtIfExpression || e is KtWhenExpression -> NodeKind.OPERATOR
            parent is KtReturnExpression -> NodeKind.RETURN
            parent is KtValueArgument -> NodeKind.ARGUMENT
            parent is KtBinaryExpression && parent.operationToken == KtTokens.EQ && parent.right == e -> NodeKind.ASSIGNMENT
            e is KtNameReferenceExpression -> NodeKind.REFERENCE
            else -> NodeKind.OTHER
        }
    }

    /**
     * The declaration the element sits in, as `Class.function()` / `Class.property` /
     * `function()`; lambdas are skipped. A function or property names itself.
     */
    fun containerOf(element: PsiElement): String? {
        val declaration = PsiTreeUtil.getParentOfType(element, false, KtNamedFunction::class.java, KtProperty::class.java, KtClassOrObject::class.java)
            ?.let { if (it is KtProperty && it.isLocal) PsiTreeUtil.getParentOfType(it, KtNamedFunction::class.java, KtClassOrObject::class.java) else it }
            ?: return null
        val owner = PsiTreeUtil.getParentOfType(declaration, KtClassOrObject::class.java)?.name
        val name = when (declaration) {
            is KtNamedFunction -> "${declaration.name}()"
            is KtProperty -> declaration.name
            is KtClassOrObject -> declaration.name
            else -> null
        } ?: return owner
        return if (owner != null && declaration !is KtClassOrObject) "$owner.$name" else name
    }

    private fun unwrap(element: PsiElement): PsiElement =
        if (element is KtParenthesizedExpression) element.expression ?: element else element

    private fun callKind(call: KtCallExpression): NodeKind =
        if (isConstructorLike(call)) NodeKind.CONSTRUCTOR_CALL else NodeKind.CALL

    /** A capitalized callee is almost always a constructor (or a factory named like one). */
    fun isConstructorLike(call: KtCallExpression): Boolean {
        val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName().orEmpty()
        return name.firstOrNull()?.isUpperCase() == true
    }

    private fun qualifiedKind(e: PsiElement): NodeKind {
        val selector = when (e) {
            is KtDotQualifiedExpression -> e.selectorExpression
            is KtSafeQualifiedExpression -> e.selectorExpression
            else -> null
        }
        return when (selector) {
            is KtCallExpression -> callKind(selector)
            // `user.name`: reading a property hands the stored value on.
            else -> NodeKind.REFERENCE
        }
    }
}
