plugins {
    id("telos.spring-app-conventions")
}

dependencies {
    implementation(project(":provisioner"))
    implementation(project(":authz"))
    implementation(project(":delivery"))
    implementation(project(":runtime"))
    implementation(project(":observe"))
    implementation(project(":common-web"))
    // 클러스터 안 프로비저너의 내부 API 호출자 확인(TokenReview)과 BFF 원격 어댑터(계획 provisioner-in-cluster)
    implementation(project(":common-kubernetes"))
    implementation(project(":common-http"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // 프로브 /healthz·/readyz (표준 앱 차트 기본 경로, 5-5 P7). 액추에이터 웹 엔드포인트는 health 만 연다
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // 포털 계측 (계획 portal-observe-mgmt-delivery B1, 샘플 앱과 같은 방식): Micrometer OTLP 지표, Micrometer Tracing OTel 브리지.
    // 주소·서비스 이름·리소스 속성은 표준 앱 차트가 넣는 OTEL_* 환경 변수를 Boot 가 매핑한다. 내보내기는 배포 프로필(portal-deploy)만 켠다
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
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
    // @AutoConfigureTracing: 시험 컨텍스트는 기본으로 추적을 끈다. 추적을 켠 요청 추적 ID 시험에서만 켠다
    testImplementation("org.springframework.boot:spring-boot-micrometer-tracing-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    // BFF 원격 어댑터가 부르는 클러스터 안 프로비저너 흉내 (계획 provisioner-in-cluster)
    testImplementation(libs.wiremock)
    // 블루그린 쿼터 브리지(RuntimeQuotaAdapter)가 읽는 대상 클러스터 흉내
    testImplementation(libs.fabric8.server.mock)
}
