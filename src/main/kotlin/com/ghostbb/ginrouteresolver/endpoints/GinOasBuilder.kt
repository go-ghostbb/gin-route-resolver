package com.ghostbb.ginrouteresolver.endpoints

import com.ghostbb.ginrouteresolver.analysis.GinPaths
import com.ghostbb.ginrouteresolver.http.GinHttpRequestBuilder
import com.ghostbb.ginrouteresolver.http.JsonText
import com.ghostbb.ginrouteresolver.http.SwagDoc
import com.ghostbb.ginrouteresolver.http.SwagSecurity
import com.intellij.microservices.oas.OasComponents
import com.intellij.microservices.oas.OasEndpointPath
import com.intellij.microservices.oas.OasHttpMethod
import com.intellij.microservices.oas.OasOperation
import com.intellij.microservices.oas.OasParameter
import com.intellij.microservices.oas.OasParameterIn
import com.intellij.microservices.oas.OasParameterStyle
import com.intellij.microservices.oas.OasProperty
import com.intellij.microservices.oas.OasRequestBody
import com.intellij.microservices.oas.OasSchema
import com.intellij.microservices.oas.OasSchemaType
import com.intellij.microservices.oas.OpenApiSpecification

/**
 * 把一條路由的 swag 註解轉成平台的 OpenAPI 模型（[OpenApiSpecification]）。
 * Endpoints 視窗的 HTTP Client 分頁依它產生 query、header 與 JSON body。
 *
 * 規則與 [GinHttpRequestBuilder] 一致：路徑一律用分析結果、`@Security` 依 `@securityDefinitions` 放進 header 或 query。
 * 不碰 PSI：body 的範例值由呼叫端以 [bodySample] 提供（見 GinJsonSample.valueForSwagType）。
 */
object GinOasBuilder {
    private const val JSON = "application/json"
    private const val FORM_URLENCODED = "application/x-www-form-urlencoded"
    private const val MULTIPART = "multipart/form-data"

    fun build(
        method: String,
        path: String,
        handlerName: String?,
        doc: SwagDoc,
        securities: Map<String, SwagSecurity> = emptyMap(),
        bodySample: (String) -> Any? = { null },
    ): OpenApiSpecification {
        val params = ArrayList<OasParameter>()

        // 路徑參數：以實際路徑為準，說明與型別取自 @Param ... path
        val docByName = doc.params.associateBy { it.name }
        for (segment in path.split('/')) {
            if (GinPaths.isUnknownSegment(segment)) { // 推導不出來的前綴，同樣當路徑參數
                for (part in GinPaths.splitPlaceholders(segment)) {
                    if (part is GinPaths.Part.Name && params.none { it.name == part.name }) {
                        params += parameter(part.name, OasParameterIn.PATH, segment, true, primitiveSchema("string", null))
                    }
                }
                continue
            }
            if (!segment.startsWith(":") && !segment.startsWith("*")) continue
            val name = segment.drop(1)
            val p = docByName[name]?.takeIf { it.location.equals("path", ignoreCase = true) }
            params += parameter(name, OasParameterIn.PATH, p?.comment, true, primitiveSchema(p?.type, p?.example))
        }

        for (p in doc.params) {
            val location = when (p.location.lowercase()) {
                "query" -> OasParameterIn.QUERY
                "header" -> OasParameterIn.HEADER
                else -> continue
            }
            params += parameter(p.name, location, p.comment, p.required, primitiveSchema(p.type, p.example))
        }
        for (securityName in doc.security) {
            val placement = GinHttpRequestBuilder.securityPlacement(securityName, securities[securityName])
            val location = if (placement.inQuery) OasParameterIn.QUERY else OasParameterIn.HEADER
            params += parameter(placement.name, location, securityName, true, primitiveSchema("string", placement.value))
        }

        val operation = OasOperation(
            oasMethod(method),
            emptyList(),
            doc.description,
            doc.summary,
            handlerName,
            false,
            params,
            requestBody(doc, bodySample),
            emptyList(),
        )
        val oasPath = path.split('/').joinToString("/") { segment ->
            when {
                segment.startsWith(":") || segment.startsWith("*") -> "{${segment.drop(1)}}"
                GinPaths.isUnknownSegment(segment) -> GinPaths.replacePlaceholders(segment) { "{$it}" }
                else -> segment
            }
        }
        return OpenApiSpecification(listOf(OasEndpointPath(oasPath, doc.summary, listOf(operation))), OasComponents(emptyMap()), emptyList())
    }

