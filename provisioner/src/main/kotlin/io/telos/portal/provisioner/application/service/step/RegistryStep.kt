package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.registry.ContainerRegistryOutPort
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryProject
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryRobot
import io.telos.portal.provisioner.application.port.outbound.registry.RobotAccess
import io.telos.portal.provisioner.application.port.outbound.registry.RobotSpec
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.Base64

/**
 * 레지스트리 프로젝트, push 때 취약점 스캔(ADR 0029, 표시만), 불변 규칙, 운영자 그룹 멤버, robot ci-push·pull 과 그 KV (design.md §3.14.1).
 * KV 모양은 소비자 계약이다: ci-push 는 username·password, pull 은 .dockerconfigjson.
 * robot 은 KV 자격 증명과 이름이 맞으면 건드리지 않는다. 없거나 만료가 가까우면 지우고 다시 만든다(수정 권한을 주지 않았다)
 */
@Component
@ProvisionerEnabled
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
        if (!registry.scanOnPush(project)) {
            if (!dryRun) registry.enableScanOnPush(project)
            changes.updated("push 때 취약점 스캔")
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
