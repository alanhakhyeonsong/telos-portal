// 헥사고날 레이어·이름 규칙을 ArchUnit 시험으로 강제하는 도메인 모듈 (ADR 0018). 규칙 위반은 빌드 실패다
import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("telos.spring-library-conventions")
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    testImplementation(libs.findLibrary("archunit").get())
    testImplementation(project(":test-architecture"))
}
