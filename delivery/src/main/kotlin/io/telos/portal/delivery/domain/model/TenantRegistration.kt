package io.telos.portal.delivery.domain.model

import io.telos.portal.delivery.domain.exception.TenantRegistrationInvalidException

/** 입력 칸 하나의 규칙 위반. field 는 요청 본문 필드 경로, message 는 우리가 쓴 한국어 문장이다(입력 원문을 넣지 않는다) */
data class FieldViolation(
    val field: String,
    val message: String,
)

/**
 * 빌드 쿼터 (telos-build-<id> ResourceQuota). 규칙은 telos-gitops schemas/tenant.schema.json build.quota 와 같다.
 * 값은 포털 설정(프리셋)에서 오므로 틀리면 기동이 멈춘다
 */
data class BuildQuota(
    val pods: String,
    val requestsCpu: String,
    val requestsMemory: String,
    val limitsMemory: String,
) {
    init {
        require(PODS.matches(pods)) { "pods 형식이 아니다: $pods" }
        require(CPU.matches(requestsCpu)) { "requestsCpu 형식이 아니다: $requestsCpu" }
        require(MEMORY.matches(requestsMemory)) { "requestsMemory 형식이 아니다: $requestsMemory" }
        require(MEMORY.matches(limitsMemory)) { "limitsMemory 형식이 아니다: $limitsMemory" }
    }

    private companion object {
        val PODS = Regex("^[1-9][0-9]*$")
        val CPU = Regex("^([1-9][0-9]*|[1-9][0-9]*m)$")
        val MEMORY = Regex("^[1-9][0-9]*(Mi|Gi)$")
    }
}

/** 등록 폼의 빌드 쿼터 프리셋 (계획 TR-D5). 파일에는 펼친 값이 들어간다 */
data class QuotaPreset(
    val name: String,
    val quota: BuildQuota,
) {
    init {
        require(NAME.matches(name)) { "쿼터 프리셋 이름 형식이 아니다: $name" }
    }

    private companion object {
        val NAME = Regex("^[a-z][a-z0-9-]{0,30}$")
    }
}

/**
 * 새 팀 ID 규칙 (ADR 0008, ADR 0032). 원본은 telos-gitops schemas/tenant.schema.json 과 schemas/check-tenants.py 다.
 * 기존 TenantId(RFC 1123, 42자)보다 좁다: 소문자로 시작한다. 길이 상한 42자는 같다(빌드 네임스페이스 telos-build-<id> 차트 제한, 계획 TR-D6)
 */
object TenantIdRules {
    const val MAX_LENGTH = 42
    private const val RESERVED_ID = "platform"
    private const val PLATFORM_PREFIX = "telos-"
    private val PATTERN = Regex("^[a-z]([-a-z0-9]{0,40}[a-z0-9])?$")

    /** 형식 위반 문장. 맞으면 null */
    fun formatViolation(id: String): String? =
        when {
            id.isEmpty() -> "팀 ID 는 필수입니다"
            id.length > MAX_LENGTH -> "팀 ID 는 ${MAX_LENGTH}자 이하여야 합니다 (지금 ${id.length}자)"
            !PATTERN.matches(id) -> "팀 ID 는 소문자로 시작하고 소문자·숫자·하이픈만 쓰며 영숫자로 끝나야 합니다"
            else -> null
        }

    /** 플랫폼 테넌트 ID 와 플랫폼 네임스페이스 접두사(telos-)는 새 팀이 쓸 수 없다 */
    fun reserved(id: String): Boolean = id == RESERVED_ID || id.startsWith(PLATFORM_PREFIX)

    /**
     * 접두 충돌(ADR 0008 갱신 2026-11-27): 다른 ID 가 이 ID + '-' 로 시작하거나 이 ID 가 다른 ID + '-' 로 시작하면
     * 앱 네임스페이스 app-<tenant>-<app> 이 겹칠 수 있다. 충돌하는 ID 중 이름 순 첫 것, 없으면 null
     */
    fun prefixConflict(
        id: String,
        others: Collection<String>,
    ): String? = others.filter { it != id }.sorted().firstOrNull { it.startsWith("$id-") || id.startsWith("$it-") }
}

/**
 * 검증을 마친 팀 등록 요청 (design.md §3.11.3 팀 등록, ADR 0032). 팩토리 of 만 열어 만들어진 값은 늘 규칙을 만족한다.
 * gitopsRepository 는 쓰기로 하면 <카탈로그 저장소 소유자>/telos-gitops-<id> 로 고정이다(ADR 0002, 자유 입력 없음)
 */
