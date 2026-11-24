package io.telos.portal.authz.application.service

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.inbound.permissions.PermissionsInPort
import io.telos.portal.authz.application.port.inbound.permissions.PermissionsResult
import io.telos.portal.authz.application.port.inbound.permissions.ResourcePermissionsResult
import io.telos.portal.authz.application.service.support.PolicyEvaluator
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.domain.exception.InvalidResourceException
import io.telos.portal.authz.domain.model.ActionCatalog
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.Trn
import org.springframework.stereotype.Service

/**
 * 화면 계산용 권한 (design.md §3.13.5). 리소스마다 그 종류의 버튼 액션만 판정한다.
 * 화면 표시용이라 감사 기록에 남기지 않는다(실제 요청은 AuthorizeUseCase 가 다시 판정하고 남긴다)
 */
@Service
@AuthzPolicyEnabled
class PermissionsUseCase(
    private val store: PolicyStore,
    private val evaluator: PolicyEvaluator,
) : PermissionsInPort {
    override fun permissions(
        principal: Principal,
        resources: List<String>,
    ): PermissionsResult {
        if (resources.size > MAX_RESOURCES) throw InvalidResourceException("리소스는 한 번에 ${MAX_RESOURCES}개까지")
        val parsed = resources.distinct().map { it to Trn.parse(it) }
        val set = store.current()
        if (set == null) {
            return PermissionsResult(
                null,
                ActionCatalog.PRODUCTS.associateWith { false },
                parsed.map { (raw, trn) ->
                    ResourcePermissionsResult(raw, emptyList(), ActionCatalog.forType(trn.type).map { it.toString() })
                },
            )
        }
        return PermissionsResult(
            policyRevision = set.revision,
            products = evaluator.products(set, principal),
            resources =
                parsed.map { (raw, trn) ->
                    val (allowed, denied) =
                        ActionCatalog.forType(trn.type).partition { evaluator.evaluate(set, principal, it, trn).allowed }
                    ResourcePermissionsResult(raw, allowed.map { it.toString() }, denied.map { it.toString() })
                },
        )
    }

    private companion object {
        const val MAX_RESOURCES = 50
    }
}
