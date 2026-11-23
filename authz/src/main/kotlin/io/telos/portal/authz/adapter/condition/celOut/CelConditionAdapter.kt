package io.telos.portal.authz.adapter.condition.celOut

import dev.cel.common.types.MapType
import dev.cel.common.types.SimpleType
import dev.cel.compiler.CelCompiler
import dev.cel.compiler.CelCompilerFactory
import dev.cel.runtime.CelRuntime
import dev.cel.runtime.CelRuntimeFactory
import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.condition.ConditionInput
import io.telos.portal.authz.application.port.outbound.condition.ConditionOutPort
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * CEL 조건식 (cel-java, design.md §3.13.4). 변수는 principal{username, teams, groups}, resource{cluster, team, type, name},
 * action{product, verb} 이고 결과는 bool 이어야 한다. 컴파일 결과는 식 문자열로 캐시한다(정책이 바뀌면 새 식만 컴파일된다)
 */
@Component
@AuthzPolicyEnabled
class CelConditionAdapter : ConditionOutPort {
    private val compiler: CelCompiler =
        CelCompilerFactory
            .standardCelCompilerBuilder()
            .addVar("principal", MapType.create(SimpleType.STRING, SimpleType.DYN))
            .addVar("resource", MapType.create(SimpleType.STRING, SimpleType.STRING))
            .addVar("action", MapType.create(SimpleType.STRING, SimpleType.STRING))
            .setResultType(SimpleType.BOOL)
            .build()

    // cel-java 0.15 는 standardCelRuntimeBuilder 를 폐기 예정으로 두고 legacy·planner 중 하나를 고르게 한다. 앞으로 유지될 planner 를 쓴다
    private val runtime: CelRuntime = CelRuntimeFactory.plannerRuntimeBuilder().build()
    private val programs = ConcurrentHashMap<String, CelRuntime.Program>()

    override fun check(expression: String): String? {
        if (expression.length > MAX_LENGTH) return "조건식이 너무 길다 (${expression.length}자)"
        val result = compiler.compile(expression)
        return if (result.hasError()) {
            result.errorString
                .lineSequence()
                .first()
                .take(MAX_ERROR)
        } else {
            null
        }
    }

    override fun evaluate(
        expression: String,
        input: ConditionInput,
    ): Boolean {
        val program =
            programs.computeIfAbsent(expression) {
                runtime.createProgram(compiler.compile(it).ast)
            }
        val vars =
            mapOf(
                "principal" to input.principal,
                "resource" to input.resource,
                "action" to input.action,
            )
        return program.eval(vars) as Boolean
    }

    private companion object {
        const val MAX_LENGTH = 1000
        const val MAX_ERROR = 200
    }
}
