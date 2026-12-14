package com.ghostbb.ginrouteresolver.http

/**
 * 一個要寫進 .http 檔的請求。
 *
 * @property title `###` 後面的標題
 * @property name `# @name`（HTTP Client 用來在其他請求中參照回應）；null 表示不寫
 * @property comments 標題下方的說明註解
 */
data class HttpRequestSpec(
    val title: String,
    val name: String?,
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: String? = null,
    val comments: List<String> = emptyList(),
)

/**
 * 把路由（加上 swag 註解，若有）組成 [HttpRequestSpec]，並輸出成 IntelliJ HTTP Client 的 .http 格式。
 * 純邏輯，不碰 PSI；struct → JSON 範例由呼叫端以 [bodySample] 提供。
 *
 * 沒有 swag 註解時維持原本的簡單格式（與 Copy as cURL 一致）：
 * method + URL，POST / PUT / PATCH 附上 `Content-Type: application/json` 與 `{}`。
 */
object GinHttpRequestBuilder {
    private val BODY_METHODS = setOf("POST", "PUT", "PATCH")
    private const val BOUNDARY = "boundary"
    private const val FORM_URLENCODED = "application/x-www-form-urlencoded"
    private const val MULTIPART = "multipart/form-data"
    private const val JSON = "application/json"

    /**
     * @param path 分析出的完整路徑（例如 `/api/v1/users/:id`），一律以它為準，不用 @Router
     * @param handlerName handler 名稱，用於 `# @name`
     * @param bodySample 依 swag 型別（例如 `model.CreateUser`）產生 JSON 範例；產生不出來回傳 null
     * @param securities 專案中的 swag 安全性定義，依名稱查詢
     */
    fun build(
        method: String,
        path: String,
        baseUrl: String,
        handlerName: String?,
        doc: SwagDoc?,
        bodySample: (String) -> String? = { null },
        securities: Map<String, SwagSecurity> = emptyMap(),
    ): HttpRequestSpec {
        val httpMethod = if (method == "ANY") "GET" else method
        val url = baseUrl.trimEnd('/') + pathTemplate(path)
        val name = handlerName?.let(::requestName)

        if (doc == null || doc.isEmpty) {
            val hasBody = httpMethod in BODY_METHODS
            return HttpRequestSpec(
                title = "$httpMethod $path",
                name = name,
                method = httpMethod,
                url = url,
                headers = if (hasBody) listOf("Content-Type" to JSON) else emptyList(),
                body = if (hasBody) "{}" else null,
            )
        }

        val query = ArrayList<String>()
        val headers = ArrayList<Pair<String, String>>()
        val bodyParam = doc.params.firstOrNull { it.location.equals("body", ignoreCase = true) }
        val formParams = doc.params.filter { it.location.equals("formData", ignoreCase = true) }

        for (p in doc.params) {
            when (p.location.lowercase()) {
                "query" -> query += "${p.name}=${p.example ?: variable(p.name)}"
                "header" -> headers += p.name to (p.example ?: variable(p.name))
            }
        }

        // Content-Type：@Accept 優先；沒寫時依參數種類推測
        val contentType = doc.accept.firstOrNull() ?: when {
            bodyParam != null -> JSON
            formParams.any { it.type.equals("file", ignoreCase = true) } -> MULTIPART
            formParams.isNotEmpty() -> FORM_URLENCODED
            else -> null
        }
        val isMultipart = contentType == MULTIPART
        if (contentType != null && (bodyParam != null || formParams.isNotEmpty())) {
            val value = if (isMultipart) "$MULTIPART; boundary=$BOUNDARY" else contentType
            headers.add(0, "Content-Type" to value)
        }
        doc.produce.firstOrNull()?.let { headers += "Accept" to it }

        // @Security：依專案中的 @securityDefinitions 決定放在哪個 header / query
        for (securityName in doc.security) {
            val placement = securityPlacement(securityName, securities[securityName])
            if (placement.inQuery) query += "${placement.name}=${placement.value}"
            else headers += placement.name to placement.value
        }

        val body = when {
            bodyParam != null -> bodySample(bodyParam.type) ?: bodyParam.example ?: "{}"
            formParams.isNotEmpty() && isMultipart -> multipart(formParams)
            formParams.isNotEmpty() -> formParams.joinToString("&") { "${it.name}=${it.example ?: variable(it.name)}" }
            else -> null
        }

        val comments = buildList {
            doc.description?.takeIf { it != doc.summary }?.let(::add)
            for (p in doc.params) {
                if (p.comment != null) add("${p.name} (${p.location}${if (p.required) ", required" else ""}): ${p.comment}")
            }
            val router = doc.router
            if (router != null && !sameRoute(router, path)) {
                add("Note: the swag Router annotation says ${router.method} ${router.path}, but the route is registered at $path")
            }
        }

        return HttpRequestSpec(
            title = doc.summary ?: "$httpMethod $path",
            name = name,
            method = httpMethod,
            url = if (query.isEmpty()) url else url + "?" + query.joinToString("&"),
            headers = headers,
            body = body,
            comments = comments,
        )
    }

