package com.ghostbb.ginrouteresolver.analysis

import com.goide.psi.GoCallExpr
import com.goide.psi.GoExpression
import com.goide.psi.GoFile
import com.goide.psi.GoFunctionDeclaration
import com.goide.psi.GoParenthesesExpr
import com.goide.psi.GoReferenceExpression
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil

/**
 * 分析過程中的一個 middleware：顯示文字 + 它在原始碼中的運算式。
 *
 * - `r.Use(auth())`、`Group("/x", auth())` → expression 是 `auth()`
 * - `gin.Default()` 自帶的 Logger / Recovery → expression 是 `gin.Default()` 這個呼叫
 *
 * equals / hashCode 只看 [name]：分析時用它去重（同一個前綴、同一串 middleware 視為相同），
 * 不同位置寫的同名 middleware 對結果沒有差別。
 */
class GinMiddleware(val name: String, val expression: GoExpression?) {
    override fun equals(other: Any?) = other is GinMiddleware && other.name == name
    override fun hashCode() = name.hashCode()
    override fun toString() = name
}

/** 從 middleware 的運算式找出要跳轉的位置（必須在 read action 中呼叫）。 */
object GinMiddlewareTargets {

    /**
     * middleware 的定義：
     *   `auth()` / `middleware.Auth(cfg)` → `func Auth(...)`
     *   `authMiddleware`（函式值或變數）→ 它的宣告
     *   `gin.Default()` 自帶的 `gin.Logger()` → gin 套件裡的 `func Logger()`
     *   `func(c *gin.Context) {...}`（匿名函式）→ 運算式本身
     * 解析不到時回傳運算式本身。
     */
    fun definition(name: String, expression: GoExpression): PsiElement {
        val e = unwrap(expression)
        val callee = (e as? GoCallExpr)?.expression ?: e
        val resolved = (callee as? GoReferenceExpression)?.resolve() ?: return e

        // gin.Default() 自帶的 middleware：到 gin 套件裡找同名函式
        if (GinPsi.isGin(resolved) && name.startsWith("gin.")) {
            val function = name.removePrefix("gin.").substringBefore('(')
            builtinFunction(resolved, function)?.let { return it }
        }
        return resolved
    }

    private fun builtinFunction(ginElement: PsiElement, function: String): PsiElement? {
        val dir = ginElement.containingFile?.containingDirectory ?: return null
        return dir.files.asSequence()
            .filterIsInstance<GoFile>()
            .flatMap { PsiTreeUtil.getChildrenOfTypeAsList(it, GoFunctionDeclaration::class.java) }
            .firstOrNull { it.name == function }
    }

    private fun unwrap(e: GoExpression): GoExpression {
        var current = e
        while (current is GoParenthesesExpr) current = current.expression ?: return current
        return current
    }
}
