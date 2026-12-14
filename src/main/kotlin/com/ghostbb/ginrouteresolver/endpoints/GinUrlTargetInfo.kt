package com.ghostbb.ginrouteresolver.endpoints

import com.ghostbb.ginrouteresolver.GinIcons
import com.ghostbb.ginrouteresolver.analysis.GinPaths
import com.ghostbb.ginrouteresolver.analysis.GinRoute
import com.intellij.microservices.url.Authority
import com.intellij.microservices.url.HTTP_SCHEMES
import com.intellij.microservices.url.UrlPath
import com.intellij.microservices.url.UrlTargetInfo
import com.intellij.psi.PsiElement
import javax.swing.Icon

/**
 * 把一條 [GinRoute] 轉成平台看得懂的 URL 描述。
 * [GinEndpointsProvider] 與 [GinUrlResolverFactory] 共用。
 */
internal class GinUrlTargetInfo(val route: GinRoute) : UrlTargetInfo {
    override val schemes: List<String> get() = HTTP_SCHEMES   // http / https
    override val authorities: List<Authority> get() = emptyList() // 不限定 host
    override val path: UrlPath get() = toUrlPath(route.path)
    override val methods: Set<String> get() = if (route.method == "ANY") emptySet() else setOf(route.method) // 空集合 = 任何 method
    override val icon: Icon get() = GinIcons.Gin
    override val source: String get() = route.location
    override fun resolveToPsiElement(): PsiElement? = route.registration.element
    override val documentationPsiElement: PsiElement? get() = route.handler?.element

    companion object {
        /**
         * gin 路徑 → 平台的 UrlPath（逐段）：
         *   `:id` / `*path` → 變數段（可匹配任何值）
         *   `{...}`         → 也當成變數段，名稱見 [GinPaths.placeholderName]；`v{x}` 這類混合段保留文字
         *   其他            → 固定文字
         *
         * 未知段不用 `PathSegment.Undefined`：HTTP Client 會把它產生成 `{{$placeholder}}`，
         * 顯示成一段空白加黃色底線，看不出原本是什麼；具名變數 `{{API_PREFIX}}` 一看就懂。
         */
        fun toUrlPath(path: String): UrlPath = UrlPath(
            path.split('/').map { segment ->
                when {
                    segment.startsWith(":") || segment.startsWith("*") -> UrlPath.PathSegment.Variable(segment.substring(1))
                    GinPaths.isUnknownSegment(segment) -> unknownSegment(segment)
                    else -> UrlPath.PathSegment.Exact(segment)
                }
            },
        )

        private fun unknownSegment(segment: String): UrlPath.PathSegment {
            val parts = GinPaths.splitPlaceholders(segment).map {
                when (it) {
                    is GinPaths.Part.Text -> UrlPath.PathSegment.Exact(it.text)
                    is GinPaths.Part.Name -> UrlPath.PathSegment.Variable(it.name)
                }
            }
            return parts.singleOrNull() ?: UrlPath.PathSegment.Composite(parts)
        }
    }
}
