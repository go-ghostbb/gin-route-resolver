package com.ghostbb.ginrouteresolver.http

import com.goide.psi.GoFieldDeclaration
import com.goide.psi.GoFile
import com.goide.psi.GoStringLiteral
import com.goide.psi.GoStructType
import com.goide.psi.GoType
import com.goide.psi.GoTypeReferenceExpression
import com.goide.psi.GoTypeSpec
import com.intellij.psi.PsiElement
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiSearchHelper
import com.intellij.psi.util.PsiTreeUtil
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 依 Go 型別產生 JSON 範例，給 .http 的 request body 使用：
 *
 *     type CreateUser struct {
 *         Name  string   `json:"name" example:"Alice"`
 *         Tags  []string `json:"tags"`
 *         Admin bool     `json:"-"`
 *     }
 *     → { "name": "Alice", "tags": [ "" ] }
 *
 * 規則：
 *   - 欄位名稱取 `json` tag，`json:"-"` 與小寫開頭（未匯出）的欄位略過
 *   - 值優先使用 `example` tag，否則依型別給預設值（"" / 0 / false / [] / {}）
 *   - 內嵌 struct 的欄位攤平到外層（與 encoding/json 相同）
 *   - 遇到循環參照時輸出 null
 *
 * 必須在 read action 中使用。
 *
 * @param context 型別名稱出現的位置（handler），用來決定不帶 package 的型別屬於哪個 package
 */
class GinJsonSample(private val context: PsiElement) {
    private val project = context.project
    private val visiting = HashSet<GoTypeSpec>()

    /**
     * swag 的 body 型別 → JSON 文字，例如 `model.CreateUser`、`[]model.Item`、`string`、`object`。
     * 找不到型別時回傳 null。
     */
    fun forSwagType(typeName: String): String? = valueForSwagType(typeName)?.let { JsonText.write(it) }

    /**
     * 同 [forSwagType]，但回傳結構化的值（Map / List / String / Number / Boolean / [JsonText.Raw]），
     * 給需要自行轉換格式的地方使用（例如轉成 OpenAPI schema）。
     */
    fun valueForSwagType(typeName: String): Any? = valueForName(typeName.trim(), 0)

    private fun valueForName(name: String, depth: Int): Any? {
        if (depth > MAX_DEPTH) return null
        if (name.startsWith("[]")) return listOf(valueForName(name.removePrefix("[]"), depth + 1) ?: emptyMap<String, Any?>())
        if (name.startsWith("map[")) return emptyMap<String, Any?>()
        primitive(name.removePrefix("*"))?.let { return it }
        if (name.lowercase() in setOf("object", "interface{}", "any")) return emptyMap<String, Any?>()
        val spec = findTypeSpec(name.removePrefix("*")) ?: return null
        return valueForSpec(spec, depth)
    }

    private fun valueForSpec(spec: GoTypeSpec, depth: Int): Any? {
        if (depth > MAX_DEPTH || !visiting.add(spec)) return null
        try {
            val struct = topLevelStruct(spec)
            if (struct != null) return structValue(struct, depth)
            // type Status string / type IDs []int：依底層型別
            val underlying = PsiTreeUtil.findChildOfType(spec, GoType::class.java)
            val innerType = underlying?.let { PsiTreeUtil.getChildOfType(it, GoType::class.java) } ?: underlying
            return innerType?.let { typeValue(it, depth, example = null) } // 型別別名不算一層
        } finally {
            visiting.remove(spec)
        }
    }

    private fun structValue(struct: GoStructType, depth: Int): Map<String, Any?> {
        val result = LinkedHashMap<String, Any?>()
        val fields = PsiTreeUtil.findChildrenOfType(struct, GoFieldDeclaration::class.java)
            .filter { PsiTreeUtil.getParentOfType(it, GoStructType::class.java) == struct }
        for (field in fields) {
            val tag = PsiTreeUtil.findChildOfType(field, GoStringLiteral::class.java)?.decodedText.orEmpty()
            val jsonTag = tagValue(tag, "json")
            val jsonName = jsonTag?.substringBefore(',')
            if (jsonName == "-") continue
            val example = tagValue(tag, "example")
            val type = PsiTreeUtil.getChildOfType(field, GoType::class.java)
            val names = field.fieldDefinitionList.mapNotNull { it.name }

            if (names.isEmpty()) {
                // 內嵌欄位：沒有 json 名稱時，把內嵌 struct 的欄位攤平到外層
                val embedded = embeddedSpec(field)
                val value = embedded?.let { valueForSpec(it, depth + 1) }
                if (jsonName.isNullOrEmpty() && value is Map<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    result.putAll(value as Map<String, Any?>)
                } else if (embedded != null) {
                    result[jsonName?.ifEmpty { null } ?: embedded.name.orEmpty()] = value
                }
                continue
            }

            for (name in names) {
                if (!name.first().isUpperCase()) continue // 未匯出的欄位不會被序列化
                val key = jsonName?.ifEmpty { null } ?: name
                result[key] = if (type == null) example else typeValue(type, depth + 1, example)
            }
        }
        return result
    }

