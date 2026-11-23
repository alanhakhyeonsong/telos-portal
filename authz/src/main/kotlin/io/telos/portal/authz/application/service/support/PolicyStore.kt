package io.telos.portal.authz.application.service.support

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.policy.PolicySourceOutPort
import io.telos.portal.authz.domain.exception.DomainException
import io.telos.portal.authz.domain.model.PolicySet
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicReference

/**
 * 메모리에 올린 정책 (design.md §3.13.4: 요청마다 외부 호출이 없다).
 * 새로 읽은 정책이 규칙에 맞을 때만 바꾼다. 읽지 못하거나 규칙에 어긋나면 이전 정책을 유지하고,
 * 한 번도 읽지 못했으면 current 가 null 이라 판정은 모두 거부된다(fail closed)
 */
@Component
@AuthzPolicyEnabled
class PolicyStore(
    private val source: PolicySourceOutPort,
    private val validator: PolicyValidator,
) {
    private val ref = AtomicReference<PolicySet?>(null)

    fun current(): PolicySet? = ref.get()

    fun reload(): ReloadResult {
        val next =
            try {
                source.read()
            } catch (e: DomainException) {
                return ReloadResult(false, ref.get()?.revision, listOf(e.message ?: e.code.name))
            }
        if (next.revision == ref.get()?.revision) return ReloadResult(false, next.revision, emptyList())
        val errors = validator.errors(next)
        if (errors.isNotEmpty()) return ReloadResult(false, ref.get()?.revision, errors)
        ref.set(next)
        return ReloadResult(true, next.revision, emptyList())
    }

    data class ReloadResult(
        val changed: Boolean,
        /** 지금 쓰는 정책 revision. 한 번도 읽지 못했으면 null */
        val revision: String?,
        val errors: List<String>,
    )
}
