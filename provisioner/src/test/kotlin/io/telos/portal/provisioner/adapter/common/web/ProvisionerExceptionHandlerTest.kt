package io.telos.portal.provisioner.adapter.common.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ProvisionerUnavailableException
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import org.junit.jupiter.api.Test

/** 오류 코드 → HTTP 상태 표 (CLAUDE.md §5-1). 표에 빠진 코드는 when 이 컴파일에서 막는다 */
class ProvisionerExceptionHandlerTest {
    private val handler = ProvisionerExceptionHandler()

    @Test
    fun `오류 코드마다 상태가 정해져 있다`() {
        val expected =
            mapOf(
                ProvisionerErrorCode.INVALID_IDENTIFIER to 400,
                ProvisionerErrorCode.CATALOG_INVALID to 500,
                ProvisionerErrorCode.TENANT_NOT_FOUND to 404,
                ProvisionerErrorCode.APP_OWNER_MISMATCH to 409,
                ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY to 409,
                ProvisionerErrorCode.SCM_APP_NOT_INSTALLED to 409,
                ProvisionerErrorCode.BRANCH_NOT_PROTECTED to 409,
                ProvisionerErrorCode.CI_ENGINE_NOT_READY to 409,
                ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID to 422,
                ProvisionerErrorCode.PROVISIONER_DISABLED to 503,
                ProvisionerErrorCode.PROVISIONER_UNAVAILABLE to 503,
                ProvisionerErrorCode.RECONCILE_IN_PROGRESS to 409,
                ProvisionerErrorCode.TOOL_API_FAILED to 502,
            )
        expected.keys shouldBe ProvisionerErrorCode.entries.toSet()
        expected.forEach { (code, status) -> handler.status(code).value() shouldBe status }
    }

    @Test
    fun `식별자 오류는 400 과 원래 메시지, 도구 실패는 502 와 고정 문구`() {
        handler.domain(InvalidIdentifierException("테넌트 ID 는 RFC 1123 라벨이어야 한다 (길이 70)")).let {
            it.status shouldBe 400
            it.properties!!["code"] shouldBe "INVALID_IDENTIFIER"
            it.detail shouldBe "테넌트 ID 는 RFC 1123 라벨이어야 한다 (길이 70)"
        }
        handler.domain(ReconcileStepException(ProvisionerErrorCode.TOOL_API_FAILED, "GET /api/v2.0/projects → HTTP 500")).let {
            it.status shouldBe 502
            it.detail shouldBe "하위 도구 호출에 실패했습니다"
        }
    }

    @Test
    fun `카탈로그 데이터 오류는 500 이고 내부 경로를 내보내지 않는다`() {
        handler
            .domain(
                io.telos.portal.provisioner.domain.exception
                    .CatalogInvalidException("tenants/x.yaml 의 id 가 파일 이름과 다르다"),
            ).let {
                it.status shouldBe 500
                it.properties!!["code"] shouldBe "CATALOG_INVALID"
                it.detail shouldBe "프로비저너가 요청을 처리하지 못했습니다"
            }
    }

    @Test
    fun `적용 중 409 는 보유자를 detail 과 확장 필드 holder 로, 닿지 않음 503 은 안내 문장을 준다`() {
        handler.domain(ReconcileInProgressException("local:alice")).let {
            it.status shouldBe 409
            it.properties!!["code"] shouldBe "RECONCILE_IN_PROGRESS"
            it.properties!!["holder"] shouldBe "local:alice"
            it.detail shouldContain "local:alice"
        }
        handler.domain(ReconcileInProgressException()).properties!!.containsKey("holder") shouldBe false
        handler.domain(ProvisionerUnavailableException()).let {
            it.status shouldBe 503
            it.properties!!["code"] shouldBe "PROVISIONER_UNAVAILABLE"
            it.detail shouldContain "로컬 실행"
        }
    }
}
