package io.telos.portal.authz.domain.model

import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.exception.InvalidResourceException

/**
 * 리소스 이름 TRN: trn:telos:<CLUSTER_ID>:<team>:<type>/<name> (design.md §3.13.4).
 * 팀 리소스(app, iam, console)는 팀이 구체 값이어야 한다. 플랫폼 리소스(platform)는 팀 자리에 * 를 쓴다.
 * 생성자는 닫고 parse·of 로만 만든다(규칙을 건너뛴 TRN 이 평가기에 들어오지 않게)
 */
@ConsistentCopyVisibility
data class Trn private constructor(
    val cluster: String,
    val team: String,
    val type: String,
    val name: String,
) {
    /** 팀 리소스면 true (다른 팀 판정 대상) */
    val teamResource: Boolean get() = type in TEAM_TYPES

    override fun toString() = "trn:telos:$cluster:$team:$type/$name"

    companion object {
        val TEAM_TYPES = setOf("app", "iam", "console")
        val PLATFORM_TYPES = setOf("platform")
        private val SEGMENT = Regex("^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$")

        fun parse(value: String): Trn {
            val parts = parts(value) ?: throw InvalidResourceException("TRN 형식이 아니다: ${value.take(MAX_ECHO)}")
            val (cluster, team, type, name) = parts
            return of(cluster, team, type, name)
        }

        fun of(
            cluster: String,
            team: String,
            type: String,
            name: String,
        ): Trn {
            val valid =
                SEGMENT.matches(cluster) &&
                    SEGMENT.matches(name) &&
                    ((type in TEAM_TYPES && SEGMENT.matches(team)) || (type in PLATFORM_TYPES && team == PLATFORM_TEAM))
            if (!valid) throw InvalidResourceException("TRN 값이 규칙에 맞지 않는다: ${"trn:telos:$cluster:$team:$type/$name".take(MAX_ECHO)}")
            return Trn(cluster, team, type, name)
        }

        internal fun parts(value: String): List<String>? {
            if (!value.startsWith(PREFIX)) return null
            val rest = value.removePrefix(PREFIX).split(':')
            if (rest.size != 3) return null
            val typeName = rest[2].split('/')
            if (typeName.size != 2) return null
            return listOf(rest[0], rest[1], typeName[0], typeName[1])
        }

        private const val PREFIX = "trn:telos:"
        private const val PLATFORM_TEAM = "*"
        private const val MAX_ECHO = 120
    }
}

/** 정책의 리소스 패턴. 각 자리(클러스터, 팀, 종류, 이름)는 값 또는 * 다. parse 로만 만든다 */
@ConsistentCopyVisibility
data class TrnPattern private constructor(
    val cluster: String,
    val team: String,
    val type: String,
    val name: String,
) {
    fun matches(r: Trn) = seg(cluster, r.cluster) && seg(team, r.team) && seg(type, r.type) && seg(name, r.name)

    private fun seg(
        p: String,
        v: String,
    ) = p == "*" || p == v

    override fun toString() = "trn:telos:$cluster:$team:$type/$name"

    companion object {
        fun parse(value: String): TrnPattern {
            val p = Trn.parts(value) ?: throw InvalidPolicyException("리소스 패턴이 TRN 형식이 아니다: $value")
            if (p.any { it.isBlank() }) throw InvalidPolicyException("리소스 패턴에 빈 자리가 있다: $value")
            return TrnPattern(p[0], p[1], p[2], p[3])
        }
    }
}

/** 액션 product:Verb (design.md §3.13.4 표). 판정 요청에는 구체 값만 온다. parse 로만 만든다 */
@ConsistentCopyVisibility
data class Action private constructor(
    val product: String,
    val verb: String,
) {
    override fun toString() = "$product:$verb"

    companion object {
        private val PART = Regex("^[a-zA-Z][a-zA-Z]{0,39}$")
        private const val MAX_ECHO = 80

        fun parse(value: String): Action {
            val p = value.split(':')
            if (p.size != 2 || !PART.matches(p[0]) || !PART.matches(p[1])) {
                throw InvalidResourceException("액션 형식이 아니다: ${value.take(MAX_ECHO)}")
            }
            return Action(p[0], p[1])
        }
    }
}

/** 정책의 액션 패턴. product·Verb 각각 값 또는 *. *:Read 는 이름이 Read 인 액션만 맞는다(ReadLogs 는 아니다). parse 로만 만든다 */
@ConsistentCopyVisibility
data class ActionPattern private constructor(
    val product: String,
    val verb: String,
) {
    fun matches(a: Action) = (product == "*" || product == a.product) && (verb == "*" || verb == a.verb)

    override fun toString() = "$product:$verb"

    companion object {
        fun parse(value: String): ActionPattern {
            if (value == "*") return ActionPattern("*", "*")
            val p = value.split(':')
            if (p.size != 2 || p.any { it.isBlank() }) throw InvalidPolicyException("액션 패턴 형식이 아니다: $value")
            return ActionPattern(p[0], p[1])
        }
    }
}
