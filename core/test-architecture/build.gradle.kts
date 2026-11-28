// 도메인 모듈 공통 헥사고날 규칙 (ADR 0018). 도메인 모듈 시험이 이 클래스를 상속한다 (telos.architecture-conventions)
import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("telos.kotlin-conventions")
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    api(platform(libs.findLibrary("spring-boot-dependencies").get()))
    api(libs.findLibrary("archunit").get())
    api("org.junit.jupiter:junit-jupiter-api")
}
