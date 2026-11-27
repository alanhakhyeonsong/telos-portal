plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml")
    implementation("org.springframework:spring-web")
    implementation("org.slf4j:slf4j-api")
    implementation(project(":common-web"))
    // 팀 관리자 앱 대조 API(5-5 P5f)가 인가 모듈의 정책 집행 지점(AccessGuard)을 부른다
    implementation(project(":authz"))
    implementation("org.springframework.security:spring-security-oauth2-client")
    implementation(project(":common-openbao"))
    implementation(project(":common-github"))
    implementation(project(":common-harbor"))
    implementation(project(":common-keycloak"))
    implementation(project(":common-kubernetes"))
    implementation(project(":common-git"))
    // 적용 잠금 Lease 어댑터 시험 (CRUD 목 서버)
    testImplementation(libs.fabric8.server.mock)
}
