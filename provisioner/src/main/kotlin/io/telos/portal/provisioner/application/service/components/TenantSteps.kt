package io.telos.portal.provisioner.application.service.components

import io.telos.portal.provisioner.application.port.outbound.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.ContainerRegistryOutPort
import io.telos.portal.provisioner.application.port.outbound.IdentityOutPort
import io.telos.portal.provisioner.application.port.outbound.MachineRole
import io.telos.portal.provisioner.application.port.outbound.RegistryProject
import io.telos.portal.provisioner.application.port.outbound.RegistryRobot
import io.telos.portal.provisioner.application.port.outbound.RobotAccess
import io.telos.portal.provisioner.application.port.outbound.RobotSpec
import io.telos.portal.provisioner.application.port.outbound.SecretsOutPort
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import java.time.Clock
import java.util.Base64

/** 팀 그룹 tenant-<id> (D1). 구성원은 5-4 에서 다루지 않는다 */
class IdentityStep(
    private val identity: IdentityOutPort,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.IDENTITY)
        val name = "tenant-${tenant.id}"
        val description = "telos-managed tenant=${tenant.id}"
        val group = identity.findGroup(name)
        when {
            group == null -> {
                if (!dryRun) identity.createGroup(name, description)
                changes.created("그룹 $name")
            }
            group.description != description -> {
                if (!dryRun) identity.updateGroupDescription(group, description)
                changes.updated("그룹 $name 설명")
            }
        }
        return changes.result()
    }
}

/**
 * 레지스트리 프로젝트, 불변 규칙, 운영자 그룹 멤버, robot ci-push·pull 과 그 KV (design.md §3.14.1).
 * KV 모양은 소비자 계약이다: ci-push 는 username·password, pull 은 .dockerconfigjson.
 * robot 은 KV 자격 증명과 이름이 맞으면 건드리지 않는다. 없거나 만료가 가까우면 지우고 다시 만든다(수정 권한을 주지 않았다)
 */
class RegistryStep(
    private val registry: ContainerRegistryOutPort,
    private val secrets: SecretsOutPort,
    private val settings: ProvisionerSettings,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.CONTAINER_REGISTRY)
        val name = tenant.id.value
        val project =
            registry.findProject(name) ?: run {
                changes.created("프로젝트 $name")
                if (dryRun) return changes.result("프로젝트가 없어 나머지는 생성 예정")
                registry.createProject(name)
            }
        if (settings.immutableTagPattern !in registry.immutableTagPatterns(project)) {
            if (!dryRun) registry.addImmutableTagRule(project, settings.immutableTagPattern)
            changes.created("불변 규칙 ${settings.immutableTagPattern}")
        }
        val members = registry.listGroupMembers(project).associateBy { it.group }
        settings.operatorMembers.forEach { (group, role) ->
            val current = members[group]
            when {
                current == null -> {
                    if (!dryRun) registry.addGroupMember(project, group, role)
                    changes.created("멤버 $group")
                }
                current.role != role -> {
                    if (!dryRun) registry.updateGroupMemberRole(project, current, role)
                    changes.updated("멤버 $group 역할")
                }
            }
        }
        val robots = registry.listRobots(project).associateBy { it.name }
        ROBOTS.forEach { (robotName, access) -> ensureRobot(tenant, project, robotName, access, robots[robotName], dryRun, changes) }
        return changes.result()
    }

    private fun ensureRobot(
        tenant: TenantSpec,
        project: RegistryProject,
        robotName: String,
        access: Set<RobotAccess>,
        robot: RegistryRobot?,
        dryRun: Boolean,
        changes: StepChanges,
    ) {
        val path = "tenants/${tenant.id}/container-registry/$robotName"
        val storedUser = secrets.read(path)?.let { usernameOf(robotName, it) }
        val expiring =
            robot?.expiresAt?.let { it < clock.instant().epochSecond + settings.robotRotateBeforeDays * SECONDS_PER_DAY } ?: false
        val reason =
            when {
                robot == null -> "없음"
                storedUser != robot.fullName -> "비밀값 없음"
                robot.access != access -> "권한 다름"
                expiring -> "만료 ${settings.robotRotateBeforeDays}일 전"
                else -> return
            }
        if (!dryRun) {
            if (robot != null) registry.deleteRobot(robot)
            val description = "telos-managed tenant=${tenant.id} robot=$robotName"
            val cred = registry.createRobot(project, RobotSpec(robotName, access, settings.robotDurationDays, description))
            secrets.write(path, kvData(robotName, cred.username, cred.password))
        }
        if (robot == null) changes.created("robot $robotName") else changes.updated("robot $robotName 재발급 ($reason)")
    }

    private fun kvData(
        robotName: String,
        username: String,
        password: String,
    ): Map<String, String> =
        if (robotName == PULL) {
            val auth = Base64.getEncoder().encodeToString("$username:$password".toByteArray())
            mapOf(DOCKER_CONFIG to """{"auths": {"${settings.registryHost}": {"auth": "$auth"}}}""")
        } else {
            mapOf("username" to username, "password" to password)
        }

    private fun usernameOf(
        robotName: String,
        kv: Map<String, String>,
    ): String? =
        if (robotName == PULL) {
            kv[DOCKER_CONFIG]?.let { json ->
                AUTH
                    .find(json)
                    ?.groupValues
                    ?.get(1)
                    ?.let { String(Base64.getDecoder().decode(it)).substringBefore(':') }
            }
        } else {
            kv["username"]
        }

    private companion object {
        const val PULL = "pull"
        const val DOCKER_CONFIG = ".dockerconfigjson"
        const val SECONDS_PER_DAY = 86_400L
        val AUTH = Regex("\"auth\"\\s*:\\s*\"([A-Za-z0-9+/=]+)\"")
        val ROBOTS = linkedMapOf("ci-push" to setOf(RobotAccess.PUSH, RobotAccess.PULL), PULL to setOf(RobotAccess.PULL))
    }
}

