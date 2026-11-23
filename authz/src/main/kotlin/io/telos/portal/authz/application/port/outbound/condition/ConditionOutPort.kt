package io.telos.portal.authz.application.port.outbound.condition

/** 정책 조건식(CEL, design.md §3.13.4) 평가. 구현은 어댑터가 한다 */
interface ConditionOutPort {
    /** 문법·변수 오류면 설명을, 맞으면 null 을 돌려준다 (정책 적재 때 검사) */
    fun check(expression: String): String?

    /** 참·거짓. 평가 오류는 예외로 알린다(평가기가 fail closed 로 다룬다) */
    fun evaluate(
        expression: String,
        input: ConditionInput,
    ): Boolean
}
