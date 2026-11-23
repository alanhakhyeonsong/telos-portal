plugins {
    id("telos.tool-client-conventions")
}

dependencies {
    api(libs.fabric8.client)
    testImplementation(libs.fabric8.server.mock)
}
