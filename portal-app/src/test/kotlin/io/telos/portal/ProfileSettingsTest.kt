package io.telos.portal

import io.kotest.matchers.shouldBe
import io.telos.portal.authz.adapter.common.config.EnvironmentStagesProperties
import io.telos.portal.authz.domain.model.EnvironmentStages
import io.telos.portal.delivery.adapter.common.config.TenantRegistrationProperties
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings.TenantTlsSource
import io.telos.portal.runtime.adapter.common.config.RuntimeProperties
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource

/**
 * 프로필별 설정 파일이 섞이지 않는지 (N6 계약). Spring 은 Map 속성(clusters)을 프로필 사이에서 합치므로
 * 한 실행에 다른 프로필 클러스터가 끼면 없는 컨텍스트로 클라이언트를 만들다 기동이 실패한다.
 * 빈은 만들지 않고 실제 설정 파일을 읽은 Environment 만 바인딩한다
 */
class ProfileSettingsTest {
    @Configuration(proxyBeanMethods = false)
    class Empty

    class HermeticEnvironment : StandardEnvironment() {
        override fun customizePropertySources(propertySources: MutablePropertySources) = Unit
    }

    private fun environment(vararg profiles: String): Environment =
        environment(
            profiles.toList(),
            "TELOS_OPENBAO_URL=http://127.0.0.1:1",
            "TELOS_HARBOR_URL=http://127.0.0.1:2",
            "TELOS_KEYCLOAK_URL=http://127.0.0.1:3",
            "TELOS_PROVISIONER_DIR=/state/provisioner",
            "TELOS_STATE_DIR=/state",
            "TELOS_PORTAL_SECRETS_DIR=/nonexistent",
        )

    private fun environment(
        profiles: List<String>,
        vararg properties: String,
    ): Environment {
        val ctx =
            SpringApplicationBuilder(Empty::class.java)
                .web(WebApplicationType.NONE)
                // 운영자 셸의 TELOS_* 환경 변수가 값을 바꾸지 않게 시스템 환경 변수·속성을 뺀다(배포 Pod 에는 없다)
                .environment(HermeticEnvironment())
                .profiles(*profiles.toTypedArray())
                // 실행 스크립트가 주는 환경 변수 자리
                .properties(*properties)
                .run()
        return ctx.use { it.environment }
    }

    private fun provisioner(env: Environment) = Binder.get(env).bind("telos.provisioner", ProvisionerToolsProperties::class.java).get()

    private fun runtime(env: Environment) = Binder.get(env).bind("telos.portal.runtime", RuntimeProperties::class.java).get()

    /** CLUSTER_ID → 논리 환경 대응표 (ADR 0031). 기동 때와 같은 검증을 거친다 */
    private fun stages(env: Environment) =
        EnvironmentStages
            .of(
                Binder
                    .get(env)
                    .bind("telos.portal", EnvironmentStagesProperties::class.java)
                    .get()
                    .environments,
            ).entries

    private fun registration(env: Environment) =
        Binder.get(env).bind("telos.portal.tenant-registration", TenantRegistrationProperties::class.java).get()

    private fun delivery(
        env: Environment,
        key: String,
    ) = env.getProperty("telos.portal.delivery.$key")

    @Test
    fun `provisioner-local 은 지금까지의 로컬 값 그대로다`() {
        listOf(arrayOf("local", "provisioner-local"), arrayOf("portal-dev-local", "provisioner")).forEach { profiles ->
            val p = provisioner(environment(*profiles))
            p.clusters shouldBe mapOf("mgmt" to "telos-local-mgmt", "alpha" to "telos-local-alpha")
            p.platformRepo shouldBe "git@github.com:alanhakhyeonsong/telos-gitops.git"
            p.kubeconfig shouldBe "/state/provisioner/kubeconfig"
            val s = p.settings
            s.profile shouldBe "local"
            s.managementCluster shouldBe "mgmt"
            s.targetClusters shouldBe listOf("alpha")
            s.deployEnvCluster shouldBe "alpha"
            s.registryHost shouldBe "harbor.telos.internal"
            s.caCertFile shouldBe "/state/pki/ca.crt"
            s.branchProtectionRequired shouldBe false
            s.domain shouldBe "telos.internal"
            s.tenantTlsSource shouldBe TenantTlsSource.ISSUER
            s.knownHosts.lines().first() shouldBe
                "github.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl"
        }
    }

