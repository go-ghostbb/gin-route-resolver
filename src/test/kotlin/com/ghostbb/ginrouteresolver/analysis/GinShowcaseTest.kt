package com.ghostbb.ginrouteresolver.analysis

import com.ghostbb.ginrouteresolver.GinFixtureTestCase
import com.ghostbb.ginrouteresolver.inspections.GinDuplicateRouteInspection
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.util.TextRange

/**
 * samples/gin-showcase：手動測試用的完整範例。範例中每一行註冊旁的註解就是預期結果，
 * 這裡逐條驗證，確保範例與實際行為一致。改了範例記得同步更新。
 */
class GinShowcaseTest : GinFixtureTestCase() {

    fun testAllRoutes() {
        setUpProject("example.com/gin-showcase", sample = "gin-showcase")
        val index = analyse()
        assertEquals(
            sortedSetOf(
                // 1. basics.go
                "GET /basic/health",
                "POST /basic/items", "PUT /basic/items/:id", "PATCH /basic/items/:id", "DELETE /basic/items/:id",
                "HEAD /basic/items", "OPTIONS /basic/items",
                "ANY /basic/any",
                "GET /basic/handle", "GET /basic/match", "POST /basic/match",
                "GET /basic/v1/nested/deep",
                "GET /static/*filepath", "HEAD /static/*filepath",
                "GET /fs/*filepath", "HEAD /fs/*filepath",
                "GET /robots.txt", "HEAD /robots.txt",
                "GET /logo.png", "HEAD /logo.png",
                // 2. paths.go
                "GET /paths/concat/plus", "GET /paths/join/a", "GET /paths/sprintf/v2", "GET /paths/shared/cross",
                "GET /paths/local/:id", "GET /paths/files/*filepath",
                // 3. funcs.go
                "GET /funcs/users", "GET /funcs/users/:id", "PUT /funcs/users/:id/profile",
                "GET /funcs/v1/version", "GET /funcs/v2/version",
                "GET /funcs/ops/status", "GET /funcs/multi-ret/multi",
                "DELETE /funcs/closure/cache", "POST /funcs/var-closure/hook",
                // 4. structs.go
                "GET /structs/admin/dashboard", "DELETE /structs/admin/users/:id", "GET /structs/api/me",
                // 5. interfaces.go（每個實作都接到兩個呼叫點；沒有 /decoy）
                "GET /iface/orders", "GET /iface/single/orders",
                "POST /iface/pay/notify", "POST /iface/single/pay/notify",
                "GET /iface/reports", "GET /iface/single/reports",
                // 6. middleware.go
                "GET /mw/route-level", "GET /mw/before", "GET /mw/after", "GET /mw/admin/stats", "GET /mw/admin/users",
                "GET /mw/chain/x", "GET /mw/var/x", "GET /mw/bare",
                // 7. swag.go
                "POST /api/v1/orgs/:orgId/users", "GET /api/v1/users/:id", "DELETE /api/v1/users/:id",
                "POST /api/v1/upload", "GET /api/v1/plain",
                // 8. conflicts.go
                "GET /conflicts/dup", "GET /conflicts/users/:id", "GET /conflicts/users/:name", "DELETE /conflicts/users/:id",
                "ANY /conflicts/any", "POST /conflicts/any",
                // 9. unresolved.go
                "GET /{os.Getenv(\"API_PREFIX\")}/unknown",
            ),
            index.signatures(),
        )
        // 只有 9. 推導不出來
        assertEquals(listOf("/{os.Getenv(\"API_PREFIX\")}/unknown"), index.routes.filter { !it.complete }.map { it.path })
    }

    fun testMiddlewares() {
        setUpProject("example.com/gin-showcase", sample = "gin-showcase")
        val mw = analyse().routes.associate { "${it.method} ${it.path}" to it.middlewares }
        val base = listOf("gin.Logger()", "gin.Recovery()", "routes.Cors()")
        assertEquals(base, mw["GET /basic/health"])
        assertEquals(base + "rateLimit()" + "auth()" + "audit()", mw["GET /mw/route-level"])
        assertEquals(base + "rateLimit()" + "auth()", mw["GET /mw/before"])
        assertEquals(base + "rateLimit()" + "auth()" + "audit()", mw["GET /mw/after"])
        assertEquals(base + "rateLimit()" + "auth()" + "audit()", mw["GET /mw/admin/stats"])
        assertEquals(base + "rateLimit()" + "auth()" + "audit()" + "adminOnly()", mw["GET /mw/admin/users"])
        assertEquals(base + "rateLimit()", mw["GET /mw/chain/x"])
        assertEquals(base + "authMW", mw["GET /mw/var/x"])
        assertEquals(emptyList<String>(), mw["GET /mw/bare"])
    }

    fun testConflicts() {
        setUpProject("example.com/gin-showcase", sample = "gin-showcase")
        assertEquals(
            listOf(
                "ANY /conflicts/any", "GET /conflicts/dup", "GET /conflicts/dup",
                "GET /conflicts/users/:id", "GET /conflicts/users/:name", "POST /conflicts/any",
            ),
            analyse().conflicts.keys.map { "${it.method} ${it.path}" }.sorted(),
        )
    }

    /** 在編輯器中打開 conflicts.go 時，標示 ← 的路徑字串真的會出現警告。 */
    fun testConflictWarningsInEditor() {
        val root = setUpProject("example.com/gin-showcase", sample = "gin-showcase")
        myFixture.enableInspections(GinDuplicateRouteInspection())
        myFixture.configureFromExistingVirtualFile(root.findFileByRelativePath("routes/conflicts.go")!!)
        val warnings = myFixture.doHighlighting()
            .filter { it.severity == HighlightSeverity.WARNING }
            .map { myFixture.editor.document.getText(TextRange(it.startOffset, it.endOffset)) }
            .sorted()
        assertEquals(
            listOf("\"/any\"", "\"/any\"", "\"/conflicts/dup\"", "\"/dup\"", "\"/users/:id\"", "\"/users/:name\""),
            warnings,
        )
    }
}
