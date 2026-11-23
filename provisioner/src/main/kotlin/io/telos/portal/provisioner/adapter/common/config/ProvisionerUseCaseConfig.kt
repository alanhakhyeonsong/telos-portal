package io.telos.portal.provisioner.adapter.common.config

import io.telos.portal.provisioner.adapter.catalog.gitOut.GitTenantCatalogAdapter
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.KubernetesClusterAdapter
import io.telos.portal.provisioner.adapter.crypto.jdkOut.JdkSshKeyAdapter
import io.telos.portal.provisioner.adapter.git.jgitOut.JGitRepositoryAdapter
import io.telos.portal.provisioner.adapter.identity.keycloakOut.KeycloakIdentityAdapter
import io.telos.portal.provisioner.adapter.registry.harborOut.HarborContainerRegistryAdapter
import io.telos.portal.provisioner.adapter.scm.githubOut.GitHubScmVendorAdapter
import io.telos.portal.provisioner.adapter.secrets.openbaoOut.OpenBaoSecretsAdapter
import io.telos.portal.provisioner.application.port.outbound.RepositoryRef
import io.telos.portal.provisioner.application.service.ReconcileAllUseCase
import io.telos.portal.provisioner.application.service.ReconcileAppUseCase
import io.telos.portal.provisioner.application.service.ReconcileTenantUseCase
import io.telos.portal.provisioner.application.service.components.AppNamespaceStep
import io.telos.portal.provisioner.application.service.components.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.components.CiPipelineStep
import io.telos.portal.provisioner.application.service.components.GitOpsRepositoryStep
import io.telos.portal.provisioner.application.service.components.IdentityStep
import io.telos.portal.provisioner.application.service.components.ProvisionerSettings
import io.telos.portal.provisioner.application.service.components.RegistryStep
import io.telos.portal.provisioner.application.service.components.RepositoryConnector
import io.telos.portal.provisioner.application.service.components.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.components.SourceRepositoryStep
import io.telos.portal.provisioner.application.service.components.TargetClusterStep
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.File

/** 대조 유스케이스 조립 (도구 어댑터는 ProvisionerToolsConfig). 설정이 있을 때만 켠다 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "telos.provisioner", name = ["openbao-url"])
class ProvisionerUseCaseConfig {
    @Bean
    fun provisionerSettings(props: ProvisionerToolsProperties): ProvisionerSettings {
        val s = props.settings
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
        )
    }

    @Bean
    fun tenantCatalog(
        props: ProvisionerToolsProperties,
        git: JGitRepositoryAdapter,
    ) = GitTenantCatalogAdapter(git, RepositoryRef(props.platformRepo))

    @Bean
    fun sshKeys() = JdkSshKeyAdapter()

    @Bean
    fun repositoryConnector(
        scm: GitHubScmVendorAdapter,
        secrets: OpenBaoSecretsAdapter,
        keys: JdkSshKeyAdapter,
        settings: ProvisionerSettings,
    ) = RepositoryConnector(scm, secrets, keys, settings)

    @Bean
    fun reconcileTenantUseCase(
        catalog: GitTenantCatalogAdapter,
        identity: KeycloakIdentityAdapter,
        registry: HarborContainerRegistryAdapter,
        secrets: OpenBaoSecretsAdapter,
        cluster: KubernetesClusterAdapter,
        connector: RepositoryConnector,
        settings: ProvisionerSettings,
    ) = ReconcileTenantUseCase(
        catalog,
        IdentityStep(identity),
        RegistryStep(registry, secrets, settings),
        SigningAndAccessStep(secrets, settings),
        TargetClusterStep(cluster, secrets, settings),
        BuildNamespaceStep(cluster, settings),
        GitOpsRepositoryStep(connector, cluster, settings),
    )

    @Bean
    fun reconcileAppUseCase(
        catalog: GitTenantCatalogAdapter,
        cluster: KubernetesClusterAdapter,
        connector: RepositoryConnector,
        secrets: OpenBaoSecretsAdapter,
        settings: ProvisionerSettings,
    ) = ReconcileAppUseCase(
        catalog,
        SourceRepositoryStep(connector, settings),
        CiPipelineStep(cluster, settings),
        AppNamespaceStep(cluster, secrets, settings),
    )

    @Bean
    fun reconcileAllUseCase(
        catalog: GitTenantCatalogAdapter,
        tenants: ReconcileTenantUseCase,
        apps: ReconcileAppUseCase,
    ) = ReconcileAllUseCase(catalog, tenants, apps)
}
