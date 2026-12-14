package com.ghostbb.ginrouteresolver.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GinRouteConflictsTest {
    /** 測試用的簡化路由：source 相同代表來自同一個註冊呼叫。 */
    private data class R(val method: String, val path: String, val source: Int)

    private fun find(vararg routes: R) =
        GinRouteConflicts.find(routes.toList(), { it.method }, { it.path }, { a, b -> a.source == b.source })

    @Test
    fun duplicateMethodAndPath() {
        val a = R("GET", "/api/users", 1)
        val b = R("GET", "/api/users", 2)
        val result = find(a, b, R("POST", "/api/users", 3))
        assertEquals(listOf(GinRouteConflicts.Conflict(b, GinRouteConflicts.Kind.DUPLICATE)), result[a])
        assertEquals(listOf(GinRouteConflicts.Conflict(a, GinRouteConflicts.Kind.DUPLICATE)), result[b])
        assertEquals(2, result.size) // POST 不同 method，不算
    }

    @Test
    fun wildcardNamesMustMatch() {
        val a = R("GET", "/users/:id", 1)
        val b = R("GET", "/users/:name", 2)
        assertEquals(GinRouteConflicts.Kind.WILDCARD, find(a, b)[a]!!.single().kind)
    }

    @Test
    fun anyConflictsWithEveryMethod() {
        val any = R("ANY", "/x", 1)
        val post = R("POST", "/x", 2)
        assertEquals(post, find(any, post)[any]!!.single().other)
    }

    @Test
    fun sameSourceAndDifferentShapesAreFine() {
        assertTrue(find(R("GET", "/a", 1), R("GET", "/a", 1)).isEmpty()) // 同一個呼叫
        assertTrue(find(R("GET", "/users", 1), R("GET", "/users/", 2)).isEmpty()) // 結尾斜線不同
        assertTrue(find(R("GET", "/users/:id", 1), R("GET", "/users/:id/posts", 2)).isEmpty())
    }

    @Test
    fun shape() {
        assertEquals("/users/:/x", GinRouteConflicts.shapeOf("/users/:id/x"))
        assertEquals("/assets/*", GinRouteConflicts.shapeOf("/assets/*filepath"))
    }
}
