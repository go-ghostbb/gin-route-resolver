package com.ghostbb.ginrouteresolver.analysis

import com.ghostbb.ginrouteresolver.GinFixtureTestCase
import com.ghostbb.ginrouteresolver.endpoints.GinOasSpecificationProvider
import com.ghostbb.ginrouteresolver.endpoints.GinUrlTargetInfo
import com.ghostbb.ginrouteresolver.http.GinHttpGenerator
import com.intellij.microservices.oas.OasSchema

/**
 * Pro 功能的整合測試：middleware 清單、重複路由、依 swag 註解產生 .http。
 * （測試環境沒有 product-descriptor，所以授權判斷一律通過。）
 */
class GinProFeaturesTest : GinFixtureTestCase() {

    fun testMiddlewareChain() {
        setUpProject("example.com/app")
        addGoFile(
            "main.go",
            """
            package main

            import "github.com/gin-gonic/gin"

            func auth() gin.HandlerFunc  { return nil }
            func audit() gin.HandlerFunc { return nil }
            func rate() gin.HandlerFunc  { return nil }
            func cors() gin.HandlerFunc  { return nil }

            func main() {
                r := gin.Default()
                r.Use(cors())
                api := r.Group("/api", rate())
                api.Use(auth())
                api.GET("/me", audit(), h)
                api.Use(audit())
                api.GET("/late", h)
                register(api.Group("/v1"))
                r.Group("/chain").Use(rate()).GET("/x", h)

                bare := gin.New()
                bare.GET("/bare", h)
            }

            func register(g *gin.RouterGroup) {
                g.Use(auth())
                g.GET("/users", h)
            }

            func h(c *gin.Context) {}
            """,
        )
        val byPath = analyse().routes.associate { it.path to it.middlewares }
        val base = listOf("gin.Logger()", "gin.Recovery()", "cors()", "rate()", "auth()")
        // 路由自己的 middleware 接在最後
        assertEquals(base + "audit()", byPath["/api/me"])
        // api.Use(audit()) 在 /me 之後、/late 之前，只影響 /late
        assertEquals(base + "audit()", byPath["/api/late"])
        // 傳進 register 的 group 是在第二個 api.Use 之後建立的，再加上函式內的 g.Use(auth())
        assertEquals(base + "audit()" + "auth()", byPath["/api/v1/users"])
        assertEquals(listOf("gin.Logger()", "gin.Recovery()", "cors()", "rate()"), byPath["/chain/x"])
        assertEquals(emptyList<String>(), byPath["/bare"])

        // 每個 middleware 都能跳到定義：自己寫的 → func auth()；gin.Default() 自帶的 → gin 套件裡的函式
        val me = analyse().routes.single { it.path == "/api/me" }
        val definitions = me.middlewares.zip(me.middlewareSources).map { (name, source) ->
            val target = GinMiddlewareTargets.definition(name, source!!.element!!)
            (target as com.intellij.psi.PsiNamedElement).name + "@" + target.containingFile.name
        }
        assertEquals(
            listOf("Logger@gin.go", "Recovery@gin.go", "cors@main.go", "rate@main.go", "auth@main.go", "audit@main.go"),
            definitions,
        )
    }

    fun testDuplicateRoutes() {
        setUpProject("example.com/app")
        addGoFile(
            "main.go",
            """
            package main

            import "github.com/gin-gonic/gin"

            func main() {
                r := gin.New()
                v1 := r.Group("/v1")
                v1.GET("/users", h)
                r.GET("/v1/users", h)
                v1.GET("/users/:id", h)
                v1.GET("/users/:name", h)
                v1.POST("/users", h)
            }

            func h(c *gin.Context) {}
            """,
        )
        val index = analyse()
        val conflicts = index.conflicts.entries.associate { (route, list) ->
            "${route.method} ${route.path}" to list.map { "${it.kind} ${it.other.path}" }
        }
        assertEquals(
            mapOf(
                "GET /v1/users" to listOf("DUPLICATE /v1/users"),
                "GET /v1/users/:id" to listOf("WILDCARD /v1/users/:name"),
                "GET /v1/users/:name" to listOf("WILDCARD /v1/users/:id"),
            ),
            conflicts,
        )
        assertEquals(2, index.conflicts.keys.count { it.path == "/v1/users" }) // 兩個註冊都要被標出
    }