/** 테넌트 서명 키, 대상 클러스터별 ESO 정책·머신 역할 (D3). 본문은 고정 템플릿이다 */
class SigningAndAccessStep(
    private val secrets: SecretsOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.SECRETS)
        val t = tenant.id.value
        val key = "cosign-$t"
        if (!secrets.signingKeyExists(key)) {
            if (!dryRun) secrets.createSigningKey(key)
            changes.created("서명 키 $key")
        }
        settings.targetClusters.forEach { cluster ->
            val policyName = "eso-telos-$cluster-$t"
            val body =
                "path \"kv/data/tenants/$t/container-registry/pull\" { capabilities = [\"read\"] }\n" +
                    "path \"kv/data/tenants/$t/apps/*\" { capabilities = [\"read\"] }\n"
            val current = secrets.readPolicy(policyName)
            if (current?.trim() != body.trim()) {
                if (!dryRun) secrets.writePolicy(policyName, body)
                if (current == null) changes.created("정책 $policyName") else changes.updated("정책 $policyName")
            }
            val want = MachineRole(settings.esoSubject, listOf(settings.esoAudience), listOf(policyName), settings.esoTokenTtlSeconds)
            val role = secrets.readMachineRole(cluster, "eso-$t")
            if (role != want) {
                if (!dryRun) secrets.writeMachineRole(cluster, "eso-$t", want)
                if (role == null) changes.created("머신 역할 $cluster/eso-$t") else changes.updated("머신 역할 $cluster/eso-$t")
            }
        }
        return changes.result()
    }
}

/** 빌드 네임스페이스 ConfigMap telos-build-sources. 네임스페이스는 GitOps 가 만든다(없으면 실패) */
class BuildNamespaceStep(
    private val cluster: ClusterOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.BUILD_NAMESPACE)
        val ns = "telos-build-${tenant.id}"
        if (!cluster.namespaceExists(settings.managementCluster, ns)) {
            throw ReconcileStepException(ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY, "$ns 가 없다 (GitOps build-namespaces 동기화 확인)")
        }
        val data =
            linkedMapOf(
                "REGISTRY_HOST" to settings.registryHost,
                "REGISTRY_PROJECT" to tenant.id.value,
                "ca.crt" to settings.caCertificate,
                "buildkitd.toml" to "[registry.\"${settings.registryHost}\"]\n  ca = [\"/etc/telos/ca.crt\"]\n",
            )
        tenant.gitopsRepo?.let {
            data["GITOPS_REPO"] = it
            data["GITOPS_BRANCH"] = settings.gitopsBranch
            data["DEPLOY_ENV"] = settings.deployEnvCluster
            data["ssh_known_hosts"] = settings.knownHosts
        }
        val manifest =
            mapOf(
                "apiVersion" to "v1",
                "kind" to "ConfigMap",
                "metadata" to
                    Manifests.meta(
                        "telos-build-sources",
                        ns,
                        mapOf(
                            Manifests.TENANT to tenant.id.value,
                            Manifests.MANAGED_BY to Manifests.MANAGER,
                        ),
                    ),
                "data" to data,
            )
        changes.record("ConfigMap $ns/telos-build-sources", cluster.apply(settings.managementCluster, manifest, dryRun))
        return changes.result()
    }
}
