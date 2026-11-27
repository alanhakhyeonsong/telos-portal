package io.telos.portal.provisioner.adapter.lock.kubernetesOut

import io.fabric8.kubernetes.client.KubernetesClientException
import io.telos.portal.common.kubernetes.ClusterClient
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.ClusterClients
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties
import io.telos.portal.provisioner.application.port.outbound.lock.ApplyLock
import io.telos.portal.provisioner.application.port.outbound.lock.ApplyLockOutPort
import io.telos.portal.provisioner.domain.exception.ProvisionerUnavailableException
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 적용 잠금을 Management 의 Lease telos-provisioner-apply(네임스페이스 app-platform-portal-provisioner)로 (계획 provisioner-in-cluster 구현 계약).
 * 기간 60초, 적용 중 20초마다 갱신(ADR 0033 권장값). Pod 가 죽으면 갱신이 멈춰 60초 뒤 풀린다.
 * 로컬 실행도 같은 Lease 를 쓴다(TELOS_PROVISIONER_LEASE=true, 보유자 local:<사용자>). 권한은 create 와 이 이름의 get·update 뿐이라 놓을 때도 update 다.
 * 쓰는 클라이언트는 Management 클러스터 클라이언트(로컬은 프로비저너 kubeconfig, 클러스터 안은 Pod SA)다
 */
@Component
@ProvisionerEnabled
@ConditionalOnProperty(prefix = "telos.provisioner.lease", name = ["enabled"], havingValue = "true")
class KubernetesLeaseLockAdapter(
    private val clusters: ClusterClients,
    props: ProvisionerToolsProperties,
    private val clock: Clock = Clock.systemUTC(),
) : ApplyLockOutPort {
    private val holder = props.lease.holder
    private val management = props.settings.managementCluster
    private val renewals: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "telos-provisioner-lease").apply { isDaemon = true } }

    override fun acquire(): ApplyLock {
        val client = client()
        val current =
            lease("acquire") { client.acquireLease(NAMESPACE, NAME, holder, DURATION, clock.instant()) }
        if (current != null) throw ReconcileInProgressException(current)
        log.info("적용 잠금 획득 lease={}/{} holder={}", NAMESPACE, NAME, holder)
        val released = AtomicBoolean(false)
        val renewal =
            renewals.scheduleAtFixedRate(
                { renew(client, released) },
                RENEW_EVERY.toMillis(),
                RENEW_EVERY.toMillis(),
                TimeUnit.MILLISECONDS,
            )
        return ApplyLock {
            if (released.compareAndSet(false, true)) {
                renewal.cancel(false)
                try {
                    client.releaseLease(NAMESPACE, NAME, holder)
                    log.info("적용 잠금 해제 lease={}/{} holder={}", NAMESPACE, NAME, holder)
                } catch (e: KubernetesClientException) {
                    // 놓지 못해도 갱신이 멈췄으니 기간 뒤 풀린다. 작업 결과를 바꾸지 않는다
                    log.warn("적용 잠금 해제 실패 lease={}/{} status={}", NAMESPACE, NAME, e.code)
                }
            }
        }
    }

    private fun renew(
        client: ClusterClient,
        released: AtomicBoolean,
    ) {
        if (released.get()) return
        try {
            if (!client.renewLease(NAMESPACE, NAME, holder, clock.instant())) {
                // 갱신이 늦어 만료됐고 다른 실행이 잡았다. 진행 중인 단계는 되돌리지 않는다(StepRunner 규칙). 운영자가 로그로 본다
                log.error("적용 잠금을 잃었다 lease={}/{} holder={}", NAMESPACE, NAME, holder)
            }
        } catch (e: KubernetesClientException) {
            log.warn("적용 잠금 갱신 실패 lease={}/{} status={}", NAMESPACE, NAME, e.code)
        }
    }

    private fun client(): ClusterClient =
        clusters.client(management) ?: throw IllegalStateException("Management 클러스터 클라이언트가 없다: $management")

    private fun <T> lease(
        action: String,
        call: () -> T,
    ): T =
        try {
            call()
        } catch (e: KubernetesClientException) {
            log.warn("적용 잠금 확인 실패 action={} lease={}/{} status={}", action, NAMESPACE, NAME, e.code)
            throw ProvisionerUnavailableException()
        }

    companion object {
        const val NAME = "telos-provisioner-apply"
        const val NAMESPACE = "app-platform-portal-provisioner"
        val DURATION: Duration = Duration.ofSeconds(60)
        val RENEW_EVERY: Duration = Duration.ofSeconds(20)
        private val log = LoggerFactory.getLogger(KubernetesLeaseLockAdapter::class.java)
    }
}
