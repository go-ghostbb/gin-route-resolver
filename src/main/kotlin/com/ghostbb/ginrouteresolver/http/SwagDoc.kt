package com.ghostbb.ginrouteresolver.http

/**
 * handler 上的 [swaggo/swag](https://github.com/swaggo/swag) 註解解析結果（純邏輯，方便單元測試）。
 *
 *     // @Summary  建立使用者
 *     // @Accept   json
 *     // @Param    orgId  path   int              true  "組織 ID"
 *     // @Param    body   body   model.CreateUser true  "使用者資料"
 *     // @Security ApiKeyAuth
 *     // @Router   /orgs/{orgId}/users [post]
 *
 * 只取產生請求需要的部分；回應（@Success、@Failure…）不處理。
 */
data class SwagDoc(
    val summary: String? = null,
    val description: String? = null,
    /** @Accept：請求的 Content-Type（已轉成 MIME，例如 application/json）。 */
    val accept: List<String> = emptyList(),
    /** @Produce：回應的 Content-Type，用來產生 Accept header。 */
    val produce: List<String> = emptyList(),
    val params: List<Param> = emptyList(),
    /** @Security 的名稱，例如 ApiKeyAuth。 */
    val security: List<String> = emptyList(),
    /** @Router 的路徑與 method（只用來比對，實際路徑一律用分析結果）。 */
    val router: Router? = null,
) {
    /**
     * @property location path / query / header / body / formData
     * @property type 型別，例如 int、string、file、model.CreateUser、[]model.Item
     * @property example `example(...)` 或 `default(...)` 屬性的值
     */
    data class Param(
        val name: String,
        val location: String,
        val type: String,
        val required: Boolean,
        val comment: String? = null,
        val example: String? = null,
    )

    data class Router(val path: String, val method: String)

    /** 至少有一個 swag 註解（沒有任何註解時，產生請求要維持原本的簡單格式）。 */
    val isEmpty: Boolean
        get() = summary == null && description == null && accept.isEmpty() && produce.isEmpty() &&
            params.isEmpty() && security.isEmpty() && router == null

    companion object {
        // 名稱可含點，例如 @Description.markdown（內容在外部檔案）；這類註解會落到 else 被略過
        private val ANNOTATION = Regex("""^@([\w.]+)\s*(.*)$""")
        private val PARAM = Regex("""^(\S+)\s+(\S+)\s+(\S+)\s+(\S+)\s*(?:"([^"]*)")?\s*(.*)$""")
        private val ROUTER = Regex("""^(\S+)\s+\[(\w+)]""")
        private val ATTRIBUTE = Regex("""(?i)\b(example|default)\(([^)]*)\)""")

        /** swag 的 MIME 簡寫 → 完整 MIME。 */
        private val MIME_ALIASES = mapOf(
            "json" to "application/json",
            "xml" to "application/xml",
            "plain" to "text/plain",
            "html" to "text/html",
            "mpfd" to "multipart/form-data",
            "x-www-form-urlencoded" to "application/x-www-form-urlencoded",
            "json-api" to "application/vnd.api+json",
            "json-stream" to "application/x-json-stream",
            "octet-stream" to "application/octet-stream",
            "png" to "image/png",
            "jpeg" to "image/jpeg",
            "gif" to "image/gif",
        )

        /**
         * @param commentLines handler 上方的註解，每行一個字串；註解符號有沒有去掉都可以
         */
        fun parse(commentLines: List<String>): SwagDoc {
            var doc = SwagDoc()
            for (raw in commentLines) {
                val line = stripCommentMarkers(raw)
                val match = ANNOTATION.matchEntire(line) ?: continue
                val value = match.groupValues[2].trim()
                doc = when (match.groupValues[1].lowercase()) {
                    "summary" -> doc.copy(summary = value.ifEmpty { null })
                    "description" -> doc.copy(description = listOfNotNull(doc.description, value.ifEmpty { null }).joinToString(" ").ifEmpty { null })
                    "accept" -> doc.copy(accept = doc.accept + mimeList(value))
                    "produce" -> doc.copy(produce = doc.produce + mimeList(value))
                    "param" -> parseParam(value)?.let { doc.copy(params = doc.params + it) } ?: doc
                    "security" -> doc.copy(security = doc.security + securityNames(value))
                    "router" -> ROUTER.find(value)?.let { doc.copy(router = Router(it.groupValues[1], it.groupValues[2].uppercase())) } ?: doc
                    else -> doc
                }
            }
            return doc
        }

        private fun stripCommentMarkers(raw: String): String =
            raw.trim().removePrefix("//").removePrefix("/*").removeSuffix("*/").trim().removePrefix("*").trim()

        /** `@Param name in type required "comment" attributes...` */
        private fun parseParam(value: String): Param? {
            val m = PARAM.matchEntire(value) ?: return null
            val (name, location, type, required) = m.destructured
            val example = ATTRIBUTE.findAll(m.groupValues[6])
                .map { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
                .sortedBy { if (it.first == "example") 0 else 1 } // example 優先於 default
                .firstOrNull()?.second
            return Param(
                name = name,
                location = location,
                type = type,
                required = required.equals("true", ignoreCase = true),
                comment = m.groupValues[5].ifEmpty { null },
                example = example?.ifEmpty { null },
            )
        }

        private fun mimeList(value: String): List<String> =
            value.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
                .map { MIME_ALIASES[it.lowercase()] ?: it }

        /** `@Security ApiKeyAuth`、`@Security OAuth2Application[write, admin]`、`@Security A && B` */
        private fun securityNames(value: String): List<String> =
            value.split("&&", "||").map { it.substringBefore('[').trim() }.filter { it.isNotEmpty() }
    }
}

/**
 * 專案中的 swag 安全性定義（通常寫在 main.go）：
 *
 *     // @securityDefinitions.apikey ApiKeyAuth
 *     // @in header
 *     // @name X-API-Key
 *
 * @property type apikey / basic / oauth2...
 * @property headerName apikey 的 header 名稱（`@in header` 時）
 * @property queryName apikey 的 query 參數名稱（`@in query` 時）
 */
data class SwagSecurity(val name: String, val type: String, val headerName: String? = null, val queryName: String? = null) {
    companion object {
        private val DEFINITION = Regex("""^@securityDefinitions\.(\w+)\s+(\S+)""", RegexOption.IGNORE_CASE)
        private val PROPERTY = Regex("""^@(in|name)\s+(\S+)""", RegexOption.IGNORE_CASE)

        /** 從整份檔案的文字中找出所有安全性定義（定義與它下面的 @in / @name 屬性）。 */
        fun parseAll(text: String): List<SwagSecurity> {
            val result = ArrayList<SwagSecurity>()
            var current: Triple<String, String, MutableMap<String, String>>? = null
            fun flush() {
                val (type, name, props) = current ?: return
                val location = props["in"]?.lowercase()
                result += SwagSecurity(
                    name = name,
                    type = type.lowercase(),
                    headerName = props["name"].takeIf { location == null || location == "header" },
                    queryName = props["name"].takeIf { location == "query" },
                )
                current = null
            }
            for (raw in text.lines()) {
                val line = raw.trim().removePrefix("//").trim()
                val def = DEFINITION.find(line)
                if (def != null) {
                    flush()
                    current = Triple(def.groupValues[1], def.groupValues[2], HashMap())
                    continue
                }
                val prop = PROPERTY.find(line)
                if (prop != null && current != null) {
                    current!!.third[prop.groupValues[1].lowercase()] = prop.groupValues[2]
                } else if (!line.startsWith("@")) {
                    flush() // 註解區塊結束
                }
            }
            flush()
            return result
        }
    }
}
