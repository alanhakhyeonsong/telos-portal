plugins {
    id("telos.architecture-conventions")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml")
    implementation("org.springframework:spring-web")
    implementation("org.slf4j:slf4j-api")
    implementation(project(":common-web"))
    implementation(project(":common-openbao"))
    implementation(project(":common-github"))
    implementation(project(":common-harbor"))
    implementation(project(":common-keycloak"))
    implementation(project(":common-kubernetes"))
    implementation(project(":common-git"))
}
