// 도메인 모듈 (이름은 자리표시): 관측 연계 (계획 portal-observe-mgmt-delivery). 알림 수신·저장(B3)과 지표·로그·트레이스 조회(P4)
plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation(project(":common-web"))
    implementation("org.springframework:spring-web")
    implementation("org.springframework:spring-webmvc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("org.slf4j:slf4j-api")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("tools.jackson.core:jackson-databind")
    // 알림 저장 (나가는 어댑터, 포털 DB. 스키마는 portal-app Flyway V5)
    implementation("org.springframework:spring-jdbc")
    // 들어오는 어댑터가 인가 모듈의 정책 집행 지점(AccessGuard)을 부른다
    implementation(project(":authz"))
    implementation("org.springframework.security:spring-security-oauth2-client")
    // 관측 백엔드 조회 (나가는 어댑터)
    implementation(project(":common-http"))
    implementation(project(":common-prometheus"))
    implementation(project(":common-loki"))
    implementation(project(":common-tempo"))
    testImplementation(libs.wiremock)
}
