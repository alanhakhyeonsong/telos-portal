package io.telos.portal.provisioner.adapter.catalog.gitOut

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties
import io.telos.portal.provisioner.application.port.outbound.catalog.TenantCatalogOutPort
import io.telos.portal.provisioner.application.port.outbound.git.GitRepositoryOutPort
import io.telos.portal.provisioner.application.port.outbound.git.RepositoryRef
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.yaml.YAMLMapper

/** tenants/<id>.yaml 과 테넌트 저장소 apps/<app>/app.yaml 을 원격 main 에서 읽는다. 파일 이름과 id 가 다르면 거부한다. */
@Component
@ProvisionerEnabled
class GitTenantCatalogAdapter(
    private val git: GitRepositoryOutPort,
    props: ProvisionerToolsProperties,
) : TenantCatalogOutPort {
    private val platformRepo = RepositoryRef(props.platformRepo)
    private val yaml = YAMLMapper()

    override fun listTenants(): List<TenantSpec> =
        git
            .listFiles(platformRepo, TENANTS_DIR)
            .filter { it.endsWith(".yaml") }
            .sorted()
            .mapNotNull { findTenant(catalogName(it) { TenantId(it.removeSuffix(".yaml")) }) }

    override fun findTenant(id: TenantId): TenantSpec? {
        val doc = git.readFile(platformRepo, "$TENANTS_DIR/${id.value}.yaml")?.let(yaml::readTree) ?: return null
        val declared = doc.path("id").asString("")
        if (declared != id.value) throw CatalogInvalidException("tenants/${id.value}.yaml 의 id 가 파일 이름과 다르다")
        val targets = doc.path("deploy").path("targetClusters")
        return TenantSpec(
            id,
            doc.path("gitopsRepo").asString(null),
            if (targets.isMissingNode || targets.isNull) null else targets.values().map { it.asString("") },
        )
    }

    override fun listApps(tenant: TenantSpec): List<AppSpec> {
        val repo = tenant.gitopsRepo?.let(::RepositoryRef) ?: return emptyList()
        return git.listDirectories(repo, APPS_DIR).mapNotNull { findApp(tenant, catalogName(it) { AppName(it) }) }
    }

    override fun findApp(
        tenant: TenantSpec,
        app: AppName,
    ): AppSpec? {
        val repo = tenant.gitopsRepo?.let(::RepositoryRef) ?: return null
        val doc: JsonNode = git.readFile(repo, "$APPS_DIR/${app.value}/app.yaml")?.let(yaml::readTree) ?: return null
        return AppSpec(
            tenant = tenant.id,
            name = app,
            owners = doc.path("owners").values().map { it.asString() },
            clusters =
                doc
                    .path("environments")
                    .values()
                    .map { it.path("clusterId").asString() }
                    .filter { it.isNotBlank() },
            sourceRepo = doc.path("source").path("repo").asString(null),
            jenkinsfile = doc.path("source").path("jenkinsfile").asString(null) ?: AppSpec.DEFAULT_JENKINSFILE,
        )
    }

    /** 카탈로그 파일·디렉토리 이름에서 식별자를 만든다. 형식이 틀리면 요청 오류가 아니라 원본 데이터 오류다 */
    private fun <T> catalogName(
        name: String,
        make: () -> T,
    ): T =
        try {
            make()
        } catch (e: InvalidIdentifierException) {
            throw CatalogInvalidException("카탈로그 이름이 규칙에 맞지 않는다 (${e.message})")
        }

    private companion object {
        const val TENANTS_DIR = "tenants"
        const val APPS_DIR = "apps"
    }
}