    @Test
    fun `로컬 개발 portal-dev-local 은 로컬 값, portal-dev-nhncloud 는 nhncloud 값이고 서로 섞이지 않는다`() {
        val local = environment("portal-dev-local")
        delivery(local, "ci-environment") shouldBe "alpha"
        delivery(local, "management-cluster") shouldBe null // TRN 은 논리 환경 mgmt 로 고정 (ADR 0031), 설정 키를 쓰지 않는다
        delivery(local, "keycloak-url") shouldBe "https://sso.telos.internal"
        local.getProperty("spring.security.oauth2.client.provider.keycloak.issuer-uri") shouldBe "https://sso.telos.internal/realms/telos"
        runtime(local).clusters shouldBe mapOf("alpha" to "telos-local-alpha")
        stages(local) shouldBe mapOf("alpha" to "alpha", "mgmt" to "mgmt")
        provisioner(environment("portal-dev-local", "provisioner")).clusters shouldBe
            mapOf("mgmt" to "telos-local-mgmt", "alpha" to "telos-local-alpha")

        val kr1 = environment("portal-dev-nhncloud", "provisioner")
        delivery(kr1, "ci-environment") shouldBe "alpha-kr1"
        delivery(kr1, "management-cluster") shouldBe null // TRN 은 논리 환경 mgmt 로 고정 (ADR 0031), 설정 키를 쓰지 않는다
        delivery(kr1, "keycloak-url") shouldBe "https://sso.telos-srep.cloud"
        kr1.getProperty("spring.security.oauth2.client.provider.keycloak.issuer-uri") shouldBe
            "https://sso.telos-srep.cloud/realms/telos"
        kr1.getProperty("springdoc.swagger-ui.enabled") shouldBe "true"
        runtime(kr1).clusters shouldBe mapOf("alpha-kr1" to "telos-nhncloud-alpha-kr1")
        provisioner(kr1).clusters shouldBe mapOf("mgmt-kr1" to "telos-nhncloud-mgmt-kr1", "alpha-kr1" to "telos-nhncloud-alpha-kr1")
        provisioner(kr1).settings.profile shouldBe "nhncloud"
        stages(kr1) shouldBe mapOf("alpha-kr1" to "alpha", "mgmt-kr1" to "mgmt")
    }

    @Test
    fun `provisioner-nhncloud 는 계약 값이고 로컬 클러스터가 섞이지 않는다`() {
        val p = provisioner(environment("local", "provisioner-nhncloud"))
        p.clusters shouldBe mapOf("mgmt-kr1" to "telos-nhncloud-mgmt-kr1", "alpha-kr1" to "telos-nhncloud-alpha-kr1")
        val s = p.settings
        s.profile shouldBe "nhncloud"
        s.managementCluster shouldBe "mgmt-kr1"
        s.targetClusters shouldBe listOf("alpha-kr1")
        s.deployEnvCluster shouldBe "alpha-kr1"
        s.registryHost shouldBe "harbor.telos-srep.cloud"
        s.caCertFile shouldBe "/state/pki/build-ca-bundle.pem"
        s.branchProtectionRequired shouldBe false
        s.domain shouldBe "telos-srep.cloud"
        s.tenantTlsSource shouldBe TenantTlsSource.EXTERNAL
    }

