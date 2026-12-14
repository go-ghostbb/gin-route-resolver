package com.ghostbb.ginrouteresolver.http

import org.junit.Assert.assertEquals
import org.junit.Test

class GinHttpRequestBuilderTest {
    private val base = "http://localhost:8080"

    /** 沒有 swag 註解：維持原本的簡單格式（與 Copy as cURL 一致）。 */
    @Test
    fun withoutSwagKeepsTheSimpleFormat() {
        val get = GinHttpRequestBuilder.build("GET", "/api/users/:id", base, "GetUser", doc = null)
        val post = GinHttpRequestBuilder.build("POST", "/api/users", base, null, doc = SwagDoc())
        assertEquals(
            """
            @id = 1

            ### GET /api/users/:id
            # @name GetUser
            GET http://localhost:8080/api/users/{{id}}

            ### POST /api/users
            POST http://localhost:8080/api/users
            Content-Type: application/json

            {}

            """.trimIndent(),
            GinHttpRequestBuilder.render(listOf(get, post)),
        )
    }

    @Test
    fun withSwagUsesTheRealPathAndBuildsHeadersAndBody() {
        val doc = SwagDoc.parse(
            listOf(
                "// @Summary 建立使用者",
                "// @Accept json",
                "// @Produce json",
                "// @Param orgId path int true \"組織 ID\"",
                "// @Param dryRun query bool false \"只驗證\"",
                "// @Param body body model.CreateUser true \"資料\"",
                "// @Security ApiKeyAuth",
                "// @Router /orgs/{orgId}/users [post]",
            ),
        )
        val spec = GinHttpRequestBuilder.build(
            method = "POST",
            path = "/api/v1/orgs/:orgId/users",
            baseUrl = base,
            handlerName = "CreateUser",
            doc = doc,
            bodySample = { type -> if (type == "model.CreateUser") "{\n  \"name\": \"Alice\"\n}" else null },
            securities = mapOf("ApiKeyAuth" to SwagSecurity("ApiKeyAuth", "apikey", headerName = "X-API-Key")),
        )
        assertEquals(
            """
            @orgId = 1
            @dryRun = true
            @ApiKeyAuth = changeme

            ### 建立使用者
            # orgId (path, required): 組織 ID
            # dryRun (query): 只驗證
            # body (body, required): 資料
            # @name CreateUser
            POST http://localhost:8080/api/v1/orgs/{{orgId}}/users?dryRun={{dryRun}}
            Content-Type: application/json
            Accept: application/json
            X-API-Key: {{ApiKeyAuth}}

            {
              "name": "Alice"
            }

            """.trimIndent(),
            GinHttpRequestBuilder.render(listOf(spec)),
        )
    }

    /** @Router 手寫錯誤（漏了 group 前綴以外的部分）時，在請求上方提醒。 */
    @Test
    fun warnsWhenRouterAnnotationDoesNotMatch() {
        val doc = SwagDoc.parse(listOf("// @Summary x", "// @Router /users/{id} [get]"))
        val matching = GinHttpRequestBuilder.build("GET", "/api/v1/users/:id", base, null, doc)
        val wrong = GinHttpRequestBuilder.build("GET", "/api/v1/accounts/:id", base, null, doc)
        assertEquals(emptyList<String>(), matching.comments)
        assertEquals(listOf("Note: the swag Router annotation says GET /users/{id}, but the route is registered at /api/v1/accounts/:id"), wrong.comments)
    }

    @Test
    fun multipartForm() {
        val doc = SwagDoc.parse(listOf("// @Accept mpfd", "// @Param avatar formData file true \"頭像\"", "// @Param name formData string false \"名稱\""))
        val spec = GinHttpRequestBuilder.build("POST", "/upload", base, null, doc)
        assertEquals(listOf("Content-Type" to "multipart/form-data; boundary=boundary"), spec.headers)
        assertEquals(
            """
            --boundary
            Content-Disposition: form-data; name="avatar"; filename="file"

            < ./file
            --boundary
            Content-Disposition: form-data; name="name"

            {{name}}
            --boundary--
            """.trimIndent(),
            spec.body,
        )
    }

