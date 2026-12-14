package com.ghostbb.ginrouteresolver.analysis

/**
 * 路徑拼接規則，刻意做成與 gin 原始碼完全一致，否則推導出的路徑會和實際跑起來的不同。
 *
 * gin 的 `RouterGroup.Group("/v1")` 與 `GET("/users")` 內部都呼叫 `joinPaths(base, relative)`：
 *   - relative 為空字串 → 直接回傳 base（所以 `g.GET("", h)` 等於 group 本身的路徑）
 *   - 否則用 Go 的 `path.Join` 拼起來（會清掉多餘的 `/`、處理 `.` `..`）
 *   - 若 relative 結尾有 `/`，結果也保留結尾的 `/`（`/users/` 與 `/users` 在 gin 是不同路由）
 */
object GinPaths {
    /** `*gin.Engine` 的 base path。 */
    const val ROOT = "/"

    /** 前綴完全推導不出來時，用來佔位的路徑片段。 */
    const val UNKNOWN_SEGMENT = "{?}"

    /** 對應 gin 的 `joinPaths(absolutePath, relativePath)`。 */
    fun join(absolute: String, relative: String): String {
        if (relative.isEmpty()) return absolute.ifEmpty { ROOT }
        val joined = clean("$absolute/$relative")
        return if (relative.endsWith("/") && !joined.endsWith("/")) "$joined/" else joined
    }

    /** 對應 Go 的 `path.Join(a, b, c...)`：空字串的片段會被忽略。 */
    fun joinAll(parts: List<String>): String {
        val nonEmpty = parts.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return ""
        return clean(nonEmpty.joinToString("/"))
    }

    /**
     * 對應 Go 的 `path.Clean`：
     *   `/a//b/./c/..` → `/a/b`
     */
    fun clean(path: String): String {
        if (path.isEmpty()) return "."
        val rooted = path.startsWith("/")
        val out = ArrayList<String>()
        for (seg in path.split('/')) {
            when (seg) {
                "", "." -> {} // 多餘的斜線與 "." 直接略過
                ".." -> when {
                    out.isNotEmpty() && out.last() != ".." -> out.removeAt(out.lastIndex) // 回上一層
                    !rooted -> out.add("..") // 相對路徑才保留開頭的 ".."
                }
                else -> out.add(seg)
            }
        }
        val body = out.joinToString("/")
        return when {
            rooted -> "/$body"
            body.isEmpty() -> "."
            else -> body
        }
    }

    private val STRING_LITERAL = Regex("[\"`]([^\"`]+)[\"`]")
    private val NON_WORD = Regex("\\W+")
    private val PLACEHOLDER = Regex("\\{([^{}]*)}")

    /**
     * 佔位內的原始碼不可含 `/`、`{`、`}`：否則路徑切段（split('/')）與佔位辨識會出錯。
     * 換成外觀相近的字元，顯示時仍看得懂，例如 `strings.TrimSuffix(base, "∕")`。
     */
    fun placeholderSafe(source: String): String =
        source.replace('/', '∕').replace('{', '｛').replace('}', '｝')

    /** 路徑段是否含有推導不出來的部分，例如 `{os.Getenv("API_PREFIX")}`、`v{version}`。 */
    fun isUnknownSegment(segment: String): Boolean = PLACEHOLDER.containsMatchIn(segment)

    /**
     * 佔位內的原始碼 → 變數名稱（給 HTTP Client / OpenAPI 用）：
     *   `os.Getenv("API_PREFIX")` → `API_PREFIX`（有字串常值時用它，通常是設定鍵）
     *   `cfg.Prefix`              → `cfg_Prefix`
     */
    fun placeholderName(source: String): String {
        val raw = STRING_LITERAL.find(source)?.groupValues?.get(1) ?: source
        return variableName(raw).ifEmpty { "prefix" }
    }

    /** HTTP Client 變數名稱只能用英數與底線：`X-Request-ID` → `X_Request_ID`。 */
    fun variableName(name: String): String = name.replace(NON_WORD, "_").trim('_')

    /**
     * 把路徑段中的每個佔位換成 [replacement] 的結果，前後的文字保留：
     *   `v{apiVersion}` → `v` + replacement("apiVersion")
     */
    fun replacePlaceholders(segment: String, replacement: (name: String) -> String): String =
        PLACEHOLDER.replace(segment) { replacement(placeholderName(it.groupValues[1])) }

    /** 把路徑段拆成「文字 / 佔位變數名」的片段，例如 `v{apiVersion}` → [Text("v"), Name("apiVersion")]。 */
    fun splitPlaceholders(segment: String): List<Part> {
        val parts = ArrayList<Part>()
        var last = 0
        for (m in PLACEHOLDER.findAll(segment)) {
            if (m.range.first > last) parts += Part.Text(segment.substring(last, m.range.first))
            parts += Part.Name(placeholderName(m.groupValues[1]))
            last = m.range.last + 1
        }
        if (last < segment.length) parts += Part.Text(segment.substring(last))
        return parts
    }

    sealed interface Part {
        data class Text(val text: String) : Part
        data class Name(val name: String) : Part
    }
}