@ConsistentCopyVisibility
data class TenantRegistration private constructor(
    val tenant: TenantId,
    val displayName: String,
    val quotaPreset: QuotaPreset,
    /** 비면 테넌트 파일에 deploy 를 쓰지 않는다(프로필의 대상 클러스터 전부, 기존 팀 파일과 같다) */
    val targetClusters: List<EnvironmentId>,
    val gitopsRepository: GitRepository?,
    val teamAdmins: List<String>,
    /** 앞뒤 공백을 뺀 1~500자. PR 본문과 감사 기록에 남는다 */
    val reason: String,
) {
    companion object {
        const val DISPLAY_NAME_MAX = 64
        const val TEAM_ADMINS_MAX = 5
        const val REASON_MAX = 500
        private const val GITOPS_REPOSITORY_PREFIX = "telos-gitops-"

        /** Keycloak 사용자 이름 (기본 설정은 소문자로 저장한다). YAML 따옴표 없이 쓸 수 있는 문자만 받는다 */
        private val USERNAME = Regex("^[a-z0-9][a-z0-9_.@-]{0,63}$")

        /** 탭·줄바꿈을 포함한 제어 문자 (표시 이름은 한 줄이다) */
        private val CONTROL = Regex("\\p{Cntrl}")

        /** 사유는 여러 줄을 받되 그 밖의 제어 문자는 받지 않는다 */
        private val REASON_CONTROL = Regex("[\\p{Cntrl}&&[^\\n]]")

        /**
         * 입력을 모두 검사하고 위반이 하나라도 있으면 필드별 목록과 함께 TenantRegistrationInvalidException 이다.
         * 예약어·중복·접두 충돌은 카탈로그를 읽어야 해서 여기서 보지 않는다(유스케이스가 409 로 판정한다)
         */
        fun of(
            id: String?,
            displayName: String?,
            quotaPreset: String?,
            targetClusters: List<String>?,
            gitopsRepository: Boolean?,
            teamAdmins: List<String>?,
            reason: String?,
            presets: List<QuotaPreset>,
            allowedTargets: List<EnvironmentId>,
            repositoryOwner: String,
        ): TenantRegistration {
            val violations = mutableListOf<FieldViolation>()
            val idValue = id.orEmpty()
            TenantIdRules.formatViolation(idValue)?.let { violations += FieldViolation("id", it) }

            val name = displayName.orEmpty()
            when {
                name.isBlank() -> violations += FieldViolation("displayName", "표시 이름은 필수입니다")
                name.codePointCount(0, name.length) > DISPLAY_NAME_MAX ->
                    violations += FieldViolation("displayName", "표시 이름은 ${DISPLAY_NAME_MAX}자 이하여야 합니다")
                CONTROL.containsMatchIn(name) -> violations += FieldViolation("displayName", "표시 이름에 줄바꿈·제어 문자를 쓸 수 없습니다")
            }

            val preset = presets.firstOrNull { it.name == quotaPreset }
            if (preset == null) {
                violations += FieldViolation("quotaPreset", "빌드 쿼터 프리셋은 ${presets.joinToString { it.name }} 중 하나여야 합니다")
            }

            val targets = targetClusters.orEmpty()
            val allowed = allowedTargets.map { it.value }.toSet()
            targets.forEachIndexed { i, t ->
                if (t !in allowed) {
                    violations += FieldViolation("targetClusters[$i]", "배포 대상은 ${allowed.sorted().joinToString()} 중 하나여야 합니다")
                }
            }
            if (targets.distinct().size != targets.size) violations += FieldViolation("targetClusters", "같은 클러스터를 두 번 고를 수 없습니다")

            if (gitopsRepository == null) violations += FieldViolation("gitopsRepository", "GitOps 저장소 사용 여부는 필수입니다")

            val admins = teamAdmins.orEmpty()
            when {
                admins.isEmpty() -> violations += FieldViolation("teamAdmins", "첫 team-admin 은 1명 이상이어야 합니다")
                admins.size > TEAM_ADMINS_MAX -> violations += FieldViolation("teamAdmins", "첫 team-admin 은 ${TEAM_ADMINS_MAX}명까지입니다")
            }
            admins.forEachIndexed { i, a ->
                if (!USERNAME.matches(a)) violations += FieldViolation("teamAdmins[$i]", "Keycloak 사용자 이름 형식이 아닙니다")
            }
            if (admins.distinct().size != admins.size) violations += FieldViolation("teamAdmins", "같은 사용자를 두 번 넣을 수 없습니다")

            val why = reason.orEmpty().trim()
            when {
                why.isEmpty() -> violations += FieldViolation("reason", "등록 사유는 필수입니다")
                why.length > REASON_MAX -> violations += FieldViolation("reason", "사유는 ${REASON_MAX}자 이하여야 합니다")
                REASON_CONTROL.containsMatchIn(why) -> violations += FieldViolation("reason", "사유에 제어 문자를 쓸 수 없습니다")
            }

            if (violations.isNotEmpty()) throw TenantRegistrationInvalidException(violations)
            val tenant = TenantId(idValue)
            return TenantRegistration(
                tenant = tenant,
                displayName = name,
                quotaPreset = preset!!,
                targetClusters = targets.map(::EnvironmentId),
                gitopsRepository =
                    if (gitopsRepository ==
                        true
                    ) {
                        GitRepository(repositoryOwner, "$GITOPS_REPOSITORY_PREFIX$tenant")
                    } else {
                        null
                    },
                teamAdmins = admins,
                reason = why,
            )
        }
    }
}