    @Test
    fun `Management 배포 portal-mgmt 는 로컬 값 그대로, portal-mgmt-kr1 은 mgmt-kr1 값이다`() {
        val local = environment("portal-mgmt")
        delivery(local, "ci-environment") shouldBe "alpha"
        delivery(local, "management-cluster") shouldBe null // TRN 은 논리 환경 mgmt 로 고정 (ADR 0031), 설정 키를 쓰지 않는다
        delivery(local, "keycloak-url") shouldBe "https://sso.telos.internal"
        delivery(local, "jenkins-url") shouldBe "http://jenkins.telos-jenkins.svc:8080"
        local.getProperty("spring.security.oauth2.client.provider.keycloak.issuer-uri") shouldBe "https://sso.telos.internal/realms/telos"
        local.getProperty("server.address") shouldBe "0.0.0.0"
        runtime(local).kubeconfig shouldBe "/secrets/runtime-kubeconfig-alpha"
        runtime(local).clusters shouldBe mapOf("alpha" to "telos-local-alpha")
        stages(local) shouldBe mapOf("alpha" to "alpha", "mgmt" to "mgmt")

        val kr1 = environment("portal-mgmt-kr1")
        delivery(kr1, "ci-environment") shouldBe "alpha-kr1"
        delivery(kr1, "management-cluster") shouldBe null // TRN 은 논리 환경 mgmt 로 고정 (ADR 0031), 설정 키를 쓰지 않는다
        delivery(kr1, "keycloak-url") shouldBe "https://sso.telos-srep.cloud"
        delivery(kr1, "jenkins-url") shouldBe "http://jenkins.telos-jenkins.svc:8080"
        kr1.getProperty("spring.security.oauth2.client.provider.keycloak.issuer-uri") shouldBe
            "https://sso.telos-srep.cloud/realms/telos"
        kr1.getProperty("server.address") shouldBe "0.0.0.0"
        runtime(kr1).kubeconfig shouldBe "/secrets/runtime-kubeconfig-alpha-kr1"
        // Management 자신은 Pod 서비스 계정으로 읽는다 (백로그 4.3)
        runtime(kr1).clusters shouldBe mapOf("alpha-kr1" to "telos-nhncloud-alpha-kr1", "mgmt-kr1" to "in-cluster")
        stages(kr1) shouldBe mapOf("alpha-kr1" to "alpha", "mgmt-kr1" to "mgmt")
    }

    @Test
    fun `팀 등록 설정은 공통 카탈로그·프리셋에 프로필별 App slug 이고 섞이지 않는다`() {
        mapOf(
            "portal-mgmt" to "local",
            "portal-dev-local" to "local",
            "portal-mgmt-kr1" to "nhncloud",
            "portal-dev-nhncloud" to "nhncloud",
        ).forEach { (profile, slugProfile) ->
            val r = registration(environment(profile))
            r.catalogRepository shouldBe "alanhakhyeonsong/telos-gitops"
            r.portalAppSlug shouldBe "telos-portal-$slugProfile"
            r.provisionerAppSlug shouldBe "telos-provisioner-$slugProfile"
            r.quotaPresets.map { it.name } shouldBe listOf("small", "medium")
            r.quotaPresets.first().let { listOf(it.pods, it.requestsCpu, it.requestsMemory, it.limitsMemory) } shouldBe
                listOf("2", "2", "3Gi", "5Gi")
            r.quotaPresets.last().let { listOf(it.pods, it.requestsCpu, it.requestsMemory, it.limitsMemory) } shouldBe
                listOf("4", "4", "6Gi", "10Gi")
        }
    }

