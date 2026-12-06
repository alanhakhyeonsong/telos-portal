package io.telos.portal.delivery.adapter.rollout.argocdOut

import io.telos.portal.common.argocd.ArgoApplication
import io.telos.portal.common.argocd.ArgoResourceRef
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.rollout.ObservedRollout
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutStateOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutTarget
import io.telos.portal.delivery.application.port.outbound.workload.ReplicaSetImageOutPort
import io.telos.portal.delivery.domain.model.CanaryWeightProgress
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.time.Clock
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Argo CD 리소스 API 로 Rollout 상태를 읽는다 (조회 계정, ADR 0035, 계획서 핵심 로직 2).
 * 리소스 이름·네임스페이스·버전은 Application status.resources 와 Rollout 응답에서만 얻는다. 이름 규칙은 표준 앱 차트 0.5.0 계약이다:
 * Rollout = 앱 이름, 카나리 Service <app>(stable)·<app>-canary, 블루그린 <app>(active)·<app>-preview, 미리보기 HTTPRoute <app>-preview.
 * 진행 중 안정 이미지는 자식 ReplicaSet <rollout>-<status.stableRS> 의 이미지다. Argo CD 리소스 API 는 테넌트 AppProject 허용 목록 밖의
 * ReplicaSet 을 주지 않아서(2026-12-06 실측, 400 "not found as part of application") 런타임 조회 포트로 읽는다.
 * 포트가 없거나(런타임 조회 꺼짐) 조회가 실패하면 안정 이미지만 비우고 패널은 그대로 보인다
 */
