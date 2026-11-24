// 모든 모듈 공통: Kotlin JVM, 툴체인, 시험(JUnit Platform), ktlint
import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jlleitschuh.gradle.ktlint")
}

val libs = the<VersionCatalogsExtension>().named("libs")

kotlin {
    jvmToolchain(libs.findVersion("java").get().requiredVersion.toInt())
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    // Spring Boot BOM 으로 라이브러리 버전을 맞춘다 (Kotlin 표준 라이브러리 포함)
    implementation(platform(libs.findLibrary("spring-boot-dependencies").get()))
    testImplementation(platform(libs.findLibrary("spring-boot-dependencies").get()))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation(libs.findLibrary("kotest-assertions").get())
    testImplementation(libs.findLibrary("kotest-runner").get())
    testImplementation(libs.findLibrary("mockk").get())
}

// live: 실제 로컬 프로필 도구를 읽는 시험. 기본 빌드에서 빼고 liveTest 로만 돈다 (환경 변수는 실행 스크립트가 준다)
tasks.named<Test>("test") {
    useJUnitPlatform { excludeTags("live") }
}

tasks.register<Test>("liveTest") {
    description = "로컬 프로필 도구를 실제로 읽는 시험 (@Tag(\"live\"))"
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform { includeTags("live") }
    outputs.upToDateWhen { false }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
