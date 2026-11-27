package io.telos.portal.delivery.adapter.catalog.githubOut

import io.telos.portal.common.github.GitHubAppClient
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogProposal
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.port.outbound.catalog.PlatformCatalogOutPort
import io.telos.portal.delivery.application.service.support.TenantRegistrationSettings
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.yaml.YAMLMapper

/**
 * 플랫폼 카탈로그(telos-gitops)를 포털 GitHub App 으로 읽고 팀 등록 PR 을 연다 (ADR 0032).
 * 쓰기 경계는 이 클래스가 지킨다(ADR 0032 결정 2·3·4):
 * - 만들고 지우는 브랜치는 portal/register-tenant-<id> 뿐이다. 기본 브랜치(main)에 직접 커밋하는 경로가 없다(브랜치 → PR 만).
 * - PR 에 담는 파일은 tenants/<id>.yaml 과 iam/bindings/<id>.yaml 뿐이고 <id> 는 브랜치의 팀 ID 와 같아야 한다.
 * - PR 은 main 으로만 열고 병합 API 는 부르지 않는다.
 * main 보호(리뷰 필수, CODEOWNERS)가 두 번째 방어선이다. 등록 PR 을 여는 쓰기 경로(커밋 → 브랜치 → PR)는 2026-11-28 실측이다.
 * 브랜치 지우기(PR 생성 실패 정리, 닫힌 PR 정리)는 문서 기준이다(라이브 미검증)
 */
