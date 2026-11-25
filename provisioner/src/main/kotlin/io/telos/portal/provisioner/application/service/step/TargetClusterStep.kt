package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.cluster.ResourceRef
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.support.Manifests
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component

/**
 * 대상 클러스터의 테넌트 오브젝트 (5-4 P7 결정 A안, design.md §3.14.1). 값은 Ansible target_platform_addons 와 같다.
 * - ClusterSecretStore openbao-<t>: 그 테넌트 앱 네임스페이스만, ESO 역할 eso-<t>
 * - Kyverno 레지스트리 자격 증명 telos-kyverno/registry-pull-<t>
 * - 서명 검증 ImageValidatingPolicy telos-verify-<t>, SBOM attestation ClusterPolicy telos-sbom-<t> (공개키는 Transit cosign-<t>)
 * - Gateway 리스너 tenant-<t> 와 인증서 (GitOps 저장소가 있는 테넌트만). 인증서는 설정 tenant-tls-source 에 따라
 *   대상 클러스터 cert-manager Certificate(issuer) 또는 OpenBao 에서 받는 ExternalSecret(external) 이다 (N6 계약 D2)
 * 정책 본문은 고정 템플릿이다. 대상 클러스터 승인 정책이 이름·모양을 다시 제한한다.
 *
 * 플랫폼 테넌트는 Management 의 포털 서명 검증 정책 telos-verify-portal 의 공개키(spec.attestors)만 맞춘다 (ADR 0027).
 * 정책 본문은 GitOps(telos-gitops clusters/<mgmt>/portal)가 갖고, 그 공개키는 맞는 개인키가 없는 자리표시라 맞추기 전에는 거부한다.
 */
