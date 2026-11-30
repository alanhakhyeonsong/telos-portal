package io.telos.portal.delivery.adapter.rollout.argocdOut

import io.telos.portal.common.argocd.ArgoResourceRef
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutActionOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutTarget
import org.springframework.stereotype.Component

/**
 * Argo CD resource action 으로 Rollout 을 진행·전환·중단한다 (액션 계정 telos-portal-cd-action, PD-D9).
 * 계정 역할은 테넌트 프로젝트의 action/argoproj.io/Rollout/{resume,promote-full,abort} 뿐이다(telos-gitops clusters/mgmt/argocd)
 */
@Component
@DeliveryPollEnabled
class ArgoCdRolloutActionAdapter(
    private val tools: DeliveryToolClients,
) : RolloutActionOutPort {
    override fun available(): Boolean = tools.argoCdAction != null

    override fun run(
        target: RolloutTarget,
        toolAction: String,
    ): Boolean {
        val client = checkNotNull(tools.argoCdAction) { "Argo CD 액션 계정이 없다" }
        val ref = ArgoResourceRef(ROLLOUT_GROUP, target.version, ROLLOUT_KIND, target.namespace, target.name)
        return client.runResourceAction(target.application, ref, toolAction)
    }

    private companion object {
        const val ROLLOUT_GROUP = "argoproj.io"
        const val ROLLOUT_KIND = "Rollout"
    }
}