@Component
@DeliveryPollEnabled
class GitHubPlatformCatalogAdapter(
    private val tools: DeliveryToolClients,
    settings: TenantRegistrationSettings,
) : PlatformCatalogOutPort {
    private val repo: GitRepository = settings.catalogRepository
    private val yaml = YAMLMapper()

    @Volatile
    private var installation: Long? = null

    override fun accessible(): Boolean = installationOrNull() != null

    override fun tenantIds(): List<TenantId> =
        gh { id -> listFiles(id, repo.owner, repo.name, TENANTS_DIR, BASE) }
            .orEmpty()
            .filter { it.endsWith(YAML) }
            .mapNotNull { name ->
                try {
                    TenantId(name.removeSuffix(YAML))
                } catch (e: InvalidIdentifierException) {
                    log.warn("카탈로그 테넌트 파일 이름 형식 오류로 건너뜀 message={}", e.message)
                    null
                }
            }.sortedBy { it.value }

    override fun tenant(
        tenant: TenantId,
        branch: String?,
    ): CatalogTenant? {
        val ref = branch?.also(::requireRegistrationBranch) ?: BASE
        val text = gh { id -> rawFile(id, repo.owner, repo.name, tenantPath(tenant), ref) } ?: return null
        val doc = parse(text, tenantPath(tenant)) ?: return null
        val gitopsRepository =
            doc.path("gitopsRepo").takeIf { it.isString }?.asString()?.let {
                try {
                    GitRepository.parse(it)
                } catch (e: InvalidIdentifierException) {
                    log.warn("카탈로그 gitopsRepo 형식 오류 tenant={} message={}", tenant, e.message)
                    null
                }
            }
        val targets = doc.path("deploy").path("targetClusters")
        return CatalogTenant(
            tenant,
            gitopsRepository,
            if (targets.isArray) targets.values().map { it.asString("") } else null,
        )
    }

    override fun registered(tenant: TenantId): Boolean =
        gh { id -> fileSha(id, repo.owner, repo.name, tenantPath(tenant), BASE) } != null ||
            gh { id -> fileSha(id, repo.owner, repo.name, bindingPath(tenant), BASE) } != null

    override fun teamAdmins(
        tenant: TenantId,
        branch: String?,
    ): List<String> {
        val ref = branch?.also(::requireRegistrationBranch) ?: BASE
        val text = gh { id -> rawFile(id, repo.owner, repo.name, bindingPath(tenant), ref) } ?: return emptyList()
        val doc = parse(text, bindingPath(tenant)) ?: return emptyList()
        return doc
            .path("bindings")
            .values()
            .filter { it.path("role").asString("") == TEAM_ADMIN }
            .flatMap { it.path("subjects").values() }
            .filter { it.path("kind").asString("") == USER }
            .mapNotNull { it.path("name").takeIf { n -> n.isString }?.asString() }
            .distinct()
    }

    override fun openProposals(branchPrefix: String): List<CatalogProposal> =
        gh { id -> openPullRequests(id, repo.owner, repo.name, BASE) }
            .filter { it.head.startsWith(branchPrefix) }
            .map { CatalogProposal(it.number, it.url, it.head, it.open, it.merged) }

    override fun latestProposal(branch: String): CatalogProposal? {
        requireRegistrationBranch(branch)
        return gh { id -> pullRequests(id, repo.owner, repo.name, branch) }
            .firstOrNull()
            ?.let { CatalogProposal(it.number, it.url, branch, it.open, it.merged) }
    }

    override fun deleteBranch(branch: String): Boolean {
        requireRegistrationBranch(branch)
        return gh { id -> deleteBranch(id, repo.owner, repo.name, branch) }
    }

    override fun propose(
        branch: String,
        files: Map<String, String>,
        title: String,
        body: String,
    ): CatalogProposal {
        val tenant = requireRegistrationBranch(branch)
        requireAllowedFiles(tenant, files)
        val id = requireInstallation()
        val gh = tools.gitHub
        val head = gh.branchHead(id, repo.owner, repo.name, BASE) ?: throw ToolApiException("GET", "/repos/$repo/git/ref", NOT_FOUND)
        // 커밋은 어느 브랜치에도 붙지 않은 채 만들고, 새 브랜치가 그 커밋을 가리킨다(main 은 움직이지 않는다)
        val commit = gh.createCommit(id, repo.owner, repo.name, head, files, "$title\n\n$body")
        gh.createBranch(id, repo.owner, repo.name, branch, commit)
        val pr =
            try {
                gh.openPullRequest(id, repo.owner, repo.name, branch, BASE, title, body)
            } catch (e: ToolApiException) {
                // 부분 생성된 브랜치를 남기지 않는다. 지우기도 실패하면 원래 실패를 그대로 알리고 지우기 실패는 로그만 남긴다
                try {
                    gh.deleteBranch(id, repo.owner, repo.name, branch)
                } catch (cleanup: ToolApiException) {
                    log.warn("등록 브랜치 정리 실패 branch={} status={}", branch, cleanup.status)
                }
                throw e
            }
        return CatalogProposal(pr.number, pr.url, branch, open = true, merged = false)
    }

    private fun parse(
        text: String,
        path: String,
    ): JsonNode? =
        try {
            yaml.readTree(text)?.takeIf { it.isObject }
        } catch (e: JacksonException) {
            log.warn("카탈로그 파일이 YAML 이 아님 path={} error={}", path, e.javaClass.simpleName)
            null
        }

    private fun <T> gh(call: GitHubAppClient.(Long) -> T): T = tools.gitHub.call(requireInstallation())

    private fun requireInstallation(): Long = installationOrNull() ?: throw ToolApiException("GET", "/repos/$repo/installation", NOT_FOUND)

    /** 설치 ID 는 찾았을 때만 메모리에 둔다(미설치는 운영자가 설치하면 바로 보이게 매번 조회한다) */
    private fun installationOrNull(): Long? =
        installation ?: tools.gitHub.findInstallation(repo.owner, repo.name)?.also { installation = it }

    companion object {
        private val log = LoggerFactory.getLogger(GitHubPlatformCatalogAdapter::class.java)
        private const val BASE = "main"
        private const val NOT_FOUND = 404
        private const val TENANTS_DIR = "tenants"
        private const val BINDINGS_DIR = "iam/bindings"
        private const val YAML = ".yaml"
        private const val TEAM_ADMIN = "team-admin"
        private const val USER = "User"

        /** 포털이 만들고 지울 수 있는 유일한 브랜치 모양 (ADR 0032). 팀 ID 규칙은 테넌트 스키마와 같다 */
        private val REGISTRATION_BRANCH = Regex("^portal/register-tenant-([a-z]([-a-z0-9]{0,40}[a-z0-9])?)$")

        private fun tenantPath(tenant: TenantId) = "$TENANTS_DIR/$tenant$YAML"

        private fun bindingPath(tenant: TenantId) = "$BINDINGS_DIR/$tenant$YAML"

        /** 등록 브랜치면 그 팀 ID, 아니면 IllegalArgumentException (main 등 다른 브랜치에 쓰는 코드 경로를 막는다) */
        fun requireRegistrationBranch(branch: String): String =
            requireNotNull(REGISTRATION_BRANCH.matchEntire(branch)) { "카탈로그에는 portal/register-tenant-<id> 브랜치만 쓴다: $branch" }
                .groupValues[1]

        /** 파일은 그 팀의 두 경로만, 비어 있으면 안 된다 (ADR 0032 결정 4) */
        fun requireAllowedFiles(
            tenant: String,
            files: Map<String, String>,
        ) {
            val allowed = setOf("$TENANTS_DIR/$tenant$YAML", "$BINDINGS_DIR/$tenant$YAML")
            require(files.isNotEmpty()) { "카탈로그 PR 에 파일이 없다" }
            val outside = files.keys - allowed
            require(outside.isEmpty()) { "카탈로그 PR 허용 목록 밖의 경로: $outside" }
        }
    }
}