@Component
@DeliveryPollEnabled
class ArgoCdRolloutStateAdapter(
    private val tools: DeliveryToolClients,
    private val replicaSets: ReplicaSetImageOutPort?,
    private val clock: Clock = Clock.systemUTC(),
) : RolloutStateOutPort {
    override fun rollout(scope: DeliveryScope): ObservedRollout? {
        val app = application(scope) ?: return null
        val ref =
            app.resources.firstOrNull { it.group == ROLLOUT_GROUP && it.kind == ROLLOUT_KIND && it.name == scope.app.value }
                ?: return ObservedRollout(null, RolloutView.rolling())
        val rollout = tools.argoCd.resource(app.name, ref) ?: return ObservedRollout(null, RolloutView.rolling())
        val target = RolloutTarget(app.name, ref.namespace, ref.name, ref.version)
        return ObservedRollout(target, view(scope, app, ref, rollout))
    }

    override fun serviceSelectorHashed(scope: DeliveryScope): Boolean? {
        val app = application(scope) ?: return null
        val ref = app.resources.firstOrNull { it.group.isEmpty() && it.kind == SERVICE_KIND && it.name == scope.app.value } ?: return null
        val service = tools.argoCd.resource(app.name, ref) ?: return null
        return service.path("spec").path("selector").has(HASH_LABEL)
    }

    private fun application(scope: DeliveryScope): ArgoApplication? =
        tools.argoCd
            .applications("$TENANT_LABEL=${scope.tenant},$APP_LABEL=${scope.app},$CLUSTER_LABEL=${scope.environment}")
            .firstOrNull()

    private fun view(
        scope: DeliveryScope,
        app: ArgoApplication,
        ref: ArgoResourceRef,
        rollout: JsonNode,
    ): RolloutView {
        val spec = rollout.path("spec")
        val status = rollout.path("status")
        val blueGreen = spec.path("strategy").path("blueGreen")
        val canary = spec.path("strategy").path("canary")
        val isBlueGreen = !blueGreen.isMissingNode && !blueGreen.isNull
        val canaryService = canary.text("canaryService")
        val templateImage =
            spec
                .path("template")
                .path("spec")
                .path("containers")
                .path(0)
                .text("image")
        val stableHash = status.text("stableRS")
        val progressing = stableHash != null && stableHash != status.text("currentPodHash")
        val currentStep = if (isBlueGreen) null else status.path("currentStepIndex").takeIf { it.isNumber }?.asInt()
        val route = if (isBlueGreen || canaryService == null) null else canaryRoute(app, canary)
        val canaryBackend = canaryService?.let { name -> route?.let { canaryBackendRef(it, name) } }
        return RolloutView(
            strategy = if (isBlueGreen) DeliveryStrategy.BLUE_GREEN else DeliveryStrategy.CANARY,
            detached = !isBlueGreen && canary.text("stableService") == null,
            phase = RolloutPhase.of(status.text("phase")),
            aborted = status.path("abort").asBoolean(false),
            currentStep = currentStep,
            totalSteps = if (isBlueGreen) null else canary.path("steps").size(),
            canaryWeight =
                status
                    .path("canary")
                    .path("weights")
                    .path("canary")
                    .path("weight")
                    .takeIf { it.isNumber }
                    ?.asInt(),
            routeCanaryWeight = canaryBackend?.path("weight")?.takeIf { it.isNumber }?.asInt(),
            activeRevision = if (isBlueGreen) status.path("blueGreen").text("activeSelector") else null,
            previewRevision = if (isBlueGreen) status.path("blueGreen").text("previewSelector") else null,
            previewUrl = if (isBlueGreen) previewUrl(app, ref.name) else null,
            stableImage = if (progressing) stableImage(scope, ref, stableHash) else templateImage,
            canaryImage = if (progressing) templateImage else null,
            pausedSince =
                status
                    .path("pauseConditions")
                    .values()
                    .mapNotNull { it.text("startTime")?.let(::instant) }
                    .minOrNull(),
            routeCanaryBackend = route?.let { canaryBackend != null },
            observedAt = clock.instant(),
            weightProgress = if (isBlueGreen) null else CanaryWeightProgress.of(weightSteps(canary), currentStep),
            progressingSince =
                status
                    .path("conditions")
                    .values()
                    .firstOrNull { it.text("type") == PROGRESSING_CONDITION }
                    ?.text("lastUpdateTime")
                    ?.let(::instant),
            stableRevision = stableHash?.takeIf { HASH.matches(it) },
        )
    }

    /** 카나리 steps 를 차례로: setWeight 단계는 그 비율, 그 밖(pause 등)은 null */
    private fun weightSteps(canary: JsonNode): List<Int?> =
        canary.path("steps").values().map { step ->
            step.path("setWeight").takeIf { it.isNumber }?.asInt()
        }

    /** 카나리 라우트(Gateway API 플러그인 설정의 httpRoute) live 객체. 설정이 없거나 라우트가 Application 에 없으면 null */
    private fun canaryRoute(
        app: ArgoApplication,
        canary: JsonNode,
    ): JsonNode? {
        val routeName =
            canary
                .path("trafficRouting")
                .path("plugins")
                .path(GATEWAY_PLUGIN)
                .text("httpRoute") ?: return null
        return httpRoute(app, routeName)
    }

    /** 라우트 규칙의 canary Service backendRef. 없으면 null (전략 커밋 뒤 라우트가 아직 반영되지 않음) */
    private fun canaryBackendRef(
        route: JsonNode,
        canaryService: String,
    ): JsonNode? =
        route
            .path("spec")
            .path("rules")
            .values()
            .flatMap { it.path("backendRefs").values() }
            .firstOrNull { it.text("name") == canaryService }

    private fun previewUrl(
        app: ArgoApplication,
        name: String,
    ): String? =
        httpRoute(app, "$name$PREVIEW_SUFFIX")
            ?.path("spec")
            ?.path("hostnames")
            ?.path(0)
            ?.takeIf { it.isString }
            ?.asString()
            ?.takeIf { HOST.matches(it) }
            ?.let { "https://$it" }

    private fun httpRoute(
        app: ArgoApplication,
        name: String,
    ): JsonNode? =
        app.resources
            .firstOrNull { it.group == ROUTE_GROUP && it.kind == ROUTE_KIND && it.name == name }
            ?.let { tools.argoCd.resource(app.name, it) }

    /** 안정 ReplicaSet 의 이미지. 해시는 Rollout 응답 값이고 허용 문자만 쓴다. 클러스터 오류는 경고만 남기고 비운다 */
    private fun stableImage(
        scope: DeliveryScope,
        rollout: ArgoResourceRef,
        hash: String?,
    ): String? {
        if (hash == null || !HASH.matches(hash)) return null
        val port = replicaSets ?: return null
        return try {
            port.image(scope, "${rollout.name}-$hash")
        } catch (e: ToolApiException) {
            log.warn(
                "안정 버전 이미지 조회 실패 tenant={} app={} environment={} status={} path={}",
                scope.tenant,
                scope.app,
                scope.environment,
                e.status,
                e.path,
            )
            null
        }
    }

    private fun instant(value: String): Instant? =
        try {
            Instant.parse(value)
        } catch (_: DateTimeParseException) {
            null
        }

    private fun JsonNode.text(field: String): String? = path(field).takeIf { it.isString }?.asString()

    private companion object {
        val log = LoggerFactory.getLogger(ArgoCdRolloutStateAdapter::class.java)
        const val TENANT_LABEL = "telos.io/tenant"
        const val APP_LABEL = "telos.io/app"
        const val CLUSTER_LABEL = "telos.io/cluster-id"
        const val ROLLOUT_GROUP = "argoproj.io"
        const val ROLLOUT_KIND = "Rollout"
        const val SERVICE_KIND = "Service"
        const val ROUTE_GROUP = "gateway.networking.k8s.io"
        const val ROUTE_KIND = "HTTPRoute"
        const val GATEWAY_PLUGIN = "argoproj-labs/gatewayAPI"
        const val PREVIEW_SUFFIX = "-preview"
        const val PROGRESSING_CONDITION = "Progressing"
        const val HASH_LABEL = "rollouts-pod-template-hash"
        val HASH = Regex("^[a-z0-9]{1,20}$")
        val HOST = Regex("^[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?$")
    }
}
