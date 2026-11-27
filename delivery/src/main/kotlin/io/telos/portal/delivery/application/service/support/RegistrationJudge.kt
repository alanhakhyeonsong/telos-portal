package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.platform.NextAction
import io.telos.portal.delivery.application.port.inbound.platform.PullRequestState
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationPullRequest
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationState
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStatus
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStepKey
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStepResult
import io.telos.portal.delivery.application.port.inbound.platform.StepStatus
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogProposal
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaState
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreview
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 등록 상태 판정표 (계획 portal-tenant-registration API 계약 "단계 판정 원본"). 단계는 순서대로 더하고,
 * 앞 단계가 모두 DONE·NOT_APPLICABLE 일 때만 원본을 읽는 함수를 부른다. 그렇지 않으면 PENDING 이고 원본을 읽지 않는다.
 * 사람이 할 일(저장소 생성, App 설치, main 보호, Keycloak 그룹 소속)은 PENDING 에도 안내로 보인다(화면이 미리 준비하게)
 */
@Component
@DeliveryPollEnabled
class RegistrationJudge(
    private val settings: TenantRegistrationSettings,
) {
    fun begin(tenant: TenantId) = Progress(tenant)

    inner class Progress(
        private val tenant: TenantId,
    ) {
        private val steps = mutableListOf<RegistrationStepResult>()

        /** 앞 단계가 모두 끝났다(DONE, NOT_APPLICABLE) */
        private val clear get() = steps.all { it.status in PASSED }

        private fun add(
            key: RegistrationStepKey,
            status: StepStatus,
            detail: String?,
            actions: List<NextAction> = emptyList(),
        ) {
            steps += RegistrationStepResult(key, status, detail, actions)
        }

        /** 열림 → ACTION_REQUIRED(리뷰·병합), 병합 또는 카탈로그 main 에 파일 있음 → DONE, 닫힘(병합 안 됨) → FAILED(다시 등록) */
        fun catalogPr(
            proposal: CatalogProposal?,
            inCatalog: Boolean,
        ) = when {
            inCatalog || proposal?.merged == true -> add(RegistrationStepKey.CATALOG_PR, StepStatus.DONE, "카탈로그 main 에 병합되었습니다")
            proposal != null && proposal.open ->
                add(
                    RegistrationStepKey.CATALOG_PR,
                    StepStatus.ACTION_REQUIRED,
                    "등록 PR 이 열려 있습니다. 보호 브랜치 승인자가 리뷰하고 병합합니다",
                    listOf(NextAction.link("PR 리뷰·병합", proposal.url)),
                )
            else ->
                add(
                    RegistrationStepKey.CATALOG_PR,
                    StepStatus.FAILED,
                    "등록 PR 이 병합되지 않고 닫혔습니다",
                    listOfNotNull(proposal?.let { NextAction.link("닫힌 PR 보기", it.url) }, NextAction.manual("같은 팀 ID 로 다시 등록")),
                )
        }

        /** Application build-<id> 가 Synced·Healthy 면 DONE, 없거나 진행 중이면 WAITING */
        fun buildArea(read: () -> BuildAreaState) {
            if (!clear) return add(RegistrationStepKey.BUILD_AREA, StepStatus.PENDING, null)
            when (read()) {
                BuildAreaState.READY ->
                    add(
                        RegistrationStepKey.BUILD_AREA,
                        StepStatus.DONE,
                        "빌드 네임스페이스 telos-build-$tenant 와 jenkins-casc-$tenant 가 준비되었습니다",
                    )
                BuildAreaState.PROGRESSING, BuildAreaState.MISSING ->
                    add(RegistrationStepKey.BUILD_AREA, StepStatus.WAITING, "Argo CD 동기화 대기 (병합 뒤 최대 3분)")
            }
        }

        /** 저장소를 쓰지 않으면 NOT_APPLICABLE(AppProject 는 gitopsRepo 가 있을 때만 생긴다), AppProject tenant-<id> 있으면 DONE, 없으면 WAITING */
        fun deployProject(
            spec: CatalogTenant?,
            exists: () -> Boolean,
        ) {
            if (spec != null && spec.gitopsRepository == null) {
                return add(RegistrationStepKey.DEPLOY_PROJECT, StepStatus.NOT_APPLICABLE, "GitOps 저장소를 쓰지 않는 팀입니다")
            }
            if (!clear) return add(RegistrationStepKey.DEPLOY_PROJECT, StepStatus.PENDING, null)
            if (exists()) {
                add(RegistrationStepKey.DEPLOY_PROJECT, StepStatus.DONE, "배포 프로젝트 tenant-$tenant 가 있습니다")
            } else {
                add(RegistrationStepKey.DEPLOY_PROJECT, StepStatus.WAITING, "Argo CD 동기화 대기 (병합 뒤 최대 3분)")
            }
        }

        /**
         * 포털 App 의 저장소 설치 조회가 성공하면 DONE, 아니면 ACTION_REQUIRED(수동 항목).
         * 프로비저너 App 설치와 main 보호는 포털 신원으로 볼 수 없어 RECONCILE 결과로 확인한다
         */
        fun gitopsRepository(
            spec: CatalogTenant?,
            installed: (GitRepository) -> Boolean,
        ) {
            val repo = spec?.gitopsRepository
            if (spec != null && repo == null) {
                return add(RegistrationStepKey.GITOPS_REPOSITORY, StepStatus.NOT_APPLICABLE, "GitOps 저장소를 쓰지 않는 팀입니다")
            }
            val manual = repositoryActions(repo)
            if (!clear || repo == null) return add(RegistrationStepKey.GITOPS_REPOSITORY, StepStatus.PENDING, null, manual)
            if (installed(repo)) {
                add(
                    RegistrationStepKey.GITOPS_REPOSITORY,
                    StepStatus.DONE,
                    "포털 App 이 저장소 $repo 에 설치되어 있습니다. 프로비저너 App 설치와 main 보호는 대조 단계가 확인합니다",
                )
            } else {
                add(
                    RegistrationStepKey.GITOPS_REPOSITORY,
                    StepStatus.ACTION_REQUIRED,
                    "저장소 $repo 가 없거나 포털 App 이 설치되지 않았습니다",
                    manual,
                )
            }
        }

        /**
         * 프로비저너 포트가 없으면 UNKNOWN + 로컬 명령(TR-a). 앞 단계가 끝났을 때만 드라이런: 변경 없음 → DONE,
         * 변경 있음 → ACTION_REQUIRED(포털 적용 버튼 RECONCILE 과 프로비저너 장애 때 쓰는 로컬 명령, TR-b),
         * 단계 오류 → FAILED(오류 코드). 드라이런 자체가 예외로 끝나면 FAILED 이고 원문은 로그에만 둔다
         */
        fun reconcile(
            available: Boolean,
            preview: () -> ReconcilePreview,
        ) {
            // make provision 의 대상 형식은 all, tenants/<t>, tenants/<t>/apps/<a> 다 (telos-platform scripts/provision.sh, 2026-11-28 실측에서 형식 오류 발견)
            val command = NextAction.command("로컬 대조 적용", "make provision TARGET=tenants/$tenant DRY_RUN=false")
            if (!available) {
                return add(RegistrationStepKey.RECONCILE, StepStatus.UNKNOWN, "이 실행에는 프로비저너가 없어 대조를 점검하지 못합니다", listOf(command))
            }
            if (!clear) return add(RegistrationStepKey.RECONCILE, StepStatus.PENDING, null)
            val result =
                try {
                    preview()
                } catch (e: RuntimeException) {
                    log.warn("등록 상태 대조 드라이런 실패 tenant={} summary={}", tenant, ToolFailures.summary(e))
                    return add(RegistrationStepKey.RECONCILE, StepStatus.FAILED, "대조 점검에 실패했습니다 (상세는 포털 로그)", listOf(command))
                }
            val failure = result.failure
            when {
                failure != null ->
                    add(
                        RegistrationStepKey.RECONCILE,
                        StepStatus.FAILED,
                        "${failure.step} ${failure.code}: ${failure.message}",
                        listOf(command),
                    )
                result.changed ->
                    add(
                        RegistrationStepKey.RECONCILE,
                        StepStatus.ACTION_REQUIRED,
                        "대조를 적용하면 바뀌는 것이 있습니다",
                        listOf(NextAction.reconcile("포털에서 대조 적용"), command),
                    )
                else -> add(RegistrationStepKey.RECONCILE, StepStatus.DONE, "모든 대조 단계가 원하는 상태와 같습니다")
            }
        }

        /** 늘 MANUAL: 포털은 Keycloak 그룹 소속을 읽지 않는다(TR-D4 보류) */
        fun teamAdmins(admins: List<String>) =
            add(
                RegistrationStepKey.TEAM_ADMINS,
                StepStatus.MANUAL,
                "포털은 Keycloak 그룹 소속을 확인하지 못합니다. 운영자가 추가한 뒤 확인합니다",
                admins.map { NextAction.manual("Keycloak 그룹 tenant-$tenant 에 $it 추가") },
            )

        /** REGISTERING(PR 열림), FAILED(PR 닫힘), READY(TEAM_ADMINS 밖 모두 DONE·NOT_APPLICABLE), 그 밖 PREPARING */
        fun result(proposal: CatalogProposal?): RegistrationStatus {
            val catalog = steps.first { it.key == RegistrationStepKey.CATALOG_PR }.status
            val state =
                when {
                    catalog == StepStatus.FAILED -> RegistrationState.FAILED
                    catalog == StepStatus.ACTION_REQUIRED -> RegistrationState.REGISTERING
                    steps.filter { it.key != RegistrationStepKey.TEAM_ADMINS }.all { it.status in PASSED } -> RegistrationState.READY
                    else -> RegistrationState.PREPARING
                }
            val pr =
                proposal?.let {
                    val prState =
                        when {
                            it.merged -> PullRequestState.MERGED
                            it.open -> PullRequestState.OPEN
                            else -> PullRequestState.CLOSED
                        }
                    RegistrationPullRequest(it.number, it.url, prState)
                }
            return RegistrationStatus(tenant, state, pr, steps.toList())
        }

        /**
         * 테넌트 GitOps 저장소에 사람이 할 일. main 보호는 안내하지 않는다: CI 게시(values-image 커밋)와 Alpha 롤백이 main 에 바로
         * 커밋하므로 "PR 리뷰 필수" 보호를 걸면 두 경로가 막힌다. 보호가 필요한 프로필은 프로비저너 설정(branch-protection-required)이
         * 정하고, 빠지면 대조 단계가 BRANCH_NOT_PROTECTED 로 알린다 (design.md §3.13.10 E2, 2026-11-28 실측에서 발견)
         */
        private fun repositoryActions(repo: GitRepository?): List<NextAction> {
            val name = repo?.name ?: "telos-gitops-$tenant"
            val provisioner =
                settings.provisionerAppSlug?.let { NextAction.link("프로비저너 App 설치", settings.installLink(it)) }
                    ?: NextAction.manual("프로비저너 GitHub App 을 저장소에 설치")
            return listOf(
                NextAction.manual("저장소 $name 생성 (private, README 로 main 생성)"),
                provisioner,
                NextAction.link("포털 App 설치", settings.installLink(settings.portalAppSlug)),
            )
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(RegistrationJudge::class.java)
        val PASSED = setOf(StepStatus.DONE, StepStatus.NOT_APPLICABLE)
    }
}