    /** 輸出成 .http 檔的文字；多個請求之間空一行。 */
    fun render(requests: List<HttpRequestSpec>): String = requests.joinToString("\n") { r ->
        buildString {
            append("### ").append(r.title).append('\n')
            for (c in r.comments) append("# ").append(commentText(c)).append('\n')
            r.name?.let { append("# @name ").append(it).append('\n') }
            append(r.method).append(' ').append(r.url).append('\n')
            for ((k, v) in r.headers) append(k).append(": ").append(v).append('\n')
            if (r.body != null) append('\n').append(r.body).append('\n')
        }
    }

    // gin 的路徑參數 → HTTP Client 變數，例如 /users/:id → /users/{{id}}；萬用參數（星號開頭）同樣處理
    // （不用文件註解：Kotlin 的註解可以巢狀，內文出現斜線星號會被當成新的註解開頭）
    fun pathTemplate(path: String): String = path.split('/').joinToString("/") { segment ->
        if (segment.startsWith(":") || segment.startsWith("*")) variable(segment.drop(1)) else segment
    }

    // .http 的註解中，「@ 開頭的字」會被當成請求標籤（例如 # @name），解析失敗；換成全形 ＠。
    // 註解換行也要拿掉，否則下一行會變成請求內容。
    private fun commentText(text: String): String = text.replace('@', '＠').replace(Regex("\\s*\\R\\s*"), " ")

    /** 認證資訊放在哪裡：query 參數或 header。 */
    data class SecurityPlacement(val inQuery: Boolean, val name: String, val value: String)

    /** 依 `@securityDefinitions` 決定 `@Security` 要放在哪個 header／query，值用 HTTP Client 變數。 */
    fun securityPlacement(securityName: String, def: SwagSecurity?): SecurityPlacement {
        val type = def?.type.orEmpty()
        val queryName = def?.queryName
        val headerName = def?.headerName
        val v = variable(securityName)
        return when {
            type == "apikey" && queryName != null -> SecurityPlacement(true, queryName, v)
            type == "apikey" && headerName != null -> SecurityPlacement(false, headerName, v)
            type == "basic" -> SecurityPlacement(false, "Authorization", "Basic $v")
            type.startsWith("oauth2") -> SecurityPlacement(false, "Authorization", "Bearer $v")
            else -> SecurityPlacement(false, "Authorization", v)
        }
    }

    fun variable(name: String) = "{{$name}}"

    /** `# @name` 只能用英數與底線，例如 `h.CreateUser` → `CreateUser`。 */
    private fun requestName(handlerName: String): String? =
        handlerName.substringAfterLast('.').replace(Regex("\\W"), "_").ifEmpty { null }

    private fun multipart(params: List<SwagDoc.Param>): String = buildString {
        for (p in params) {
            append("--").append(BOUNDARY).append('\n')
            if (p.type.equals("file", ignoreCase = true)) {
                append("Content-Disposition: form-data; name=\"").append(p.name).append("\"; filename=\"file\"\n\n")
                append("< ./file\n")
            } else {
                append("Content-Disposition: form-data; name=\"").append(p.name).append("\"\n\n")
                append(p.example ?: variable(p.name)).append('\n')
            }
        }
        append("--").append(BOUNDARY).append("--")
    }

    /**
     * @Router 是手寫的，常與實際路徑不一致（例如漏了 group 前綴）。
     * 只比較結尾：`/users/{id}` 與實際的 `/api/v1/users/:id` 視為一致。
     */
    private fun sameRoute(router: SwagDoc.Router, path: String): Boolean {
        val normalized = router.path.replace(Regex("\\{(\\w+)}"), ":$1").trimEnd('/')
        val actual = path.trimEnd('/')
        val shape = { p: String -> p.replace(Regex(":\\w+"), ":") }
        return shape(actual).endsWith(shape(normalized))
    }
}
