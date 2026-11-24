plugins {
    id("telos.spring-app-conventions")
}

dependencies {
    implementation(project(":provisioner"))
    implementation(project(":authz"))
    implementation(project(":delivery"))
    implementation(project(":runtime"))
    implementation(project(":common-web"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // 프로브 /healthz·/readyz (표준 앱 차트 기본 경로, 5-5 P7). 액추에이터 웹 엔드포인트는 health 만 연다
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("tools.jackson.module:jackson-module-kotlin")
    // API 문서 /v3/api-docs 와 Swagger UI (5-5, FE 타입 생성 원본 ADR 0018). 기본은 꺼짐, 로컬 개발 프로필만 켠다
    implementation(libs.springdoc.webmvc.ui)
    // BFF (design.md §3.11.5): OIDC 로그인(code + PKCE), 세션은 PostgreSQL(Spring Session JDBC), 스키마는 Flyway
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-client")
    implementation("org.springframework.boot:spring-boot-starter-session-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
}
