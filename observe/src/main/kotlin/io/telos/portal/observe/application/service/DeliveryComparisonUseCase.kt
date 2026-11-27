package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.application.port.inbound.comparison.ComparisonQuery
import io.telos.portal.observe.application.port.inbound.comparison.ComparisonResult
import io.telos.portal.observe.application.port.inbound.comparison.DeliveryComparisonInPort
import io.telos.portal.observe.application.port.inbound.comparison.SignalChange
import io.telos.portal.observe.application.port.outbound.alert.AlertListQuery
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import io.telos.portal.observe.application.port.outbound.delivery.DeliveryTimeOutPort
import io.telos.portal.observe.application.port.outbound.metrics.MetricsOutPort
import io.telos.portal.observe.application.service.support.ComparisonSignals
import io.telos.portal.observe.domain.exception.DeliveryNotFoundException
import io.telos.portal.observe.domain.exception.NotDeployedException
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * 배포 전후 비교: 배포 시각 d 기준 [d-w, d) 와 [d, d+w) 를 같은 질의로 집계한다. 뒤 구간이 아직 다 지나지 않았으면 지금까지만 보고,
 * 1분이 안 지났으면 뒤 값은 비운다(rate 범위가 수집 주기보다 짧으면 값이 없다)
 */
@Service
@ObserveQueryEnabled
class DeliveryComparisonUseCase(
    private val deliveries: DeliveryTimeOutPort,
    private val metrics: MetricsOutPort,
    private val alerts: AlertStoreOutPort,
    private val clock: Clock = Clock.systemUTC(),
) : DeliveryComparisonInPort {
    override fun compare(query: ComparisonQuery): ComparisonResult {
        val record = deliveries.find(query.scope, query.commit) ?: throw DeliveryNotFoundException()
        val deployedAt = record.deployedAt ?: throw NotDeployedException()
        val now = clock.instant()
        val afterEnd = minOf(deployedAt.plus(query.window), now)
        val afterSpan = Duration.between(deployedAt, afterEnd)
        val signals =
            ComparisonSignals.of(query.scope).map { s ->
                val before = value(s.promql(query.window), deployedAt)
                val after = if (afterSpan >= MIN_AFTER) value(s.promql(afterSpan), afterEnd) else null
                SignalChange(s.id, s.unit, before, after)
            }
        val inWindow =
            alerts.list(
                AlertListQuery(
                    cluster = query.scope.environment.value,
                    namespace = query.scope.namespace,
                    platformOnly = false,
                    status = null,
                    from = deployedAt.minus(query.window),
                    to = deployedAt.plus(query.window),
                    limit = ALERT_LIMIT,
                    after = null,
                ),
            )
        return ComparisonResult(deployedAt, query.window, afterSpan >= query.window, signals, inWindow)
    }

    private fun value(
        promql: String,
        at: java.time.Instant,
    ): Double? = metrics.instant(promql, at).firstOrNull()?.value

    private companion object {
        val MIN_AFTER: Duration = Duration.ofMinutes(1)
        const val ALERT_LIMIT = 50
    }
}
