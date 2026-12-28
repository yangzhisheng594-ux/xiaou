package com.openschedule.app.support

/** 网页文件选择框给的类型 → 系统选择器的 MIME 类型。 */
internal fun chooserMimeTypes(acceptTypes: List<String>, mimeOf: (String) -> String?): List<String> {
    val types = acceptTypes.mapNotNull { raw ->
        val t = raw.trim()
        when {
            t.isEmpty() -> null
            t.startsWith(".") -> mimeOf(t.removePrefix(".").lowercase())
            else -> t
        }
    }.distinct()
    return types.ifEmpty { listOf("*/*") }
}