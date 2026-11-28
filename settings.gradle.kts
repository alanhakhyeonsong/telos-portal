// Telos 포털 백엔드 (design.md §3.11.5, ADR 0018). 5-4 프로비저너가 첫 도메인 모듈이다
pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "telos-portal"

// 모듈 이름은 자리표시다. 도메인 모듈·배포(실행) 모듈 이름은 사용자가 정한다 (5-4 계획서 "확정된 전제")
include("provisioner") // 도메인 모듈 (자리표시): 팀·앱 단위 도구 설정 대조
include("authz") // 도메인 모듈 (자리표시, 5-5): 사용자 신원 해석과 인가
include("delivery") // 도메인 모듈 (자리표시, 5-5): 배포 기록
include("runtime") // 도메인 모듈 (자리표시, 5-5): 런타임 조회
include("observe") // 도메인 모듈 (자리표시): 관측 연계 (알림 수신, 지표·로그·트레이스 조회)
include("portal-app") // 배포 모듈 (자리표시): 실행 jar, 도메인 모듈을 조립한다

// 도구 API 클라이언트 공통 모듈 (ADR 0018). 도메인 모듈의 OutPort 어댑터가 쓴다
include("common-web") // 포털 API 공통 규약: 오류 본문(RFC 9457)과 추적 ID (ADR 0023)
project(":common-web").projectDir = file("core/common-web")
include("test-architecture") // 도메인 모듈 공통 ArchUnit 규칙 (시험 전용)
project(":test-architecture").projectDir = file("core/test-architecture")

listOf("http", "openbao", "github", "harbor", "keycloak", "kubernetes", "git", "jenkins", "argocd", "prometheus", "loki", "tempo").forEach { tool ->
    include("common-$tool")
    project(":common-$tool").projectDir = file("core/common-$tool")
}
