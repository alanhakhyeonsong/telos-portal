package io.telos.portal.runtime.application.service

import io.telos.portal.runtime.RuntimeEnabled
import io.telos.portal.runtime.application.port.inbound.status.RuntimeStatusInPort
import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeClusterOutPort
import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeSnapshot
import io.telos.portal.runtime.domain.model.RuntimeScope
import org.springframework.stereotype.Service

/** 런타임 조회. 앱 네임스페이스(app-<tenant>-<app>) 하나만 읽는다 */
@Service
@RuntimeEnabled
class RuntimeStatusUseCase(
    private val cluster: RuntimeClusterOutPort,
) : RuntimeStatusInPort {
    override fun status(scope: RuntimeScope): RuntimeSnapshot = cluster.snapshot(scope.environment, scope.namespace)
}
