package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.delivery.domain.model.TenantRegistration

/**
 * 팀 등록 PR 의 두 파일과 PR 문구 (ADR 0032 허용 목록: tenants/<id>.yaml, iam/bindings/<id>.yaml).
 * 테넌트 파일은 기존 팀 파일과 필드 순서·머리 주석이 같고 schemas/tenant.schema.json 을 만족한다.
 * 바인딩 파일은 iam/bindings/team-sample.yaml 형식이다: 팀 그룹 tenant-<id> 에 viewer, 첫 team-admin 사용자에 team-admin.
 * 식별자는 모두 검증된 값이라 따옴표 없이 쓰고, 표시 이름만 YAML 큰따옴표 문자열로 쓴다(제어 문자는 검증에서 막았다)
 */
object TenantRegistrationFiles {
    const val BRANCH_PREFIX = "portal/register-tenant-"

    fun branch(tenant: TenantId) = "$BRANCH_PREFIX$tenant"

    fun tenantPath(tenant: TenantId) = "tenants/$tenant.yaml"

    fun bindingPath(tenant: TenantId) = "iam/bindings/$tenant.yaml"

    /** 브랜치 이름에서 팀 ID. 등록 브랜치가 아니거나 형식이 틀리면 null */
    fun tenantOf(branch: String): String? =
        branch.takeIf { it.startsWith(BRANCH_PREFIX) }?.removePrefix(BRANCH_PREFIX)?.takeIf { it.isNotEmpty() }

    fun of(r: TenantRegistration): Map<String, String> =
        mapOf(
            tenantPath(r.tenant) to tenantFile(r),
            bindingPath(r.tenant) to bindingFile(r),
        )

    fun tenantFile(r: TenantRegistration): String =
        buildString {
            appendLine("# 테넌트 원본 (design.md §3.15, ADR 0008). Telos 포털 팀 등록으로 만들었다 (ADR 0032). 형식은 schemas/tenant.schema.json 이다.")
            appendLine("# ApplicationSet build-namespaces 가 읽어 telos-build-<id> 네임스페이스를 만든다.")
            appendLine("id: ${r.tenant}  # RFC 1123 라벨, 바꾸지 않는다")
            appendLine("displayName: ${quoted(r.displayName)}")
            appendLine("build:")
            appendLine("  # 빌드 쿼터 프리셋 ${r.quotaPreset.name} (포털 설정 telos.portal.tenant-registration.quota-presets)")
            appendLine("  quota:")
            appendLine("    pods: \"${r.quotaPreset.quota.pods}\"")
            appendLine("    requestsCpu: \"${r.quotaPreset.quota.requestsCpu}\"")
            appendLine("    requestsMemory: ${r.quotaPreset.quota.requestsMemory}")
            appendLine("    limitsMemory: ${r.quotaPreset.quota.limitsMemory}")
            r.gitopsRepository?.let {
                appendLine("# 테넌트 GitOps 저장소 (ADR 0012). ApplicationSet tenant-gitops 가 AppProject tenant-<id> 와 앱 ApplicationSet 을 만든다.")
                appendLine("# 저장소 생성과 포털·프로비저너 GitHub App 설치는 사람이 한다. 저장소 접근 키·레지스트리는 프로비저너가 만든다 (ADR 0022)")
                appendLine("gitopsRepo: ${it.sshUrl()}")
            }
            if (r.targetClusters.isNotEmpty()) {
                appendLine("# 배포 대상 CLUSTER_ID. 소비자(프로비저너, telos-tenant ApplicationSet)는 자기 프로필이 아는 것만 쓴다")
                appendLine("deploy:")
                appendLine("  targetClusters: [${r.targetClusters.joinToString()}]")
            }
        }