    fun testHttpRequestsFromSwagAnnotations() {
        setUpSwagProject()
        val routes = analyse().routes.sortedBy { it.path }
        val text = GinHttpGenerator.buildText(project, routes, "http://localhost:8080")
        assertEquals(
            """
            @orgId = 1
            @ApiKeyAuth = changeme

            ### GET /api/v1/health
            # @name health
            GET http://localhost:8080/api/v1/health

            ### 建立使用者
            # orgId (path, required): 組織 ID
            # body (body, required): 資料
            # @name createUser
            POST http://localhost:8080/api/v1/orgs/{{orgId}}/users
            Content-Type: application/json
            X-API-Key: {{ApiKeyAuth}}

            {
              "id": 7,
              "name": "Alice",
              "tags": [
                ""
              ],
              "profile": {
                "age": 0
              }
            }

            """.trimIndent(),
            text,
        )
    }

    /** Endpoints 視窗的 HTTP Client：有 swag 註解時提供 OpenAPI 資料，沒有時回傳 null（維持平台原本的格式）。 */
    fun testOpenApiForEndpointsHttpClient() {
        setUpSwagProject()
        val routes = analyse().routes.associateBy { it.path }
        val provider = GinOasSpecificationProvider()

        assertNull(provider.getOasSpecification(GinUrlTargetInfo(routes.getValue("/api/v1/health"))))

        val spec = provider.getOasSpecification(GinUrlTargetInfo(routes.getValue("/api/v1/orgs/:orgId/users")))!!
        val path = spec.paths.single()
        assertEquals("/api/v1/orgs/{orgId}/users", path.path)
        val op = path.operations.single()
        assertEquals("建立使用者", op.summary)
        assertEquals(
            listOf("PATH orgId", "HEADER X-API-Key={{ApiKeyAuth}}"),
            op.parameters.map { p -> "${p.inPlace.name} ${p.name}" + (p.schema?.default?.let { "=$it" } ?: "") },
        )
        val body = op.requestBody!!.content.getValue("application/json")
        assertEquals("{id=7, name=Alice, tags=[], profile={age=0}}", render(body))
    }

    /** schema → 簡短文字，方便比對：物件列出欄位與 default，陣列以 [] 表示。 */
    private fun render(schema: OasSchema): String = when {
        !schema.properties.isNullOrEmpty() -> schema.properties.orEmpty().joinToString(", ", "{", "}") { "${it.name}=${render(it.schema)}" }
        schema.items != null -> "[]"
        else -> schema.default.orEmpty()
    }

    private fun setUpSwagProject() {
        setUpProject("example.com/app")
        addGoFile(
            "model/user.go",
            """
            package model

            type Base struct {
                ID int64 `json:"id" example:"7"`
            }

            type CreateUser struct {
                Base
                Name    string   `json:"name" example:"Alice"`
                Tags    []string `json:"tags,omitempty"`
                Admin   bool     `json:"-"`
                Profile *Profile `json:"profile"`
                secret  string
            }

            type Profile struct {
                Age int `json:"age"`
            }
            """,
        )
        addGoFile(
            "main.go",
            """
            package main

            import (
                "example.com/app/model"
                "github.com/gin-gonic/gin"
            )

            // @securityDefinitions.apikey ApiKeyAuth
            // @in header
            // @name X-API-Key
            func main() {
                r := gin.New()
                api := r.Group("/api/v1")
                api.POST("/orgs/:orgId/users", createUser)
                api.GET("/health", health)
            }

            // createUser godoc
            // @Summary 建立使用者
            // @Accept  json
            // @Param   orgId path int              true "組織 ID"
            // @Param   body  body model.CreateUser true "資料"
            // @Security ApiKeyAuth
            // @Router  /orgs/{orgId}/users [post]
            func createUser(c *gin.Context) { _ = model.CreateUser{} }

            // health 沒有 swag 註解，維持原本的格式。
            func health(c *gin.Context) {}
            """,
        )
    }

    /** 深層巢狀（slice 中的 struct 再包 slice…）與型別別名都要展開，不能變成 null。 */
    fun testDeeplyNestedJsonSample() {
        setUpProject("example.com/app")
        val file = addGoFile(
            "main.go",
            """
            package main

            type Kind int

            type L1 struct{ A []L2 `json:"a"` }
            type L2 struct{ B []L3 `json:"b"` }
            type L3 struct{ C []L4 `json:"c"` }
            type L4 struct {
                Kind Kind   `json:"kind"`
                IDs  []Kind `json:"ids"`
            }
            """,
        )
        val context = com.intellij.psi.PsiManager.getInstance(project).findFile(file)!!
        val json = com.ghostbb.ginrouteresolver.http.GinJsonSample(context).forSwagType("L1")!!
        assertFalse(json, json.contains("null"))
        assertTrue(json, json.contains("\"kind\": 0"))
    }
}
