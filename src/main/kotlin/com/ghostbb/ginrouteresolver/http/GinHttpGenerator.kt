package com.ghostbb.ginrouteresolver.http

import com.ghostbb.ginrouteresolver.GinBundle
import com.ghostbb.ginrouteresolver.analysis.GinRoute
import com.ghostbb.ginrouteresolver.hints.GinRouteInlayPopup
import com.ghostbb.ginrouteresolver.licensing.GinLicense
import com.goide.psi.GoFunctionOrMethodDeclaration
import com.intellij.ide.scratch.ScratchFileService
import com.intellij.ide.scratch.ScratchRootType
import com.intellij.lang.Language
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiSearchHelper
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 產生 .http 請求（Pro 功能）：讀 handler 上的 swag 註解，組成 IntelliJ HTTP Client 的請求，
 * 存成 scratch 檔並開啟（可直接按執行鈕送出）。
 *
 * handler 沒有 swag 註解時，維持原本的簡單格式（見 [GinHttpRequestBuilder]）。
 */
object GinHttpGenerator {
    private const val HTTP_LANGUAGE_ID = "HTTP Request"

    /** 為這些路由產生請求並開啟；會先檢查授權。 */
    fun open(project: Project, routes: List<GinRoute>) {
        if (!GinLicense.requirePro(project, GinBundle.message("feature.http"))) return
        if (routes.isEmpty()) {
            StatusBar.Info.set(GinBundle.message("http.empty"), project)
            return
        }
        val baseUrl = GinRouteInlayPopup.baseUrl(project)
        ReadAction.nonBlocking<String> { buildText(project, routes, baseUrl) }
            .inSmartMode(project)
            .finishOnUiThread(ModalityState.defaultModalityState()) { text -> openScratch(project, routes, text) }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    /** 產生 .http 文字；必須在 read action 中呼叫。 */
    fun buildText(project: Project, routes: List<GinRoute>, baseUrl: String): String {
        val securities = findSecurities(project).associateBy { it.name }
        val specs = routes.distinctBy { it.method to it.path }.map { route ->
            val handler = route.handler?.element
            val declaration = handler as? GoFunctionOrMethodDeclaration
            val doc = declaration?.let { SwagDoc.parse(docComments(it)) }
            val sample = GinJsonSample(declaration ?: handler ?: route.registration.element ?: return@map null)
            GinHttpRequestBuilder.build(
                method = route.method,
                path = route.path,
                baseUrl = baseUrl,
                handlerName = declaration?.name,
                doc = doc,
                bodySample = { type -> sample.forSwagType(type) },
                securities = securities,
            )
        }.filterNotNull()
        return GinHttpRequestBuilder.render(specs, HttpEnvironmentVariables.names(project))
    }

    private fun openScratch(project: Project, routes: List<GinRoute>, text: String) {
        val fileName = if (routes.size == 1) "gin-${slug(routes[0].path)}.http" else "gin-routes.http"
        val language = Language.findLanguageByID(HTTP_LANGUAGE_ID) ?: PlainTextLanguage.INSTANCE
        val file = ScratchRootType.getInstance()
            .createScratchFile(project, fileName, language, text, ScratchFileService.Option.create_new_always)
            ?: return
        OpenFileDescriptor(project, file).navigate(true)
    }

    private fun slug(path: String): String =
        path.trim('/').replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(40).ifEmpty { "root" }

    /**
     * 宣告上方緊鄰的註解（中間不能有空行），每行一個字串，例如 `// @Summary 建立使用者`。
     * Go plugin 可能把註解放在宣告前面（兄弟節點），也可能放在宣告內部的最前面，兩種都看。
     */
    fun docComments(declaration: PsiElement): List<String> {
        val lines = ArrayList<String>()

        // 宣告內部最前面的註解
        var child = declaration.firstChild
        val inner = ArrayList<String>()
        while (child is PsiComment || child is PsiWhiteSpace) {
            if (child is PsiComment) inner += child.text.lines()
            child = child.nextSibling
        }

        // 宣告前面的兄弟節點
        var prev = declaration.prevSibling
        val before = ArrayList<String>()
        while (prev != null) {
            when {
                prev is PsiComment -> before.addAll(0, prev.text.lines())
                prev is PsiWhiteSpace && prev.text.count { it == '\n' } <= 1 -> Unit
                else -> break
            }
            prev = prev.prevSibling
        }

        lines += before
        lines += inner
        return lines
    }

    /** 專案中所有 `@securityDefinitions.*`（通常寫在 main.go 的註解裡）。 */
    fun findSecurities(project: Project): List<SwagSecurity> {
        val result = ConcurrentLinkedQueue<SwagSecurity>() // 搜尋 callback 可能被多個執行緒同時呼叫
        PsiSearchHelper.getInstance(project).processAllFilesWithWordInComments(
            "securityDefinitions", GlobalSearchScope.projectScope(project),
        ) { file ->
            result += SwagSecurity.parseAll(file.text)
            true
        }
        return result.sortedBy { it.name }
    }
}
