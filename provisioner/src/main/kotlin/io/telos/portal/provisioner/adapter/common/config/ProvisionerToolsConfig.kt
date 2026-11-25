package io.telos.portal.provisioner.adapter.common.config

import io.telos.portal.common.github.AppJwt
import io.telos.portal.common.github.GitHubAppClient
import io.telos.portal.common.harbor.HarborClient
import io.telos.portal.common.keycloak.KeycloakAdminClient
import io.telos.portal.common.kubernetes.ClusterClient
import io.telos.portal.common.openbao.OpenBaoClient
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.ClusterClients
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.File

/**
 * 도구 클라이언트와 대조 설정 값. 프로비저너 로컬 실행일 때만 켠다 (ADR 0022).
 * 순서: 래핑 secret_id 로 AppRole 로그인 → KV 에서 도구 계정 자격 증명 → 도구 클라이언트.
 * 유스케이스·단계·어댑터는 여기서 만들지 않는다. 스테레오타입으로 등록되고 생성자에서 포트로 주입받는다 (CLAUDE.md §3)
 */
@Configuration(proxyBeanMethods = false)
@ProvisionerEnabled
@EnableConfigurationProperties(ProvisionerToolsProperties::class)
class ProvisionerToolsConfig {
    @Bean(destroyMethod = "revokeSelf")
    fun openBaoClient(props: ProvisionerToolsProperties): OpenBaoClient {
        val wrap = File(props.wrapFile)
        require(wrap.isFile) { "래핑 secret_id 파일이 없다: ${props.wrapFile} (make provisioner-login)" }
        val wrappingToken = wrap.readText().trim()
        wrap.delete()
        return OpenBaoClient(props.openbaoUrl).apply { loginWithWrappedSecretId(props.openbaoRoleId, wrappingToken) }
    }

    @Bean
    fun harborClient(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): HarborClient {
        val c = credentials(openBao, "container-registry")
        return HarborClient(props.harborUrl, c.getValue("username"), c.getValue("password"))
    }

    @Bean
    fun keycloakAdminClient(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): KeycloakAdminClient {
        val c = credentials(openBao, "identity")
        return KeycloakAdminClient(props.keycloakUrl, props.keycloakRealm, c.getValue("clientId"), c.getValue("clientSecret"))
    }

    @Bean
    fun gitHubAppClient(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): GitHubAppClient {
        val c = credentials(openBao, "source-control")
        return GitHubAppClient(props.githubApiUrl, AppJwt(c.getValue("appId"), c.getValue("privateKey")))
    }

    @Bean
    fun clusterClients(props: ProvisionerToolsProperties) =
        ClusterClients(props.clusters.mapValues { (_, context) -> ClusterClient.fromKubeconfig(props.kubeconfig, context) })

    @Bean
    fun provisionerSettings(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): ProvisionerSettings {
        val s = props.settings
        // 프로필별 파일(application-provisioner-<프로필>.yml)을 켜지 않으면 클러스터 값이 비거나 어긋난다. 기동에서 멈춘다
        require(s.profile.isNotBlank()) { "telos.provisioner.settings.profile 이 비었다 (프로필 provisioner-<프로필> 을 켰는지 확인)" }
        val missing = (s.targetClusters + s.managementCluster).filter { it.isBlank() || it !in props.clusters }
        require(missing.isEmpty() && s.targetClusters.isNotEmpty()) {
            "프로필 ${s.profile} 의 Management·대상 클러스터가 telos.provisioner.clusters 에 없다: ${missing.joinToString()}"
        }
        return ProvisionerSettings(
            profile = s.profile,
            managementCluster = s.managementCluster,
            targetClusters = s.targetClusters,
            deployEnvCluster = s.deployEnvCluster,
            registryHost = s.registryHost,
            // 기존 ConfigMap 과 같게 끝 줄바꿈 없이 (Ansible file lookup)
            caCertificate = File(s.caCertFile).readText().trimEnd('\n'),
            knownHosts = s.knownHosts,
            branchProtectionRequired = s.branchProtectionRequired,
            domain = s.domain,
            imageVerifyAction = s.imageVerifyAction,
            sbomVerifyAction = s.sbomVerifyAction,
            tenantTlsSource = s.tenantTlsSource,
            operatorTeams = operatorTeams(openBao),
        )
    }

    /** KV platform/provisioner/operator-teams: 키 = Keycloak 사용자 ID, 값 = 쉼표로 이은 테넌트 ID. 없으면 소속을 다루지 않는다 */
    private fun operatorTeams(openBao: OpenBaoClient): Map<String, List<String>> =
        (openBao.kvRead("platform/provisioner/operator-teams") ?: emptyMap()).mapValues { (userId, teams) ->
            require(USER_ID.matches(userId)) { "kv/platform/provisioner/operator-teams 의 키가 사용자 ID 형식이 아니다" }
            teams.split(',').map { it.trim() }.filter { it.isNotEmpty() }.onEach {
                require(TENANT.matches(it)) { "kv/platform/provisioner/operator-teams 의 테넌트 ID 형식이 아니다: $it" }
            }
        }

    private fun credentials(
        openBao: OpenBaoClient,
        role: String,
    ): Map<String, String> =
        requireNotNull(openBao.kvRead("platform/provisioner/$role")) { "kv/platform/provisioner/$role 가 없다 (make configure)" }

    private companion object {
        val USER_ID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        val TENANT = Regex("^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$")
    }
}
