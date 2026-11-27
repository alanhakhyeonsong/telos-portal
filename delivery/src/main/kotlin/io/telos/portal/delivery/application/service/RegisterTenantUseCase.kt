package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.platform.PullRequestState
import io.telos.portal.delivery.application.port.inbound.platform.RegisterTenantCommand
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationOptions
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationPullRequest
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationReceipt
import io.telos.portal.delivery.application.port.inbound.platform.TenantRegistrationInPort
import io.telos.portal.delivery.application.port.outbound.catalog.PlatformCatalogOutPort
import io.telos.portal.delivery.application.service.support.TenantRegistrationFiles
import io.telos.portal.delivery.application.service.support.TenantRegistrationSettings
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.CatalogWriteUnavailableException
import io.telos.portal.delivery.domain.exception.RegistrationInProgressException
import io.telos.portal.delivery.domain.exception.ScmApiFailedException
import io.telos.portal.delivery.domain.exception.TenantExistsException
import io.telos.portal.delivery.domain.exception.TenantIdConflictException
import io.telos.portal.delivery.domain.exception.TenantIdReservedException
import io.telos.portal.delivery.domain.model.TenantIdRules
import io.telos.portal.delivery.domain.model.TenantRegistration
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 팀 등록 요청 (design.md §3.11.3, ADR 0032). 입력 검사(스키마와 같은 규칙) → 예약 ID → 카탈로그 쓰기 가능 → 중복·진행 중·접두 충돌 → PR.
 * 중복·충돌 판정의 기존 ID 는 카탈로그 main 과 열린 등록 PR 둘 다다. Keycloak 그룹·Harbor 프로젝트는 보지 않는다(프로비저너가 멱등으로 맞춘다).
 * 닫힌 등록 PR 의 브랜치가 남아 있으면 지우고 다시 만든다(저장소 연결과 같다)
 */
@Service
@DeliveryPollEnabled
class RegisterTenantUseCase(
    private val catalog: PlatformCatalogOutPort,
    private val settings: TenantRegistrationSettings,
) : TenantRegistrationInPort {
    override fun options() = RegistrationOptions(TenantIdRules.MAX_LENGTH, settings.quotaPresets, settings.targetClusters)

    override fun register(command: RegisterTenantCommand): RegistrationReceipt {
        val registration =
            TenantRegistration.of(
                id = command.id,
                displayName = command.displayName,
                quotaPreset = command.quotaPreset,
                targetClusters = command.targetClusters,
                gitopsRepository = command.gitopsRepository,
                teamAdmins = command.teamAdmins,
                reason = command.reason,
                presets = settings.quotaPresets,
                allowedTargets = settings.targetClusters,
                repositoryOwner = settings.catalogRepository.owner,
            )
        val tenant = registration.tenant
        if (TenantIdRules.reserved(tenant.value)) throw TenantIdReservedException()
        if (!scm { catalog.accessible() }) throw CatalogWriteUnavailableException()
        if (scm { catalog.registered(tenant) }) throw TenantExistsException()
        val open = scm { catalog.openProposals(TenantRegistrationFiles.BRANCH_PREFIX) }
        open
            .firstOrNull {
                TenantRegistrationFiles.tenantOf(
                    it.branch,
                ) == tenant.value
            }?.let { throw RegistrationInProgressException(it.url) }
        val existing = scm { catalog.tenantIds() }.map { it.value } + open.mapNotNull { TenantRegistrationFiles.tenantOf(it.branch) }
        TenantIdRules.prefixConflict(tenant.value, existing)?.let { throw TenantIdConflictException(it) }

        val branch = TenantRegistrationFiles.branch(tenant)
        if (scm { catalog.deleteBranch(branch) }) log.info("닫힌 등록 PR 의 브랜치를 지움 tenant={} branch={}", tenant, branch)
        val proposal =
            scm {
                catalog.propose(
                    branch,
                    TenantRegistrationFiles.of(registration),
                    TenantRegistrationFiles.title(tenant),
                    TenantRegistrationFiles.body(registration, command.requestedBy, command.requestId),
                )
            }
        // 감사: 인가 판정은 AccessGuard 가 감사 기록에 남겼다. 여기서는 요청자·입력값·PR 번호를 요청 로그에 남긴다(사유 원문은 PR 본문에만)
        log.info(
            "팀 등록 PR tenant={} quotaPreset={} targetClusters={} gitopsRepository={} teamAdmins={} pr={} user={} requestId={}",
            tenant,
            registration.quotaPreset.name,
            registration.targetClusters,
            registration.gitopsRepository,
            registration.teamAdmins,
            proposal.number,
            command.requestedBy,
            command.requestId,
        )
        return RegistrationReceipt(tenant, RegistrationPullRequest(proposal.number, proposal.url, PullRequestState.OPEN))
    }

    private fun <T> scm(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("팀 등록 카탈로그 호출 실패 summary={}", ToolFailures.summary(e))
            throw ScmApiFailedException(e.status)
        }

    private companion object {
        val log = LoggerFactory.getLogger(RegisterTenantUseCase::class.java)
    }
}
