// 업무 모듈 (이름은 자리표시, 5-5 D1): 사용자 신원 해석과 인가 (design.md §3.13.4·§3.13.5)
plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation("org.springframework:spring-web")
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    // 들어오는 어댑터가 로그인 세션의 OIDC 사용자에서 신원 클레임을 꺼낸다
    implementation("org.springframework.security:spring-security-oauth2-client")
    implementation("org.springframework.security:spring-security-web")
}
