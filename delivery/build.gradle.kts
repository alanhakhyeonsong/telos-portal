// 도메인 모듈 (이름은 자리표시, 5-5 D1): 배포 기록 (design.md §3.11.3, 5-5 계획서 D). 빌드 실행·롤백(P5)도 이 모듈에 더한다
plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation(project(":common-web"))
    // 들어오는 어댑터가 인가 모듈의 정책 집행 지점(AccessGuard)을 부른다
    implementation(project(":authz"))
    implementation("org.springframework:spring-web")
    // 빌드 로그 SSE(SseEmitter)와 응답 Location 조립 (들어오는 어댑터)
    implementation("org.springframework:spring-webmvc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("org.slf4j:slf4j-api")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework.security:spring-security-oauth2-client")
    // 배포 기록 저장 (나가는 어댑터, 포털 DB. 스키마는 portal-app Flyway)
    implementation("org.springframework:spring-jdbc")
    // 주기 조회 (나가는 어댑터): Jenkins·Argo CD 조회 계정은 Keycloak 서비스 계정 토큰, GitOps 값 파일은 GitHub App
    implementation(project(":common-http"))
    implementation(project(":common-keycloak"))
    implementation(project(":common-jenkins"))
    implementation(project(":common-argocd"))
    implementation(project(":common-github"))
    implementation(project(":common-harbor"))
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml")
    testImplementation(libs.wiremock)
}
