package com.ghostbb.ginrouteresolver.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwagDocTest {
    @Test
    fun parsesRequestRelatedAnnotations() {
        val doc = SwagDoc.parse(
            """
            // CreateUser godoc
            // @Summary      建立使用者
            // @Description  第一行
            // @Description  第二行
            // @Tags         users
            // @Accept       json
            // @Produce      json
            // @Param        orgId   path    int               true   "組織 ID"
            // @Param        dryRun  query   bool              false  "只驗證"  default(false)
            // @Param        X-Trace header  string            false  "追蹤"    example(abc)
            // @Param        body    body    model.CreateUser  true   "使用者資料"
            // @Success      201  {object}  model.User
            // @Security     ApiKeyAuth
            // @Router       /orgs/{orgId}/users [post]
            """.trimIndent().lines(),
        )
        assertEquals("建立使用者", doc.summary)
        assertEquals("第一行 第二行", doc.description)
        assertEquals(listOf("application/json"), doc.accept)
        assertEquals(listOf("application/json"), doc.produce)
        assertEquals(listOf("orgId", "dryRun", "X-Trace", "body"), doc.params.map { it.name })
        assertEquals(SwagDoc.Param("orgId", "path", "int", true, "組織 ID"), doc.params[0])
        assertEquals("false", doc.params[1].example)
        assertEquals("abc", doc.params[2].example)
        assertEquals("model.CreateUser", doc.params[3].type)
        assertEquals(listOf("ApiKeyAuth"), doc.security)
        assertEquals(SwagDoc.Router("/orgs/{orgId}/users", "POST"), doc.router)
    }

    @Test
    fun noAnnotationsIsEmpty() {
        assertTrue(SwagDoc.parse(listOf("// List returns all users.", "// It is paginated.")).isEmpty)
    }

    @Test
    fun mimeAliasesAndSecurityExpressions() {
        val doc = SwagDoc.parse(listOf("// @Accept mpfd", "// @Security OAuth2[write, admin] && ApiKeyAuth"))
        assertEquals(listOf("multipart/form-data"), doc.accept)
        assertEquals(listOf("OAuth2", "ApiKeyAuth"), doc.security)
        assertNull(doc.router)
    }

    @Test
    fun securityDefinitions() {
        val defs = SwagSecurity.parseAll(
            """
            // @title  Demo API
            // @securityDefinitions.apikey ApiKeyAuth
            // @in header
            // @name X-API-Key

            // @securityDefinitions.apikey QueryKey
            // @in query
            // @name token
            // @securityDefinitions.basic BasicAuth
            package main
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                SwagSecurity("ApiKeyAuth", "apikey", headerName = "X-API-Key"),
                SwagSecurity("QueryKey", "apikey", queryName = "token"),
                SwagSecurity("BasicAuth", "basic"),
            ),
            defs,
        )
    }

    /** `@Description.markdown name` 指向外部檔案，不是描述文字。 */
    @Test
    fun ignoresDottedAnnotations() {
        val doc = SwagDoc.parse(listOf("// @Summary 新增活動", "// @Description.markdown flexi_offer_add"))
        assertEquals("新增活動", doc.summary)
        assertEquals(null, doc.description)
    }
}
