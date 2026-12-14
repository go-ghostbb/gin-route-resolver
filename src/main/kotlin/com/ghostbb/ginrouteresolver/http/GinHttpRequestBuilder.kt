package com.ghostbb.ginrouteresolver.http

import com.ghostbb.ginrouteresolver.analysis.GinPaths

/**
 * 一個要寫進 .http 檔的請求。
 *
 * @property title `###` 後面的標題
 * @property name `# @name`（HTTP Client 用來在其他請求中參照回應）；null 表示不寫
 * @property comments 標題下方的說明註解
 * @property variables 請求中用到的 `{{變數}}` 與預設值；輸出時在檔案開頭宣告成 `@name = value`
 */
data class HttpRequestSpec(
    val title: String,
    val name: String?,
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: String? = null,
    val comments: List<String> = emptyList(),
    val variables: Map<String, String> = emptyMap(),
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
        val name = handlerName?.let(::requestName)

        // 用到的變數都要給預設值，否則沒有選環境時 HTTP Client 會報「Cannot resolve variable」
        val variables = LinkedHashMap<String, String>()
        fun variable(name: String, default: String): String {
            variables.putIfAbsent(GinPaths.variableName(name), default)
            return variable(name)
        }

        // 路徑參數：值取 @Param ... path 的 example，否則依型別給一個可用的值
        val pathParams = doc?.params.orEmpty().filter { it.location.equals("path", ignoreCase = true) }.associateBy { it.name }
        val url = baseUrl.trimEnd('/') + path.split('/').joinToString("/") { segment ->
            if (segment.startsWith(":") || segment.startsWith("*")) {
                val paramName = segment.drop(1)
                val p = pathParams[paramName]
                variable(paramName, p?.example ?: PATH_DEFAULT)
            } else if (GinPaths.isUnknownSegment(segment)) {
                // 推導不出來的前綴（例如 os.Getenv）：只引用、不給預設值，
                // 讓 HTTP Client 標示「Cannot resolve variable」提醒使用者自己填（給空值會變成 //unknown）
                GinPaths.replacePlaceholders(segment, ::variable)
            } else {
                segment
            }
        }

        if (doc == null || doc.isEmpty) {
            val hasBody = httpMethod in BODY_METHODS
            return HttpRequestSpec(
                title = "$httpMethod $path",
                name = name,
                method = httpMethod,
                url = url,
                headers = if (hasBody) listOf("Content-Type" to JSON) else emptyList(),
                body = if (hasBody) "{}" else null,
                variables = variables,
            )
        }

        val query = ArrayList<String>()
        val headers = ArrayList<Pair<String, String>>()
        val bodyParam = doc.params.firstOrNull { it.location.equals("body", ignoreCase = true) }
        val formParams = doc.params.filter { it.location.equals("formData", ignoreCase = true) }

        for (p in doc.params) {
            when (p.location.lowercase()) {
                "query" -> query += "${p.name}=${p.example ?: variable(p.name, defaultFor(p.type))}"
                "header" -> headers += p.name to (p.example ?: variable(p.name, defaultFor(p.type)))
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
            variable(securityName, SECRET_PLACEHOLDER) // 認證資訊需要使用者自己填
            if (placement.inQuery) query += "${placement.name}=${placement.value}"
            else headers += placement.name to placement.value
        }

        val body = when {
            bodyParam != null -> bodySample(bodyParam.type) ?: bodyParam.example ?: "{}"
            formParams.isNotEmpty() && isMultipart -> multipart(formParams) { p -> variable(p.name, defaultFor(p.type)) }
            formParams.isNotEmpty() -> formParams.joinToString("&") { "${it.name}=${it.example ?: variable(it.name, defaultFor(it.type))}" }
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
            variables = variables,
        )
    }

    /** 沒有 example 時依 swag 型別給預設值。 */
    private fun defaultFor(type: String): String = when (type.lowercase()) {
        "int", "integer", "int32", "int64", "uint", "long", "number", "float", "float32", "float64" -> "1"
        "bool", "boolean" -> "true"
        else -> ""
    }

    /**
     * 輸出成 .http 檔的文字：開頭宣告變數的預設值，接著是各請求，之間空一行。
     *
     *     @orgId = 1
     *     @ApiKeyAuth = changeme
     *
     *     ### 建立使用者
     *     POST http://localhost:8080/api/v1/orgs/{{orgId}}/users
     *
     * - [environmentVariables]：專案 http-client*.env.json 已定義的變數不宣告。
     *   檔案內的 `@name = value` 優先於環境檔，宣告了會蓋掉使用者在環境檔設定的 token 等值。
     * - 同名變數在不同請求的預設值不同時（例如兩條路由的 id example 不同），
     *   宣告第一個值，其他請求直接把值寫進請求中，各自保留自己的 example。
     */
    fun render(requests: List<HttpRequestSpec>, environmentVariables: Set<String> = emptySet()): String {
        val declared = LinkedHashMap<String, String>()
        for (r in requests) for ((k, v) in r.variables) if (k !in environmentVariables) declared.putIfAbsent(k, v)
        val resolved = requests.map { r ->
            r.variables.entries.fold(r) { acc, (k, v) -> if (k in declared && declared[k] != v) acc.inline(k, v) else acc }
        }
        val header = if (declared.isEmpty()) "" else declared.entries.joinToString("") { (k, v) -> "@$k = $v\n" } + "\n"
        return header + renderRequests(resolved)
    }

    /** 把請求中的 `{{name}}` 直接換成值。 */
    private fun HttpRequestSpec.inline(name: String, value: String): HttpRequestSpec {
        val ref = variable(name)
        return copy(
            url = url.replace(ref, value),
            headers = headers.map { (k, v) -> k to v.replace(ref, value) },
            body = body?.replace(ref, value),
            variables = variables - name,
        )
    }

    private fun renderRequests(requests: List<HttpRequestSpec>): String = requests.joinToString("\n") { r ->
        buildString {
            append("### ").append(r.title).append('\n')
            for (c in r.comments) append("# ").append(commentText(c)).append('\n')
            r.name?.let { append("# @name ").append(it).append('\n') }
            append(r.method).append(' ').append(r.url).append('\n')
            for ((k, v) in r.headers) append(k).append(": ").append(v).append('\n')
            if (r.body != null) append('\n').append(r.body).append('\n')
        }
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

    /** 變數引用；名稱中 HTTP Client 不接受的字元換成底線（`X-Request-ID` → `{{X_Request_ID}}`）。 */
    fun variable(name: String) = "{{${GinPaths.variableName(name)}}}"

    /** 路徑參數沒有 example 時的值（數字型 id 最常見，字串參數用 1 也能組出合法的 URL）。 */
    private const val PATH_DEFAULT = "1"

    /** 認證資訊的預設值：明顯是佔位，提醒使用者換成自己的 token。 */
    private const val SECRET_PLACEHOLDER = "changeme"

    /** `# @name` 只能用英數與底線，例如 `h.CreateUser` → `CreateUser`。 */
    private fun requestName(handlerName: String): String? =
        handlerName.substringAfterLast('.').replace(Regex("\\W"), "_").ifEmpty { null }

    private fun multipart(params: List<SwagDoc.Param>, variable: (SwagDoc.Param) -> String): String = buildString {
        for (p in params) {
            append("--").append(BOUNDARY).append('\n')
            if (p.type.equals("file", ignoreCase = true)) {
                append("Content-Disposition: form-data; name=\"").append(p.name).append("\"; filename=\"file\"\n\n")
                append("< ./file\n")
            } else {
                append("Content-Disposition: form-data; name=\"").append(p.name).append("\"\n\n")
                append(p.example ?: variable(p)).append('\n')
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