    /** 欄位型別 → 範例值。 */
    private fun typeValue(type: GoType, depth: Int, example: String?): Any? {
        if (depth > MAX_DEPTH) return null
        val text = type.text.replace(WHITESPACE, "")
        val child = PsiTreeUtil.getChildOfType(type, GoType::class.java)
        return when {
            text.startsWith("*") -> child?.let { typeValue(it, depth, example) } ?: example
            text.startsWith("[]byte") -> example ?: ""
            text.startsWith("[") -> listOf(child?.let { typeValue(it, depth + 1, null) } ?: example)
            text.startsWith("map[") -> emptyMap<String, Any?>()
            type is GoStructType -> structValue(type, depth)
            else -> {
                primitive(text, example)?.let { return it }
                if (text in setOf("interface{}", "any")) return example
                val spec = type.typeReferenceExpression?.reference?.resolve() as? GoTypeSpec
                    ?: return example ?: ""
                valueForSpec(spec, depth) ?: example
            }
        }
    }

    /** 基本型別的範例值；不是基本型別時回傳 null。 */
    private fun primitive(name: String, example: String? = null): Any? = when (name) {
        "string", "time.Duration" -> example ?: ""
        "bool", "boolean" -> example?.toBooleanStrictOrNull() ?: false
        "int", "int8", "int16", "int32", "int64", "uint", "uint8", "uint16", "uint32", "uint64", "integer", "byte", "rune" ->
            example?.toLongOrNull() ?: 0
        "float32", "float64", "number" -> example?.toDoubleOrNull() ?: 0
        "time.Time" -> example ?: "2006-01-02T15:04:05Z"
        "json.RawMessage" -> JsonText.Raw(example ?: "{}")
        else -> null
    }

    /** spec 的底層型別是 struct 時回傳它（`type User struct {...}`）。 */
    private fun topLevelStruct(spec: GoTypeSpec): GoStructType? {
        val struct = PsiTreeUtil.findChildOfType(spec, GoStructType::class.java) ?: return null
        // 確認是「最外層」的 struct，而不是 type Users []struct{...} 這種裡面的
        val prefix = spec.text.substring(0, struct.startOffsetInParentOf(spec)).replace(WHITESPACE, "")
        return if (prefix == spec.name || prefix.startsWith(spec.name.orEmpty() + "[")) struct else null
    }

    private fun PsiElement.startOffsetInParentOf(ancestor: PsiElement): Int =
        textRange.startOffset - ancestor.textRange.startOffset

    private fun embeddedSpec(field: GoFieldDeclaration): GoTypeSpec? {
        val ref = PsiTreeUtil.findChildOfType(field, GoTypeReferenceExpression::class.java) ?: return null
        return ref.reference.resolve() as? GoTypeSpec
    }

    /**
     * 依名稱找型別宣告：`model.CreateUser` 找 package 名稱為 model 的 CreateUser；
     * 不帶 package 時優先找與 handler 同一個 package 的。
     */
    private fun findTypeSpec(qualifiedName: String): GoTypeSpec? {
        val pkg = qualifiedName.substringBeforeLast('.', "").ifEmpty { null }
        val name = qualifiedName.substringAfterLast('.')
        if (name.isEmpty()) return null

        val found = ConcurrentLinkedQueue<GoTypeSpec>() // 搜尋 callback 可能被多個執行緒同時呼叫
        PsiSearchHelper.getInstance(project).processAllFilesWithWord(name, GlobalSearchScope.projectScope(project), { file ->
            if (file is GoFile) {
                PsiTreeUtil.findChildrenOfType(file, GoTypeSpec::class.java).filterTo(found) { it.name == name }
            }
            true
        }, true)
        // 依路徑排序，結果才會固定
        val candidates = found.sortedBy { it.containingFile.virtualFile?.path.orEmpty() }
        if (candidates.isEmpty()) return null

        val contextFile = context.containingFile as? GoFile
        return when {
            pkg != null -> candidates.firstOrNull { it.containingFile.packageName == pkg } ?: candidates.first()
            else -> candidates.firstOrNull {
                it.containingFile.containingDirectory == contextFile?.containingDirectory
            } ?: candidates.first()
        }
    }

    private fun tagValue(tag: String, key: String): String? =
        Regex("""(?:^|\s)$key:"((?:[^"\\]|\\.)*)"""").find(tag)?.groupValues?.get(1)

    companion object {
        private const val MAX_DEPTH = 24 // 循環參照另有 visiting 防護，這裡只防極端情況
        private val WHITESPACE = Regex("\\s+")
    }
}

/** 最小的 JSON 輸出（2 格縮排），只支援範例需要的型別。純邏輯，方便單元測試。 */
object JsonText {
    /** 原封不動輸出的 JSON 片段，例如 json.RawMessage 的範例。 */
    data class Raw(val json: String)

    fun write(value: Any?): String = StringBuilder().also { write(value, it, "") }.toString()

    private fun write(value: Any?, out: StringBuilder, indent: String) {
        when (value) {
            null -> out.append("null")
            is Raw -> out.append(value.json)
            is String -> out.append(quote(value))
            is Number, is Boolean -> out.append(value.toString())
            is Map<*, *> -> {
                if (value.isEmpty()) { out.append("{}"); return }
                out.append("{\n")
                value.entries.forEachIndexed { i, (k, v) ->
                    out.append("$indent  ").append(quote(k.toString())).append(": ")
                    write(v, out, "$indent  ")
                    out.append(if (i < value.size - 1) ",\n" else "\n")
                }
                out.append(indent).append('}')
            }
            is List<*> -> {
                if (value.isEmpty()) { out.append("[]"); return }
                out.append("[\n")
                value.forEachIndexed { i, v ->
                    out.append("$indent  ")
                    write(v, out, "$indent  ")
                    out.append(if (i < value.size - 1) ",\n" else "\n")
                }
                out.append(indent).append(']')
            }
            else -> out.append(quote(value.toString()))
        }
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }
}