@Component
@ProvisionerEnabled
class TargetClusterStep(
    private val cluster: ClusterOutPort,
    private val secrets: SecretsOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.TARGET_CLUSTER)
        val t = tenant.id.value
        val publicKey = secrets.signingPublicKey("cosign-$t")
        settings.tenantObjectTargetsOf(tenant).forEach { target ->
            fun apply(
                manifest: Map<String, Any?>,
                owner: String? = null,
            ) {
                @Suppress("UNCHECKED_CAST")
                val meta = manifest["metadata"] as Map<String, Any?>
                val where = (meta["namespace"] as String?)?.let { "$it/" } ?: ""
                changes.record("$target ${manifest["kind"]} $where${meta["name"]}", cluster.apply(target, manifest, dryRun, owner))
            }
            apply(secretStore(t, target))
            apply(kyvernoPullSecret(t))
            if (publicKey != null) {
                apply(signaturePolicy(t, publicKey))
                apply(sbomPolicy(t, publicKey))
            } else {
                // 서명 키는 앞 단계(SECRETS)가 만든다. 드라이런에서는 아직 없다
                changes.created("$target 검증 정책 telos-verify-$t·telos-sbom-$t (서명 키 생성 뒤)")
            }
            if (tenant.gitopsRepo != null) {
                apply(tenantTls(t, target))
                // 리스너는 테넌트마다 필드 관리자를 나눈다 (telos-provisioner-tenant-<t>). 같은 관리자면 다른 테넌트 리스너를 지운다
                apply(gatewayListener(t), owner = "tenant-$t")
            }
        }
        val note = if (t == ProvisionerSettings.PLATFORM_TENANT) portalPolicyKey(publicKey, dryRun, changes) else null
        return changes.result(note)
    }

    /**
     * Management 포털 검증 정책의 공개키를 Transit cosign-platform 공개키로 맞춘다 (ADR 0027). attestors 는 원자 목록이라 통째로 보낸다.
     * 정책이 아직 없으면(포털 앱 동기화 전, 포털을 켜지 않은 프로필) 만들지 않고 알린다. 반환값은 단계 결과 메모다
     */
    private fun portalPolicyKey(
        publicKey: String?,
        dryRun: Boolean,
        changes: StepChanges,
    ): String? {
        val mgmt = settings.managementCluster
        val what = "$mgmt ImageValidatingPolicy $PORTAL_POLICY 공개키"
        if (publicKey == null) {
            changes.created("$what (서명 키 생성 뒤)")
            return null
        }
        if (cluster.get(mgmt, ResourceRef(IVP_API_VERSION, IVP_KIND, PORTAL_POLICY)) == null) {
            return "$what 건너뜀 (정책이 아직 없다. 포털 앱 동기화 뒤 다시 대조한다)"
        }
        changes.record(what, cluster.apply(mgmt, portalPolicyAttestors(publicKey), dryRun))
        return null
    }

    /** Management 포털 정책에 보내는 부분 매니페스트. 필드 관리자 telos-provisioner 가 spec.attestors 만 갖는다 */
    fun portalPolicyAttestors(publicKey: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to IVP_API_VERSION,
            "kind" to IVP_KIND,
            "metadata" to mapOf("name" to PORTAL_POLICY),
            "spec" to mapOf("attestors" to cosignAttestors(publicKey)),
        )

    private fun cosignAttestors(publicKey: String) =
        listOf(
            mapOf(
                "name" to "cosign",
                "cosign" to
                    mapOf(
                        "key" to mapOf("data" to publicKey),
                        // 키 기반 서명이고 투명성 로그(Rekor)를 쓰지 않는다 (design.md §3.8)
                        "ctlog" to mapOf("insecureIgnoreTlog" to true),
                    ),
            ),
        )

    private fun tenantLabels(t: String) = mapOf(Manifests.TENANT to t, Manifests.MANAGED_BY to Manifests.MANAGER)

    private fun appNamespaces(t: String) = mapOf("matchLabels" to mapOf(Manifests.TENANT to t, "telos.io/purpose" to "app"))

    private fun esoServiceAccountToken() =
        mapOf(
            "serviceAccountRef" to mapOf("name" to "external-secrets", "namespace" to "telos-external-secrets"),
            "audiences" to listOf(settings.esoAudience),
            "expirationSeconds" to settings.esoTokenTtlSeconds,
        )

    fun secretStore(
        t: String,
        target: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "external-secrets.io/v1",
            "kind" to "ClusterSecretStore",
            "metadata" to Manifests.meta("openbao-$t", null, tenantLabels(t)),
            "spec" to
                mapOf(
                    "conditions" to listOf(mapOf("namespaceSelector" to appNamespaces(t))),
                    "provider" to
                        mapOf(
                            "vault" to
                                mapOf(
                                    "server" to settings.openbaoServer,
                                    "path" to "kv",
                                    "version" to "v2",
                                    "caProvider" to
                                        mapOf(
                                            "type" to "ConfigMap",
                                            "name" to "telos-ca-bundle",
                                            "namespace" to "telos-external-secrets",
                                            "key" to "ca.crt",
                                        ),
                                    "auth" to
                                        mapOf(
                                            "jwt" to
                                                mapOf(
                                                    "path" to "jwt-telos-$target",
                                                    "role" to "eso-$t",
                                                    "kubernetesServiceAccountToken" to esoServiceAccountToken(),
                                                ),
                                        ),
                                ),
                        ),
                ),
        )

    fun kyvernoPullSecret(t: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to "external-secrets.io/v1",
            "kind" to "ExternalSecret",
            "metadata" to Manifests.meta("registry-pull-$t", KYVERNO_NAMESPACE, tenantLabels(t)),
            "spec" to
                mapOf(
                    "refreshInterval" to settings.esRefreshInterval,
                    "secretStoreRef" to mapOf("kind" to "ClusterSecretStore", "name" to "openbao-kyverno"),
                    "target" to
                        mapOf(
                            "name" to "registry-pull-$t",
                            "creationPolicy" to "Owner",
                            "template" to mapOf("type" to "kubernetes.io/dockerconfigjson"),
                        ),
                    "dataFrom" to listOf(mapOf("extract" to mapOf("key" to "tenants/$t/container-registry/pull"))),
                ),
        )

    fun signaturePolicy(
        t: String,
        publicKey: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to IVP_API_VERSION,
            "kind" to IVP_KIND,
            "metadata" to Manifests.meta("telos-verify-$t", null, tenantLabels(t)),
            "spec" to
                mapOf(
                    "validationActions" to listOf(settings.imageVerifyAction),
                    "failurePolicy" to "Fail",
                    "webhookConfiguration" to mapOf("timeoutSeconds" to 15),
                    "matchConstraints" to
                        mapOf(
                            "namespaceSelector" to appNamespaces(t),
                            "resourceRules" to listOf(podRule()),
                        ),
                    "matchImageReferences" to listOf(mapOf("glob" to "${settings.registryHost}/$t/*")),
                    "credentials" to mapOf("secrets" to listOf("registry-pull-$t")),
                    "attestors" to cosignAttestors(publicKey),
                    "validationConfigurations" to mapOf("mutateDigest" to false, "verifyDigest" to true, "required" to true),
                    "validations" to
                        listOf(
                            mapOf(
                                "expression" to
                                    "images.containers.map(image, verifyImageSignatures(image, [attestors.cosign])).all(e, e > 0)",
                                "message" to "테넌트 서명 키로 서명된 이미지가 아니다 (OpenBao Transit cosign-$t)",
                            ),
                        ),
                ),
        )

    /** SBOM attestation (design.md §3.8). Kyverno 1.19~1.20 의 ImageValidatingPolicy 결함(kyverno#17109) 때문에 레거시 ClusterPolicy 로 둔다 */
    fun sbomPolicy(
        t: String,
        publicKey: String,
    ): Map<String, Any?> =
        mapOf(
            "apiVersion" to "kyverno.io/v1",
            "kind" to "ClusterPolicy",
            "metadata" to Manifests.meta("telos-sbom-$t", null, tenantLabels(t)),
            "spec" to
                mapOf(
                    "validationFailureAction" to if (settings.sbomVerifyAction == "Deny") "Enforce" else "Audit",
                    "failurePolicy" to "Fail",
                    "webhookTimeoutSeconds" to 20,
                    "background" to false,
                    "rules" to
                        listOf(
                            mapOf(
                                "name" to "sbom",
                                "match" to
                                    mapOf(
                                        "any" to
                                            listOf(
                                                mapOf(
                                                    "resources" to
                                                        mapOf(
                                                            "kinds" to listOf("Pod"),
                                                            "operations" to listOf("CREATE", "UPDATE"),
                                                            "namespaceSelector" to appNamespaces(t),
                                                        ),
                                                ),
                                            ),
                                    ),
                                "verifyImages" to
                                    listOf(
                                        mapOf(
                                            "imageReferences" to listOf("${settings.registryHost}/$t/*"),
                                            "imageRegistryCredentials" to mapOf("secrets" to listOf("registry-pull-$t")),
                                            "mutateDigest" to false,
                                            "verifyDigest" to true,
                                            // 서명 검증 주석 요구가 아니다. 서명은 telos-verify-<t> 가 맡는다
                                            "required" to false,
                                            "attestations" to
                                                listOf(
                                                    mapOf(
                                                        "type" to "https://cyclonedx.org/bom",
                                                        "attestors" to
                                                            listOf(
                                                                mapOf(
                                                                    "entries" to
                                                                        listOf(
                                                                            mapOf(
                                                                                "keys" to
                                                                                    mapOf(
                                                                                        "publicKeys" to publicKey,
                                                                                        "rekor" to mapOf("ignoreTlog" to true),
                                                                                        "ctlog" to mapOf("ignoreSCT" to true),
                                                                                    ),
                                                                            ),
                                                                        ),
                                                                ),
                                                            ),
                                                        "conditions" to
                                                            listOf(
                                                                mapOf(
                                                                    "all" to
                                                                        listOf(
                                                                            mapOf(
                                                                                "key" to "{{ bomFormat }}",
                                                                                "operator" to "Equals",
                                                                                "value" to "CycloneDX",
                                                                            ),
                                                                        ),
                                                                ),
                                                            ),
                                                    ),
                                                ),
                                        ),
                                    ),
                            ),
                        ),
                ),
        )

    /** 테넌트 리스너 인증서 Secret public-<t>-tls 를 채우는 오브젝트. 이름과 리스너 certificateRefs 는 출처와 상관없이 같다 */
    fun tenantTls(
        t: String,
        target: String,
    ): Map<String, Any?> =
        when (settings.tenantTlsSource) {
            ProvisionerSettings.TenantTlsSource.ISSUER -> certificate(t)
            ProvisionerSettings.TenantTlsSource.EXTERNAL -> tlsExternalSecret(t, target)
        }

    fun certificate(t: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to "cert-manager.io/v1",
            "kind" to "Certificate",
            "metadata" to Manifests.meta(tlsSecret(t), settings.gatewayNamespace, tenantLabels(t)),
            "spec" to
                mapOf(
                    "secretName" to tlsSecret(t),
                    "issuerRef" to mapOf("kind" to "ClusterIssuer", "name" to "telos-ca"),
                    "dnsNames" to listOf(tenantHost(t)),
                ),
        )

    /**
     * Management 의 Certificate·PushSecret 이 OpenBao kv/clusters/<target>/tls/public-<t> 에 넣은 인증서를 받는다 (N6 계약 D2).
     * 스토어 openbao-gateway 는 Ansible 이 만들고 네임스페이스 telos-gateway 만 쓸 수 있다. OpenBao 역할 eso-gateway 가 그 클러스터 경로만 읽는다
     */
    fun tlsExternalSecret(
        t: String,
        target: String,
    ): Map<String, Any?> {
        val key = "clusters/$target/tls/$TLS_KV_PREFIX$t"
        return mapOf(
            "apiVersion" to "external-secrets.io/v1",
            "kind" to "ExternalSecret",
            "metadata" to Manifests.meta(tlsSecret(t), settings.gatewayNamespace, tenantLabels(t)),
            "spec" to
                mapOf(
                    "refreshInterval" to settings.esRefreshInterval,
                    "secretStoreRef" to mapOf("kind" to "ClusterSecretStore", "name" to GATEWAY_SECRET_STORE),
                    "target" to
                        mapOf(
                            "name" to tlsSecret(t),
                            "creationPolicy" to "Owner",
                            "template" to mapOf("type" to "kubernetes.io/tls"),
                        ),
                    "data" to
                        listOf(TLS_CRT, TLS_KEY).map {
                            mapOf("secretKey" to it, "remoteRef" to mapOf("key" to key, "property" to it))
                        },
                ),
        )
    }

    /**
     * 공유 Gateway 에 테넌트 리스너 하나만 server-side apply 한다(listeners 는 name 키 목록이라 리스너마다 소유자가 따로다).
     * metadata 라벨은 붙이지 않는다(여러 테넌트가 함께 쓰는 오브젝트)
     */
    fun gatewayListener(t: String): Map<String, Any?> =
        mapOf(
            "apiVersion" to "gateway.networking.k8s.io/v1",
            "kind" to "Gateway",
            "metadata" to Manifests.meta(settings.gatewayName, settings.gatewayNamespace),
            "spec" to
                mapOf(
                    "gatewayClassName" to settings.gatewayClassName,
                    "listeners" to
                        listOf(
                            mapOf(
                                "name" to "tenant-$t",
                                "protocol" to "HTTPS",
                                "port" to settings.gatewayPort,
                                "hostname" to tenantHost(t),
                                "tls" to mapOf("mode" to "Terminate", "certificateRefs" to listOf(mapOf("name" to tlsSecret(t)))),
                                "allowedRoutes" to
                                    mapOf(
                                        "kinds" to listOf(mapOf("kind" to "HTTPRoute")),
                                        "namespaces" to mapOf("from" to "Selector", "selector" to appNamespaces(t)),
                                    ),
                            ),
                        ),
                ),
        )

    private fun podRule() =
        mapOf(
            "apiGroups" to listOf(""),
            "apiVersions" to listOf("v1"),
            "operations" to listOf("CREATE", "UPDATE"),
            "resources" to listOf("pods"),
        )

    private fun tenantHost(t: String) = "*.$t.${settings.appsDomain}"

    private fun tlsSecret(t: String) = "${settings.gatewayName}-$t-tls"

    companion object {
        const val KYVERNO_NAMESPACE = "telos-kyverno"

        /** Management 포털 서명 검증 정책 (telos-gitops clusters/<mgmt>/portal/manifests/verify.yaml) */
        const val PORTAL_POLICY = "telos-verify-portal"
        private const val IVP_API_VERSION = "policies.kyverno.io/v1"
        private const val IVP_KIND = "ImageValidatingPolicy"

        /** 대상 클러스터 telos-gateway 전용 스토어 (Ansible target_platform_addons, N6 계약 D2) */
        const val GATEWAY_SECRET_STORE = "openbao-gateway"

        /** KV 경로 이름 앞부분. Management 의 telos-tenant 차트 PushSecret remoteKey 와 같아야 한다 */
        private const val TLS_KV_PREFIX = "public-"
        private const val TLS_CRT = "tls.crt"
        private const val TLS_KEY = "tls.key"
    }
}
