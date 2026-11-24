package io.telos.portal.web

import io.telos.portal.common.web.ApiProblems
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * MVC 밖(보안 필터)에서 problem+json 을 쓴다. MVC 안의 오류는 ProblemDetail 을 돌려주면 Spring 이 같은 모양으로 쓴다.
 * 필드 순서와 이름은 RFC 9457 과 ApiProblems 확장 필드를 따른다
 */
@Component
class ProblemWriter(
    private val json: JsonMapper,
) {
    fun write(
        request: HttpServletRequest,
        response: HttpServletResponse,
        status: HttpStatus,
        code: String,
        detail: String,
    ) {
        val problem = ApiProblems.of(status, code, detail)
        val body =
            linkedMapOf<String, Any?>(
                "type" to problem.type.toString(),
                "title" to problem.title,
                "status" to problem.status,
                "detail" to problem.detail,
                "instance" to request.requestURI,
            ) + problem.properties.orEmpty()
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        json.writeValue(response.outputStream, body)
    }
}
