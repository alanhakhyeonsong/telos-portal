plugins {
    id("telos.spring-app-conventions")
}

dependencies {
    implementation(project(":provisioner"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("tools.jackson.module:jackson-module-kotlin")
}
