plugins {
    id("telos.tool-client-conventions")
}

dependencies {
    api(project(":common-http"))
    implementation("org.slf4j:slf4j-api")
}