    private fun requestBody(doc: SwagDoc, bodySample: (String) -> Any?): OasRequestBody? {
        val bodyParam = doc.params.firstOrNull { it.location.equals("body", ignoreCase = true) }
        val formParams = doc.params.filter { it.location.equals("formData", ignoreCase = true) }
        return when {
            bodyParam != null -> {
                val contentType = doc.accept.firstOrNull() ?: JSON
                OasRequestBody(mapOf(contentType to schemaOf(bodySample(bodyParam.type))), bodyParam.required)
            }
            formParams.isNotEmpty() -> {
                val contentType = doc.accept.firstOrNull()
                    ?: if (formParams.any { it.type.equals("file", ignoreCase = true) }) MULTIPART else FORM_URLENCODED
                val properties = formParams.map { OasProperty(it.name, primitiveSchema(it.type, it.example)) }
                OasRequestBody(mapOf(contentType to objectSchema(properties)), formParams.any { it.required })
            }
            else -> null
        }
    }

    /** OPTIONS / HEAD 等都有對應；ANY 與平台不支援的 method（CONNECT）一律當 GET。 */
    private fun oasMethod(method: String): OasHttpMethod =
        OasHttpMethod.entries.firstOrNull { it.name == method } ?: OasHttpMethod.GET

    private fun parameter(name: String, location: OasParameterIn, description: String?, required: Boolean, schema: OasSchema) =
        OasParameter(name, location, description, required, false, schema, OasParameterStyle.DEFAULT)

    /** GinJsonSample 產生的範例值 → schema；範例值放在 default，HTTP Client 會用它當預填值。 */
    fun schemaOf(value: Any?): OasSchema = when (value) {
        is Map<*, *> -> objectSchema(value.map { (k, v) -> OasProperty(k.toString(), schemaOf(v)) })
        is List<*> -> schema(OasSchemaType.ARRAY, items = schemaOf(value.firstOrNull()))
        is String -> schema(OasSchemaType.STRING, default = value.ifEmpty { null })
        is Boolean -> schema(OasSchemaType.BOOLEAN, default = value.toString())
        is Int, is Long, is Short, is Byte -> schema(OasSchemaType.INTEGER, default = value.toString())
        is Number -> schema(OasSchemaType.NUMBER, default = value.toString())
        is JsonText.Raw -> schema(OasSchemaType.OBJECT)
        else -> schema(OasSchemaType.OBJECT)
    }

    /** swag 參數型別（int、string、bool…）→ schema。 */
    private fun primitiveSchema(type: String?, example: String?): OasSchema {
        val schemaType = when (type?.lowercase()) {
            "int", "integer", "int32", "int64", "uint", "long" -> OasSchemaType.INTEGER
            "number", "float", "float32", "float64", "double" -> OasSchemaType.NUMBER
            "bool", "boolean" -> OasSchemaType.BOOLEAN
            else -> OasSchemaType.STRING
        }
        return schema(schemaType, default = example)
    }

    private fun objectSchema(properties: List<OasProperty>) = schema(OasSchemaType.OBJECT, properties = properties)

    private fun schema(
        type: OasSchemaType,
        default: String? = null,
        items: OasSchema? = null,
        properties: List<OasProperty> = emptyList(),
    ) = OasSchema(type, null, default, items, properties, null, emptyList(), emptyList(), false, false)
}
