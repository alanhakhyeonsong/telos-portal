package io.telos.portal.delivery.adapter.common.web

import io.kotest.matchers.shouldBe
import io.telos.portal.common.web.FieldProblem
import io.telos.portal.delivery.domain.exception.CatalogWriteUnavailableException
import io.telos.portal.delivery.domain.exception.ChartVersionUnsupportedException
import io.telos.portal.delivery.domain.exception.ConcurrentUpdateException
import io.telos.portal.delivery.domain.exception.DeliveryNotFoundException
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.exception.RegistrationInProgressException
import io.telos.portal.delivery.domain.exception.RolloutInProgressException
import io.telos.portal.delivery.domain.exception.RolloutRequestInvalidException
import io.telos.portal.delivery.domain.exception.RolloutScaleDownPendingException
import io.telos.portal.delivery.domain.exception.RolloutStateConflictException
import io.telos.portal.delivery.domain.exception.ScmApiFailedException
import io.telos.portal.delivery.domain.exception.StrategyNotSupportedException
import io.telos.portal.delivery.domain.exception.TenantExistsException
import io.telos.portal.delivery.domain.exception.TenantIdConflictException
import io.telos.portal.delivery.domain.exception.TenantIdReservedException
import io.telos.portal.delivery.domain.exception.TenantNotFoundException
import io.telos.portal.delivery.domain.exception.TenantRegistrationInvalidException
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.FieldViolation
import io.telos.portal.delivery.domain.model.RolloutAction
import io.telos.portal.delivery.domain.model.RolloutPhase
import org.junit.jupiter.api.Test

/** 오류 코드 → HTTP 상태 표 (CLAUDE.md §5-1) */
class DeliveryExceptionHandlerTest {
    private val handler = DeliveryExceptionHandler()

    @Test
    fun `도메인 예외는 오류 코드에 맞는 상태와 code 로 답한다`() {
        handler.domain(InvalidIdentifierException("커밋 SHA 형식이 아닙니다 (길이 3)")).let {
            it.status shouldBe 400
            it.properties!!["code"] shouldBe "INVALID_IDENTIFIER"
            it.detail shouldBe "커밋 SHA 형식이 아닙니다 (길이 3)"
        }
        handler.domain(DeliveryNotFoundException()).let {
            it.status shouldBe 404
            it.properties!!["code"] shouldBe "DELIVERY_NOT_FOUND"
        }
        handler.domain(ConcurrentUpdateException()).let {
            it.status shouldBe 409
            it.properties!!["code"] shouldBe "CONCURRENT_UPDATE"
        }
    }

    @Test
    fun `팀 등록 오류는 계약의 상태와 code 이고, 필드 오류·PR 주소·충돌 ID 를 확장 필드로 싣는다`() {
        handler.domain(TenantRegistrationInvalidException(listOf(FieldViolation("id", "42자 이하여야 합니다")))).let {
            it.status shouldBe 400
            it.properties!!["code"] shouldBe "VALIDATION_FAILED"
            it.properties!!["errors"] shouldBe listOf(FieldProblem("id", "42자 이하여야 합니다"))
        }
        handler.domain(RegistrationInProgressException("https://github.com/o/telos-gitops/pull/12")).let {
            it.status shouldBe 409
            it.properties!!["code"] shouldBe "REGISTRATION_IN_PROGRESS"
            it.properties!!["pullRequestUrl"] shouldBe "https://github.com/o/telos-gitops/pull/12"
        }
        handler.domain(TenantIdConflictException("team")).let {
            it.status shouldBe 409
            it.properties!!["code"] shouldBe "TENANT_ID_CONFLICT"
            it.properties!!["conflictingTenant"] shouldBe "team"
        }
        mapOf(
            TenantExistsException() to (409 to "TENANT_EXISTS"),
            TenantIdReservedException() to (409 to "TENANT_ID_RESERVED"),
            CatalogWriteUnavailableException() to (503 to "CATALOG_WRITE_UNAVAILABLE"),
            ScmApiFailedException(500) to (502 to "SCM_API_FAILED"),
            TenantNotFoundException() to (404 to "TENANT_NOT_FOUND"),
        ).forEach { (e, expected) ->
            val p = handler.domain(e)
            (p.status to p.properties!!["code"]) shouldBe expected
        }
    }

    @Test
    fun `점진 배포 오류 코드 (ADR 0035)`() {
        mapOf(
            RolloutRequestInvalidException("action 은 ...") to (400 to "ROLLOUT_REQUEST_INVALID"),
            RolloutStateConflictException(RolloutAction.ADVANCE, DeliveryStrategy.BLUE_GREEN, RolloutPhase.PAUSED) to
                (409 to "ROLLOUT_STATE_CONFLICT"),
            RolloutInProgressException() to (409 to "ROLLOUT_IN_PROGRESS"),
            RolloutScaleDownPendingException(EnvironmentId("alpha"), listOf("web-aaaa")) to (409 to "ROLLOUT_SCALE_DOWN_PENDING"),
            StrategyNotSupportedException() to (422 to "STRATEGY_NOT_SUPPORTED"),
            ChartVersionUnsupportedException("0.4.0") to (422 to "CHART_VERSION_UNSUPPORTED"),
        ).forEach { (e, expected) ->
            handler.domain(e).let {
                it.status shouldBe expected.first
                it.properties!!["code"] shouldBe expected.second
            }
        }
    }
}
