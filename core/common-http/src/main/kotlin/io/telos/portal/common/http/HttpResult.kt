package io.telos.portal.common.http

import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

class HttpResult(
    val status: Int,
    val body: String,
    val headers: Map<String, List<String>>,
    private val mapper: ObjectMapper,
) {
    fun json(): JsonNode = mapper.readTree(body.ifBlank { "null" })

    fun header(name: String): String? =
        headers.entries
            .firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value
            ?.firstOrNull()
}
