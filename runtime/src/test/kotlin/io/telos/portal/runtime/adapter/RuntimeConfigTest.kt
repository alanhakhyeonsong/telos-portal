package io.telos.portal.runtime.adapter

import io.kotest.matchers.nulls.shouldBeNull
import io.telos.portal.runtime.adapter.common.config.RuntimeConfig
import io.telos.portal.runtime.adapter.common.config.RuntimeProperties
import org.junit.jupiter.api.Test

/**
 * in-cluster 를 만들 수 없는 실행(Pod 밖, SA 토큰 미마운트)에서는 그 클러스터만 빠지고 기동은 계속된다.
 * 런타임 조회 하나 때문에 포털 전체가 멈추지 않게 한다 (계획 portal-observe-mgmt-delivery A3)
 */
class RuntimeConfigTest {
    @Test
    fun `in-cluster 를 만들 수 없으면 그 클러스터만 뺀다`() {
        RuntimeConfig().runtimeClusters(RuntimeProperties("unused", mapOf("mgmt-kr1" to "in-cluster"))).use { clusters ->
            clusters["mgmt-kr1"].shouldBeNull()
        }
    }
}
