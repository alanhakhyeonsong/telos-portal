// Spring 을 쓰는 라이브러리 모듈 (도메인 모듈, 도구 클라이언트 모듈). 실행 jar 는 만들지 않는다
plugins {
    id("telos.kotlin-conventions")
    id("org.jetbrains.kotlin.plugin.spring")
}

dependencies {
    implementation("org.springframework:spring-context")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
}
