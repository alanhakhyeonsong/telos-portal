// 도구 API 클라이언트 공통 모듈 (core/common-<도구>, ADR 0018). 헥사고날 레이어 규칙 밖이다.
// 도구 API 의 실제 모양(실측)을 WireMock 계약 시험으로 고정한다
import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("telos.kotlin-conventions")
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    testImplementation(libs.findLibrary("wiremock").get())
}
