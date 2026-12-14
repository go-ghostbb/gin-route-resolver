package com.ghostbb.ginrouteresolver.analysis

/**
 * 找出會讓 gin 啟動時 panic 的路由衝突（純邏輯，不碰 PSI，方便單元測試）：
 *
 *   - [Kind.DUPLICATE]：同一個 method + 同一個路徑註冊兩次
 *     `panic: handlers are already registered for path '/users'`
 *   - [Kind.WILDCARD]：同一個位置的路徑參數名稱不同
 *     `/users/:id` 與 `/users/:name` → `panic: ':name' in new path conflicts with existing wildcard ':id'`
 *
 * gin 每個 method 各有一棵路由樹，所以只比較相同 method 的路由；`Any` 會註冊所有 method。
 *
 * 不涵蓋的情況：同一行註冊因為從兩處呼叫而產生「完全相同」的路由
 * （例如 `registerCommon(v1)` 寫了兩次）——分析時就已經合併成一條，無法分辨。
 */
object GinRouteConflicts {

    enum class Kind { DUPLICATE, WILDCARD }

    /** 與某條路由衝突的另一條路由。 */
    data class Conflict<T>(val other: T, val kind: Kind)

    /** `r.Any()` 實際註冊的 method（gin 的 anyMethods）。 */
    val ANY_METHODS = listOf("GET", "POST", "PUT", "PATCH", "HEAD", "OPTIONS", "DELETE", "CONNECT", "TRACE")

    /**
     * @param sameSource 兩者是否來自同一個註冊呼叫；同一個呼叫產生的不同路由不算衝突
     * @return 有衝突的項目 → 與它衝突的其他項目（依輸入順序）
     */
    fun <T> find(
        items: List<T>,
        method: (T) -> String,
        path: (T) -> String,
        sameSource: (T, T) -> Boolean,
    ): Map<T, List<Conflict<T>>> {
        // 以 (method, 路徑形狀) 分組：參數名稱不同但位置相同的路徑會分在同一組
        val groups = LinkedHashMap<Pair<String, String>, MutableList<T>>()
        for (item in items) {
            val shape = shapeOf(path(item))
            for (m in expandMethod(method(item))) {
                groups.getOrPut(m to shape) { ArrayList() }.add(item)
            }
        }

        val result = LinkedHashMap<T, LinkedHashMap<T, Conflict<T>>>()
        for (group in groups.values) {
            if (group.size < 2) continue
            for (a in group) for (b in group) {
                if (a === b || sameSource(a, b)) continue
                val kind = if (path(a) == path(b)) Kind.DUPLICATE else Kind.WILDCARD
                result.getOrPut(a) { LinkedHashMap() }.putIfAbsent(b, Conflict(b, kind))
            }
        }
        return result.mapValues { it.value.values.toList() }
    }

    private fun expandMethod(method: String): List<String> = if (method == "ANY") ANY_METHODS else listOf(method)

    // 路徑形狀：參數只保留種類、不管名稱，例如 /users/:id → /users/:（萬用參數變成單一個星號）。
    // 結尾的斜線有意義（gin 視為不同路徑），所以保留。
    // （不用文件註解：Kotlin 的註解可以巢狀，內文出現斜線星號會被當成新的註解開頭）
    fun shapeOf(path: String): String = path.split('/').joinToString("/") { segment ->
        when {
            segment.startsWith(":") -> ":"
            segment.startsWith("*") -> "*"
            else -> segment
        }
    }
}
