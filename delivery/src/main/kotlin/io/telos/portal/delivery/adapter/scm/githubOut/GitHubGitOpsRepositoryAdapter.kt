package io.telos.portal.delivery.adapter.scm.githubOut

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.port.outbound.scm.GitOpsRepositoryOutPort
import io.telos.portal.delivery.application.port.outbound.scm.Proposal
import io.telos.portal.delivery.application.port.outbound.scm.RepositoryAccessOutPort
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.support.StrategyFiles
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.ImageDigest
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.dataformat.yaml.YAMLMapper
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.concurrent.ConcurrentHashMap

/**
 * 테넌트 GitOps 저장소의 values-image.yaml 을 GitHub App(포털, 테넌트 GitOps 저장소에만 설치)으로 읽는다 (2026-11-24 실측).
 * 커밋 리비전의 파일과 두 커밋의 포함 관계는 바뀌지 않아 결과를 메모리에 둔다. 설치 ID 도 저장소마다 메모리에 둔다
 */
@Component
@DeliveryPollEnabled
class GitHubGitOpsRepositoryAdapter(
    private val tools: DeliveryToolClients,
) : GitOpsRepositoryOutPort,
    AppDefinitionOutPort,
    RepositoryAccessOutPort {
    private val yaml = YAMLMapper()
    private val installations = ConcurrentHashMap<GitRepository, Long>()
    private val cache = ConcurrentHashMap<String, Cached>()
    private val includes = ConcurrentHashMap<String, Boolean>()

    override fun deployedImage(
        repository: GitRepository,
        scope: DeliveryScope,
        revision: CommitSha,
    ): DeployedImage? {
        val path = path(scope)
        val cacheKey = "$repository@$revision:$path"
        cache[cacheKey]?.let { return it.image }
        val installation = installation(repository) ?: return null
        val text = tools.gitHub.rawFile(installation, repository.owner, repository.name, path, revision.value)
        val image = text?.let(::parse)
        if (cache.size >= MAX_CACHE) cache.clear()
        cache[cacheKey] = Cached(image)
        return image
    }

    override fun includes(
        repository: GitRepository,
        revision: CommitSha,
        commit: CommitSha,
    ): Boolean {
        val cacheKey = "$repository:$commit...$revision"
        includes[cacheKey]?.let { return it }
        val installation = installation(repository) ?: return false
        val status = tools.gitHub.compareStatus(installation, repository.owner, repository.name, commit.value, revision.value)
        val result = status == AHEAD || status == IDENTICAL
        if (includes.size >= MAX_CACHE) includes.clear()
        includes[cacheKey] = result
        return result
    }

    override fun imageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        revision: CommitSha,
    ): String? {
        val installation = installation(repository) ?: return null
        return tools.gitHub.rawFile(installation, repository.owner, repository.name, path(scope), revision.value)
    }

    override fun commitImageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        content: String,
        message: String,
    ): CommitSha {
        val installation = installation(repository) ?: throw ToolApiException("GET", "/repos/$repository/installation", NOT_FOUND)
        val sha =
            tools.gitHub.fileSha(installation, repository.owner, repository.name, path(scope), BASE)
                ?: throw ToolApiException("GET", "/repos/$repository/contents", NOT_FOUND)
        return CommitSha(tools.gitHub.putFile(installation, repository.owner, repository.name, path(scope), BASE, content, message, sha))
    }

    override fun proposeImageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        branch: String,
        content: String,
        title: String,
        body: String,
    ): String {
        val installation = installation(repository) ?: throw ToolApiException("GET", "/repos/$repository/installation", NOT_FOUND)
        val gh = tools.gitHub
        val head =
            gh.branchHead(installation, repository.owner, repository.name, BASE)
                ?: throw ToolApiException("GET", "/repos/$repository/git/ref", NOT_FOUND)
        gh.createBranch(installation, repository.owner, repository.name, branch, head)
        val sha =
            gh.fileSha(installation, repository.owner, repository.name, path(scope), branch)
                ?: throw ToolApiException("GET", "/repos/$repository/contents", NOT_FOUND)
        gh.putFile(installation, repository.owner, repository.name, path(scope), branch, content, title, sha)
        return gh.createPullRequest(installation, repository.owner, repository.name, branch, BASE, title, body)
    }

    override fun appDefined(
        repository: GitRepository,
        app: AppName,
    ): Boolean {
        val installation = requireInstallation(repository)
        return tools.gitHub.fileSha(installation, repository.owner, repository.name, "apps/$app/app.yaml", BASE) != null
    }

    override fun proposals(
        repository: GitRepository,
        branch: String,
    ): List<Proposal> =
        tools.gitHub
            .pullRequests(requireInstallation(repository), repository.owner, repository.name, branch)
            .map { Proposal(it.url, it.open, it.merged) }

    override fun deleteBranch(
        repository: GitRepository,
        branch: String,
    ): Boolean = tools.gitHub.deleteBranch(requireInstallation(repository), repository.owner, repository.name, branch)

    override fun propose(
        repository: GitRepository,
        branch: String,
        files: Map<String, String>,
        title: String,
        body: String,
    ): String {
        val installation = requireInstallation(repository)
        val gh = tools.gitHub
        val head =
            gh.branchHead(installation, repository.owner, repository.name, BASE)
                ?: throw ToolApiException("GET", "/repos/$repository/git/ref", NOT_FOUND)
        val commit = gh.createCommit(installation, repository.owner, repository.name, head, files, "$title\n\n$body")
        gh.createBranch(installation, repository.owner, repository.name, branch, commit)
        return gh.createPullRequest(installation, repository.owner, repository.name, branch, BASE, title, body)
    }

    override fun chartVersion(
        repository: GitRepository,
        app: AppName,
    ): String? {
        val installation = requireInstallation(repository)
        val text = tools.gitHub.rawFile(installation, repository.owner, repository.name, "apps/$app/app.yaml", BASE) ?: return null
        val version =
            readYaml(text, repository, app)
                ?.path("chart")
                ?.path("version") ?: return null
        // YAML 에서 따옴표 없는 0.5 같은 값은 수로 읽힌다. 문자열로 받아 semver 검사는 도메인이 한다
        return version.takeIf { it.isString || it.isNumber }?.asString()
    }

    override fun workloadType(
        repository: GitRepository,
        app: AppName,
    ): String? {
        val installation = requireInstallation(repository)
        val text = tools.gitHub.rawFile(installation, repository.owner, repository.name, "apps/$app/values.yaml", BASE) ?: return null
        return readYaml(text, repository, app)
            ?.path("workload")
            ?.path("type")
            ?.takeIf { it.isString }
            ?.asString()
    }

    /** 배포 주기 조회가 앱마다 부른다(점진 → 롤링 2단계 확인). 커밋 리비전이면 내용이 바뀌지 않지만 브랜치(main)도 받아 캐시하지 않는다 */
    override fun strategyFile(
        repository: GitRepository,
        app: AppName,
        ref: String,
    ): StrategyFile? {
        val installation = requireInstallation(repository)
        val text = tools.gitHub.rawFile(installation, repository.owner, repository.name, strategyPath(app), ref) ?: return null
        val root = readYaml(text, repository, app) ?: return null
        val workload = root.path("workload")
        val progressive = workload.path("progressive")
        return StrategyFile(
            strategy = workload.path("strategy").takeIf { it.isString }?.asString(),
            preset = progressive.path("preset").takeIf { it.isString }?.asString(),
            manualGate = progressive.path("manualGate").takeIf { it.isBoolean }?.asBoolean(),
            detach = progressive.path("detach").takeIf { it.isBoolean }?.asBoolean() ?: false,
            requestedAt = requestedAt(text),
        )
    }

    override fun commitStrategyFile(
        repository: GitRepository,
        app: AppName,
        content: String,
        message: String,
    ): CommitSha {
        val installation = requireInstallation(repository)
        // 없는 파일이면 sha 없이 만든다(첫 전략 변경)
        val sha = tools.gitHub.fileSha(installation, repository.owner, repository.name, strategyPath(app), BASE)
        return CommitSha(
            tools.gitHub.putFile(installation, repository.owner, repository.name, strategyPath(app), BASE, content, message, sha),
        )
    }

    private fun readYaml(
        text: String,
        repository: GitRepository,
        app: AppName,
    ) = try {
        yaml.readTree(text)
    } catch (e: JacksonException) {
        log.warn("앱 값 파일 형식 오류 repository={} app={} error={}", repository, app, e.javaClass.simpleName)
        null
    }

    /** 1단계 시각 주석 (StrategyFiles 가 쓴다). 형식이 틀리면 null */
    private fun requestedAt(text: String): Instant? =
        REQUESTED_AT.find(text)?.groupValues?.get(1)?.let {
            try {
                Instant.parse(it)
            } catch (_: DateTimeParseException) {
                null
            }
        }

    private fun strategyPath(app: AppName) = "apps/$app/values-strategy.yaml"

    /** 팀 등록 상태의 GitOps 저장소 단계. 저장소가 없어도 미설치와 같은 404 라 둘을 나누지 않는다 (2026-11-23 실측) */
    override fun portalAppInstalled(repository: GitRepository): Boolean = installation(repository) != null

    private fun requireInstallation(repository: GitRepository): Long =
        installation(repository) ?: throw ToolApiException("GET", "/repos/$repository/installation", NOT_FOUND)

    private fun path(scope: DeliveryScope) = "apps/${scope.app}/envs/${scope.environment}/values-image.yaml"

    private fun installation(repository: GitRepository): Long? =
        installations[repository]
            ?: tools.gitHub.findInstallation(repository.owner, repository.name)?.also { installations[repository] = it }

    private fun parse(text: String): DeployedImage? {
        val root = yaml.readTree(text)
        val source =
            root
                .path("trace")
                .path("sourceSha")
                .takeIf { it.isString }
                ?.asString() ?: return null
        val digest =
            root
                .path("image")
                .path("digest")
                .takeIf { it.isString }
                ?.asString()
        val buildId =
            root
                .path("trace")
                .path("buildId")
                .takeIf { it.isString }
                ?.asString()
                ?.takeIf { it.length <= MAX_BUILD_ID }
        return DeployedImage(CommitSha(source), digest?.let(::ImageDigest), buildId)
    }

    private class Cached(
        val image: DeployedImage?,
    )

    private companion object {
        val log = LoggerFactory.getLogger(GitHubGitOpsRepositoryAdapter::class.java)
        val REQUESTED_AT = Regex("(?m)^" + Regex.escape(StrategyFiles.REQUESTED_AT_PREFIX) + "(\\S+)$")
        const val MAX_CACHE = 2000
        const val MAX_BUILD_ID = 300
        const val BASE = "main"
        const val NOT_FOUND = 404
        const val AHEAD = "ahead"
        const val IDENTICAL = "identical"
    }
}