    fun bindingFile(r: TenantRegistration): String =
        buildString {
            appendLine("# 테넌트 ${r.tenant} 바인딩 (design.md §3.13.4). Telos 포털 팀 등록으로 만들었다 (ADR 0032).")
            appendLine("# 팀 전체는 viewer, 첫 team-admin 은 사람별로 준다. 팀 소속은 Keycloak 그룹 tenant-${r.tenant} 이고 사람을 넣는 일은 운영자가 한다")
            appendLine("apiVersion: iam.telos.io/v1")
            appendLine("kind: PolicyBinding")
            appendLine("metadata: { name: ${r.tenant} }")
            appendLine("tenant: ${r.tenant}")
            appendLine("bindings:")
            appendLine("  - role: viewer")
            appendLine("    subjects: [{ kind: Group, name: tenant-${r.tenant} }]")
            appendLine("  - role: team-admin")
            appendLine("    subjects: [${r.teamAdmins.joinToString { "{ kind: User, name: $it }" }}]")
        }

    fun title(tenant: TenantId) = "feat(tenants): $tenant 등록 (포털)"

    /** PR 본문. 요청자 이름은 허용 문자만 남긴다(CommitText). 사유는 사람이 쓴 문장이라 그대로 싣는다(PR 본문은 실행되지 않는다) */
    fun body(
        r: TenantRegistration,
        requestedBy: String,
        requestId: String,
    ): String =
        buildString {
            appendLine("Telos 포털 팀 등록 요청이다 (ADR 0032). 포털은 PR 만 열고 병합은 보호 브랜치 승인자가 한다.")
            appendLine()
            appendLine("- 요청자: ${CommitText.safeName(requestedBy)}")
            appendLine("- 요청 ID: ${CommitText.safeName(requestId)}")
            appendLine("- 사유: ${r.reason}")
            appendLine()
            appendLine("## 입력")
            appendLine()
            appendLine("- 팀 ID: ${r.tenant}")
            appendLine("- 표시 이름: ${r.displayName}")
            val q = r.quotaPreset.quota
            appendLine(
                "- 빌드 쿼터: ${r.quotaPreset.name} (pods ${q.pods}, requestsCpu ${q.requestsCpu}, requestsMemory ${q.requestsMemory}, limitsMemory ${q.limitsMemory})",
            )
            appendLine("- 배포 대상: ${r.targetClusters.ifEmpty { null }?.joinToString() ?: "프로필 기본값 (deploy 생략)"}")
            appendLine("- GitOps 저장소: ${r.gitopsRepository?.toString() ?: "쓰지 않음"}")
            appendLine("- 첫 team-admin: ${r.teamAdmins.joinToString()}")
            appendLine()
            appendLine("## 병합 뒤 할 일")
            appendLine()
            appendLine("1. Argo CD 가 빌드 영역(telos-build-${r.tenant}, jenkins-casc-${r.tenant})과 배포 프로젝트를 만든다 (최대 3분).")
            if (r.gitopsRepository != null) {
                appendLine(
                    "2. 저장소 ${r.gitopsRepository.name} 를 private 으로 만들고(README 로 main 생성) 포털·프로비저너 GitHub App 을 설치한다 (main 보호는 걸지 않는다. CI 게시·Alpha 롤백이 main 에 바로 커밋한다).",
                )
            } else {
                appendLine("2. GitOps 저장소를 쓰지 않는다 (배포 프로젝트와 저장소 단계는 해당 없음).")
            }
            appendLine("3. 대조를 적용한다: 포털 운영 화면 또는 make provision TARGET=tenants/${r.tenant} DRY_RUN=false")
            appendLine("4. Keycloak 그룹 tenant-${r.tenant} 에 첫 team-admin(${r.teamAdmins.joinToString()})을 넣는다.")
            appendLine()
            append("진행 상태는 포털 운영 > 테넌트의 등록 상태 화면에서 본다.")
        }

    /** YAML 큰따옴표 문자열. 역슬래시와 큰따옴표만 이스케이프한다(제어 문자는 입력 검증이 막는다) */
    private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
