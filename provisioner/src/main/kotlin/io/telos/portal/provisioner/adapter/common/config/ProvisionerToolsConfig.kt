package io.telos.portal.provisioner.adapter.common.config

import io.telos.portal.common.github.AppJwt
import io.telos.portal.common.github.GitHubAppClient
import io.telos.portal.common.harbor.HarborClient
import io.telos.portal.common.keycloak.KeycloakAdminClient
import io.telos.portal.common.kubernetes.ClusterClient
import io.telos.portal.common.openbao.OpenBaoClient
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.KubernetesClusterAdapter
import io.telos.portal.provisioner.adapter.git.jgitOut.JGitRepositoryAdapter
import io.telos.portal.provisioner.adapter.identity.keycloakOut.KeycloakIdentityAdapter
import io.telos.portal.provisioner.adapter.registry.harborOut.HarborContainerRegistryAdapter
import io.telos.portal.provisioner.adapter.scm.githubOut.GitHubScmVendorAdapter
import io.telos.portal.provisioner.adapter.secrets.openbaoOut.OpenBaoSecretsAdapter
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.File

/**
 * 도구 클라이언트와 OutPort 어댑터 조립. telos.provisioner.openbao-url 이 있을 때만 켠다(로컬 실행 설정).
 * 순서: 래핑 secret_id 로 AppRole 로그인 → KV 에서 도구 계정 자격 증명 → 도구 클라이언트.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "telos.provisioner", name = ["openbao-url"])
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
    fun secretsAdapter(openBao: OpenBaoClient) = OpenBaoSecretsAdapter(openBao)

    @Bean
    fun containerRegistryAdapter(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): HarborContainerRegistryAdapter {
        val c = credentials(openBao, "container-registry")
        return HarborContainerRegistryAdapter(HarborClient(props.harborUrl, c.getValue("username"), c.getValue("password")))
    }

    @Bean
    fun identityAdapter(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): KeycloakIdentityAdapter {
        val c = credentials(openBao, "identity")
        return KeycloakIdentityAdapter(
            KeycloakAdminClient(props.keycloakUrl, props.keycloakRealm, c.getValue("clientId"), c.getValue("clientSecret")),
        )
    }

    @Bean
    fun scmVendorAdapter(
        props: ProvisionerToolsProperties,
        openBao: OpenBaoClient,
    ): GitHubScmVendorAdapter {
        val c = credentials(openBao, "source-control")
        return GitHubScmVendorAdapter(GitHubAppClient(props.githubApiUrl, AppJwt(c.getValue("appId"), c.getValue("privateKey"))))
    }

    @Bean
    fun gitRepositoryAdapter(scm: GitHubScmVendorAdapter) = JGitRepositoryAdapter(scm::gitToken)

    @Bean(destroyMethod = "")
    fun clusterAdapter(props: ProvisionerToolsProperties) =
        KubernetesClusterAdapter(props.clusters.mapValues { (_, context) -> ClusterClient.fromKubeconfig(props.kubeconfig, context) })

    private fun credentials(
        openBao: OpenBaoClient,
        role: String,
    ): Map<String, String> =
        requireNotNull(openBao.kvRead("platform/provisioner/$role")) { "kv/platform/provisioner/$role 가 없다 (make configure)" }
}
