package io.telos.portal.delivery.adapter.ci.jenkinsOut

import io.telos.portal.common.jenkins.JenkinsBuild
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.adapter.common.config.DeliveryToolsProperties
import io.telos.portal.delivery.application.port.outbound.ci.CiBuild
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiDeployment
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.ImageDigest
import io.telos.portal.delivery.domain.model.ImageInfo
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap

/**
 * Jenkins 빌드 → CI 빌드 (2026-11-24 실측, 표준 파이프라인 telosPipeline).
 * - 소스 커밋: BuildData 중 공유 라이브러리가 아닌 체크아웃 (순서에 기대지 않는다)
 * - 이미지: image.json(digest, signed), 배포: deploy.json(env, gitopsCommit). 끝난 빌드의 보관 파일은 바뀌지 않아 메모리에 둔다
 * - 결과: SUCCESS·ABORTED 는 그대로, 그 밖(FAILURE, UNSTABLE, NOT_BUILT)은 FAILURE
 */
@Component
@DeliveryPollEnabled
class JenkinsCiBuildAdapter(
    private val tools: DeliveryToolClients,
    private val props: DeliveryToolsProperties,
) : CiBuildOutPort {
    private val artifacts = ConcurrentHashMap<String, Artifacts>()

    override fun recentBuilds(
        tenant: TenantId,
        app: AppName,
        limit: Int,
    ): List<CiBuild> {
        val job = listOf(tenant.value, app.value, props.ciBranch)
        val builds = tools.jenkins.recentBuilds(job, limit) ?: return emptyList()
        return builds.mapNotNull { b ->
            try {
                toBuild(job, b)
            } catch (e: InvalidIdentifierException) {
                log.warn("빌드 값 형식 오류로 건너뜀 job={} build={} message={}", job.joinToString("/"), b.number, e.message)
                null
            }
        }
    }

    override fun jobExists(
        tenant: TenantId,
        app: AppName,
    ): Boolean = tools.jenkins.recentBuilds(listOf(tenant.value, app.value, props.ciBranch), 1) != null

    private fun toBuild(
        job: List<String>,
        b: JenkinsBuild,
    ): CiBuild? {
        val sources =
            b.revisions
                .filter { r -> r.remoteUrls.none { it in props.ciLibraryRemotes } }
                .map { it.sha }
                .distinct()
        if (sources.size != 1) return null
        val finished = !b.inProgress && b.result != null
        val files = if (finished) artifactsOf(job, b) else Artifacts(null, null)
        return CiBuild(
            number = b.number,
            sourceSha = CommitSha(sources.single()),
            startedAt = b.startedAt,
            finishedAt = if (finished) b.startedAt.plusMillis(b.durationMillis) else null,
            result = if (finished) result(b.result) else null,
            image = files.image,
            deployment = files.deployment,
        )
    }

    private fun artifactsOf(
        job: List<String>,
        b: JenkinsBuild,
    ): Artifacts {
        val cacheKey = "${job.joinToString("/")}#${b.number}"
        artifacts[cacheKey]?.let { return it }
        val image =
            if (IMAGE_FILE in b.artifacts) {
                tools.jenkins.artifactJson(job, b.number, IMAGE_FILE)?.let { j ->
                    ImageInfo(ImageDigest(j["digest"].asString()), j.path("signed").takeIf { it.isBoolean }?.asBoolean())
                }
            } else {
                null
            }
        val deployment =
            if (DEPLOY_FILE in b.artifacts) {
                tools.jenkins.artifactJson(job, b.number, DEPLOY_FILE)?.let { j ->
                    CiDeployment(EnvironmentId(j["env"].asString()), CommitSha(j["gitopsCommit"].asString()), apps(j["apps"]))
                }
            } else {
                null
            }
        if (artifacts.size >= MAX_CACHE) artifacts.clear()
        return Artifacts(image, deployment).also { artifacts[cacheKey] = it }
    }

    /** deploy.json apps (alsoPublish 일 때만 있다). 형식이 틀린 이름은 뺀다 */
    private fun apps(node: JsonNode?): List<AppName> =
        node
            ?.takeIf { it.isArray }
            ?.mapNotNull { n ->
                n.takeIf { it.isString }?.asString()?.let { name ->
                    try {
                        AppName(name)
                    } catch (e: InvalidIdentifierException) {
                        log.warn("deploy.json 앱 이름 형식 오류로 건너뜀 message={}", e.message)
                        null
                    }
                }
            }.orEmpty()

    private fun result(raw: String?): BuildResult =
        when (raw) {
            "SUCCESS" -> BuildResult.SUCCESS
            "ABORTED" -> BuildResult.ABORTED
            else -> BuildResult.FAILURE
        }

    private class Artifacts(
        val image: ImageInfo?,
        val deployment: CiDeployment?,
    )

    private companion object {
        val log = LoggerFactory.getLogger(JenkinsCiBuildAdapter::class.java)
        const val IMAGE_FILE = "image.json"
        const val DEPLOY_FILE = "deploy.json"
        const val MAX_CACHE = 2000
    }
}
