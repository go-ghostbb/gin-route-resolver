package com.ghostbb.ginrouteresolver.http

import com.google.gson.JsonParser
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.search.FilenameIndex
import com.intellij.psi.search.GlobalSearchScope

/**
 * 專案中 HTTP Client 環境檔已定義的變數名稱（所有環境的聯集，含 `$shared`）。
 *
 *     http-client.env.json          { "dev": { "ApiKeyAuth": "..." }, "$shared": { "id": 1 } }
 *     http-client.private.env.json  { "dev": { "ApiKeyAuth": "real-token" } }
 *
 * 產生 .http 時這些變數不在檔案內宣告：檔案內的 `@name = value` 優先於環境檔，宣告了會蓋掉使用者的設定。
 */
object HttpEnvironmentVariables {
    private val FILE_NAMES = listOf("http-client.env.json", "http-client.private.env.json", "rest-client.env.json")

    /** 必須在 read action 中呼叫。 */
    fun names(project: Project): Set<String> {
        val scope = GlobalSearchScope.projectScope(project)
        return FILE_NAMES.asSequence()
            .flatMap { FilenameIndex.getVirtualFilesByName(it, scope) }
            .flatMap { file ->
                runCatching { parse(VfsUtilCore.loadText(file)) }.getOrDefault(emptySet())
            }
            .toSet()
    }

    /** 解析環境檔內容：第一層是環境名稱，第二層是變數。格式不對時回傳空集合。 */
    fun parse(json: String): Set<String> {
        val root = JsonParser.parseString(json)
        if (!root.isJsonObject) return emptySet()
        return root.asJsonObject.entrySet()
            .filter { (_, env) -> env.isJsonObject }
            .flatMap { (_, env) -> env.asJsonObject.keySet() }
            .toSet()
    }
}
