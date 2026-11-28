// 도메인 모듈 (이름은 자리표시, 5-5 D1): 런타임 조회 (design.md §3.13.5 앱 상세 > 런타임, §3.13.6 대상 클러스터 RBAC)
plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation(project(":common-web"))
    // 들어오는 어댑터가 인가 모듈의 정책 집행 지점(AccessGuard)을 부른다
    implementation(project(":authz"))
    // 나가는 어댑터: 대상 클러스터 조회 전용 클라이언트 (포털 런타임 조회 SA)
    implementation(project(":common-kubernetes"))
    implementation("org.springframework:spring-web")
    implementation("org.springframework:spring-webmvc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    implementation("org.slf4j:slf4j-api")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework.security:spring-security-oauth2-client")
    testImplementation(libs.fabric8.server.mock)
}
