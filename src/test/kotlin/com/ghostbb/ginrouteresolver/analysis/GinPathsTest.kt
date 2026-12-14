package com.ghostbb.ginrouteresolver.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class GinPathsTest {
    @Test
    fun joinMatchesGin() {
        assertEquals("/", GinPaths.join("/", ""))
        assertEquals("/api", GinPaths.join("/", "api"))
        assertEquals("/api", GinPaths.join("/", "/api"))
        assertEquals("/api/v1", GinPaths.join("/api", "/v1"))
        assertEquals("/api/v1", GinPaths.join("/api/", "v1"))
        assertEquals("/api/users/", GinPaths.join("/api", "/users/"))
        assertEquals("/api/users", GinPaths.join("/api/users", ""))
        assertEquals("/api/users/:id", GinPaths.join("/api/users", "/:id"))
        assertEquals("/assets/*filepath", GinPaths.join("/assets", "/*filepath"))
        assertEquals("/a/c", GinPaths.join("/a/b", "../c"))
        assertEquals("/{?}/users", GinPaths.join("/{?}", "/users"))
    }

    @Test
    fun joinAllMatchesPathJoin() {
        assertEquals("a/b", GinPaths.joinAll(listOf("a", "", "b")))
        assertEquals("/a/b", GinPaths.joinAll(listOf("/a/", "/b/")))
        assertEquals("", GinPaths.joinAll(listOf("", "")))
    }

    @Test
    fun clean() {
        assertEquals("/", GinPaths.clean("/"))
        assertEquals("/", GinPaths.clean("//"))
        assertEquals("/a/b", GinPaths.clean("/a//b/./"))
        assertEquals(".", GinPaths.clean(""))
    }

    @Test
    fun placeholders() {
        assertEquals("API_PREFIX", GinPaths.placeholderName("os.Getenv(\"API_PREFIX\")"))
        assertEquals("cfg_Prefix", GinPaths.placeholderName("cfg.Prefix"))
        assertEquals("prefix", GinPaths.placeholderName("?"))
        // 佔位前後的文字保留
        assertEquals("v{{apiVersion}}", GinPaths.replacePlaceholders("v{apiVersion}") { "{{$it}}" })
        assertEquals(
            listOf(GinPaths.Part.Text("v"), GinPaths.Part.Name("apiVersion")),
            GinPaths.splitPlaceholders("v{apiVersion}"),
        )
        assertEquals(false, GinPaths.isUnknownSegment("users"))
        // 佔位內不可含 / { }，否則切段會出錯
        assertEquals("strings.TrimSuffix(base, \"∕\")", GinPaths.placeholderSafe("strings.TrimSuffix(base, \"/\")"))
        assertEquals("X_Request_ID", GinPaths.variableName("X-Request-ID"))
    }
}
