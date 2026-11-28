// 도메인 모듈 (이름은 자리표시, 5-5 D1): 사용자 신원 해석과 인가 (design.md §3.13.4·§3.13.5)
plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation(project(":common-web"))
    implementation("org.springframework:spring-web")
    implementation("org.slf4j:slf4j-api")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    // 들어오는 어댑터가 로그인 세션의 OIDC 사용자에서 신원 클레임을 꺼낸다
    implementation("org.springframework.security:spring-security-oauth2-client")
    implementation("org.springframework.security:spring-security-web")
    // 정책 원본(telos-gitops/iam) YAML 읽기와 조건식(CEL) 평가 (나가는 어댑터)
    implementation(libs.cel)
    // 감사 기록 (나가는 어댑터, 포털 DB)
    implementation("org.springframework:spring-jdbc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml")
}