    @Test
    fun `클러스터 안 프로비저너 provisioner-deploy-mgmt-kr1 은 Pod 이름 말고 환경 변수 없이 풀리고 로컬 값이 섞이지 않는다`() {
        // GitOps 워크로드는 SPRING_PROFILES_ACTIVE 만 준다. HOSTNAME 은 Pod 이름이다(kubelet)
        val env = environment(listOf("provisioner-deploy-mgmt-kr1"), "HOSTNAME=portal-provisioner-6d9c7-x2k4p")
        val p = provisioner(env)
        p.mode shouldBe ProvisionerToolsProperties.Mode.IN_CLUSTER
        p.identityProblems() shouldBe emptyList()
        p.openbaoUrl shouldBe "http://openbao.telos-openbao.svc:8200"
        p.openbaoJwt shouldBe
            ProvisionerToolsProperties.OpenBaoJwt("jwt-telos-mgmt-kr1", "telos-provisioner", "/var/run/secrets/telos/openbao/token")
        p.wrapFile shouldBe ""
        p.kubeconfig shouldBe ""
        p.harborUrl shouldBe "http://harbor-core.telos-harbor.svc"
        p.keycloakUrl shouldBe "https://sso.telos-srep.cloud"
        p.clusterKubeconfigKv shouldBe "platform/provisioner/clusters"
        p.caBundleKv shouldBe "platform/provisioner/ca-bundle"
        p.clusters shouldBe mapOf("mgmt-kr1" to "telos-nhncloud-mgmt-kr1", "alpha-kr1" to "telos-nhncloud-alpha-kr1")
        p.lease shouldBe ProvisionerToolsProperties.Lease(enabled = true, holder = "pod:portal-provisioner-6d9c7-x2k4p")
        p.callerAuth.allowedSubjects shouldBe listOf("system:serviceaccount:app-platform-portal-api:portal-api")
        p.callerAuth.audience shouldBe "telos-provisioner"
        val s = p.settings
        s.profile shouldBe "nhncloud"
        s.managementCluster shouldBe "mgmt-kr1"
        s.targetClusters shouldBe listOf("alpha-kr1")
        s.caCertFile shouldBe ""
        s.tenantTlsSource shouldBe TenantTlsSource.EXTERNAL
        env.getProperty("telos.provisioner.admin-api-enabled") shouldBe "true"
        env.getProperty("server.address") shouldBe "0.0.0.0"
        // BFF·DB 값이 없다 (portal-deploy 를 묶지 않는다)
        env.getProperty("spring.datasource.url") shouldBe null
        env.getProperty("spring.security.oauth2.client.registration.keycloak.client-id") shouldBe null
        env.getProperty("telos.portal.delivery.enabled") shouldBe null
    }

    @Test
    fun `로컬 실행 Lease 는 실행 스크립트 환경 변수로 켜고 보유자를 받는다 (기본 꺼짐)`() {
        provisioner(environment("local", "provisioner-nhncloud")).lease.enabled shouldBe false
        val on =
            environment(
                listOf("local", "provisioner-nhncloud"),
                "TELOS_OPENBAO_URL=http://127.0.0.1:1",
                "TELOS_HARBOR_URL=http://127.0.0.1:2",
                "TELOS_KEYCLOAK_URL=http://127.0.0.1:3",
                "TELOS_PROVISIONER_DIR=/state/provisioner",
                "TELOS_STATE_DIR=/state",
                "TELOS_PROVISIONER_LEASE=true",
                "TELOS_PROVISIONER_LEASE_HOLDER=local:alice",
            )
        val p = provisioner(on)
        p.mode shouldBe ProvisionerToolsProperties.Mode.LOCAL
        p.lease shouldBe ProvisionerToolsProperties.Lease(enabled = true, holder = "local:alice")
        p.identityProblems() shouldBe emptyList()
    }

    @Test
    fun `BFF 원격 주소는 GitOps 의 환경 변수 TELOS_PORTAL_PROVISIONER_REMOTEURL 로도 붙는다`() {
        val ctx =
            SpringApplicationBuilder(Empty::class.java)
                .web(WebApplicationType.NONE)
                .environment(
                    HermeticEnvironment().apply {
                        propertySources.addFirst(
                            SystemEnvironmentPropertySource(
                                "systemEnvironment",
                                mapOf<String, Any>(
                                    "TELOS_PORTAL_PROVISIONER_REMOTEURL" to
                                        "http://portal-provisioner.app-platform-portal-provisioner.svc.cluster.local:80",
                                ),
                            ),
                        )
                    },
                ).run()
        ctx.use {
            val url = "http://portal-provisioner.app-platform-portal-provisioner.svc.cluster.local:80"
            it.environment.getProperty("telos.portal.provisioner.remote-url") shouldBe url
            // 원격 어댑터의 조건식(@ConditionalOnExpression)과 같은 자리표시 풀이
            it.environment.resolvePlaceholders("\${telos.portal.provisioner.remote-url:}") shouldBe url
        }
    }
}