    @Test
    fun jsonText() {
        assertEquals(
            "{\n  \"a\": [\n    1,\n    \"x\\\"y\"\n  ],\n  \"b\": {},\n  \"c\": null\n}",
            JsonText.write(linkedMapOf("a" to listOf(1, "x\"y"), "b" to emptyMap<String, Any?>(), "c" to null)),
        )
    }

    /** 註解裡的 @ 會被 HTTP Client 當成標籤而解析失敗，輸出時要換掉。 */
    @Test
    fun commentsDoNotContainAtSigns() {
        val spec = HttpRequestSpec("t", "n", "GET", "http://x/", comments = listOf("mail me@x.com", "a\nb"))
        assertEquals("### t\n# mail me＠x.com\n# a b\n# @name n\nGET http://x/\n", GinHttpRequestBuilder.render(listOf(spec)))
    }

    /** 推導不出來的前綴變成具名變數，但不給預設值（空值會變成 //unknown），讓 HTTP Client 提醒使用者填。 */
    @Test
    fun unknownPrefixBecomesAnUndeclaredVariable() {
        val r = GinHttpRequestBuilder.build("GET", "/{os.Getenv(\"API_PREFIX\")}/unknown", base, null, doc = null)
        assertEquals("http://localhost:8080/{{API_PREFIX}}/unknown", r.url)
        assertEquals(emptyMap<String, String>(), r.variables)
        // 混合段保留文字
        val mixed = GinHttpRequestBuilder.build("GET", "/v{apiVersion}/users", base, null, doc = null)
        assertEquals("http://localhost:8080/v{{apiVersion}}/users", mixed.url)
    }

    /** 環境檔已定義的變數不在檔案內宣告，否則會蓋掉環境檔的值。 */
    @Test
    fun variablesDefinedInEnvironmentFilesAreNotDeclared() {
        val doc = SwagDoc.parse(listOf("// @Security ApiKeyAuth"))
        val r = GinHttpRequestBuilder.build("GET", "/users/:id", base, null, doc, securities = mapOf("ApiKeyAuth" to SwagSecurity("ApiKeyAuth", "apikey", headerName = "X-API-Key")))
        val text = GinHttpRequestBuilder.render(listOf(r), environmentVariables = setOf("ApiKeyAuth"))
        assertEquals(true, text.startsWith("@id = 1\n\n"))
        assertEquals(false, text.contains("@ApiKeyAuth"))
        assertEquals(true, text.contains("X-API-Key: {{ApiKeyAuth}}"))
    }

    /** 同名變數預設值不同時，第一個宣告，其他請求直接寫值。 */
    @Test
    fun conflictingDefaultsAreInlined() {
        fun route(path: String, example: String) = GinHttpRequestBuilder.build(
            "GET", path, base, null, SwagDoc.parse(listOf("// @Param id path string true \"\" example($example)")),
        )
        val text = GinHttpRequestBuilder.render(listOf(route("/a/:id", "abc"), route("/b/:id", "42")))
        assertEquals(true, text.startsWith("@id = abc\n\n"))
        assertEquals(true, text.contains("GET http://localhost:8080/a/{{id}}"))
        assertEquals(true, text.contains("GET http://localhost:8080/b/42"))
    }

    /** 含 - 的參數名稱換成底線，`@X-Request-ID` 無法解析。 */
    @Test
    fun variableNamesAreSanitized() {
        val doc = SwagDoc.parse(listOf("// @Param X-Request-ID header string false \"trace\""))
        val text = GinHttpRequestBuilder.render(listOf(GinHttpRequestBuilder.build("GET", "/x", base, null, doc)))
        assertEquals(true, text.contains("@X_Request_ID = \n"))
        assertEquals(true, text.contains("X-Request-ID: {{X_Request_ID}}"))
    }

    @Test
    fun parsesEnvironmentFiles() {
        assertEquals(
            setOf("ApiKeyAuth", "host", "id"),
            HttpEnvironmentVariables.parse("""{"dev": {"ApiKeyAuth": "t", "host": "h"}, "${'$'}shared": {"id": 1}}"""),
        )
    }
}
