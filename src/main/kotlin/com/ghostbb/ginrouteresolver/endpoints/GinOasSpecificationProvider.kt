package com.ghostbb.ginrouteresolver.endpoints

import com.ghostbb.ginrouteresolver.http.GinHttpGenerator
import com.ghostbb.ginrouteresolver.http.GinJsonSample
import com.ghostbb.ginrouteresolver.http.SwagDoc
import com.ghostbb.ginrouteresolver.licensing.GinLicense
import com.goide.psi.GoFunctionOrMethodDeclaration
import com.intellij.microservices.oas.OasSpecificationProvider
import com.intellij.microservices.oas.OpenApiSpecification
import com.intellij.microservices.url.UrlTargetInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Computable
import com.intellij.openapi.vfs.VirtualFile

/**
 * 讓 Endpoints 視窗的 HTTP Client 分頁依 handler 上的 swag 註解產生請求（Pro 功能）：
 * 平台產生請求時會向這個擴充點要 OpenAPI 資料，用來填入 query、header 與 JSON body。
 *
 * 回傳 null 時平台維持原本的格式，所以下列情況都回傳 null：
 * 不是 gin 路由、沒有 Pro 授權、handler 沒有 swag 註解。
 */
class GinOasSpecificationProvider : OasSpecificationProvider {

    override fun getOasSpecification(urlTargetInfo: UrlTargetInfo): OpenApiSpecification? {
        val route = (urlTargetInfo as? GinUrlTargetInfo)?.route ?: return null
        if (!GinLicense.isPro()) return null
        return ApplicationManager.getApplication().runReadAction(Computable<OpenApiSpecification?> {
            val declaration = route.handler?.element as? GoFunctionOrMethodDeclaration ?: return@Computable null
            val doc = SwagDoc.parse(GinHttpGenerator.docComments(declaration))
            if (doc.isEmpty) return@Computable null
            val sample = GinJsonSample(declaration)
            GinOasBuilder.build(
                method = route.method,
                path = route.path,
                handlerName = declaration.name,
                doc = doc,
                securities = GinHttpGenerator.findSecurities(declaration.project).associateBy { it.name },
                bodySample = { type -> sample.valueForSwagType(type) },
            )
        })
    }

    /** 沒有實體的 OpenAPI 檔案。 */
    override fun getOasSpecificationFile(urlTargetInfo: UrlTargetInfo, prefixes: List<String>): VirtualFile? = null
}
