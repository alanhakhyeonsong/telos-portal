// 포털 API 공통 규약 (CLAUDE.md §5-1, ADR 0023): 오류 본문 RFC 9457 problem+json 과 추적 ID.
// 도메인 모듈의 예외 처리기와 실행 모듈의 공통 처리기가 같은 모양으로 오류를 만든다. 도메인 모듈을 모른다
plugins {
    id("telos.kotlin-conventions")
}

dependencies {
    api("org.springframework:spring-web")
    implementation("org.slf4j:slf4j-api")
    // MDC 는 SLF4J 구현체가 있어야 값을 담는다 (없으면 NOP)
    testRuntimeOnly("ch.qos.logback:logback-classic")
}
